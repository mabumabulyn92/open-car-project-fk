package org.opencarproject.launcher.data.source

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.core.pure.CarSignals
import org.opencarproject.launcher.core.pure.Elm327
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.core.pure.KiaSignals
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** What the car reports through its OBD port: [rpm] and [signals] are null on cars that don't report them, and [signals] while nobody asks. */
data class ObdReading(val kmh: Int, val rpm: Int?, val signals: CarSignals? = null)

/**
 * Speed and engine speed from a Bluetooth LE ELM327 adapter in the car's OBD port. One connection
 * shared by every reader, dropped a while after the last one leaves. It only sends requests to read
 * (mode 01, and 22 for the [signals]): nothing is written to the car.
 */
object ObdSource {

    private const val TAG = "OCP.Obd"

    // ponytail: serial service of the common clones (fff0) and names with "OBD"; adapters with
    // another service, classic Bluetooth or Wi-Fi need their own transport.
    private const val NAME = "OBD"
    private val SERVICE = shortUuid("fff0")
    private val NOTIFY = shortUuid("fff1")
    private val WRITE = shortUuid("fff2")
    private val NOTIFY_CONFIG = shortUuid("2902")

    private const val SCAN_MS = 12_000L
    private const val RETRY_MS = 10_000L
    private const val ANSWER_MS = 3_000L

    /** The first request waits for the adapter to find the car's protocol. */
    private const val CONNECT_MS = 12_000L

    /** Without a speed for this long, the last one says nothing about now. */
    private const val STALE_MS = 3_000L
    private const val MAX_SILENT = 3

    /** This many rounds without any signal: another car, which keeps them somewhere else. */
    private const val MAX_SIGNAL_MISSES = 5

    /** The lamps are caught lit only in some rounds: the hazard lights are on until this long without seeing them. */
    private const val HAZARD_HOLD_MS = 4_000L
    private const val GEAR_ROUNDS = 5
    private const val GEAR_KMH = 10

    /** Pause between readings: a few per second are enough, and each one is a redraw. */
    private const val POLL_MS = 100L

    /** The car stopped answering (ignition off): asking all the time could keep its modules awake. */
    private const val IDLE_POLL_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var shared: StateFlow<ObdReading?>? = null

