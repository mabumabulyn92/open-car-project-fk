package org.opencarproject.launcher.core.pure.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencarproject.launcher.core.model.AssistMemory
import org.opencarproject.launcher.core.model.DriverAssist
import org.opencarproject.launcher.core.model.RoadPlaceKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** The downloaded map: reading it, and how it lives with what is learned by driving. */
class RoadMapTest {

    private class Mapped(val latitude: Double, val longitude: Double, val heading: Float, val radiusM: Int = 0)

    private fun file(vararg places: Mapped): ByteBuffer {
        val cells = places.groupBy { floor(it.latitude * 10).toInt() * 3600 + floor(it.longitude * 10).toInt() }.toSortedMap()
        val out = ByteBuffer.allocate(20 + cells.size * 8 + places.size * 6).order(ByteOrder.LITTLE_ENDIAN)
        out.put("OCPR".toByteArray()).putInt(1).putInt(20_000).putInt(cells.size).putInt(places.size)
        var first = 0
        for ((key, list) in cells) { out.putInt(key).putInt(first); first += list.size }
        for (p in cells.values.flatten()) {
            fun part(degrees: Double) = ((degrees * 10 - floor(degrees * 10)) * 65536).toInt().toShort()
            out.putShort(part(p.latitude)).putShort(part(p.longitude)).put((p.heading / 360 * 256).toInt().toByte()).put((p.radiusM / 5).toByte())
        }
        return out.apply { flip() }
    }

    /** A place [meters] along the simulated road, which starts heading 40°. */
    private fun at(meters: Float, radiusM: Int = 0, aside: Float = 0f): Mapped {
        val heading = Math.toRadians(40.0)
        return Mapped(
            DriveSimulator.LATITUDE + (meters * cos(heading) - aside * sin(heading)) / RoadMemory.METERS_PER_DEGREE,
            DriveSimulator.LONGITUDE + (meters * sin(heading) + aside * cos(heading)) / (RoadMemory.METERS_PER_DEGREE * cos(Math.toRadians(DriveSimulator.LATITUDE))),
            40f, radiusM,
        )
    }

    private fun engine(map: RoadMap?, memory: AssistMemory = AssistMemory()) =
        AssistEngine(memory, 200, DriverAssist.entries.toSet()).also { it.map = map }

    @Test
    fun placesAreReadBack() {
        val map = RoadMap.open(file(Mapped(19.4321, -99.1332, 90f, 80), Mapped(19.51, -99.1332, 0f), Mapped(25.0, -100.0, 0f, -120)))!!
        val places = map.around(19.43, -99.13, 10_000f)
        assertEquals(20_000, map.epochDay)
        assertEquals(3, places.size) // the bump counts in both directions; the far one isn't read
        val curve = places.single { it.kind == RoadPlaceKind.CURVE }
        assertEquals(19.4321, curve.latitude, 1e-5)
        assertEquals(-99.1332, curve.longitude, 1e-5)
        assertEquals(90f, curve.bearing, 1.5f)
        assertEquals(80f, curve.radiusM)
        assertEquals(listOf(0f, 180f), places.filter { it.kind == RoadPlaceKind.BUMP }.map { it.bearing })
        assertEquals(-120f, map.around(25.01, -100.01, 2_000f).single().radiusM)
        assertTrue(map.around(0.0, 0.0, 10_000f).isEmpty())
        assertEquals(1, map.around(19.43, -99.13, 1_000f).size) // the bump is 9 km away
    }

    @Test
    fun aCutOrForeignFileIsRefused() {
        val whole = file(at(100f, 80), at(200f))
        assertNotNull(RoadMap.open(whole))
        for (size in 0 until whole.limit()) assertNull(RoadMap.open(ByteBuffer.wrap(whole.array(), 0, size).slice()))
        assertNull(RoadMap.open(ByteBuffer.wrap(ByteArray(100) { 7 })))
        assertNull(RoadMap.open(file(*Array(50_001) { at(100f, 80) }))) // more than fits around any car
    }

    @Test
    fun aMappedCurveWarnsOnTheFirstPass() {
        val road = listOf(Stretch(1500f), Stretch(110f, 80f), Stretch(800f))
        val map = RoadMap.open(file(at(1500f, 80)))
        var warned = 0
        for (seed in 1L..20L) {
            assertEquals(0, DriveSimulator(road, seed = seed).drive(engine(null)) { 90f }.of(DriverAssist.CURVE).size)
            if (DriveSimulator(road, seed = seed).drive(engine(map)) { 90f }.of(DriverAssist.CURVE).size == 1) warned++
            val careful = DriveSimulator(road, seed = seed).drive(engine(map)) { s -> if (s in 1370f..1610f) 45f else 90f }
            assertEquals("seed $seed", 0, careful.of(DriverAssist.CURVE).size)
        }
        assertTrue("warned in $warned of 20", warned >= 19)
    }

    @Test
    fun theSameCurveOfTheOtherCarriagewayDoesNotHideThisOne() {
        val road = listOf(Stretch(1500f), Stretch(110f, 80f), Stretch(800f))
        val map = RoadMap.open(file(at(1460f, 85, aside = -42f), at(1500f, 80)))
        val warned = (1L..20L).count { DriveSimulator(road, seed = it).drive(engine(map)) { 90f }.of(DriverAssist.CURVE).isNotEmpty() }
        assertTrue("warned in $warned of 20", warned >= 19)
    }

    @Test
    fun aWrongPlaceOnTheMapIsSilencedForGood() {
        val straight = listOf(Stretch(2500f))
        val map = RoadMap.open(file(at(1500f, 80), at(700f)))
        for (seed in 1L..20L) {
            val sim = DriveSimulator(straight, seed = seed)
            var engine = engine(map)
            val heard = (1..6).map {
                sim.drive(engine) { 90f }.size.also { engine = engine(map, engine.memory) } // restarted
            }
            assertEquals("seed $seed: $heard", 0, heard.drop(3).sum())
        }
    }

    @Test
    fun onlyWhatWasLearnedIsRemembered() {
        val map = RoadMap.open(file(at(700f), Mapped(DriveSimulator.LATITUDE + 0.01, DriveSimulator.LONGITUDE - 0.01, 0f, 100)))
        val engine = engine(map)
        DriveSimulator(listOf(Stretch(2000f)), listOf(700f)).drive(engine) { 40f }
        val place = engine.memory.places.single()
        assertTrue(place.mapped)
        assertEquals(RoadMemory.TRUSTED_SCORE + 1, place.score)
        engine.map = null
        assertEquals(listOf(place), engine.memory.places)
    }
}
