package org.opencarproject.launcher.core.pure

import java.text.Normalizer

/** Lenient matching for the app and settings searches: ignores case and accents ("camara" ≈ "Cámara"). */
object TextSearch {

    private val accents = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String =
        accents.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase().trim()

    /** `true` if `title` contains `query` (empty query = everything matches). */
    fun matches(title: String, query: String): Boolean = normalize(title).contains(normalize(query))

    /** Something with a title, more text about it and the names of its [options]; normalized once, here. */
    class Entry(title: String, about: List<String> = emptyList(), private val options: List<String> = emptyList()) {
        internal val title = normalize(title)
        internal val about = about.map(::normalize)
        private val normalizedOptions = options.map(::normalize)

        /** First option containing all of [words]; none for no words. */
        internal fun optionWith(words: List<String>): String? =
            if (words.isEmpty()) null else options.getOrNull(normalizedOptions.indexOfFirst { option -> words.all { it in option } })
    }

    /** [index] of the entry found and the [option] whose name matched, if it wasn't the entry's own text. */
    data class Hit(val index: Int, val option: String?)

    /**
     * Entries containing every word of [query], in any order: first those whose title has them all,
     * then those found by an option, then the rest. A blank query finds nothing.
     */
    fun search(entries: List<Entry>, query: String): List<Hit> {
        val words = normalize(query).split(spaces).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return entries.mapIndexedNotNull { index, entry ->
            val rest = words.filter { it !in entry.title }
            val unexplained = rest.filter { word -> entry.about.none { word in it } }
            val option = entry.optionWith(rest) ?: entry.optionWith(unexplained)
            when {
                rest.isEmpty() -> 0 to Hit(index, null)
                option != null -> 1 to Hit(index, option)
                unexplained.isEmpty() -> 2 to Hit(index, null)
                else -> null
            }
        }.sortedBy { it.first }.map { it.second }
    }
}
