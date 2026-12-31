package com.uxlancher.launcher.core

import kotlin.math.abs

/** Pure placement maths for one page. Never mutates its input, so callers can preview a drop and then commit it. */
object GridEngine {
    fun canPlace(rect: GridRect, others: Collection<GridRect>, cols: Int, rows: Int) =
        rect.inside(cols, rows) && others.none { it.overlaps(rect) }

    /** First free slot in reading order, or null when the page is full. */
    fun findFree(w: Int, h: Int, occupied: Collection<GridRect>, cols: Int, rows: Int): GridRect? {
        for (y in 0..rows - h) for (x in 0..cols - w) {
            val r = GridRect(x, y, w, h)
            if (occupied.none { it.overlaps(r) }) return r
        }
        return null
    }

    fun findNearest(target: GridRect, occupied: Collection<GridRect>, cols: Int, rows: Int): GridRect? {
        var best: GridRect? = null
        var bestD = Int.MAX_VALUE
        for (y in 0..rows - target.h) for (x in 0..cols - target.w) {
            val r = target.copy(x = x, y = y)
            val d = abs(x - target.x) + abs(y - target.y)
            if (d < bestD && occupied.none { it.overlaps(r) }) { best = r; bestD = d }
        }
        return best
    }

    /**
     * Place [id] at [rect], pushing whatever is there to the nearest free cells.
     * Returns the complete new layout, or null if it cannot fit (nothing is ever dropped or overlapped).
     */
    fun <K> place(id: K, rect: GridRect, items: Map<K, GridRect>, cols: Int, rows: Int): Map<K, GridRect>? {
        if (!rect.inside(cols, rows)) return null
        val result = LinkedHashMap(items)
        result.remove(id)
        val displaced = result.filterValues { it.overlaps(rect) }
        displaced.keys.forEach { result.remove(it) }
        result[id] = rect
        // Largest first: big widgets have the fewest places to go.
        for ((k, r) in displaced.entries.sortedByDescending { it.value.w * it.value.h }) {
            result[k] = findNearest(r, result.values, cols, rows) ?: return null
        }
        return result
    }

    data class Fit<K>(val placed: Map<K, GridRect>, val overflow: List<K>)

    /** Re-fit a page after the grid size changes or after damage was found. Items keep their cell when they can. */
    fun <K> refit(items: Map<K, GridRect>, cols: Int, rows: Int): Fit<K> {
        val placed = LinkedHashMap<K, GridRect>()
        val retry = ArrayList<Pair<K, GridRect>>()
        val overflow = ArrayList<K>()
        items.entries.sortedWith(compareByDescending<Map.Entry<K, GridRect>> { it.value.w * it.value.h }.thenBy { it.value.y }.thenBy { it.value.x })
            .forEach { (k, r) ->
                val c = r.copy(w = r.w.coerceIn(1, cols), h = r.h.coerceIn(1, rows))
                if (canPlace(c, placed.values, cols, rows)) placed[k] = c else retry += k to c
            }
        for ((k, r) in retry) {
            val near = r.copy(x = r.x.coerceIn(0, cols - r.w), y = r.y.coerceIn(0, rows - r.h))
            val spot = findNearest(near, placed.values, cols, rows)
            if (spot != null) placed[k] = spot else overflow += k
        }
        return Fit(placed, overflow)
    }

    /** Largest valid rect when dragging a resize handle: clamps to the page and to min spans, refuses overlaps. */
    fun resize(current: GridRect, wanted: GridRect, others: Collection<GridRect>, cols: Int, rows: Int, minW: Int = 1, minH: Int = 1): GridRect {
        val x = wanted.x.coerceIn(0, cols - 1)
        val y = wanted.y.coerceIn(0, rows - 1)
        val c = GridRect(x, y, wanted.w.coerceIn(minW.coerceAtMost(cols), cols), wanted.h.coerceIn(minH.coerceAtMost(rows), rows))
        return if (canPlace(c, others, cols, rows)) c else current
    }
}
