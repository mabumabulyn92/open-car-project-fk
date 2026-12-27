package org.opencarproject.launcher.core.pure.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.AssistMemory
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import java.time.Instant
import java.util.Random

class AssistDetectorsTest {

    private val noon = DriveSimulator.NOON_UTC

    /** 2026-06-16 05:00 UTC: 11 pm in Mexico City. */
    private val night = Instant.parse("2026-06-16T05:00:00Z").toEpochMilli()

    private fun fix(second: Int, kmh: Float, utcStart: Long = noon, headlights: Boolean = false) = DriveSample(
        elapsedMs = second * 1000L + 1,
        utcMs = utcStart + second * 1000L,
        latitude = DriveSimulator.LATITUDE,
        longitude = DriveSimulator.LONGITUDE,
        speedMps = kmh / 3.6f,
        bearing = 0f,
        headlights = headlights,
    )

    /** Seconds at which [detector] speaks when it always may. */
    private fun AssistDetector.spokenAt(samples: Iterable<DriveSample>): List<Int> =
        samples.filter { s -> (update(s) != null).also { if (it) onShown(s) } }.map { (it.elapsedMs / 1000).toInt() }

    // Speed

    @Test
    fun speedSpeaksOnceAfterAFewSecondsAbove() {
        assertEquals(listOf(13), SpeedLimitDetector(110).spokenAt((0..120).map { fix(it, if (it < 10) 100f else 118f) }))
    }

    @Test
    fun speedIgnoresNoiseAndAQuickOvertake() {
        val speeds = listOf(110f, 112.5f, 109f, 112f, 114f, 115f, 111f, 108f)
        assertEquals(emptyList<Int>(), SpeedLimitDetector(110).spokenAt(speeds.mapIndexed { i, v -> fix(i, v) }))
    }

    @Test
    fun speedDoesNotRepeatWhileHoveringAndRearmsAfterSlowingDown() {
        val hovering = (0..200).map { fix(it, if (it % 20 < 10) 116f else 107f) }
        assertEquals(1, SpeedLimitDetector(110).spokenAt(hovering).size)
        val again = (0..300).map { fix(it, if (it in 200..220) 90f else 120f) }
        assertEquals(listOf(3, 224), SpeedLimitDetector(110).spokenAt(again))
    }

    @Test
    fun trafficLightsDoNotTurnSpeedIntoAStringOfBeeps() {
        // An hour in the city, a little above the limit between lights every 75 s.
        val city = (0..3600).map { fix(it, if (it % 75 < 25) 0f else 64f) }
        val heard = SpeedLimitDetector(60).spokenAt(city).size
        assertTrue("$heard alerts in an hour", heard <= 20)
    }

    @Test
    fun goingMuchFasterThanTheLastAlertIsNews() {
        val drive = (0..200).map { fix(it, if (it < 10) 116f else if (it < 60) 95f else 135f) }
        assertEquals(listOf(3, 63), SpeedLimitDetector(110).spokenAt(drive))
    }

    // Break

    /** Two fixes in a row each minute: a lone one is taken for noise. */
    private fun minutes(range: IntRange, kmh: Float) = range.flatMap { listOf(fix(it * 60, kmh), fix(it * 60 + 1, kmh)) }

    @Test
    fun breakAfterTwoHoursAndThenEveryHalfHour() {
        assertEquals(listOf(120, 150, 180), BreakDetector(null).spokenAt(minutes(0..185, 80f)).map { it / 60 })
    }

    @Test
    fun aShortStopIsNotARestButFifteenMinutesAre() {
        val fuel = minutes(0..60, 80f) + minutes(61..70, 0f) + minutes(71..130, 80f)
        assertEquals(listOf(120), BreakDetector(null).spokenAt(fuel).map { it / 60 })
        val rest = minutes(0..60, 80f) + minutes(61..76, 0f) + minutes(77..190, 80f)
        assertEquals(emptyList<Int>(), BreakDetector(null).spokenAt(rest))
    }

    @Test
    fun theStintSurvivesARestart() {
        val first = BreakDetector(null)
        first.spokenAt(minutes(0..100, 80f))
        assertEquals(listOf(120), BreakDetector(first.stint).spokenAt(minutes(105..125, 80f)).map { it / 60 })
    }

