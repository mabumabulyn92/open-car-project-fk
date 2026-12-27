package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {

    @Test
    fun matches_ignoresCaseAndAccents() {
        assertTrue(TextSearch.matches("Cámara", "camara"))
        assertTrue(TextSearch.matches("Google Maps", "MAPS"))
        assertTrue(TextSearch.matches("Teléfono", "  telef "))
    }

    @Test
    fun matches_emptyQueryMatchesAll() {
        assertTrue(TextSearch.matches("Spotify", ""))
    }

    @Test
    fun matches_rejectsNonMatching() {
        assertFalse(TextSearch.matches("Spotify", "waze"))
    }

    private val entries = listOf(
        TextSearch.Entry("Startup animation", listOf("Plays when the car turns on", "Car"), listOf("Off", "Toyota")),
        TextSearch.Entry("Theme", listOf("Appearance"), listOf("System", "Dark")),
        TextSearch.Entry("Cámara de reversa", listOf("Car")),
        TextSearch.Entry("Car color", listOf("Speed and effects")),
    )

    private fun found(query: String) = TextSearch.search(entries, query).map { it.index to it.option }

    @Test
    fun search_blankFindsNothing() {
        assertEquals(emptyList<Pair<Int, String?>>(), found("  "))
    }

    @Test
    fun search_titleMatchesComeFirst() {
        assertEquals(listOf(3 to null, 0 to null, 2 to null), found("car"))
    }

    @Test
    fun search_saysWhichOptionMatched() {
        assertEquals(listOf(0 to "Toyota"), found("toyota"))
        assertEquals(listOf(1 to "Dark"), found("DARK"))
        // The option is still named when other words match the title or the text.
        assertEquals(listOf(0 to "Toyota"), found("car animation toy"))
    }

    @Test
    fun search_needsEveryWordInAnyOrder() {
        assertEquals(listOf(2 to null), found("reversa camara"))
        assertEquals(emptyList<Pair<Int, String?>>(), found("theme toyota"))
    }
}
