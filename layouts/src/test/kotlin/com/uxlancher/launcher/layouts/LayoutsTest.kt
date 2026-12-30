package com.uxlancher.launcher.layouts

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.uxlancher.launcher.core.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class LayoutsTest {
    @Test fun bubblesNeverOverlapAndStayInside() {
        val rnd = Random(3)
        for (n in listOf(0, 1, 7, 60, 300)) {
            val r = List(n) { BubblePacking.radius(it, n, rnd.nextInt(), 90f) }; val b = BubblePacking.pack(r, 900f, 10f)
            assertEquals(n, b.size)
            for (i in b.indices) { assertTrue(b[i].x - b[i].r >= -0.1f && b[i].x + b[i].r <= 900.1f && b[i].y >= b[i].r - 0.1f); for (j in 0 until i) assertTrue("$i/$j of $n", hypot(b[i].x - b[j].x, b[i].y - b[j].y) >= b[i].r + b[j].r + 9f) }
            assertEquals(b, BubblePacking.pack(r, 900f, 10f))
            if (n >= 60) assertTrue("dense enough", b.sumOf { Math.PI * it.r * it.r } / (900.0 * BubblePacking.height(b)) > 0.55)
        }
        assertTrue(List(100) { BubblePacking.radius(it, 100, it * 7919, 10f) }.toSet().size >= 3)
    }

    @Test fun transitionsRestAtIdentityAndDiffer() {
        for (t in PageTransition.entries) { val p = PageTransitions.of(t, 0f); assertEquals("$t", 1f, p.scale); assertEquals(1f, p.alpha); assertEquals(0f, p.rotY + 0f); assertEquals(0f, p.tx + 0f) }
        assertEquals(8, PageTransition.entries.map { PageTransitions.of(it, 0.3f) to PageTransitions.of(it, -0.3f) }.toSet().size)
        assertEquals(PageTransform(tx = 0.5f, alpha = 0.5f), PageTransitions.of(PageTransition.CUBE, 0.5f, reduceMotion = true))
    }

    private fun app(id: Long, x: Int = 0, y: Int = 0, c: Long = Container.DESKTOP) = ItemEntity(id, ItemType.APP, c, 1, x, y)
    private val scene = DropScene(Rect(0f, 0f, 400f, 600f), 1, listOf(app(1, 0, 0), app(2, 1, 0)), 4, 6, Rect(0f, 620f, 400f, 700f), listOf(app(8, c = Container.DOCK), app(9, c = Container.DOCK)), 4, Rect(0f, -100f, 100f, -50f), Rect(110f, -100f, 210f, -50f))
    private fun drop(i: ItemEntity, x: Float, y: Float, s: DropScene = scene) = DropResolver.resolve(i, Offset(x, y), Offset(x, y), s)

    @Test fun dropTargets() {
        assertEquals(GridRect(2, 3), (drop(app(1), 250f, 350f) as DropTarget.Cell).rect); assertEquals(DropTarget.Combine(2), drop(app(1), 150f, 50f))
        (drop(app(0), 105f, 50f) as DropTarget.Cell).let { assertEquals(3, it.layout.size); assertEquals(it.rect, it.layout[0L]) }
        assertEquals(DropTarget.Remove, drop(app(1), 50f, -70f)); assertEquals(DropTarget.Uninstall, drop(app(1), 150f, -70f)); assertEquals(DropTarget.None, drop(app(1), 50f, 610f)); assertEquals(DropTarget.None, drop(app(1), 200f, 200f, scene.copy(pageId = null)))
    }
    @Test fun dockTargets() {
        assertEquals(DropTarget.Dock(0), drop(app(1), 10f, 660f)); assertEquals(DropTarget.Dock(1), drop(app(1), 200f, 660f)); assertEquals(DropTarget.Dock(2), drop(app(1), 390f, 660f)); assertEquals(DropTarget.Combine(8), drop(app(1), 100f, 660f))
        assertEquals(DropTarget.None, drop(app(1), 200f, 660f, scene.copy(dockMax = 2))); assertEquals(DropTarget.Dock(1), drop(app(8, c = Container.DOCK), 380f, 660f, scene.copy(dockMax = 2)))
        assertEquals(DropTarget.None, drop(app(1).copy(type = ItemType.WIDGET, w = 2, h = 2), 200f, 660f))
    }
    @Test fun widgetsStackOnlyWhenTheyFit() {
        val s = scene.copy(items = listOf(app(5).copy(type = ItemType.WIDGET, w = 2, h = 2))); val w = app(6).copy(type = ItemType.WIDGET, w = 2, h = 2)
        assertEquals(DropTarget.Combine(5), drop(w, 100f, 100f, s)); assertTrue(drop(w.copy(w = 4), 100f, 100f, s) is DropTarget.Cell); assertTrue(drop(app(1), 100f, 100f, s) is DropTarget.Cell); assertNotEquals(DropTarget.Combine(2), drop(app(3).copy(type = ItemType.FOLDER), 150f, 50f))
    }
    @Test fun letters() { assertEquals('E', initial("Éclair")); assertEquals('#', initial("1Password")); assertEquals('#', initial("")); assertEquals('Ж', initial("жук")) }
    @Test fun folderIndex() { val g = Rect(0f, 0f, 400f, 200f); assertEquals(0, DropResolver.folderIndex(Offset(10f, 10f), g, 4, 100f, 7)); assertEquals(5, DropResolver.folderIndex(Offset(150f, 150f), g, 4, 100f, 7)); assertEquals(6, DropResolver.folderIndex(Offset(399f, 500f), g, 4, 100f, 7)) }
}

