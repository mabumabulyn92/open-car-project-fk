package org.opencarproject.launcher.core.pure

/** Where the gear lever is. The car answers the same for P and N. */
enum class GearLever { PARK_OR_NEUTRAL, REVERSE, DRIVE }

/** What the driver is doing with the car; with [hazard] on, neither [left] nor [right] is. */
data class CarSignals(val left: Boolean, val right: Boolean, val hazard: Boolean, val brake: Boolean, val lever: GearLever?) {
    val turning: Boolean get() = left || right || hazard
}

/**
 * Turn signals, brake and gear lever of a 2016 Kia Sportage, read with the diagnostic request "read
 * data by identifier" (22). They aren't part of the OBD standard: the modules and bits were found by
 * recording them while moving each control, and other models may keep them somewhere else.
 */
object KiaSignals {

    /** Lights module: what is lit right now (BC05), and the turn lever and the brake (BC06). */
    const val LIGHTS_MODULE = 0x771
    const val LIGHTS = "22BC05BC06"

    /** ABS module, which knows the gear. It can take a second to answer: see [gearDue]. */
    const val ABS_MODULE = 0x7D1
    const val GEAR = "22C101"

    /** Engine: where the standard requests go once a module has been selected. */
    const val ENGINE_MODULE = 0x7E0

    private const val GEAR_ROUNDS_BRAKING = 2
    private const val GEAR_ROUNDS_SLOW = 5

    /** The most rounds the gear waits. */
    const val GEAR_ROUNDS = 15
    private const val GEAR_RETRIES = 5
    private const val GEAR_KMH = 10
    private const val BURST_MS = 1_000L

    /** How the adapter asks for the rest of a long answer; once, after [flowControl]. */
    val LONG_ANSWERS = listOf("ATFCSD300000", "ATFCSM1")

    /** Whom the adapter asks for the rest of a long answer: it must be the module that is answering. */
    fun flowControl(module: Int): String = "ATFCSH%03X".format(module)

    /** Talks to one [module] only, whose answers come from its number + 8. */
    fun select(module: Int): List<String> = listOf("ATSH%03X".format(module), "ATCRA%03X".format(module + 8))

    /**
     * Whether to read the gear, [roundsSince] the last try. It holds up the rest, so often only when it
     * may be changing: slow, and [brakeSeen] since that try. After [misses] tries in a row without an
     * answer it stops hurrying: this car may not have it.
     */
    fun gearDue(roundsSince: Int, lever: GearLever?, kmh: Int, brakeSeen: Boolean, misses: Int): Boolean = roundsSince >= when {
        (lever == null || misses > 0) && misses < GEAR_RETRIES -> GEAR_ROUNDS_BRAKING
        kmh < GEAR_KMH && brakeSeen -> GEAR_ROUNDS_BRAKING
        kmh < GEAR_KMH -> GEAR_ROUNDS_SLOW
        else -> GEAR_ROUNDS
    }

    /** The ignition may be on with the engine off. A stopped engine while moving is a start-stop system; null, a car that doesn't say. */
    fun engineOff(kmh: Int, rpm: Int?): Boolean = rpm == 0 && kmh == 0

    /**
     * Whether to read the lights again before going back to the speed: when they matter more, turning
     * or with the [engineOff]. It saves changing modules, but never lets the speed get old.
     */
    fun lightsAgain(signals: CarSignals, engineOff: Boolean, speedAgeMs: Long): Boolean =
        speedAgeMs < BURST_MS && (engineOff || signals.turning)

    /** [hazardLit]: all four turn lamps lit at once, so false also between blinks. */
    data class Lights(val left: Boolean, val right: Boolean, val hazardLit: Boolean, val brake: Boolean)

    /** Null if [answer] can't be read. */
    fun lights(answer: String): Lights? {
        // 8 bytes of BC05, the identifier BC06 and its 8 bytes.
        val data = block(answer, "22BC05")?.takeIf { it.size == 18 && it[8] == 0xBC && it[9] == 0x06 } ?: return null
        val turnLever = data[15]
        return Lights(turnLever and 0x01 != 0, turnLever and 0x02 != 0, data[4] and 0xF0 == 0xF0, data[14] and 0x2D == 0x2D)
    }

    fun lever(answer: String): GearLever? = when (block(answer, GEAR)?.getOrNull(8)) {
        1 -> GearLever.PARK_OR_NEUTRAL
        2 -> GearLever.REVERSE
        4 -> GearLever.DRIVE
        else -> null
    }

    /**
     * The data of an answer in several frames: its length (`00B`) and then numbered lines
     * (`0:62BC06B48000`). Null if a frame is missing or repeated, which happens now and then.
     */
    fun block(answer: String, request: String): List<Int>? {
        val lines = answer.split('\r', '\n', '>').map { line -> line.filterNot(Char::isWhitespace) }.filter { it.isNotEmpty() }
        val length = lines.firstOrNull()?.takeIf { it.length == 3 }?.toIntOrNull(16) ?: return null
        val hex = StringBuilder()
        lines.drop(1).forEachIndexed { i, line ->
            if (line.substringBefore(':', "").toIntOrNull(16) != i % 16) return null
            hex.append(line.substringAfter(':'))
        }
        // A positive answer repeats the request with 0x40 added to the service: 22 -> 62.
        val header = "62" + request.drop(2)
        if (hex.length < length * 2 || !hex.startsWith(header)) return null
        return hex.substring(header.length, length * 2).chunked(2).map { it.toIntOrNull(16) ?: return null }
    }
}

/** The lamps blink, so they are caught lit only in some reads: the hazard lights are on until a while without seeing them. */
class HazardHold {
    private var litAt: Long? = null
    private var unlit = 0

    /** Whether the hazard lights are on, after a read at [now] (ms) that found the lamps [lit] or not. */
    fun update(lit: Boolean, now: Long): Boolean {
        if (lit) {
            litAt = now
            unlit = 0
        } else {
            unlit++
            // Time alone isn't enough: with a slow adapter there may be a single read in it.
            if (now - (litAt ?: return false) >= HOLD_MS && unlit >= UNLIT_READS) litAt = null
        }
        return litAt != null
    }

    private companion object {
        const val HOLD_MS = 4_000L
        const val UNLIT_READS = 3
    }
}
