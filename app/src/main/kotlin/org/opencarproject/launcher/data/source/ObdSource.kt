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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull
import org.opencarproject.launcher.core.pure.CarSignals
import org.opencarproject.launcher.core.pure.Elm327
import org.opencarproject.launcher.core.pure.GearLever
import org.opencarproject.launcher.core.pure.HazardHold
import org.opencarproject.launcher.core.pure.KiaSignals
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the car reports through its OBD port. [rpm] is null on cars that don't report it; [signals]
 * and [lever] until they are read and while nobody asks for them, and [signals] for good if [signalsUnsupported].
 */
data class ObdReading(
    val kmh: Int,
    val rpm: Int?,
    val signals: CarSignals? = null,
    val lever: GearLever? = null,
    val signalsUnsupported: Boolean = false,
)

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

    /** Without a speed for this long, the last one says nothing about now. A slow adapter takes 4 s for a round with the gear. */
    private const val STALE_MS = 5_000L
    private const val MAX_SILENT = 3

    /** This many rounds without having ever read a signal: another car, which keeps them somewhere else. */
    private const val MAX_SIGNAL_MISSES = 5

    /** This many times that only asking one by one works: a car that doesn't take two at once. */
    private const val MAX_COMBINED_MISSES = 3

    /** Pause between readings: a few per second are enough, and each one is a redraw. */
    private const val POLL_MS = 100L

    /** Engine off: nothing is moving, and the battery isn't charging. */
    private const val ENGINE_OFF_POLL_MS = 1_000L
    private const val IDLE_LIGHTS_MS = 300L

    /** How often the time per read is logged: some adapters turn several times slower for no known reason. */
    private const val LOG_READS = 50

    /** The car stopped answering (ignition off): asking all the time could keep its modules awake. */
    private const val IDLE_POLL_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var shared: StateFlow<ObdReading?>? = null

    private val fake = MutableStateFlow<ObdReading?>(null)

    /** Debug builds only: a reading injected without an adapter, which isn't searched for meanwhile; null, the adapter again. */
    internal fun debugReading(reading: ObdReading?) { fake.value = reading }

    /** Latest reading, or null while there is no adapter or the car doesn't answer. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    fun readings(context: Context): StateFlow<ObdReading?> = shared
        ?: fake.flatMapLatest { if (it != null) flowOf(it) else observe(context.applicationContext).onStart { emit(null) } }
            .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 20_000, replayExpirationMillis = 0), null)
            .also { shared = it }

    // Each is asked for only while somebody collects it: they slow the speed down.
    private val signalReaders = AtomicInteger()
    private val leverReaders = AtomicInteger()

    /** Turn signals and brake: the same answer brings them all ([KiaSignals]). */
    fun signals(context: Context): Flow<CarSignals?> = onDemand(context, signalReaders) { it.signals }

    fun lever(context: Context): Flow<GearLever?> = onDemand(context, leverReaders) { it.lever }

    private fun <T> onDemand(context: Context, readers: AtomicInteger, value: (ObdReading) -> T?): Flow<T?> = flow {
        readers.incrementAndGet()
        try {
            emitAll(readings(context).map { it?.let(value) }.distinctUntilChanged())
        } finally {
            readers.decrementAndGet()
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

    /** Each reading, until it gets too old: the adapter can take several seconds to be given up for lost. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe(context: Context): Flow<ObdReading?> = read(context).transformLatest { (reading, validUntil) ->
        emit(reading)
        if (reading != null) {
            delay(validUntil - SystemClock.elapsedRealtime())
            emit(null)
        }
    }

    /** Readings and the time until which each one holds. */
    private fun read(context: Context): Flow<Pair<ObdReading?, Long>> = flow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@flow
        while (true) {
            if (hasPermission(context) && adapter.isEnabled) {
                find(adapter)?.let { device ->
                    val link = Link(context, device)
                    try {
                        if (link.open()) link.poll { reading, validUntil -> emit(reading to validUntil) }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "permission revoked", e)
                    } finally {
                        link.close()
                    }
                }
                emit(null to 0L)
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
        private var combinedMisses = 0
        private var signals: CarSignals? = null
        private var lever: GearLever? = null
        private var hazard = HazardHold()
        private var lightsAt = 0L
        private var unsupported = false
        private var brakeSeen = false
        private var gearMisses = 0

        /** Since the gear was last asked for; the first time, at once. */
        private var gearRounds = KiaSignals.GEAR_ROUNDS

        /** Where the requests go: null, wherever the adapter sends them by itself; 0, unknown. */
        private var module: Int? = null

        /** The module set to send long answers ([KiaSignals.flowControl]); 0 if none is for sure. */
        private var flow = 0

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

        /**
         * Reads until the link is lost; null when the car stops answering. Each value is reported as
         * soon as it is read, with the time until which it holds. What nobody shows isn't asked for,
         * and what is asked for changes with the situation ([KiaSignals]).
         */
        suspend fun poll(onReading: suspend (ObdReading?, validUntil: Long) -> Unit) {
            var rpm: Int? = null
            var rpmAt = 0L
            var speedAt = 0L
            var reads = 0
            var readsMs = 0L
            while (!lost) {
                if (speedAt == 0L && ask(Elm327.CONNECT, CONNECT_MS)?.let(Elm327::carAnswers) != true) {
                    delay(IDLE_POLL_MS)
                    // It may be asking another module (a lost command, another app): from scratch.
                    Elm327.SETUP.forEach { ask(it) }
                    module = null
                    flow = 0
                    continue
                }
                val asked = SystemClock.elapsedRealtime()
                val (kmh, newRpm) = speedAndRpm()
                val now = SystemClock.elapsedRealtime()
                readsMs += now - asked
                if (++reads == LOG_READS) {
                    Log.i(TAG, "${readsMs / reads} ms per speed read")
                    reads = 0
                    readsMs = 0
                }
                if (newRpm != null) {
                    rpm = newRpm
                    rpmAt = now
                }
                if (signalReaders.get() == 0) forgetSignals()
                if (leverReaders.get() == 0) forgetLever()
                // By this very answer: an old one could hide that the engine has just started.
                val engineOff = kmh != null && KiaSignals.engineOff(kmh, newRpm)
                var paced = false
                if (kmh != null) {
                    speedAt = now
                    val report = suspend {
                        onReading(ObdReading(kmh, rpm.takeIf { now - rpmAt < STALE_MS }, signals, lever, unsupported), now + STALE_MS)
                    }
                    report()
                    paced = readSignals(kmh, engineOff, now, report)
                } else if (now - speedAt > STALE_MS) {
                    // A lone NO DATA is normal; this long, the car is off.
                    speedAt = 0L
                    signalMisses = 0
                    forgetSignals()
                    forgetLever()
                    onReading(null, 0)
                }
                // Reading the signals is pause enough: most of its commands don't reach the car.
                if (!paced) delay(if (engineOff) ENGINE_OFF_POLL_MS else POLL_MS)
            }
        }

        /** Both at once, or one by one if the car didn't answer that; for good, on cars that never do. */
        private suspend fun speedAndRpm(): Pair<Int?, Int?> {
            // Never on a car whose signals nobody asked for: its engine may be somewhere else.
            if (module != null) select(KiaSignals.ENGINE_MODULE)
            if (combinedMisses < MAX_COMBINED_MISSES) {
                val both = ask(Elm327.RPM_AND_SPEED)
                both?.let(Elm327::kmh)?.let {
                    combinedMisses = 0
                    return it to Elm327.rpm(both)
                }
                // The command that goes back to the engine may have been lost.
                if (module != null) {
                    module = 0
                    select(KiaSignals.ENGINE_MODULE)
                }
            }
            val kmh = ask(Elm327.SPEED)?.let(Elm327::kmh)
            if (kmh != null && combinedMisses < MAX_COMBINED_MISSES) combinedMisses++
            if (kmh == null && module != null) module = 0
            return kmh to ask(Elm327.RPM)?.let(Elm327::rpm)
        }

        /**
         * Updates what somebody shows of [signals] and [lever], with a [report] after each part: the
         * lights, once or several times in a row, or once and the gear. False if there was nothing to read.
         */
        private suspend fun readSignals(kmh: Int, engineOff: Boolean, speedAt: Long, report: suspend () -> Unit): Boolean {
            gearRounds++
            do {
                val withLights = signalReaders.get() > 0 && !unsupported
                if (withLights) {
                    if (!readLights()) {
                        report()
                        return true
                    }
                    report()
                }
                // Without the lights nobody knows about the brake: any moment may be the one.
                if (leverReaders.get() > 0 && KiaSignals.gearDue(gearRounds, lever, kmh, brakeSeen || !withLights, gearMisses)) {
                    readGear()
                    report()
                    return true
                }
                val known = signals ?: return false
                if (engineOff && !known.brake && !known.turning) delay(IDLE_LIGHTS_MS)
            } while (!lost && signalReaders.get() > 0 && KiaSignals.lightsAgain(known, engineOff, SystemClock.elapsedRealtime() - speedAt))
            return true
        }

        private suspend fun readLights(): Boolean {
            selectLongAnswers(KiaSignals.LIGHTS_MODULE)
            val read = ask(KiaSignals.LIGHTS)?.let(KiaSignals::lights)
            val now = SystemClock.elapsedRealtime()
            if (read == null) {
                // Garbled now and then: the last good one holds for a while.
                module = 0
                flow = 0
                if (lightsAt == 0L && ++signalMisses >= MAX_SIGNAL_MISSES) unsupported = true
                if (now - lightsAt > STALE_MS) forgetSignals()
                return false
            }
            lightsAt = now
            val on = hazard.update(read.hazardLit, now)
            signals = CarSignals(!on && read.left, !on && read.right, on, read.brake)
            brakeSeen = brakeSeen || read.brake
            return true
        }

        private suspend fun readGear() {
            gearRounds = 0
            brakeSeen = false
            selectLongAnswers(KiaSignals.ABS_MODULE)
            val read = ask(KiaSignals.GEAR)?.let(KiaSignals::lever)
            if (read != null) {
                gearMisses = 0
                lever = read
            } else {
                module = 0
                flow = 0
                // One may be garbled; two, and the gear shown may no longer be the real one.
                if (++gearMisses >= 2) lever = null
            }
        }

        /** Talks to the module [to], which answers in several frames. */
        private suspend fun selectLongAnswers(to: Int) {
            if (flow != to) {
                val set = ask(KiaSignals.flowControl(to))?.contains("OK") == true
                if (flow == 0) KiaSignals.LONG_ANSWERS.forEach { ask(it) }
                flow = if (set) to else 0
            }
            select(to)
        }

        private suspend fun select(to: Int) {
            if (module == to) return
            val set = KiaSignals.select(to).map { ask(it)?.contains("OK") == true }
            module = if (set.all { it }) to else 0
        }

        private fun forgetSignals() {
            signals = null
            lightsAt = 0
            hazard = HazardHold()
            brakeSeen = false
        }

        private fun forgetLever() {
            lever = null
            gearRounds = KiaSignals.GEAR_ROUNDS
            gearMisses = 0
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
