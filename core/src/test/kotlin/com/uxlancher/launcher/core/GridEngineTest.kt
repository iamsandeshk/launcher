package com.uxlancher.launcher.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GridEngineTest {
    private fun assertValid(m: Map<*, GridRect>, c: Int, r: Int) {
        val l = m.values.toList()
        l.forEach { assertTrue("$it outside", it.inside(c, r)) }
        for (i in l.indices) for (j in i + 1 until l.size) assertFalse("${l[i]} overlaps ${l[j]}", l[i].overlaps(l[j]))
    }

    @Test fun findsFirstFreeSlot() {
        assertEquals(GridRect(1, 0), GridEngine.findFree(1, 1, listOf(GridRect(0, 0)), 4, 4))
        assertNull(GridEngine.findFree(1, 1, listOf(GridRect(0, 0, 4, 4)), 4, 4))
        assertNull(GridEngine.findFree(5, 1, emptyList(), 4, 4))
    }

    @Test fun placePushesNeighbours() {
        val out = GridEngine.place("a", GridRect(1, 0), mapOf("a" to GridRect(0, 0), "b" to GridRect(1, 0)), 2, 2)!!
        assertEquals(GridRect(1, 0), out["a"]); assertValid(out, 2, 2); assertEquals(2, out.size)
    }

    @Test fun placeRefusesWhenFull() {
        val full = (0..3).associateWith { GridRect(it % 2, it / 2) }
        assertNull(GridEngine.place(9, GridRect(0, 0), full, 2, 2))
        assertNull(GridEngine.place(9, GridRect(2, 0), emptyMap(), 2, 2))
    }

    @Test fun randomPlacementsNeverOverlapOrLoseItems() {
        val rnd = Random(7)
        repeat(300) {
            val c = rnd.nextInt(3, 9); val r = rnd.nextInt(3, 9)
            var m = emptyMap<Int, GridRect>()
            repeat(30) { id ->
                val w = rnd.nextInt(1, 4).coerceAtMost(c); val h = rnd.nextInt(1, 3)
                val next = GridEngine.place(id, GridRect(rnd.nextInt(0, c - w + 1), rnd.nextInt(0, r - h + 1), w, h), m, c, r)
                if (next != null) { assertEquals(m.keys + id, next.keys); assertValid(next, c, r); m = next }
            }
            val nc = rnd.nextInt(3, 9); val nr = rnd.nextInt(3, 9)
            val fit = GridEngine.refit(m, nc, nr)
            assertValid(fit.placed, nc, nr)
            assertEquals(m.keys, fit.placed.keys + fit.overflow)
        }
    }

    @Test fun resizeClampsAndRefusesOverlap() {
        val cur = GridRect(0, 0, 2, 2)
        assertEquals(GridRect(0, 0, 4, 2), GridEngine.resize(cur, GridRect(0, 0, 9, 2), emptyList(), 4, 4))
        assertEquals(cur, GridEngine.resize(cur, GridRect(0, 0, 3, 2), listOf(GridRect(2, 0)), 4, 4))
        assertEquals(GridRect(0, 0, 2, 1), GridEngine.resize(cur, GridRect(0, 0, 1, 1), emptyList(), 4, 4, minW = 2))
    }
}
