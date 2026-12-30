package com.uxlancher.launcher.layouts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.uxlancher.launcher.core.GridEngine
import com.uxlancher.launcher.core.GridRect
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.ItemType
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

sealed interface DropTarget {
    data class Cell(val pageId: Long, val rect: GridRect, val layout: Map<Long, GridRect>) : DropTarget
    data class Combine(val id: Long) : DropTarget
    data class Dock(val index: Int) : DropTarget
    data class InFolder(val folder: Long, val index: Int) : DropTarget
    data object Remove : DropTarget
    data object Uninstall : DropTarget
    data object None : DropTarget
}

/** Everything the resolver needs to know about what is on screen. All rectangles are in root coordinates. */
data class DropScene(
    val page: Rect, val pageId: Long?, val items: List<ItemEntity>, val cols: Int, val rows: Int,
    val dock: Rect, val dockItems: List<ItemEntity>, val dockMax: Int,
    val removeZone: Rect = Rect.Zero, val uninstallZone: Rect = Rect.Zero,
)

object DropResolver {
    /** [center] is the middle of the dragged icon, [finger] the pointer. */
    fun resolve(item: ItemEntity, center: Offset, finger: Offset, s: DropScene): DropTarget {
        if (s.removeZone.contains(finger)) return DropTarget.Remove
        if (s.uninstallZone.contains(finger)) return DropTarget.Uninstall
        val single = item.type == ItemType.APP || item.type == ItemType.SHORTCUT || item.type == ItemType.FOLDER
        if (s.dock.contains(finger) && single) {
            val others = s.dockItems.filter { it.id != item.id }
            val now = s.dockItems.size.coerceAtLeast(1)
            val slot = s.dock.width / now
            if (item.type != ItemType.FOLDER) for ((i, d) in s.dockItems.withIndex()) {
                val c = Offset(s.dock.left + slot * (i + 0.5f), s.dock.center.y)
                if (d.id != item.id && hypot(c.x - center.x, c.y - center.y) < s.dock.height * 0.2f && combines(item, d)) return DropTarget.Combine(d.id)
            }
            if (others.size >= s.dockMax) return DropTarget.None
            return DropTarget.Dock((((center.x - s.dock.left) / (s.dock.width / (others.size + 1))) - 0.5f).roundToInt().coerceIn(0, others.size))
        }
        val pageId = s.pageId ?: return DropTarget.None
        if (!s.page.contains(finger)) return DropTarget.None
        val cw = s.page.width / s.cols; val ch = s.page.height / s.rows
        for (t in s.items) if (t.id != item.id && combines(item, t)) {
            val c = Offset(s.page.left + (t.x + t.w / 2f) * cw, s.page.top + (t.y + t.h / 2f) * ch)
            // Only the middle of an icon makes a folder; its edges push it aside instead.
            if (kotlin.math.abs(c.x - center.x) < cw * t.w * 0.24f && kotlin.math.abs(c.y - center.y) < ch * t.h * 0.24f) return DropTarget.Combine(t.id)
        }
        val w = item.w.coerceAtMost(s.cols); val h = item.h.coerceAtMost(s.rows)
        val x = ((center.x - s.page.left) / cw - w / 2f).roundToInt().coerceIn(0, s.cols - w); val y = ((center.y - s.page.top) / ch - h / 2f).roundToInt().coerceIn(0, s.rows - h)
        val rect = GridRect(x, y, w, h)
        val next = GridEngine.place(item.id, rect, s.items.associate { it.id to it.rect }, s.cols, s.rows) ?: return DropTarget.None
        return DropTarget.Cell(pageId, rect, next)
    }

    private fun combines(a: ItemEntity, t: ItemEntity): Boolean {
        val app = a.type == ItemType.APP || a.type == ItemType.SHORTCUT
        return app && (t.type == ItemType.APP || t.type == ItemType.SHORTCUT || t.type == ItemType.FOLDER) || a.type == ItemType.WIDGET && (t.type == ItemType.WIDGET || t.type == ItemType.STACK) && a.w <= t.w && a.h <= t.h
    }

    fun folderIndex(at: Offset, grid: Rect, cols: Int, cell: Float, count: Int): Int =
        (floor((at.y - grid.top) / cell).toInt().coerceAtLeast(0) * cols + floor((at.x - grid.left) / (grid.width / cols)).toInt().coerceIn(0, cols - 1)).coerceIn(0, (count - 1).coerceAtLeast(0))
}
