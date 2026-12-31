package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers logged from an ELM327 v2.1 Bluetooth adapter on a Kia, unless noted. */
class Elm327Test {

    @Test
    fun identifiesAdapterAndCar() {
        assertTrue(Elm327.isElm327("ATZ\r\r\rELM327 v2.1\r\r>"))
        assertFalse(Elm327.isElm327("?\r>"))
        assertTrue(Elm327.carAnswers("SEARCHING...\r41 00 BE 3E A8 13 \r41 00 80 00 00 01 \r\r>"))
        assertFalse(Elm327.carAnswers("SEARCHING...\rUNABLE TO CONNECT\r\r>"))
    }

    @Test
    fun readsStoppedCar() {
        assertEquals(0, Elm327.rpm("41 0C 00 00 \r\r>"))
        assertEquals(0, Elm327.kmh("41 0D 00 \r\r>"))
    }

    /** Computed from the standard: rpm = (256A + B) / 4, km/h = A. */
    @Test
    fun readsMovingCar() {
        assertEquals(850, Elm327.rpm("410D3C\r410C0D88\r\r>")) // 866 rpm
        assertEquals(6500, Elm327.rpm("410C6590\r>"))
        assertEquals(120, Elm327.kmh("410D78\r\r>"))
        assertEquals(255, Elm327.kmh("410DFF\r>"))
    }

    @Test
    fun readsBothAtOnce() {
        assertEquals(0, Elm327.kmh("410C00000D00\r\r>"))
        assertEquals(0, Elm327.rpm("410C00000D00\r\r>"))
        assertEquals(60, Elm327.kmh("410C0D880D3C\r\r>"))
        assertEquals(850, Elm327.rpm("410C0D880D3C\r\r>"))
        // Without the speed, or cut: the engine speed's own bytes must not pass for it.
        for (answer in listOf("410C0D88\r\r>", "410C0D880D\r\r>", "410C00003C0D\r\r>", "7F0112\r\r>")) assertNull(answer, Elm327.kmh(answer))
    }

    @Test
    fun rejectsMessagesAndCutAnswers() {
        for (answer in listOf("", ">", "NO DATA\r\r>", "CAN ERROR\r>", "?\r>", "410C0\r>", "410CZZZZ\r>", "7F010C12\r>")) {
            assertNull(answer, Elm327.rpm(answer))
            assertNull(answer, Elm327.kmh(answer))
        }
    }
}
