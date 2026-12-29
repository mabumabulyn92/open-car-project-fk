package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.WeatherWarning
import org.opencarproject.launcher.core.model.WeatherWarningKind
import org.opencarproject.launcher.core.model.WeatherWarningKind.ICE
import org.opencarproject.launcher.core.model.WeatherWarningKind.RAIN

class WarningNewsTest {

    private val hour = 3_600L
    private val news = WarningNews()

    private fun at(kind: WeatherWarningKind, hours: Long) = WeatherWarning(kind, hours * hour, 0)

    @Test
    fun `the same warning in every update is announced once`() {
        assertTrue(news.isNew(at(RAIN, 100)))
        assertFalse(news.isNew(at(RAIN, 100)))
        assertFalse(news.isNew(at(RAIN, 101)))
    }

    @Test
    fun `ice that lasts all night isn't news again`() {
        assertTrue(news.isNew(at(ICE, 100)))
        for (minute in 1L..600) assertFalse(news.isNew(WeatherWarning(ICE, 100 * hour + minute * 60, 0)))
    }

    @Test
    fun `another rain, much later, is news`() {
        news.isNew(at(RAIN, 100))
        assertTrue(news.isNew(at(RAIN, 109)))
    }

    @Test
    fun `ice in between doesn't make the same rain news again`() {
        assertTrue(news.isNew(at(RAIN, 100)))
        assertTrue(news.isNew(at(ICE, 100)))
        assertFalse(news.isNew(at(RAIN, 100)))
    }

    @Test
    fun `it goes on after a restart`() {
        news.isNew(at(RAIN, 100))
        news.isNew(at(ICE, 102))
        val restarted = WarningNews(news.encode())
        assertFalse(restarted.isNew(at(RAIN, 100)))
        assertFalse(restarted.isNew(at(ICE, 102)))
    }

    @Test
    fun `what is saved changes once an hour at most`() {
        news.isNew(at(ICE, 100))
        val saved = news.encode()
        news.isNew(WeatherWarning(ICE, 100 * hour + 3_599, 0))
        assertEquals(saved, news.encode())
        news.isNew(at(ICE, 101))
        assertEquals("ICE=${101 * hour}", news.encode())
    }

    @Test
    fun `an unreadable save forgets what it can't read`() {
        val restored = WarningNews("HAIL=5,ICE,RAIN=${100 * hour},,=")
        assertEquals("RAIN=${100 * hour}", restored.encode())
        assertTrue(WarningNews("").isNew(at(RAIN, 100)))
    }
}
