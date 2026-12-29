package org.opencarproject.launcher.core.pure.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.AssistMemory
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.PlaceOutcome

/** What the settings say about the assists, and announcing every learned place. */
class AssistStatusTest {

    private val bump = 1000f
    private val slowing = slowingAt(50f, 20f, listOf(bump), before = 90f)

    private fun engine() = AssistEngine(AssistMemory(), 200, DriverAssist.entries.toSet())

    @Test
    fun itSaysWhyAPlaceWasSilent() {
        val engine = engine()
        assertNull(engine.status(0).fixAgeMs)
        val sim = DriveSimulator(listOf(Stretch(2000f)), listOf(bump))
        sim.drive(engine, speedKmh = slowing)
        assertNull(engine.status(0).lastPlace)
        sim.drive(engine, speedKmh = slowing)
        assertEquals(PlaceOutcome.LEARNING, engine.status(0).lastPlace)
        assertEquals(1, engine.status(0).provenBumps)
        sim.drive(engine, speedKmh = slowing)
        assertEquals(PlaceOutcome.IN_TIME, engine.status(0).lastPlace)
        sim.drive(engine) { 50f }
        assertEquals(PlaceOutcome.WARNED, engine.status(0).lastPlace)
        assertTrue(engine.status(0).strongestJolt > 1f)
    }

    @Test
    fun alwaysAnnouncesALearnedBumpToADriverWhoSlowsDown() {
        var silent = 0
        var announced = 0
        for (seed in 1L..20L) for (always in listOf(false, true)) {
            val sim = DriveSimulator(listOf(Stretch(2000f)), listOf(bump), seed = seed)
            val engine = engine().also { it.always = always }
            repeat(2) { assertTrue(sim.drive(engine, speedKmh = slowing).isEmpty()) }
            val heard = sim.drive(engine, speedKmh = slowing).of(DriverAssist.BUMP).size
            if (always) announced += heard else silent += heard
        }
        assertEquals(0, silent)
        assertTrue("announced in $announced of 20", announced in 19..20)
    }

    @Test
    fun alwaysAnnouncesACurveOnlyAboveItsComfortableSpeed() {
        val road = listOf(Stretch(1500f), Stretch(110f, 80f), Stretch(500f))
        val engine = engine().also { it.always = true }
        val sim = DriveSimulator(road)
        // 80 m of radius: 50 km/h is comfortable.
        repeat(2) { sim.drive(engine) { 55f } }
        assertEquals(1, sim.drive(engine) { 60f }.of(DriverAssist.CURVE).size)
        assertEquals(0, sim.drive(engine) { 42f }.of(DriverAssist.CURVE).size)
    }
}
