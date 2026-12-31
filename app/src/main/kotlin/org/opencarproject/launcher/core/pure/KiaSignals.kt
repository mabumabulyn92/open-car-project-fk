package org.opencarproject.launcher.core.pure

/** Where the gear lever is. The car answers the same for P and N. */
enum class GearLever { PARK_OR_NEUTRAL, REVERSE, DRIVE }

/** What the driver is doing with the car; with [hazard] on, neither [left] nor [right] is. */
data class CarSignals(val left: Boolean, val right: Boolean, val hazard: Boolean, val brake: Boolean, val lever: GearLever?)

/**
 * Turn signals, brake and gear lever of a 2016 Kia Sportage, read with the diagnostic request "read
 * data by identifier" (22). They aren't part of the OBD standard: the modules and bits were found by
 * recording them while moving each control, and other models may keep them somewhere else.
 */
object KiaSignals {

    /** Lights module: what is lit right now (BC05), and the turn lever and the brake (BC06). */
    const val LIGHTS_MODULE = 0x771
    const val LIGHTS = "22BC05BC06"

    /** ABS module, which knows the gear. It takes about a second to answer. */
    const val ABS_MODULE = 0x7D1
    const val GEAR = "22C101"

    /** Engine: where the standard requests go once a module has been selected. */
    const val ENGINE_MODULE = 0x7E0

    /** How the adapter asks a module for the rest of a long answer; once, after selecting the first one. */
    val LONG_ANSWERS = listOf("ATFCSD300000", "ATFCSM1")

    /** Talks to one [module] only, whose answers come from its number + 8. */
    fun select(module: Int): List<String> {
        val id = "%03X".format(module)
        return listOf("ATFCSH$id", "ATSH$id", "ATCRA%03X".format(module + 8))
    }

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
