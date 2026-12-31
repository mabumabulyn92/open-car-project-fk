package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers logged on a 2016 Kia Sportage while its driver moved each control. */
class KiaSignalsTest {

    /** The two identifiers are asked for together; [lamps] and [levers] are the bytes that change. */
    private fun lights(lamps: String = "0000", levers: String = "0000") =
        KiaSignals.lights("015\r0:62BC057F1320\r1:00${lamps}0000BC06\r2:B4800000${levers}00\r3:00\r\r>")!!

    @Test
    fun readsTurnLeverAndBrake() {
        assertEquals(KiaSignals.Lights(left = false, right = false, hazardLit = false, brake = false), lights())
        assertEquals(KiaSignals.Lights(left = true, right = false, hazardLit = false, brake = false), lights(lamps = "5000", levers = "0001"))
        assertEquals(KiaSignals.Lights(left = false, right = true, hazardLit = false, brake = false), lights(lamps = "A000", levers = "0002"))
        assertEquals(KiaSignals.Lights(left = false, right = false, hazardLit = false, brake = true), lights(levers = "2D00"))
        assertEquals(KiaSignals.Lights(left = false, right = false, hazardLit = true, brake = false), lights(lamps = "F040"))
    }

    @Test
    fun readsGearLever() {
        fun answer(data: String) = "01B\r0:62C101FBD7FF\r1:$data\r2:FF00000000FF81\r3:FF0034F4000000\r4:00F38007080507\r\r>"
        assertEquals(GearLever.PARK_OR_NEUTRAL, KiaSignals.lever(answer("900D2C000001E7")))
        assertEquals(GearLever.REVERSE, KiaSignals.lever(answer("900C34000002E5")))
        assertEquals(GearLever.DRIVE, KiaSignals.lever(answer("900C60000004E6")))
    }

    @Test
    fun rejectsBrokenAnswers() {
        val broken = listOf(
            "015\r0:62BC057F1320\r1:0000000000BC06\r2:00AAAAAAAAAAAA\r\r>", // a frame lost, as logged
            "015\r0:62BC057F1320\r1:B4800000000000\r2:00AAAAAAAAAAAA\r\r>", // the same, another frame
            "00B\r0:62BC05B48000\r00B\r1:62BC05B480\r2:0000000000AAAA\r\r>", // two answers mixed
            "7F2231\r\r>", "NO DATA\r\r>", "", ">",
        )
        for (answer in broken) assertNull(answer, KiaSignals.lights(answer))
        // The same answer without its second frame: what follows must not pass for the gear.
        assertNull(KiaSignals.lever("01B\r0:62C101FBD7FF\r1:FF00000000FF81\r2:FF0030F4000000\r3:00F3800F080407\r4:FE0000FFFF00FF\r\r>"))
    }

    @Test
    fun selectsOneModule() {
        assertEquals(listOf("ATSH771", "ATCRA779"), KiaSignals.select(KiaSignals.LIGHTS_MODULE))
        assertEquals("ATFCSH7D1", KiaSignals.flowControl(KiaSignals.ABS_MODULE))
    }

    @Test
    fun readsGearOftenOnlyAtLowSpeed() {
        fun due(lever: GearLever?, kmh: Int, brake: Boolean) = (0..30).filter { KiaSignals.gearDue(it, lever, kmh, brake) }
        assertEquals((0..30 step 2).toList(), due(GearLever.DRIVE, 9, brake = true))
        assertEquals((0..30 step 5).toList(), due(GearLever.DRIVE, 9, brake = false))
        assertEquals((0..30 step 2).toList(), due(null, 80, brake = false))
        assertEquals(listOf(0, 15, 30), due(GearLever.DRIVE, 10, brake = true))
    }

    @Test
    fun hazardStaysOnBetweenBlinks() {
        val hold = HazardHold()
        assertFalse(hold.update(false, 0))
        assertTrue(hold.update(true, 1_000))
        // Slow adapter: long gaps, few reads.
        assertTrue(hold.update(false, 4_000))
        assertTrue(hold.update(false, 7_000))
        assertFalse(hold.update(false, 10_000))
        assertTrue(hold.update(true, 11_000))
        // Fast adapter: many reads in a short time.
        for (at in 11_100L..14_900L step 100) assertTrue(hold.update(false, at))
        assertFalse(hold.update(false, 15_000))
    }
}