    /** Latest reading, or null while there is no adapter or the car doesn't answer. */
    @Synchronized
    fun readings(context: Context): StateFlow<ObdReading?> = shared
        ?: observe(context.applicationContext)
            .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 20_000, replayExpirationMillis = 0), null)
            .also { shared = it }

    private val signalReaders = AtomicInteger()

    /** Turn signals, brake and lever ([KiaSignals]). Only asked for while collected: they slow the speed down. */
    fun signals(context: Context): Flow<CarSignals?> = flow {
        signalReaders.incrementAndGet()
        try {
            emitAll(readings(context).map { it?.signals }.distinctUntilChanged())
        } finally {
            signalReaders.decrementAndGet()
        }
    }

    /** What a Bluetooth LE scan needs: up to Android 11, the precise location. */
    val permissions: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(permissions[0]) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.checkSelfPermission(permissions[1]) == PackageManager.PERMISSION_GRANTED)

    private fun observe(context: Context): Flow<ObdReading?> = flow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@flow
        while (true) {
            if (hasPermission(context) && adapter.isEnabled) {
                find(adapter)?.let { device ->
                    val link = Link(context, device)
                    try {
                        if (link.open()) link.poll { emit(it) }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "permission revoked", e)
                    } finally {
                        link.close()
                    }
                }
                emit(null)
            }
            delay(RETRY_MS)
        }
    }

    @SuppressLint("MissingPermission") // checked in observe()
    private suspend fun find(adapter: BluetoothAdapter): BluetoothDevice? {
        val scanner = adapter.bluetoothLeScanner ?: return null
        val found = Channel<BluetoothDevice>(Channel.CONFLATED)
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (result.scanRecord?.deviceName?.contains(NAME, ignoreCase = true) == true) found.trySend(result.device)
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "scan failed: $errorCode")
            }
        }
        return try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
            withTimeoutOrNull(SCAN_MS) { found.receive() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            // Bluetooth switched off meanwhile, or the permission revoked.
            Log.w(TAG, "can't scan", e)
            null
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
    }

    /** Serial link with the adapter: one command at a time, each answered up to its prompt. */
    @SuppressLint("MissingPermission") // checked in observe()
    @Suppress("DEPRECATION") // The replacements need API 33; these still work there.
    private class Link(private val context: Context, private val device: BluetoothDevice) {

        private sealed interface Event {
            data object Connected : Event
            data object Lost : Event
            data object Services : Event
            data object Subscribed : Event
            class Text(val text: String) : Event
        }

        private val events = Channel<Event>(Channel.UNLIMITED)
        private var gatt: BluetoothGatt? = null
        private var output: BluetoothGattCharacteristic? = null
        private var lost = false
        private var silent = 0
        private var signalMisses = 0
        private var hazardAt: Long? = null
        private var lever: GearLever? = null
        private var lights: KiaSignals.Lights? = null
        private var longAnswers = false
        private var rounds = 0

        private val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> events.trySend(Event.Connected)
                    BluetoothProfile.STATE_DISCONNECTED -> events.trySend(Event.Lost)
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                events.trySend(Event.Services)
            }

            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                events.trySend(Event.Subscribed)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                c.value?.let { events.trySend(Event.Text(String(it, Charsets.ISO_8859_1))) }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                events.trySend(Event.Text(String(value, Charsets.ISO_8859_1)))
            }
        }

        /** Connects and sets the adapter up; false if it isn't an ELM327 or doesn't answer. */
        suspend fun open(): Boolean {
            val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) ?: return false
            gatt = g
            if (!await(Event.Connected, 10_000)) return false
            if (!g.discoverServices() || !await(Event.Services, 10_000)) return false
            val service = g.getService(SERVICE) ?: return false
            val input = service.getCharacteristic(NOTIFY) ?: return false
            output = service.getCharacteristic(WRITE) ?: return false
            g.setCharacteristicNotification(input, true)
            val config = input.getDescriptor(NOTIFY_CONFIG) ?: return false
            config.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (!g.writeDescriptor(config) || !await(Event.Subscribed, 5_000)) return false
            g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            val answers = Elm327.SETUP.map { ask(it) }
            val elm = answers.first()?.let(Elm327::isElm327) == true
            Log.i(TAG, if (elm) "adapter ready" else "not an ELM327")
            return elm
        }

        /** Reads until the link is lost; null when the car stops answering. */
        suspend fun poll(onReading: suspend (ObdReading?) -> Unit) {
            var rpm: Int? = null
            var rpmAt = 0L
            var speedAt = 0L
            while (!lost) {
                if (speedAt == 0L && ask(Elm327.CONNECT, CONNECT_MS)?.let(Elm327::carAnswers) != true) {
                    delay(IDLE_POLL_MS)
                    // It may be asking another module (a lost command, another app): from scratch.
                    Elm327.SETUP.forEach { ask(it) }
                    longAnswers = false
                    continue
                }
                val kmh = ask(Elm327.SPEED)?.let(Elm327::kmh)
                ask(Elm327.RPM)?.let(Elm327::rpm)?.let {
                    rpm = it
                    rpmAt = SystemClock.elapsedRealtime()
                }
                val now = SystemClock.elapsedRealtime()
                if (kmh != null) {
                    speedAt = now
                    val signals = if (signalReaders.get() > 0 && signalMisses < MAX_SIGNAL_MISSES) signals(kmh) else null
                    onReading(ObdReading(kmh, rpm.takeIf { now - rpmAt < STALE_MS }, signals))
                } else if (now - speedAt > STALE_MS) {
                    // A lone NO DATA is normal; this long, the car is off.
                    speedAt = 0L
                    signalMisses = 0
                    onReading(null)
                }
                delay(POLL_MS)
            }
        }

        private suspend fun signals(kmh: Int): CarSignals? {
            KiaSignals.select(KiaSignals.LIGHTS_MODULE).forEach { ask(it) }
            if (!longAnswers) {
                KiaSignals.LONG_ANSWERS.forEach { ask(it) }
                longAnswers = true
            }
            val read = ask(KiaSignals.LIGHTS)?.let(KiaSignals::lights)
            // An answer is garbled now and then: the last good one stays for a few rounds.
            if (read == null) signalMisses++ else {
                signalMisses = 0
                lights = read
                if (read.hazardLit) hazardAt = SystemClock.elapsedRealtime()
            }
            // The gear takes a second: often only when it may be changing, stopped with the brake on.
            if (lever == null || rounds++ % GEAR_ROUNDS == 0 || lights?.brake == true && kmh < GEAR_KMH) {
                KiaSignals.select(KiaSignals.ABS_MODULE).forEach { ask(it) }
                ask(KiaSignals.GEAR)?.let(KiaSignals::lever)?.let { lever = it }
            }
            KiaSignals.select(KiaSignals.ENGINE_MODULE).forEach { ask(it) }
            val known = lights?.takeIf { signalMisses < MAX_SIGNAL_MISSES } ?: return null
            val hazard = hazardAt?.let { SystemClock.elapsedRealtime() - it < HAZARD_HOLD_MS } == true
            return CarSignals(!hazard && known.left, !hazard && known.right, hazard, known.brake, lever)
        }

        fun close() {
            runCatching { gatt?.disconnect() }
            runCatching { gatt?.close() }
        }

        /**
         * The answer to [command], or null if none came in time. An ELM327 always answers, even with
         * NO DATA: when it goes silent the link is dead. Android doesn't tell when Bluetooth itself
         * restarted, which some stereos do each time the engine starts.
         */
        private suspend fun ask(command: String, timeoutMs: Long = ANSWER_MS): String? {
            val answer = exchange(command, timeoutMs)
            silent = if (answer == null) silent + 1 else 0
            if (silent >= MAX_SILENT) lost = true
            return answer
        }

        private suspend fun exchange(command: String, timeoutMs: Long): String? {
            // What is left of a late answer would be read as this one's.
            while (true) if ((events.tryReceive().getOrNull() ?: break) == Event.Lost) lost = true
            val out = output ?: return null
            if (lost) return null
            out.value = "$command\r".toByteArray(Charsets.ISO_8859_1)
            if (gatt?.writeCharacteristic(out) != true) return null
            val answer = StringBuilder()
            return withTimeoutOrNull(timeoutMs) {
                while ('>' !in answer) when (val e = events.receive()) {
                    is Event.Text -> answer.append(e.text)
                    Event.Lost -> {
                        lost = true
                        return@withTimeoutOrNull null
                    }
                    else -> Unit
                }
                answer.toString()
            }
        }

        private suspend fun await(event: Event, timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) {
            while (true) when (events.receive()) {
                event -> return@withTimeoutOrNull true
                Event.Lost -> {
                    lost = true
                    return@withTimeoutOrNull false
                }
                else -> Unit
            }
            @Suppress("UNREACHABLE_CODE") false
        } == true
    }

    private fun shortUuid(id: String): UUID = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
}