    @Test
    fun aGpsClockThatJumpsChangesNothing() {
        // Two seconds back for good at minute 100, and a single absurd date.
        val drive = minutes(0..130, 80f).mapIndexed { i, s ->
            s.copy(utcMs = if (i == 100) 0 else if (i >= 200) s.utcMs - 2000 else s.utcMs)
        }
        assertEquals(listOf(120), BreakDetector(null).spokenAt(drive).map { it / 60 })
    }

    @Test
    fun aGpsGlitchWhileParkedDoesNotCancelTheRest() {
        val rest = minutes(0..60, 80f) + minutes(61..70, 0f) + minutes(71..71, 6f) + minutes(72..82, 0f) + minutes(83..190, 80f)
        assertEquals(emptyList<Int>(), BreakDetector(null).spokenAt(rest))
    }

    @Test
    fun aNightInAGarageIsARestEvenIfTheSignalWasLostWhileMoving() {
        val morning = 10 * 3600
        val evening = (0..1800).map { fix(it, 50f) } + (1801..1803).map { fix(it, 0f) } + (1804..1805).map { fix(it, 8f) }
        assertEquals(emptyList<Int>(), BreakDetector(null).spokenAt(evening + (morning..morning + 1800).map { fix(it, 50f) }))
    }

    @Test
    fun creepingInAJamIsStillDriving() {
        val drive = (0..9000).map { fix(it, if (it in 3000..5400) (if (it % 40 < 2) 7f else 2f) else 60f) }
        assertEquals(120, BreakDetector(null).spokenAt(drive).first() / 60)
    }

    @Test
    fun aWrongFirstDateDoesNotLoseTheStint() {
        val first = BreakDetector(null)
        first.spokenAt(minutes(0..100, 80f))
        val drive = (105 * 60..125 * 60).map { fix(it, 80f) }.mapIndexed { i, s -> if (i < 5) s.copy(utcMs = s.utcMs - 1024L * 7 * 86_400_000) else s }
        assertEquals(listOf(120), BreakDetector(first.stint).spokenAt(drive).map { it / 60 })
    }

    @Test
    fun scatteredGpsNoiseWhileParkedDoesNotCancelTheRest() {
        val noise = Random(1)
        val rest = (3601..4800).map { fix(it, if (noise.nextFloat() < 0.02f) 6f else 0f) }
        val drive = (0..3600).map { fix(it, 80f) } + rest + (4801..11_400).map { fix(it, 80f) }
        assertEquals(emptyList<Int>(), BreakDetector(null).spokenAt(drive))
    }

    // Headlights

    @Test
    fun sunElevationMatchesKnownValues() {
        // Greenwich on the June solstice at noon: 90 - 51.48 + 23.44.
        val solstice = Instant.parse("2026-06-21T12:02:00Z").toEpochMilli()
        assertEquals(61.96, SunPosition.elevationDegrees(solstice, 51.48, 0.0), 0.1)
        // Equator at the March equinox: overhead at noon, straight below at midnight.
        assertEquals(89.5, SunPosition.elevationDegrees(Instant.parse("2026-03-20T12:07:30Z").toEpochMilli(), 0.0, 0.0), 0.6)
        assertEquals(-89.5, SunPosition.elevationDegrees(Instant.parse("2026-03-20T00:07:30Z").toEpochMilli(), 0.0, 0.0), 0.6)
    }

    @Test
    fun headlightsOffAtNightSpeaksOnlyOnceTheSignalIsProven() {
        val drive = (0..60).map { fix(it, 40f, night) }
        assertEquals(emptyList<Int>(), HeadlightsDetector(proven = false).spokenAt(drive))
        assertEquals(listOf(15), HeadlightsDetector(proven = true).spokenAt(drive))
    }

    @Test
    fun headlightsAreFineByDayWhenOnOrStopped() {
        assertEquals(emptyList<Int>(), HeadlightsDetector(true).spokenAt((0..60).map { fix(it, 40f, noon) }))
        assertEquals(emptyList<Int>(), HeadlightsDetector(true).spokenAt((0..60).map { fix(it, 40f, night, headlights = true) }))
        assertEquals(emptyList<Int>(), HeadlightsDetector(true).spokenAt((0..60).map { fix(it, 0f, night) }))
    }

