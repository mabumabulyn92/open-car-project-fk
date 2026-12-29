package org.opencarproject.launcher.core.pure.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.AssistMemory
import org.opencarproject.launcher.core.model.DriveSample
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.RoadPlaceKind

/** Whole trips with realistic sensor noise, over many seeds: what is heard, and above all what isn't. */
class AssistSimulationTest {

    private val seeds = 1L..40L

    private fun engine(memory: AssistMemory = AssistMemory(), limit: Int = 200) = AssistEngine(memory, limit, DriverAssist.entries.toSet())

    /** Restarted between trips, as the head unit is: only the saved memory survives. */
    private fun AssistEngine.restarted() = engine(memory)

    @Test
    fun aNormalTripIsSilent() {
        // City blocks with a curved avenue and a highway, 25 km, never above the limit.
        val road = buildList {
            repeat(10) { add(Stretch(1500f)); add(Stretch(120f, if (it % 2 == 0) 250f else -250f)) }
            add(Stretch(8000f))
        }
        var alerts = 0
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed)
            var engine = engine(limit = 100)
            repeat(4) {
                alerts += sim.drive(engine) { s -> if (s > 16_000f) 100f else 60f }.size
                engine = engine.restarted()
            }
        }
        assertEquals("alerts in ${seeds.count() * 4} uneventful trips", 0, alerts)
    }

    @Test
    fun aRoughRoadIsNotFullOfBumps() {
        var learned = 0
        for (seed in seeds) {
            val sim = DriveSimulator(listOf(Stretch(5000f)), roughness = RidingCar.COBBLES, seed = seed)
            val engine = engine()
            sim.drive(engine) { 40f }
            learned += engine.memory.places.size
        }
        assertTrue("$learned false bumps in 200 km of cobblestones", learned <= 4)
    }

    @Test
    fun aBumpIsWarnedFromTheThirdPassInTime() {
        val bump = 1000f
        var warned = 0
        for (seed in seeds) {
            val sim = DriveSimulator(listOf(Stretch(2000f)), listOf(bump), seed = seed)
            var engine = engine()
            repeat(2) {
                assertEquals("too early to warn", 0, sim.drive(engine, speedKmh = slowingAt(50f, 25f, listOf(bump))).of(DriverAssist.BUMP).size)
                engine = engine.restarted()
            }
            val heard = sim.drive(engine) { 50f }.of(DriverAssist.BUMP)
            if (heard.isNotEmpty()) {
                warned++
                val seconds = (bump - heard.first().meters) / (heard.first().kmh / 3.6f)
                assertTrue("seed $seed: $seconds s ahead", seconds in 1.5f..8f)
            }
        }
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.95 * seeds.count())
    }

    @Test
    fun theOppositeDirectionIsNotWarned() {
        for (seed in seeds) {
            val sim = DriveSimulator(listOf(Stretch(2000f)), listOf(1000f), seed = seed)
            val engine = engine()
            repeat(3) { sim.drive(engine) { 40f } }
            // Same place, driving the other way: the road starts beyond the bump and comes back.
            assertEquals(0, sim.drive(engine, startHeadingDegrees = 220f) { 50f }.of(DriverAssist.BUMP).size)
        }
    }

    @Test
    fun aRepairedPotholeIsForgotten() {
        for (seed in seeds) {
            val road = listOf(Stretch(2000f))
            val engine = engine()
            val before = DriveSimulator(road, listOf(1000f), seed = seed)
            repeat(5) { before.drive(engine) { 40f } }
            assertTrue(engine.memory.places.isNotEmpty())
            val after = DriveSimulator(road, seed = seed + 100)
            // The simulators have their own clock: this one starts later.
            val later = AssistEngine(engine.memory, 200, DriverAssist.entries.toSet())
            repeat(6) { after.drive(later) { 50f } }
            assertEquals("seed $seed", 0, later.memory.places.size)
        }
    }

    @Test
    fun aFastDriverHearsTheCurveAndACarefulOneDoesNot() {
        // 80 m radius: 58 km/h is already 0.33 g.
        val entry = 1500f
        val road = listOf(Stretch(entry), Stretch(110f, 80f), Stretch(1000f))
        val careful: (Float) -> Float = { s -> if (s in (entry - 130f)..(entry + 110f)) 50f else 90f }
        var warned = 0
        var bothered = 0
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed)
            var engine = engine()
            repeat(5) {
                bothered += sim.drive(engine, speedKmh = careful).of(DriverAssist.CURVE).size
                engine = engine.restarted()
            }
            val heard = sim.drive(engine) { 90f }.of(DriverAssist.CURVE)
            if (heard.isNotEmpty()) {
                warned++
                val first = heard.first()
                assertTrue("seed $seed: ${entry - first.meters} m ahead", entry - first.meters in 25f..160f)
                assertTrue(first.alert.left)
                assertTrue("seed $seed: ${first.alert.kmh}", first.alert.kmh in 40..55)
            }
        }
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.95 * seeds.count())
        assertTrue("$bothered warnings to a careful driver in ${seeds.count() * 5} trips", bothered <= 4)
    }

    @Test
    fun anExitNotTakenStopsWarning() {
        for (seed in seeds) {
            // Learned by leaving the highway twice.
            val exit = DriveSimulator(listOf(Stretch(1500f), Stretch(110f, -80f), Stretch(300f)), seed = seed)
            val engine = engine()
            repeat(2) { exit.drive(engine) { s -> if (s > 1370f) 50f else 90f } }
            assertEquals("seed $seed", 1, engine.memory.places.count { it.kind == RoadPlaceKind.CURVE })
            // From then on, straight ahead.
            val straight = DriveSimulator(listOf(Stretch(3000f)), seed = seed + 100)
            val later = AssistEngine(engine.memory, 200, DriverAssist.entries.toSet())
            val heard = (1..6).map { straight.drive(later) { 90f }.of(DriverAssist.CURVE).size }
            assertTrue("seed $seed: $heard", heard.sum() <= 2)
            assertEquals(0, heard.last())
        }
    }

    @Test
    fun aCommuterWhoSometimesSkipsTheExitIsNotWarnedEveryWeek() {
        // The exit on working days, straight ahead at the weekend, for six weeks.
        for (seed in 1L..10L) {
            val exit = DriveSimulator(listOf(Stretch(1500f), Stretch(110f, -80f), Stretch(300f)), seed = seed)
            val straight = DriveSimulator(listOf(Stretch(3000f)), seed = seed + 100)
            var engine = engine()
            var alerts = 0
            repeat(6) {
                repeat(5) {
                    exit.drive(engine) { s -> if (s > 1370f) 50f else 90f }
                    engine = engine.restarted()
                }
                repeat(2) {
                    alerts += straight.drive(engine) { 90f }.of(DriverAssist.CURVE).size
                    engine = engine.restarted()
                }
            }
            // Once or twice until the fork is known, in 12 weekend trips.
            assertTrue("seed $seed: $alerts", alerts <= 2)
        }
    }

    @Test
    fun aQueueInTheCurveDoesNotSilenceIt() {
        val entry = 1500f
        val road = listOf(Stretch(entry), Stretch(110f, 80f), Stretch(500f))
        var warned = 0
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed)
            val engine = engine()
            repeat(3) { sim.drive(engine) { s -> if (s in (entry - 130f)..(entry + 110f)) 50f else 90f } }
            sim.drive(engine) { s -> if (s in entry..(entry + 110f)) 5f else if (s > entry - 130f && s < entry) 40f else 90f }
            if (sim.drive(engine) { 90f }.of(DriverAssist.CURVE).isNotEmpty()) warned++
        }
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.95 * seeds.count())
    }

    @Test
    fun aDriverWhoUsuallyBrakesLateIsNotNaggedButADistractionStillIs() {
        val entry = 1500f
        val road = listOf(Stretch(entry), Stretch(110f, 80f), Stretch(500f))
        // At 2.5 m/s²: brisk, and always the same. Without learning the habit, 155 of the 160 trips are nagged.
        val brisk: (Float) -> Float = { s -> if (s in (entry - 85f)..(entry + 110f)) 55f else 90f }
        var nagged = 0
        var warned = 0
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed)
            var engine = engine()
            repeat(6) {
                sim.drive(engine, speedKmh = brisk)
                engine = engine.restarted()
            }
            repeat(4) {
                nagged += sim.drive(engine, speedKmh = brisk).of(DriverAssist.CURVE).size
                engine = engine.restarted()
            }
            if (sim.drive(engine) { 90f }.of(DriverAssist.CURVE).any { entry - it.meters > 35f }) warned++
        }
        assertTrue("$nagged alerts in ${seeds.count() * 4} usual trips", nagged <= seeds.count() * 2)
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.95 * seeds.count())
    }

    @Test
    fun aRowOfBumpsIsWarnedBeforeTheFirst() {
        val bumps = (0..5).map { 1000f + it * 15f }
        for (seed in 1L..20L) {
            val sim = DriveSimulator(listOf(Stretch(2000f)), bumps, seed = seed)
            var engine = engine()
            repeat(6) {
                sim.drive(engine, speedKmh = slowingAt(50f, 25f, bumps))
                engine = engine.restarted()
            }
            val ahead = 1000f - sim.drive(engine) { 50f }.of(DriverAssist.BUMP).first().meters
            assertTrue("seed $seed: $ahead m", ahead >= 25f)
        }
    }

    @Test
    fun laneChangesAndStreetCornersAreNotCurves() {
        val road = buildList {
            repeat(10) {
                // Lane change at 90 km/h, then a 90° corner taken at 25 km/h.
                add(Stretch(600f)); add(Stretch(35f, 250f)); add(Stretch(35f, -250f)); add(Stretch(600f))
                add(Stretch(19f, 12f))
            }
        }
        for (seed in seeds) {
            val engine = engine()
            DriveSimulator(road, seed = seed).drive(engine) { s ->
                val inBlock = s % 1289f
                if (inBlock > 1130f || inBlock < 20f) 25f else 90f
            }
            assertEquals("seed $seed", emptyList<Any>(), engine.memory.places.filter { it.kind == RoadPlaceKind.CURVE })
        }
    }

    @Test
    fun aDriverWhoSlowsDownForEveryBumpHearsNothing() {
        val bumps = (1..10).map { it * 250f }
        var alerts = 0
        for (seed in seeds) {
            val sim = DriveSimulator(listOf(Stretch(2700f)), bumps, seed = seed, lagSeconds = 0.5f)
            var engine = engine()
            repeat(5) {
                alerts += sim.drive(engine, speedKmh = slowingAt(50f, 20f, bumps, before = 70f)).size
                engine = engine.restarted()
            }
        }
        assertTrue("$alerts alerts in ${seeds.count() * 50} bumps", alerts <= seeds.count() * 50 / 100)
    }

    @Test
    fun placesOnAParallelRoadStopWarning() {
        for (aside in listOf(20f, 25f, 30f)) {
            var late = 0
            for (seed in seeds) {
                val engine = engine()
                val service = DriveSimulator(listOf(Stretch(2000f)), listOf(1000f), seed = seed)
                repeat(3) { service.drive(engine) { 40f } }
                val main = DriveSimulator(listOf(Stretch(2000f)), seed = seed + 100, asideM = aside)
                val later = AssistEngine(engine.memory, 200, DriverAssist.entries.toSet())
                repeat(6) { main.drive(later) { 80f } }
                late += main.drive(later) { 80f }.size
            }
            assertTrue("$aside m aside: $late of ${seeds.count()} still warned", late <= 4)
        }
    }

    @Test
    fun curvesWorkWithoutGyroscopeAndWithGpsLag() {
        val entry = 1500f
        // 60 m radius: 52 km/h is 0.35 g. The careful driver brakes at a normal pace.
        val road = listOf(Stretch(entry), Stretch(90f, -60f), Stretch(800f))
        val careful: (Float) -> Float = { s -> if (s in (entry - 100f)..(entry + 90f)) 45f else 75f }
        var warned = 0
        var bothered = 0
        var room = 0f
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed, lagSeconds = 0.5f, gpsYaw = true)
            var engine = engine()
            repeat(5) {
                bothered += sim.drive(engine, speedKmh = careful).of(DriverAssist.CURVE).size
                engine = engine.restarted()
            }
            sim.drive(engine) { 80f }.of(DriverAssist.CURVE).firstOrNull()?.let {
                warned++
                room += entry - it.meters
            }
        }
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.9 * seeds.count())
        assertTrue("${room / warned} m ahead on average", room / warned >= 55f)
        assertTrue("$bothered warnings to a careful driver in ${seeds.count() * 5} trips", bothered <= 10)
    }

    @Test
    fun aTightMountainCurveIsLearnedAtItsOwnSpeed() {
        val road = listOf(Stretch(800f), Stretch(60f, 40f), Stretch(500f))
        var warned = 0
        for (seed in seeds) {
            val sim = DriveSimulator(road, seed = seed)
            val engine = engine()
            repeat(3) { sim.drive(engine) { s -> if (s > 720f) 34f else 60f } }
            if (sim.drive(engine) { 60f }.of(DriverAssist.CURVE).isNotEmpty()) warned++
        }
        assertTrue("warned in $warned of ${seeds.count()}", warned >= 0.9 * seeds.count())
    }

    @Test
    fun aLongTripDoesNotWipeTheCommute() {
        val memory = RoadMemory(emptyList())
        fun at(place: Int, second: Int) = DriveSample(second * 1000L, second * 1000L, 19.0 + place * 0.01, -99.0, 15f, 0f)
        repeat(3) { pass -> repeat(40) { memory.observe(RoadPlaceKind.BUMP, at(it, pass * 10_000 + it * 100)) } }
        repeat(600) { memory.observe(RoadPlaceKind.BUMP, at(1000 + it, 100_000 + it * 100)) }
        assertEquals(RoadMemory.MAX_PLACES, memory.places.size)
        assertEquals(40, memory.places.count { it.score >= RoadMemory.TRUSTED_SCORE })
    }

    @Test
    fun bumpsAreNotForgottenWhileTheAssistIsOff() {
        val sim = DriveSimulator(listOf(Stretch(2000f)), listOf(1000f))
        val engine = engine()
        repeat(3) { sim.drive(engine) { 40f } }
        val before = engine.memory.places
        engine.enabled = setOf(DriverAssist.SPEED)
        repeat(6) { sim.drive(engine) { 40f } }
        assertEquals(before, engine.memory.places)
    }
}
