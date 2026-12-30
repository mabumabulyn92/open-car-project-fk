package org.opencarproject.launcher.core.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DockedStripTest {

    private fun twice(width: Int, height: Int, reserved: Int) =
        DockedStrip.takesTwice(width, height, panelA = 1920, panelB = 1200, reserved = reserved)

    @Test
    fun `an area taken several times is split, leaving no row under the bar`() {
        assertEquals(listOf(88, 44, 30), (1..3).map { DockedStrip.reserve(88, it) })
        for (height in 50..180) for (times in 1..3) assertTrue(DockedStrip.reserve(height, times) * times in height until height + times)
    }

    /** As a K706 gives it; [outer] and [content] are the ends of the frame and of the content in it, which starts at [top]. */
    private fun tree(outer: Int, content: Int, top: Int = 0) = """
        View Hierarchy:
          DecorView@8d27616[MainActivity]
            android.widget.LinearLayout{1191c2f V.E...... ........ 0,0-1920,1200}
              android.view.ViewStub{3f90046 G.E...... ......I. 0,0-0,0 #10201e3 android:id/action_mode_bar_stub}
              android.widget.FrameLayout{835ea0e V.E...... ........ 0,$top-1920,$outer}
                android.support.v7.widget.ContentFrameLayout{9072510 V.E...... ......I. 0,0-1920,$content #1020002 android:id/content}
                  android.widget.FrameLayout{835ea0f V.E...... ........ 0,0-1920,300 #1020002 android:id/content}
    """.trimIndent()

    @Test
    fun `how many times an app takes the area is read from where its content ends`() {
        assertEquals(1, DockedStrip.timesTaken(tree(1112, 1112), 1200, 88))
        assertEquals(2, DockedStrip.timesTaken(tree(1112, 1024), 1200, 88))
        assertEquals(3, DockedStrip.timesTaken(tree(1112, 936), 1200, 88))
        assertEquals("the same with what it is given then", 3, DockedStrip.timesTaken(tree(1140, 1110), 1200, 30))
        assertEquals("the content starts lower", 1, DockedStrip.timesTaken(tree(1112, 1001, top = 111), 1200, 88))
    }

    @Test
    fun `an end that the area does not explain says nothing`() {
        assertNull(DockedStrip.timesTaken(tree(1112, 554), 1200, 88))
        assertNull(DockedStrip.timesTaken(tree(1200, 1200), 1200, 88))
        assertNull(DockedStrip.timesTaken(tree(1112, 1200 - 4 * 88), 1200, 88))
        assertNull(DockedStrip.timesTaken(tree(1112, 1112), 1200, 0))
        assertNull(DockedStrip.timesTaken("No activities match", 1200, 88))
    }

    @Test
    fun `the resumed activity is read from the system event`() {
        assertEquals("com.qf.carsettings/.activity.CarSettingsActivity", DockedStrip.resumedActivity("[0,com.qf.carsettings/.activity.CarSettingsActivity,resumeTopActivityInnerLocked]"))
        assertEquals("com.a/com.b.Shell\$Home", DockedStrip.resumedActivity("[0,com.a/com.b.Shell\$Home,reason]"))
        assertNull(DockedStrip.resumedActivity("--------- beginning of events"))
        assertNull(DockedStrip.resumedActivity("[0,com.a/x';reboot;',reason]"))
    }

    @Test
    fun `a display that lost the reserved area takes it twice`() {
        assertTrue(twice(1920, 1200 - 89, reserved = 89))
        assertTrue(twice(1200, 1920 - 89, reserved = 89))
    }

    @Test
    fun `a whole display, or one of another size, does not`() {
        assertFalse(twice(1920, 1200, reserved = 89))
        assertFalse(twice(1920, 1200, reserved = 0))
        assertFalse(twice(1920, 1080, reserved = 89))
        assertFalse(twice(1280, 800 - 89, reserved = 89))
    }
}
