package org.opencarproject.launcher.core.pure

/**
 * What an ELM327 OBD adapter is asked and how its answers read. Commands end in a carriage return;
 * an answer is free text that ends with the prompt `>`: data in hex (`410C0CE4`) or a message such
 * as `NO DATA`, `SEARCHING...` or `UNABLE TO CONNECT`.
 */
object Elm327 {

    /** Reset; echo, line feeds, spaces and headers off; protocol found by the adapter itself. */
    val SETUP = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")

    /** Asks which data there is: the first request makes the adapter look for the car's protocol. */
    const val CONNECT = "0100"
    const val RPM = "010C"
    const val SPEED = "010D"

    /** Both in one answer, in the time of one. Not every car takes two at once. */
    const val RPM_AND_SPEED = "010C0D1"

    private const val RPM_STEP = 50

    fun isElm327(answer: String): Boolean = answer.contains("ELM327", ignoreCase = true)

    /** Whether the car itself answered [CONNECT], and not only the adapter. */
    fun carAnswers(answer: String): Boolean = data(answer, "4100", 4) != null

    /** Engine speed to the nearest 50 rpm (idle never holds still, and each change is a redraw), or null. */
    fun rpm(answer: String): Int? = data(answer, "410C", 2)?.let { (a, b) ->
        ((a * 256 + b) / 4f / RPM_STEP).let(Math::round) * RPM_STEP
    }

    /** Vehicle speed in km/h, alone or after the engine speed ([RPM_AND_SPEED]), or null. */
    fun kmh(answer: String): Int? = data(answer, "410D", 1)?.first()
        ?: data(answer, "410C", 4)?.takeIf { it[2] == 0x0D }?.get(3)

    /** The [count] bytes after [header]. Several control units may answer, one per line: the first one counts. */
    private fun data(answer: String, header: String, count: Int): List<Int>? = answer.split('\r', '\n', '>')
        .map { line -> line.filterNot(Char::isWhitespace) }
        .firstOrNull { it.startsWith(header) && it.length >= header.length + count * 2 }
        ?.drop(header.length)?.take(count * 2)?.chunked(2)
        ?.map { it.toIntOrNull(16) ?: return null }
}
