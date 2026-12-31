package com.uxlancher.launcher.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Long-press, popup and drag as one continuous gesture:
 *
 *  Idle → [arm] on long-press → Armed (popup is visible, finger still down)
 *  Armed → finger lifts → Menu (popup stays) ; Armed → finger moves past slop → Dragging (popup closes)
 *  Dragging → finger lifts → drop ; pointer lost → cancel
 *
 * The host tracks the finger from the root, so a drag survives page flips and the source leaving composition.
 */
@Stable
class DragController<T : Any> {
    enum class Phase { Idle, Armed, Menu, Dragging }

    interface Listener<T> {
        fun onDragStart(payload: T) {}
        fun onDragMove(payload: T, at: Offset) {}
        fun onDrop(payload: T, at: Offset) {}
        fun onDragCancel(payload: T) {}
    }

    var phase by mutableStateOf(Phase.Idle); private set
    var payload by mutableStateOf<T?>(null); private set
    /** Bounds of the source, in root coordinates. */
    var source by mutableStateOf(Rect.Zero); private set
    var position by mutableStateOf(Offset.Zero); private set
    /** Offset from the finger to the centre of the source, so the icon does not jump when it is picked up. */
    var grab by mutableStateOf(Offset.Zero); private set
    var listener: Listener<T>? = null
    private var start: Offset? = null

    val menuVisible get() = phase == Phase.Armed || phase == Phase.Menu
    val dragging get() = phase == Phase.Dragging
    /** Centre of the dragged icon. */
    val center get() = position + grab

    /** [pointer] is null when opened by an accessibility action, where no finger is down. */
    fun arm(payload: T, bounds: Rect, pointer: Offset?) {
        if (phase == Phase.Dragging) return
        this.payload = payload; source = bounds
        position = pointer ?: bounds.center
        grab = bounds.center - position
        start = null
        phase = if (pointer == null) Phase.Menu else Phase.Armed
    }

    fun dismissMenu() { if (menuVisible) reset() }

    /** Returns true when the event belongs to the controller and must be consumed. */
    internal fun move(at: Offset, slop: Float): Boolean = when (phase) {
        Phase.Armed -> {
            val s = start ?: at.also { start = it }
            position = at
            if ((at - s).getDistance() > slop) { phase = Phase.Dragging; payload?.let { listener?.onDragStart(it); listener?.onDragMove(it, at) } }
            true
        }
        Phase.Dragging -> { position = at; payload?.let { listener?.onDragMove(it, at) }; true }
        else -> false
    }

    internal fun up(at: Offset): Boolean = when (phase) {
        Phase.Armed -> { phase = Phase.Menu; true }
        Phase.Dragging -> { val p = payload; reset(); p?.let { listener?.onDrop(it, at) }; true }
        else -> false
    }

    fun cancel() { val p = payload; val was = phase; reset(); if (was == Phase.Dragging) p?.let { listener?.onDragCancel(it) } }

    private fun reset() { phase = Phase.Idle; payload = null; start = null }
}

/** Put this on the root of the launcher. It only takes events once a long-press has armed the controller. */
fun <T : Any> Modifier.dragHost(c: DragController<T>): Modifier = pointerInput(c) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var finished = false
        try {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val change = e.changes.firstOrNull { it.id == down.id } ?: break
                if (change.changedToUp()) {
                    if (c.up(change.position)) e.changes.forEach { it.consume() }
                    finished = true
                    break
                }
                if (c.move(change.position, viewConfiguration.touchSlop)) e.changes.forEach { it.consume() }
            }
        } finally {
            // The window lost the pointer (a call came in, the host was removed): never leave an icon floating.
            if (!finished && c.phase != DragController.Phase.Menu) c.cancel()
        }
    }
}