class SmartCardsTest {
    private val z = java.time.ZoneId.of("UTC"); private val now = java.time.LocalDateTime.of(2026, 5, 4, 14, 0); private val ms = now.atZone(z).toInstant().toEpochMilli()
    private val base = SmartModel(now, true, null, emptyList(), true, null, com.uxlancher.launcher.ai.DeviceContext(), 0, LauncherSettings(), false)
    private fun ev(id: Long, inMin: Int) = com.uxlancher.launcher.ai.Event(id, "E$id", ms + inMin * 60_000L, ms + (inMin + 60) * 60_000L, false)
    @Test fun order() {
        assertTrue(SmartCards.build(base, z).single() is SmartCard.Free); assertEquals(SmartCard.Connect, SmartCards.build(base.copy(calendarAllowed = false), z).single())
        val flow = com.uxlancher.launcher.ai.FlowCard.Greeting("Hi", 0, 0)
        assertTrue(SmartCards.build(base.copy(flow = flow, events = listOf(ev(1, 30))), z).first() is SmartCard.Upcoming); assertTrue(SmartCards.build(base.copy(flow = flow, events = listOf(ev(1, 300))), z).first() is SmartCard.Flow)
        val d = com.uxlancher.launcher.ai.DeviceContext(true, 40, "Buds")
        assertEquals(3, SmartCards.build(base.copy(device = d), z).size); assertEquals(1, SmartCards.build(base.copy(device = d, now = now.withHour(23)), z).size); assertEquals(1, SmartCards.build(base.copy(device = d, settings = LauncherSettings(contextCards = false)), z).size)
    }
    @Test fun minutes() { assertEquals("now", SmartCards.inMinutes(5, 10)); assertEquals("in 25 min", SmartCards.inMinutes(25 * 60_000, 0)); assertEquals("in 2 h", SmartCards.inMinutes(120 * 60_000, 0)); assertEquals("in 1 h 5 min", SmartCards.inMinutes(65 * 60_000, 0)); assertEquals("in 1 d", SmartCards.inMinutes(1500L * 60_000, 0)) }

    @Test fun tripsAreRecognised() {
        fun e(t: String, l: String = "") = com.uxlancher.launcher.ai.Event(1, t, 0, 1, false, l, "")
        assertTrue(Trips.isTrip(e("Flight BA 286"))); assertTrue(Trips.isTrip(e("San Francisco to New York", "Terminal A, Gate A15"))); assertFalse(Trips.isTrip(e("Talk to Ana"))); assertFalse(Trips.isTrip(e("Butterfly walk", "Garden gate")))
    }
}
