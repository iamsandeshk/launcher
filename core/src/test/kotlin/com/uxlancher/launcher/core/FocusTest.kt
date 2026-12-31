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
        val s = FocusState().edit("sleep") { it.copy(schedule = FocusSchedule(true, setOf(5), 23 * 60, 7 * 60)) } // Friday night
        assertNull(FocusEngine.tick(s, at(5, 22), z).first.session); assertEquals(at(5, 23), FocusEngine.nextWake(s, at(5, 22), z))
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
        assertNull(FocusEngine.patience(Gate.Limit(AppRule(5, strict = true), 5))); assertEquals(10, FocusEngine.patience(Gate.Focus(FocusMode("a", "A", strict = false)))); assertNull(FocusEngine.patience(Gate.Focus(FocusMode("a", "A")))); assertNull(FocusEngine.patience(Gate.Focus(FocusMode("a", "A", strict = false, exit = ExitLock.PHRASE))))
    }
    @Test fun breaksOpenTheRestOnlyWhenAsked() {
        val s = FocusEngine.tick(on("study") { it.edit("study") { m -> m.copy(strict = false, openOnBreak = true) } }, t0 + 26 * min, z).first; assertNull(s.limiting); assertNotNull(s.mode); assertNotNull(s.edit("study") { it.copy(openOnBreak = false) }.limiting)
        assertNotNull("never in a strict one", s.edit("study") { it.copy(strict = true) }.limiting)
    }
    @Test fun aLockWithoutAnEndCannotTrap() {
        assertNotNull("a strict focus always gets an end", on("work") { it.edit("work") { m -> m.copy(minutes = 0) } }.session!!.endsAt)
        val s = on("work") { it.edit("work") { m -> m.copy(strict = false, minutes = 0, exit = ExitLock.UNTIL_END) } }; assertEquals(ExitLock.WAIT, FocusEngine.exitLock(s)); assertTrue(s.guarded)
        assertEquals(ExitLock.UNTIL_END, FocusEngine.exitLock(s.copy(session = s.session!!.copy(endsAt = t0 + min))))
    }
    @Test fun damagedValuesAreRepaired() {
        val s = FocusState(modes = listOf(FocusMode("../x", "bad"), FocusMode("ok", "  ", wallpaper = "photo:other", minutes = -4, timer = TimerPlan(0, 0, 99)), FocusMode("ok", "twin")), rules = mapOf("a" to AppRule(-1), "b" to AppRule(9999))).sanitized()
        val m = s.modes.single { !it.sleep }; assertEquals("Focus", m.name); assertNull(m.wallpaper); assertEquals(TimerPlan(1, 1, 12), m.timer); assertEquals(setOf("b"), s.rules.keys); assertEquals(1440, s.rules["b"]!!.minutes)
        assertEquals(s, LauncherJson.decodeFromString(FocusState.serializer(), LauncherJson.encodeToString(FocusState.serializer(), s)))
    }
    @Test fun strictHoldsAgainstExtraMinutes() {
        val s = on("work").copy(passes = mapOf("p.social" to t0 + 60 * min)); assertTrue(FocusEngine.gate(s, social, AppCategory.SOCIAL, t0, null) is Gate.Focus)
        assertNull(FocusEngine.gate(s.edit("work") { it.copy(strict = false) }, social, AppCategory.SOCIAL, t0, null)); assertTrue(FocusEngine.gate(s, "p.new/A#0", AppCategory.OTHER, t0, null) is Gate.Focus)
        val r = on("study"); assertFalse(FocusEngine.canSkip(r, t0 + min)); assertTrue("a break may be cut short", FocusEngine.canSkip(r, t0 + 26 * min)); assertEquals(t0 + 115 * min, FocusEngine.endsAt(r, t0 + 40 * min))
    }
    @Test fun exitTokensAreCountedByMonth() {
        var s = on("work"); repeat(3) { n -> s = FocusEngine.useToken(s, t0 + n * min, z); assertNull(s.session); s = FocusEngine.start(s, "work", t0 + n * min) }
        assertEquals(0, FocusEngine.tokensLeft(s, t0, z)); assertNotNull("none left", FocusEngine.useToken(s, t0 + 5 * min, z).session); assertEquals(3, FocusEngine.tokensLeft(s, t0 + 31L * 24 * 60 * min, z))
    }
    @Test fun lengthsStayBetweenTheLimits() {
        fun len(id: String, m: Int?) = FocusEngine.start(FocusState().sanitized(), id, t0, m).session!!.let { (it.endsAt!! - it.startedAt) / min }
        assertEquals(480L, len("work", 900)); assertEquals(60L, len("sleep", 10)); assertEquals(480L, len("sleep", null)); assertEquals(480L, len("sleep", 1000)); assertEquals(90L, len("sleep", 90))
        assertEquals(TimerPlan(180, 60, 2), TimerPlan(180, 60, 12).sanitized()); assertTrue(TimerPlan(50, 10, 12).sanitized().totalMinutes <= MAX_FOCUS)
        FocusSchedule(true, start = 9 * 60, end = 20 * 60).sanitized().let { assertEquals(17 * 60, it.end) }; FocusSchedule(true, start = 23 * 60, end = 23 * 60 + 10).sanitized(MIN_SLEEP).let { assertEquals(0, it.end) }; assertEquals(FocusSchedule(), FocusSchedule().sanitized())
    }
    @Test fun sleepAllowsNothingWhateverIsStored() {
        // As version 1.1 wrote it.
        val old = """{"modes":[{"id":"sleep","name":"Night","filter":"EXCEPT","categories":["GAMES"],"ownHome":true,"exit":"NONE","silence":"ALARMS","minutes":0},{"id":"work","name":"Work","filter":"EXCEPT","categories":["SOCIAL","GAMES"],"openOnBreak":true}]}"""
        val s = LauncherJson.decodeFromString(FocusState.serializer(), old).sanitized(); val m = s.modes.first(); assertEquals(480, m.minutes); assertEquals(Silence.PRIORITY, m.silence); assertEquals("preset:black", m.wallpaper); assertEquals("Night", m.name)
        for (c in AppCategory.entries) assertFalse(m.allows(notes, c)); assertTrue(m.strict)
        s.modes[1].let { w -> assertEquals(AppFilter.ONLY, w.filter); assertFalse(w.allows(social, AppCategory.SOCIAL)); assertTrue(w.allows(notes, AppCategory.PRODUCTIVITY)); assertTrue(w.strict) }
        assertEquals(s, s.sanitized()); assertTrue("comes back if it was deleted", FocusState(modes = emptyList()).sanitized().modes.single().sleep)
        val n = FocusEngine.night(FocusEngine.night(s, 5, "a"), 5, "b"); assertEquals(listOf(NightNote(5, "b")), n.nights); assertTrue(FocusEngine.night(n, 5, " ").nights.isEmpty())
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
