package com.uxlancher.launcher.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import com.uxlancher.launcher.core.LauncherGesture
import kotlin.math.abs

interface HomeGestureCallbacks {
    /** A vertical swipe was recognised. Return true to follow the finger through [onDrag] and [onDragEnd]. */
    fun onSwipeStart(g: LauncherGesture): Boolean = false
    fun onDrag(dy: Float) {}
    fun onDragEnd(velocityY: Float) {}
    /** A complete gesture which is not tracked by the finger. */
    fun onGesture(g: LauncherGesture)
}

/** Pure decision logic, kept apart from pointer plumbing so it can be unit-tested. */
object GestureClassifier {
    /** Null while undecided. Horizontal single-finger movement belongs to the pager, reported as [Decision.Yield]. */
    sealed interface Decision { data class Is(val g: LauncherGesture) : Decision; data object Yield : Decision }

    fun decide(fingers: Int, pan: Offset, zoom: Float, slop: Float): Decision? {
        if (fingers >= 2) {
            // Fingers moving together are a swipe; fingers moving apart or closer are a pinch.
            val zoomed = abs(1 - zoom)
            if (zoomed > 0.18f && abs(pan.y) < slop * 4) return Decision.Is(if (zoom < 1) LauncherGesture.PINCH_IN else LauncherGesture.PINCH_OUT)
            if (abs(pan.y) > slop * 2.5f && abs(pan.y) > abs(pan.x) && zoomed < 0.18f)
                return Decision.Is(if (pan.y < 0) LauncherGesture.TWO_FINGER_UP else LauncherGesture.TWO_FINGER_DOWN)
            return null
        }
        if (pan.getDistance() < slop) return null
        return if (abs(pan.y) > abs(pan.x) * 1.15f) Decision.Is(if (pan.y < 0) LauncherGesture.SWIPE_UP else LauncherGesture.SWIPE_DOWN) else Decision.Yield
    }

    /** Whether a finger-tracked surface should finish opening. A fling wins over the position. */
    fun shouldOpen(progress: Float, velocityTowardsOpen: Float) = when {
        velocityTowardsOpen > 700f -> true
        velocityTowardsOpen < -700f -> false
        else -> progress > 0.4f
    }
}

/** Swipes and pinches which start anywhere on home, including on top of icons. */
fun Modifier.homeGestures(key: Any?, cb: HomeGestureCallbacks): Modifier = pointerInput(key) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        // Includes the positions Android bundles into one event when a phone is busy; without them a quick flick has no speed.
        val velocity = VelocityTracker().apply { addPointerInputChange(first) }
        var pan = Offset.Zero
        var zoom = 1f
        var maxFingers = 1
        var tracked = false
        var decided = false
        while (true) {
            val e = awaitPointerEvent()
            e.changes.firstOrNull { it.id == first.id }?.let(velocity::addPointerInputChange)
            val pressed = e.changes.filter { it.pressed && it.previousPressed }
            if (e.changes.none { it.pressed }) {
                // When frames are slow, the last stretch of a swipe arrives together with the lift.
                if (tracked) e.changes.firstOrNull { it.id == first.id }?.let { cb.onDrag(it.position.y - it.previousPosition.y) }
                break
            }
            if (!decided && e.changes.any { it.isConsumed }) { decided = true }
            if (pressed.isEmpty()) continue
            maxFingers = maxOf(maxFingers, e.changes.count { it.pressed })
            val delta = e.calculateCentroid(true).let { now -> val prev = e.calculateCentroid(false); if (now == Offset.Unspecified || prev == Offset.Unspecified) Offset.Zero else now - prev }
            if (!decided) {
                pan += delta
                val prev = e.calculateCentroidSize(false); val now = e.calculateCentroidSize(true)
                if (prev > 0f && now > 0f) zoom *= now / prev
                when (val d = GestureClassifier.decide(maxFingers, pan, zoom, slop)) {
                    null -> Unit
                    GestureClassifier.Decision.Yield -> decided = true
                    is GestureClassifier.Decision.Is -> {
                        decided = true
                        e.changes.forEach { it.consume() }
                        tracked = cb.onSwipeStart(d.g)
                        if (tracked) cb.onDrag(delta.y) else cb.onGesture(d.g)
                        if (!tracked) { while (true) { val r = awaitPointerEvent(); r.changes.forEach { it.consume() }; if (r.changes.none { it.pressed }) break }; break }
                    }
                }
            } else if (tracked) { cb.onDrag(delta.y); e.changes.forEach { it.consume() } }
        }
        if (tracked) cb.onDragEnd(velocity.calculateVelocity().y)
    }
}

/** Double tap and long-press on empty space. Apply below the icons so that they get their own taps first. */
fun Modifier.emptySpaceTaps(key: Any?, onTap: () -> Unit = {}, onGesture: (LauncherGesture) -> Unit): Modifier = pointerInput(key) {
    detectTapGestures(onDoubleTap = { onGesture(LauncherGesture.DOUBLE_TAP) }, onLongPress = { onGesture(LauncherGesture.LONG_PRESS) }, onTap = { onTap() })
}