    @Test
    fun aReceiverWithTheWrongDateSaysNothingAboutTheLights() {
        val rollover = night - 1024L * 7 * 86_400_000
        assertEquals(emptyList<Int>(), HeadlightsDetector(true).spokenAt((0..60).map { fix(it, 40f, rollover) }))
    }

    @Test
    fun aLooseLightsWireIsNoLongerBelieved() {
        val detector = HeadlightsDetector(proven = true)
        // Off all night but for a blink now and then.
        val heard = detector.spokenAt((0..7200).map { fix(it, 40f, night, headlights = it % 40 == 0) })
        assertEquals(HeadlightsDetector.MAX_IGNORED, heard.size)
        assertFalse(detector.proven)
        detector.spokenAt((7201..7210).map { fix(it, 40f, night, headlights = true) })
        assertTrue(detector.proven)
    }

    @Test
    fun aLooseLightsWireIsNoticedAcrossShortTrips() {
        var detector = HeadlightsDetector(proven = true)
        val heard = (0 until 5).sumOf {
            detector = HeadlightsDetector(detector.proven, detector.ignored)
            detector.spokenAt((0..200).map { s -> fix(s, 40f, night) }).size
        }
        assertEquals(HeadlightsDetector.MAX_IGNORED, heard)
    }

    // Jolts

    @Test
    fun aBrokenSampleIsIgnored() {
        val detector = JoltDetector()
        assertEquals(0, detector.feed(0, 10_000) { if (it == 4000) Float.NaN else 9.81f })
    }

    private fun JoltDetector.feed(fromMs: Int, toMs: Int, value: (Int) -> Float) =
        (fromMs until toMs step 20).count { update(1_000_000_000L + it * 1_000_000L, 0f, 0f, value(it)) }

    @Test
    fun brakingAndASteadySlopeAreNotJolts() {
        val detector = JoltDetector()
        var jolts = 0
        for (ms in 0 until 10_000 step 20) {
            val braking = if (ms in 4000..7000) 6f else 0f
            if (detector.update(1_000_000_000L + ms * 1_000_000L, 0f, braking, 9.81f)) jolts++
        }
        assertEquals(0, jolts)
    }

    @Test
    fun aBumpCountsOnceWithBothAxles() {
        val detector = JoltDetector()
        assertEquals(0, detector.feed(0, 5000) { 9.81f })
        assertEquals(1, detector.feed(5000, 8000) { ms -> 9.81f + if (ms in 5100..5250 || ms in 5700..5850) 6f else if (ms in 5251..5400) -4f else 0f })
    }

    // Engine

    @Test
    fun oneAlertAtATimeAndTheMostUrgentFirst() {
        val engine = AssistEngine(AssistMemory(headlightsProven = true), 60, DriverAssist.entries.toSet())
        val heard = (0..60).mapNotNull { s -> engine.onFix(fix(s, 100f, night))?.let { s to it.assist } }
        assertEquals(listOf(3 to DriverAssist.SPEED, 15 to DriverAssist.HEADLIGHTS), heard)
    }

    @Test
    fun aLessUrgentAlertWaitsInsteadOfBeingLost() {
        val engine = AssistEngine(AssistMemory(headlightsProven = true), 60, DriverAssist.entries.toSet())
        // Both are due at second 15: speeding starts at 12.
        val heard = (0..60).mapNotNull { s -> engine.onFix(fix(s, if (s < 12) 50f else 100f, night))?.let { s to it.assist } }
        assertEquals(listOf(15 to DriverAssist.SPEED, 22 to DriverAssist.HEADLIGHTS), heard)
    }

    @Test
    fun disabledAssistsStaySilentAndLearnNothing() {
        val engine = AssistEngine(AssistMemory(), 60, setOf(DriverAssist.BREAK))
        val sim = DriveSimulator(listOf(Stretch(1000f), Stretch(110f, 80f), Stretch(1000f)), listOf(500f))
        repeat(3) { assertTrue(sim.drive(engine) { 60f }.isEmpty()) }
        assertTrue(engine.memory.places.isEmpty())
        assertNotNull(engine.memory.stint)
        assertFalse(engine.memory.headlightsProven)
        assertNull(engine.onFix(fix(100_000, 0f)))
    }
}
