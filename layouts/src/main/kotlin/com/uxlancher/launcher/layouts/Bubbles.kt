package com.uxlancher.launcher.layouts

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

data class Bubble(val x: Float, val y: Float, val r: Float)

/**
 * Packs circles of different sizes into a column of fixed width, top to bottom. Each one goes to the highest point where it
 * touches two neighbours (or a neighbour and a wall) without overlapping. The result is the same every time for the same input.
 */
object BubblePacking {
    /** Four sizes, as in the reference. The most used apps lean large; the name adds variety so rows never line up. */
    fun radius(rank: Int, count: Int, seed: Int, unit: Float): Float {
        val jitter = (seed.hashCode() * -1640531527 ushr 24) / 255f
        val importance = 1f - rank.toFloat() / max(1, count)
        val v = importance * 0.45f + jitter * 0.55f
        return unit * when { v > 0.72f -> 1.12f; v > 0.5f -> 0.98f; v > 0.28f -> 0.84f; else -> 0.66f }
    }

    fun pack(radii: List<Float>, width: Float, gap: Float): List<Bubble> {
        val out = ArrayList<Bubble>(radii.size)
        for (r0 in radii) {
            val r = r0.coerceAtMost(width / 2)
            // Only the lower surface can touch a new bubble.
            val near = if (out.size <= 28) out else out.subList(out.size - 28, out.size)
            var best: Bubble? = null
            fun consider(x: Float, y: Float) {
                if (x < r - 0.01f || x > width - r + 0.01f || y < r - 0.01f) return
                val b = best
                if (b != null && (y > b.y + 0.01f || abs(y - b.y) <= 0.01f && x >= b.x)) return
                if (out.none { hypot(it.x - x, it.y - y) < it.r + r + gap - 0.05f }) best = Bubble(x, y, r)
            }
            consider(r, r)
            for (c in near) {
                val d = c.r + r + gap
                if (abs(c.x - r) <= d) consider(r, c.y + sqrt(max(0f, d * d - (c.x - r) * (c.x - r))))
                if (abs(width - r - c.x) <= d) consider(width - r, c.y + sqrt(max(0f, d * d - (width - r - c.x) * (width - r - c.x))))
                if (abs(c.y - r) <= d) sqrt(max(0f, d * d - (c.y - r) * (c.y - r))).let { consider(c.x + it, r); consider(c.x - it, r) }
                for (e in near) if (e !== c) {
                    val dx = e.x - c.x; val dy = e.y - c.y; val l = hypot(dx, dy); val f = e.r + r + gap
                    if (l < 0.01f || l > d + f) continue
                    val a = (d * d - f * f + l * l) / (2 * l); val h2 = d * d - a * a
                    if (h2 < 0) continue
                    val h = sqrt(h2); val mx = c.x + a * dx / l; val my = c.y + a * dy / l
                    consider(mx - h * dy / l, my + h * dx / l); consider(mx + h * dy / l, my - h * dx / l)
                }
            }
            out += best ?: Bubble(width / 2, (out.maxOfOrNull { it.y + it.r } ?: 0f) + gap + r, r)
        }
        return out
    }

    fun height(b: List<Bubble>) = b.maxOfOrNull { it.y + it.r } ?: 0f
}
