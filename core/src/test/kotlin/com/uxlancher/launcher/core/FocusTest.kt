package com.uxlancher.launcher.core

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import com.uxlancher.launcher.core.UsageMark.Kind.*

class FocusTest {
    private val z = ZoneId.of("Europe/Berlin"); private val min = 60_000L
    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 6, day, h, m).atZone(z).toInstant().toEpochMilli() // 1 June 2026 is a Monday
    private val t0 = at(1, 9)
    private val social = "p.social/A#0"; private val notes = "p.notes/A#0"
    private fun on(id: String, now: Long = t0, f: (FocusState) -> FocusState = { it }) = FocusEngine.start(f(FocusState()), id, now)
    private fun FocusState.edit(id: String, f: (FocusMode) -> FocusMode) = copy(modes = modes.map { if (it.id == id) f(it) else it })

    @Test fun timerRunsThroughRoundsAndBreaks() {
        val t = TimerRun(TimerPlan(25, 5, 2), t0)
        t.at(t0 + 10 * min).let { assertTrue(it.work); assertEquals(1, it.round); assertEquals(15 * min, it.leftMs); assertEquals(10 * min, it.workedMs) }
        t.at(t0 + 27 * min).let { assertFalse(it.work); assertEquals(3 * min, it.leftMs); assertEquals(25 * min, it.workedMs) }
        t.at(t0 + 31 * min).let { assertTrue(it.work); assertEquals(2, it.round) }
        // No break after the last round.
        t.at(t0 + 55 * min).let { assertTrue(it.done); assertEquals(50 * min, it.workedMs) }
    }
    @Test fun pauseAndSkipKeepTheCountHonest() {
        val t = TimerRun(TimerPlan(25, 5, 2), t0).pause(t0 + 10 * min)
        assertEquals(15 * min, t.at(t0 + 500 * min).leftMs)
        val r = t.resume(t0 + 60 * min); assertEquals(14 * min, r.at(t0 + 61 * min).leftMs)
        // Skipping the rest of a round does not count as work.
        val s = r.skip(t0 + 61 * min); s.at(t0 + 61 * min).let { assertFalse(it.work); assertEquals(11 * min, it.workedMs); assertEquals(5 * min, it.leftMs) }
        assertEquals(0L, TimerRun(TimerPlan(), t0).at(t0 - min).workedMs)
    }
    @Test fun aFocusWithRoundsEndsWithItsTimer() {
        var s = on("study"); assertNotNull(s.timer); assertNull(s.session!!.endsAt)
        FocusEngine.tick(s, t0 + 26 * min, z).let { (n, e) -> s = n; assertEquals(listOf(FocusEvent.Part(false, 1, 4)), e) }
        // Asked again at the same time, it says nothing twice.
        assertTrue(FocusEngine.tick(s, t0 + 26 * min, z).second.isEmpty())
        // The process was gone for hours: one step still leads to the right end, with the work that was done.
        val (end, e) = FocusEngine.tick(s, t0 + 600 * min, z); assertNull(end.session); assertNull(end.timer); assertEquals(FocusRecord("Study", t0, 100, 4), end.history.single()); assertTrue(FocusEvent.TimerDone in e)
    }
    @Test fun lengthEndsAFocusAndIsRecorded() {
        val s = FocusEngine.start(FocusState(), "work", t0, minutes = 45); assertEquals(t0 + 45 * min, FocusEngine.nextWake(s, t0, z))
        assertNotNull(FocusEngine.tick(s, t0 + 44 * min, z).first.session)
        val (n, e) = FocusEngine.tick(s, t0 + 50 * min, z); assertNull(n.session); assertEquals(45, n.history.single().minutes); assertEquals("Work", (e.single() as FocusEvent.Ended).mode.name)
        // Sleeping is not focus time.
        assertTrue(FocusEngine.stop(on("sleep"), t0 + 480 * min, z).history.isEmpty())
    }
    @Test fun schedulesStartWrapMidnightAndRespectAnEarlyEnd() {
        val s = FocusState().edit("sleep") { it.copy(schedule = FocusSchedule(true, setOf(5), 22 * 60 + 30, 7 * 60)) } // Friday night
        assertNull(FocusEngine.tick(s, at(5, 22), z).first.session); assertEquals(at(5, 22, 30), FocusEngine.nextWake(s, at(5, 22), z))
        val (on, e) = FocusEngine.tick(s, at(6, 1), z); assertEquals("sleep", on.session!!.mode); assertEquals(at(6, 7), on.session!!.endsAt); assertTrue(e.single() is FocusEvent.Started)
        val off = FocusEngine.stop(on, at(6, 2), z); assertNull("stays off until the window is over", FocusEngine.tick(off, at(6, 3), z).first.session)
        assertNotNull("comes back next week", FocusEngine.tick(off, at(12, 23), z).first.session)
        assertNull(FocusEngine.tick(on, at(6, 7), z).first.session); assertNull("Saturday is not chosen", FocusEngine.tick(s, at(6, 23), z).first.session)
        // Clocks change on 25 October 2026; the window still ends at 07:00 by the wall clock.
        val d = LocalDateTime.of(2026, 10, 24, 23, 0).atZone(z).toInstant().toEpochMilli(); assertEquals(LocalDateTime.of(2026, 10, 25, 7, 0).atZone(z).toInstant().toEpochMilli(), FocusSchedule(true, (1..7).toSet(), 1350, 420).current(d, z)!!.last)
    }
    @Test fun appsAreChosenByCategoryWithExceptions() {
        val m = FocusMode("x", "X", filter = AppFilter.EXCEPT, categories = setOf(AppCategory.SOCIAL), apps = setOf("p.chat/A#0", "p.doc/A#0"))
        assertFalse(m.allows(social, AppCategory.SOCIAL)); assertTrue("exception", m.allows("p.chat/A#0", AppCategory.SOCIAL)); assertFalse(m.allows("p.doc/A#0", AppCategory.PRODUCTIVITY)); assertTrue(m.allows(notes, AppCategory.PRODUCTIVITY))
        m.copy(filter = AppFilter.ONLY).let { assertTrue(it.allows(social, AppCategory.SOCIAL)); assertFalse(it.allows(notes, AppCategory.PRODUCTIVITY)) }
    }
    @Test fun gatesInOrder() {
        val rules = FocusState(rules = mapOf("p.social" to AppRule(30, pause = true, lock = true)))
        fun g(s: FocusState, used: Long?, unlocked: Boolean = false, now: Long = t0) = FocusEngine.gate(s, social, AppCategory.SOCIAL, now, used, unlocked)
        assertTrue(g(on("work"), null) is Gate.Focus); assertNull(FocusEngine.gate(on("work"), notes, AppCategory.PRODUCTIVITY, t0, null))
        assertEquals(31, (g(rules, 31 * min) as Gate.Limit).usedMinutes); assertEquals(Gate.Lock, g(rules, 29 * min)); assertEquals(Gate.Pause, g(rules, 29 * min, true)); assertEquals("unknown time is no limit", Gate.Lock, g(rules, null))
        val pass = rules.copy(passes = mapOf("p.social" to t0 + 5 * min)); assertEquals("extra time does not open a lock", Gate.Lock, g(pass, 99 * min)); assertNull(g(pass, 99 * min, true)); assertTrue(g(pass, 99 * min, true, t0 + 6 * min) is Gate.Limit)
        assertNull(FocusEngine.patience(Gate.Limit(AppRule(5, strict = true), 5))); assertEquals(10, FocusEngine.patience(Gate.Focus(FocusMode("a", "A")))); assertNull(FocusEngine.patience(Gate.Focus(FocusMode("a", "A", exit = ExitLock.PHRASE))))
    }
    @Test fun breaksOpenTheRestOnlyWhenAsked() {
        val s = FocusEngine.tick(on("study"), t0 + 26 * min, z).first; assertNull(s.limiting); assertNotNull(s.mode); assertNotNull(s.edit("study") { it.copy(openOnBreak = false) }.limiting)
    }
    @Test fun aLockWithoutAnEndCannotTrap() {
        val s = on("work") { it.edit("work") { m -> m.copy(exit = ExitLock.UNTIL_END) } }; assertEquals(ExitLock.WAIT, FocusEngine.exitLock(s)); assertTrue(s.guarded)
        assertEquals(ExitLock.UNTIL_END, FocusEngine.exitLock(s.copy(session = s.session!!.copy(endsAt = t0 + min))))
    }
    @Test fun damagedValuesAreRepaired() {
        val s = FocusState(modes = listOf(FocusMode("../x", "bad"), FocusMode("ok", "  ", wallpaper = "photo:other", minutes = -4, timer = TimerPlan(0, 0, 99)), FocusMode("ok", "twin")), rules = mapOf("a" to AppRule(-1), "b" to AppRule(9999))).sanitized()
        assertEquals("Focus", s.modes.single().name); assertNull(s.modes.single().wallpaper); assertEquals(TimerPlan(1, 1, 12), s.modes.single().timer); assertEquals(setOf("b"), s.rules.keys); assertEquals(1440, s.rules["b"]!!.minutes)
        assertEquals(s, LauncherJson.decodeFromString(FocusState.serializer(), LauncherJson.encodeToString(FocusState.serializer(), s)))
    }
    @Test fun statisticsAndStreak() {
        val h = listOf(FocusRecord("a", at(1, 9), 20), FocusRecord("a", at(2, 9), 30), FocusRecord("b", at(2, 23), 15)); val d = LocalDate.of(2026, 6, 3)
        FocusStats.week(h, d, z).let { assertEquals(7, it.size); assertEquals(0, it.last().second); assertEquals(45, it[5].second) }
        assertEquals(2, FocusStats.streak(h, d, z)); assertEquals(0, FocusStats.streak(h, d.plusDays(1), z)); assertEquals("1 h 5 min", FocusStats.duration(65)); assertEquals("25:00", FocusStats.clock(25 * min)); assertEquals("1:00:01", FocusStats.clock(3600_001))
    }
    @Test fun screenTimeCountsOneAppAtATime() {
        fun m(p: String?, c: String?, a: Long, k: UsageMark.Kind) = UsageMark(p, c, a, k)
        val r = UsageMath.sum(listOf(m("a", "1", -50, SHOWN), m("a", "2", 100, SHOWN), m("a", "1", 110, GONE), m("b", "1", 200, SHOWN), m("a", "2", 210, GONE), m(null, null, 260, SCREEN_OFF), m("b", "1", 261, GONE), m("b", "1", 900, SHOWN)), 0, 1000)
        assertEquals(mapOf("a" to 200L, "b" to 160L), r.byApp); assertEquals("b", r.front); assertEquals(360L, r.totalMs)
    }
    @Test fun hiddenAppsLeaveFoldersAndGapsBehind() {
        fun i(id: Long, t: ItemType, c: Long, a: String?) = ItemEntity(id, t, c, app = a)
        val l = HomeLayout(emptyList(), listOf(i(1, ItemType.APP, Container.DOCK, social), i(2, ItemType.FOLDER, Container.DESKTOP, null), i(3, ItemType.APP, 2, social), i(4, ItemType.FOLDER, Container.DESKTOP, null), i(5, ItemType.APP, 4, social), i(6, ItemType.APP, 4, notes), i(7, ItemType.WIDGET, Container.DESKTOP, null)))
        assertEquals(listOf(4L, 6L, 7L), l.without(setOf(social)).items.map { it.id })
    }
}
