package com.uxlancher.launcher.gestures

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.uxlancher.launcher.core.LauncherGesture
import com.uxlancher.launcher.gestures.DragController.Phase
import com.uxlancher.launcher.gestures.GestureClassifier.Decision
import org.junit.Assert.*
import org.junit.Test

class GesturesTest {
    private fun d(f: Int, x: Float, y: Float, z: Float = 1f) = GestureClassifier.decide(f, Offset(x, y), z, 10f)

    @Test fun singleFinger() {
        assertNull(d(1, 3f, 3f)); assertEquals(Decision.Is(LauncherGesture.SWIPE_UP), d(1, 2f, -30f))
        assertEquals(Decision.Is(LauncherGesture.SWIPE_DOWN), d(1, 0f, 30f)); assertEquals(Decision.Yield, d(1, 30f, 5f))
    }
    @Test fun twoFingers() {
        assertEquals(Decision.Is(LauncherGesture.TWO_FINGER_UP), d(2, 0f, -40f)); assertEquals(Decision.Is(LauncherGesture.TWO_FINGER_DOWN), d(2, 0f, 40f))
        assertEquals(Decision.Is(LauncherGesture.PINCH_IN), d(2, 0f, 0f, 0.7f)); assertEquals(Decision.Is(LauncherGesture.PINCH_OUT), d(2, 0f, 0f, 1.4f)); assertNull(d(2, 5f, 5f, 1.05f))
    }
    @Test fun flingBeatsPosition() {
        assertTrue(GestureClassifier.shouldOpen(0.05f, 2000f)); assertFalse(GestureClassifier.shouldOpen(0.95f, -2000f)); assertTrue(GestureClassifier.shouldOpen(0.6f, 0f)); assertFalse(GestureClassifier.shouldOpen(0.2f, 0f))
    }

    private val log = mutableListOf<String>()
    private fun controller() = DragController<String>().apply {
        listener = object : DragController.Listener<String> {
            override fun onDragStart(payload: String) { log += "start" }
            override fun onDrop(payload: String, at: Offset) { log += "drop ${at.x.toInt()}" }
            override fun onDragCancel(payload: String) { log += "cancel" }
        }
    }
    @Test fun liftKeepsTheMenuOpen() {
        val c = controller(); c.arm("a", Rect(0f, 0f, 20f, 20f), Offset(5f, 5f))
        assertTrue(c.menuVisible); c.move(Offset(5f, 5f), 10f); c.move(Offset(8f, 5f), 10f); assertEquals(Phase.Armed, c.phase)
        c.up(Offset(8f, 5f)); assertEquals(Phase.Menu, c.phase); assertFalse(c.move(Offset(99f, 0f), 10f)); c.dismissMenu(); assertEquals(Phase.Idle, c.phase); assertTrue(log.isEmpty())
    }
    @Test fun movingClosesTheMenuAndDrags() {
        val c = controller(); c.arm("a", Rect(0f, 0f, 20f, 20f), Offset(5f, 5f))
        c.move(Offset(5f, 5f), 10f); c.move(Offset(30f, 5f), 10f)
        assertTrue(c.dragging); assertFalse(c.menuVisible); assertEquals(Offset(35f, 10f), c.center)
        c.up(Offset(50f, 5f)); assertEquals(listOf("start", "drop 50"), log); assertEquals(Phase.Idle, c.phase)
    }
    @Test fun cancelAndAccessibility() {
        val c = controller(); c.arm("a", Rect(0f, 0f, 20f, 20f), null); assertEquals(Phase.Menu, c.phase); c.dismissMenu()
        c.arm("a", Rect.Zero, Offset.Zero); c.move(Offset.Zero, 1f); c.move(Offset(9f, 9f), 1f); c.cancel(); assertEquals(listOf("start", "cancel"), log); assertNull(c.payload)
    }
}
