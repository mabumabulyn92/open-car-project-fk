package org.opencarproject.launcher.presentation.navbar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import org.opencarproject.launcher.presentation.widget.FloatingIsland

/**
 * Touches for what Home draws in the status bar: the system's own window is above it there and keeps
 * them all. An invisible window of the accessibility service, only as big as [bounds], hands them on
 * to [target]. Without the service it is drawn all the same, but a touch pulls the shade.
 */
object StatusBarTouch {

    /** On the display, in pixels. */
    val bounds = MutableStateFlow(Rect())

    /** Home's root view while it is in front; null when there is nothing to touch. */
    val target = MutableStateFlow<View?>(null)

    /** Until cancelled. */
    internal suspend fun relay(service: Context) {
        val wm = service.getSystemService(WindowManager::class.java)
        val view = RelayView(service)
        var added = false
        try {
            // Home may stop before it can say that it is no longer in front.
            combine(target, bounds, FloatingIsland.launcherResumed) { t, b, home -> b.takeIf { home && t != null && !b.isEmpty } }.collectLatest { area ->
                if (area == null) {
                    if (added) runCatching { wm.removeView(view) }
                    added = false
                    return@collectLatest
                }
                // It grows and shrinks frame by frame: only where it ends counts.
                delay(SETTLE_MS)
                val p = LayoutParams(
                    area.width(), area.height(),
                    LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT,
                ).apply { gravity = Gravity.TOP or Gravity.START; x = area.left; y = area.top }
                if (added) runCatching { wm.updateViewLayout(view, p) } else added = runCatching { wm.addView(view, p) }.isSuccess
            }
        } finally {
            if (added) runCatching { wm.removeView(view) }
        }
    }

    private const val SETTLE_MS = 80L

    @SuppressLint("ViewConstructor")
    private class RelayView(context: Context) : View(context) {

        /** The whole gesture goes to the view it started on. */
        private var receiver: View? = null

        init {
            // The view below is the one to read aloud.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) receiver = target.value
            val to = receiver ?: return false
            val here = IntArray(2).also(::getLocationOnScreen)
            val there = IntArray(2).also(to::getLocationOnScreen)
            val copy = MotionEvent.obtain(event)
            copy.offsetLocation((here[0] - there[0]).toFloat(), (here[1] - there[1]).toFloat())
            to.dispatchTouchEvent(copy)
            copy.recycle()
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) receiver = null
            return true
        }

        /** Taken away under the finger: Home must not keep waiting for it to lift. */
        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            receiver?.dispatchTouchEvent(cancel)
            cancel.recycle()
            receiver = null
        }
    }
}
