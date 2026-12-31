package com.uxlancher.launcher.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class AppFilter(val title: String) { ALL("All apps"), ONLY("Only the apps I add"), /** Only in files from version 1.1; turned into [ONLY] when read. */ EXCEPT("All except chosen apps") }

/** What it takes to end a focus early. */
enum class ExitLock(val title: String, val text: String) {
    NONE("No lock", "One tap ends it."), WAIT("Wait 30 seconds", "Gives you time to think again."), PHRASE("Type a sentence", "A little work before you can leave."),
    SCREEN_LOCK("Screen lock", "Asks for your fingerprint, face or PIN."), UNTIL_END("Until the time is up", "Cannot be ended early. Without an end time you wait 30 seconds instead."),
}
enum class Silence(val title: String) { OFF("Leave as it is"), PRIORITY("Priority only"), ALARMS("Alarms only") }

/** The longest and, for sleep, the shortest time a focus can be set for, in minutes. */
const val MAX_FOCUS = 8 * 60
const val MIN_SLEEP = 60

/** How the running time is drawn on the Focus page. */
@Serializable enum class TimerFace(val title: String) { RING("Ring"), DOTS("Dots"), DIAL("Dial"), DIGITS("Digits") }

/** Written during one night, on this phone only. [at] is when that sleep began. */
@Serializable data class NightNote(val at: Long, val text: String)

@Serializable
data class TimerPlan(val work: Int = 25, val rest: Int = 5, val rounds: Int = 4) {
    /** Together at most [MAX_FOCUS]: rounds that would go past it are left out. */
    fun sanitized(): TimerPlan { val w = work.coerceIn(1, 180); val r = rest.coerceIn(1, 60); return TimerPlan(w, r, rounds.coerceIn(1, 12).coerceAtMost((MAX_FOCUS + r) / (w + r))) }
    val totalMinutes get() = work * rounds + rest * (rounds - 1)
}

/** [days] are ISO weekdays, 1 for Monday. A window whose end is not after its start runs past midnight. */
@Serializable
data class FocusSchedule(val on: Boolean = false, val days: Set<Int> = setOf(1, 2, 3, 4, 5), val start: Int = 9 * 60, val end: Int = 17 * 60) {
    /** An end which is too near or too far is moved; the start is what the user meant. */
    fun sanitized(min: Int = 1): FocusSchedule { val a = start.coerceIn(0, 1439); val len = Math.floorMod(end.coerceIn(0, 1439) - a, 1440).let { if (it == 0) 1440 else it }; return copy(days = days.filter { it in 1..7 }.toSet(), start = a, end = (a + len.coerceIn(min, MAX_FOCUS)) % 1440) }
    private fun window(d: LocalDate, z: ZoneId): LongRange {
        fun at(day: LocalDate, m: Int) = day.atTime(m / 60, m % 60).atZone(z).toInstant().toEpochMilli()
        return at(d, start)..at(if (end > start) d else d.plusDays(1), end)
    }
    private fun day(now: Long, z: ZoneId) = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
    /** The window that contains [now], if any. Its end is exclusive. */
    fun current(now: Long, z: ZoneId): LongRange? = if (!on) null else listOf(day(now, z), day(now, z).minusDays(1)).filter { it.dayOfWeek.value in days }.map { window(it, z) }.firstOrNull { now >= it.first && now < it.last }
    fun nextStart(now: Long, z: ZoneId): Long? = if (!on) null else (0L..7L).map { day(now, z).plusDays(it) }.filter { it.dayOfWeek.value in days }.map { window(it, z).first }.firstOrNull { it > now }
}

@Serializable
data class FocusMode(
    val id: String, val name: String, val icon: String = "spark", val colour: Int = 0,
    /** Null keeps the usual wallpaper. */
    val wallpaper: String? = null,
    val filter: AppFilter = AppFilter.ALL, val categories: Set<AppCategory> = emptySet(),
    /** Exceptions to [categories]: an app in both is not chosen, an app in neither is not chosen either. */
    val apps: Set<String> = emptySet(),
    /** Uses its own pages and dock. The usual ones are kept as they are. */
    val ownHome: Boolean = false, val lockLayout: Boolean = false,
    val exit: ExitLock = ExitLock.NONE, val silence: Silence = Silence.OFF, val hideDots: Boolean = false, val openOnBreak: Boolean = false,
    /** Usual length; 0 asks when it is strict, and else runs until it is ended. Ignored with a [timer], which has its own length. */
    val minutes: Int = 0, val timer: TimerPlan? = null, val schedule: FocusSchedule = FocusSchedule(),
    /** Sleep, for example, is not focus time. */
    val counts: Boolean = true,
    /** Apps which were not added stay hidden and closed until the time is up: no extra minutes, no breaks, no early end. */
    val strict: Boolean = true,
) {
    fun chosen(app: String, category: AppCategory) = (category in categories) != (app in apps)
    fun allows(app: String, category: AppCategory) = when (filter) { AppFilter.ALL -> true; AppFilter.ONLY -> chosen(app, category); AppFilter.EXCEPT -> !chosen(app, category) }
    /** The same choice said the other way round, so that every focus is a list of what is allowed. */
    private fun allowList() = if (filter != AppFilter.EXCEPT) this else copy(filter = AppFilter.ONLY, categories = AppCategory.entries.toSet() - categories - if (apps.isEmpty()) setOf(AppCategory.OTHER) else emptySet())
    /** Nothing but the time, a note and the phone, on black. Its rules are fixed; only its length, days and silence can be chosen. */
    val sleep get() = id == SLEEP
    /** With a set length it can always be told when it is over. */
    val needsLength get() = strict && timer == null && minutes == 0
    private fun asSleep() = if (!sleep) this else copy(wallpaper = "preset:black", filter = AppFilter.ONLY, categories = emptySet(), apps = emptySet(), ownHome = false, lockLayout = true, openOnBreak = false, hideDots = true, timer = null, minutes = minutes.coerceAtLeast(MIN_SLEEP), counts = false, strict = true, schedule = schedule.sanitized(MIN_SLEEP))
    fun sanitized() = allowList().asSleep().tidy()
    private fun tidy() = copy(name = name.trim().take(24).ifEmpty { "Focus" }, minutes = (if (sleep) minutes.coerceAtLeast(MIN_SLEEP) else minutes).coerceIn(0, MAX_FOCUS), timer = timer?.sanitized(), schedule = schedule.sanitized(if (sleep) MIN_SLEEP else 1), wallpaper = wallpaper?.let(::currentWallpaper)?.takeIf { it == "system" || it.startsWith("preset:") || it == photo })
    val photo get() = "photo:$id"

    companion object {
        val presets = listOf(
            FocusMode("work", "Work", "work", 0, "preset:tide", AppFilter.ONLY, setOf(AppCategory.PRODUCTIVITY, AppCategory.FINANCE, AppCategory.TRAVEL, AppCategory.UTILITIES), lockLayout = true, silence = Silence.PRIORITY, hideDots = true, minutes = 60),
            FocusMode("study", "Study", "edit", 1, "preset:dunes", AppFilter.ONLY, setOf(AppCategory.PRODUCTIVITY, AppCategory.UTILITIES), lockLayout = true, silence = Silence.PRIORITY, hideDots = true, timer = TimerPlan()),
            FocusMode("personal", "Personal", "contact", 2, "preset:bloom", AppFilter.ONLY, AppCategory.entries.toSet() - AppCategory.PRODUCTIVITY - AppCategory.FINANCE, counts = false, strict = false),
            FocusMode("reading", "Reading", "file", 3, "preset:plain", AppFilter.ONLY, setOf(AppCategory.NEWS, AppCategory.AUDIO), ownHome = true, silence = Silence.PRIORITY, hideDots = true, minutes = 30),
            FocusMode("sleep", "Sleep", "moon", 4, "preset:black", AppFilter.ONLY, lockLayout = true, silence = Silence.PRIORITY, hideDots = true, minutes = 8 * 60, schedule = FocusSchedule(false, (1..7).toSet(), 23 * 60, 7 * 60), counts = false),
        )
        const val SLEEP = "sleep"
        val validId = Regex("[a-z0-9]{1,20}")
    }
}

@Serializable data class FocusSession(val mode: String, val startedAt: Long, val endsAt: Long? = null, val goal: String = "", val task: Long = 0, val withTimer: Boolean = false, val timed: Boolean = false)

/** A run of focus rounds and breaks. Everything is worked out from the clock, so it survives a closed app and a reboot. */
@Serializable
data class TimerRun(val plan: TimerPlan, val startedAt: Long, val pausedAt: Long? = null, val pausedMs: Long = 0, val skippedMs: Long = 0, val skippedWorkMs: Long = 0, /** The part which the user was last told about. */ val part: Int = 0) {
    data class At(val part: Int, val work: Boolean, val round: Int, val leftMs: Long, val lengthMs: Long, val workedMs: Long, val done: Boolean = false)
    fun at(now: Long): At {
        var left = ((pausedAt ?: now) - startedAt - pausedMs + skippedMs).coerceAtLeast(0); var worked = -skippedWorkMs; val parts = plan.rounds * 2 - 1
        for (i in 0 until parts) {
            val work = i % 2 == 0; val len = (if (work) plan.work else plan.rest) * MIN
            if (left < len) return At(i, work, i / 2 + 1, len - left, len, (worked + if (work) left else 0).coerceAtLeast(0))
            left -= len; if (work) worked += len
        }
        return At(parts, false, plan.rounds, 0, 1, worked.coerceAtLeast(0), true)
    }
    fun pause(now: Long) = if (pausedAt == null) copy(pausedAt = now) else this
    fun resume(now: Long) = if (pausedAt == null) this else copy(pausedAt = null, pausedMs = pausedMs + (now - pausedAt).coerceAtLeast(0))
    fun skip(now: Long) = at(now).let { copy(skippedMs = skippedMs + it.leftMs, skippedWorkMs = skippedWorkMs + if (it.work) it.leftMs else 0) }
}

/** Rules for one app, by package name. */
@Serializable
data class AppRule(val minutes: Int = 0, val pause: Boolean = false, val lock: Boolean = false, val strict: Boolean = false) {
    val empty get() = minutes == 0 && !pause && !lock
    fun sanitized() = copy(minutes = minutes.coerceIn(0, 1440))
}
@Serializable data class FocusRecord(val name: String, val start: Long, val minutes: Int, val rounds: Int = 0)

@Serializable
data class FocusState(
    val modes: List<FocusMode> = FocusMode.presets, val session: FocusSession? = null, val timer: TimerRun? = null, val plan: TimerPlan = TimerPlan(),
    val rules: Map<String, AppRule> = emptyMap(), /** Extra time which was granted, by package, until when. */ val passes: Map<String, Long> = emptyMap(),
    /** Schedules that were ended early stay off until their window is over. */ val skipUntil: Map<String, Long> = emptyMap(),
    val history: List<FocusRecord> = emptyList(), val note: String = "", /** The Do Not Disturb level set by a focus, and the one before it. */ val silenced: Int = 0, val silencedBefore: Int = 0,
    val face: TimerFace = TimerFace.RING, /** Never leaves the launcher: it is not in a backup either. */ val nights: List<NightNote> = emptyList(),
    /** When a focus was ended early with one of the [FocusEngine.TOKENS] of the month. */ val tokensUsed: List<Long> = emptyList(), val version: Int = 1,
) {
    /** What a file from version 1.1 needs: the new Sleep, in which the phone may ring. */
    private fun upgraded() = if (version >= 2) this else copy(version = 2, modes = modes.map { if (it.sleep) it.copy(minutes = if (it.minutes == 0) MAX_FOCUS else it.minutes, silence = Silence.PRIORITY) else it }.let { l -> if (l.any { it.sleep }) l else l + FocusMode.presets.first { it.sleep } })
    val sleeping get() = session?.mode == FocusMode.SLEEP
    val mode get() = session?.let { s -> modes.firstOrNull { it.id == s.mode } }
    /** The focus which hides and blocks apps now; none during a break which allows them. */
    val limiting get() = mode?.takeIf { !(!it.strict && it.openOnBreak && timer?.let { t -> t.part % 2 == 1 } == true) }
    /** Settings that would weaken a locked focus cannot be changed while it runs. */
    val guarded get() = mode?.let { it.strict || it.exit != ExitLock.NONE } == true
    fun sanitized(): FocusState = upgraded().tidy()
    private fun tidy() = copy(nights = nights.map { it.copy(text = it.text.take(5000)) }.takeLast(400), tokensUsed = tokensUsed.takeLast(20), modes = modes.filter { FocusMode.validId.matches(it.id) }.distinctBy { it.id }.map { it.sanitized() }, plan = plan.sanitized(), rules = rules.mapValues { it.value.sanitized() }.filterValues { !it.empty },
        timer = timer?.let { it.copy(plan = it.plan.sanitized()) }, history = history.takeLast(500), note = note.take(20_000))
}

private const val MIN = 60_000L

/** Why an app does not open right away. */
sealed interface Gate {
    data class Focus(val mode: FocusMode) : Gate
    data class Limit(val rule: AppRule, val usedMinutes: Int) : Gate
    data object Lock : Gate
    data object Pause : Gate
}

sealed interface FocusEvent {
    data class Started(val mode: FocusMode) : FocusEvent
    data class Ended(val mode: FocusMode) : FocusEvent
    data class Part(val work: Boolean, val round: Int, val of: Int) : FocusEvent
    data object TimerDone : FocusEvent
}

/** All focus decisions, without Android and without a clock of its own. */
object FocusEngine {
    fun start(s: FocusState, id: String, now: Long, minutes: Int? = null, plan: TimerPlan? = null, goal: String = "", task: Long = 0): FocusState {
        val m = s.modes.firstOrNull { it.id == id } ?: return s
        val base = if (s.session != null) stop(s, now) else s
        // Asked for by length: a plain stretch of time replaces the mode's own rounds.
        val run = if (minutes != null || m.sleep) null else (plan ?: m.timer)?.sanitized()
        val len = (minutes ?: m.minutes).let { if (m.sleep) it.coerceAtLeast(MIN_SLEEP) else if (it <= 0 && m.strict) 60 else it }.coerceAtMost(MAX_FOCUS)
        return base.copy(session = FocusSession(id, now, if (run == null && len > 0) now + len * MIN else null, goal.trim().take(120), task, run != null, run != null),
            timer = run?.let { TimerRun(it, now) } ?: base.timer, skipUntil = base.skipUntil - id)
    }

    fun stop(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()): FocusState {
        val x = s.session ?: return s; val m = s.mode; val t = if (x.withTimer) stopTimer(s, now) else s
        val window = m?.schedule?.current(now, zone)
        val spent = ((minOf(now, x.endsAt ?: now) - x.startedAt) / MIN).toInt()
        return t.copy(session = null, skipUntil = if (window != null) t.skipUntil + (m.id to window.last) else t.skipUntil,
            history = if (m?.counts == true && !x.timed && spent > 0) (t.history + FocusRecord(m.name, x.startedAt, spent)).takeLast(500) else t.history)
    }

    fun startTimer(s: FocusState, plan: TimerPlan, now: Long): FocusState = plan.sanitized().let { p -> stopTimer(s, now).copy(timer = TimerRun(p, now), plan = p, /* A focus without an end of its own ends with its timer. */ session = s.session?.let { it.copy(timed = true, withTimer = it.endsAt == null) }) }
    fun stopTimer(s: FocusState, now: Long): FocusState {
        val t = s.timer ?: return s; val a = t.at(now); val min = (a.workedMs / MIN).toInt()
        return s.copy(timer = null, history = if (min > 0) (s.history + FocusRecord(s.mode?.name ?: "Timer", t.startedAt, min, if (a.done) t.plan.rounds else a.round - if (a.work) 1 else 0)).takeLast(500) else s.history)
    }

    /** Catches up with the clock: moves the timer on, ends what is over and starts what is scheduled. */
    fun tick(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<FocusState, List<FocusEvent>> {
        var r = s; val out = ArrayList<FocusEvent>()
        if (r.session != null && r.mode == null) r = r.copy(session = null)
        r.timer?.let { t -> val a = t.at(now)
            if (a.done) { val both = r.session?.withTimer == true; val m = r.mode; r = if (both) stop(r, now, zone) else stopTimer(r, now); out += FocusEvent.TimerDone; if (both && m != null) out += FocusEvent.Ended(m) }
            else if (a.part != t.part) { r = r.copy(timer = t.copy(part = a.part)); out += FocusEvent.Part(a.work, a.round, t.plan.rounds) } }
        r.session?.endsAt?.let { if (it <= now) { val m = r.mode; r = stop(r, now, zone); if (m != null) out += FocusEvent.Ended(m) } }
        if (r.session == null) r.modes.firstNotNullOfOrNull { m -> m.schedule.current(now, zone)?.takeIf { (r.skipUntil[m.id] ?: 0) < it.last }?.let { m to it } }?.let { (m, w) -> r = r.copy(session = FocusSession(m.id, now, minOf(w.last, now + MAX_FOCUS * MIN))); out += FocusEvent.Started(m) }
        val passes = r.passes.filterValues { it > now }; val skips = r.skipUntil.filterValues { it > now }
        if (passes.size != r.passes.size || skips.size != r.skipUntil.size) r = r.copy(passes = passes, skipUntil = skips)
        return r to out
    }

    fun nextWake(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? = (listOfNotNull(s.timer?.takeIf { it.pausedAt == null }?.let { now + it.at(now).leftMs }, s.session?.endsAt) + s.modes.mapNotNull { it.schedule.nextStart(now, zone) }).filter { it > now }.minOrNull()

    /** [usedMs] is today's screen time of the app, or null when it is unknown; then its daily limit cannot apply. */
    fun gate(s: FocusState, app: String, category: AppCategory, now: Long, usedMs: Long?, unlocked: Boolean = false): Gate? {
        val pkg = app.substringBefore('/'); val rule = s.rules[pkg]
        val late = (s.passes[pkg] ?: 0) <= now
        s.limiting?.let { if ((late || it.strict) && !it.allows(app, category)) return Gate.Focus(it) }
        if (late) {
            if (rule != null && rule.minutes > 0 && usedMs != null && usedMs >= rule.minutes * MIN) return Gate.Limit(rule, (usedMs / MIN).toInt())
        }
        if (rule?.lock == true && !unlocked) return Gate.Lock
        return if (rule?.pause == true && (s.passes[pkg] ?: 0) <= now) Gate.Pause else null
    }
    /** Seconds to wait before an app opens anyway; null when it stays closed. */
    fun patience(g: Gate): Int? = when (g) {
        is Gate.Focus -> if (g.mode.strict) null else when (g.mode.exit) { ExitLock.NONE -> 10; ExitLock.WAIT -> 30; else -> null }
        is Gate.Limit -> if (g.rule.strict) null else 15
        Gate.Lock -> 0; Gate.Pause -> 8
    }
    /** How [m] can be ended now. "Until the time is up" needs a time, or it could lock someone in for good. */
    fun exitLock(s: FocusState): ExitLock { val m = s.mode ?: return ExitLock.NONE; val want = if (m.strict) ExitLock.UNTIL_END else m.exit; return if (want == ExitLock.UNTIL_END && s.session?.endsAt == null && s.session?.withTimer != true) ExitLock.WAIT else want }
    /** When the running focus ends by itself, if it does. While its timer is paused this moves on with the clock. */
    fun endsAt(s: FocusState, now: Long): Long? = s.session?.endsAt ?: s.timer?.takeIf { s.session?.withTimer == true }?.let { t ->
        val a = t.at(now); now + a.leftMs + (a.part + 1 until t.plan.rounds * 2 - 1).sumOf { (if (it % 2 == 0) t.plan.work else t.plan.rest) * MIN }
    }
    const val TOKENS = 3
    /** How often a locked focus can still be ended early in this month. */
    fun tokensLeft(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val month = { t: Long -> java.time.YearMonth.from(Instant.ofEpochMilli(t).atZone(zone)) }
        return (TOKENS - s.tokensUsed.count { month(it) == month(now) }).coerceAtLeast(0)
    }
    fun useToken(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()) = if (s.session == null || tokensLeft(s, now, zone) == 0) s else stop(s, now, zone).let { it.copy(tokensUsed = it.tokensUsed + now) }
    /** Keeps what was written this night; an emptied note goes. */
    fun night(s: FocusState, at: Long, text: String) = s.copy(nights = (s.nights.filter { it.at != at } + if (text.isBlank()) emptyList() else listOf(NightNote(at, text))).sortedBy { it.at })
    /** Skipping work would be a way out of a locked focus. Skipping a break is not. */
    fun canSkip(s: FocusState, now: Long) = s.timer != null && !(s.guarded && s.timer.at(now).work)
}

object FocusStats {
    /** Focus minutes for the seven days up to [today], oldest first. */
    fun week(h: List<FocusRecord>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, Int>> { val by = byDay(h, zone); return (6L downTo 0L).map { today.minusDays(it) }.map { it to (by[it] ?: 0) } }
    /** Days in a row with focus time. Today only adds to it, so a morning does not break a streak. */
    fun streak(h: List<FocusRecord>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int { val by = byDay(h, zone); var d = if ((by[today] ?: 0) > 0) today else today.minusDays(1); var n = 0; while ((by[d] ?: 0) > 0) { n++; d = d.minusDays(1) }; return n }
    private fun byDay(h: List<FocusRecord>, zone: ZoneId) = h.groupBy { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDate() }.mapValues { e -> e.value.sumOf { it.minutes } }
    fun duration(min: Int) = when { min < 60 -> "$min min"; min % 60 == 0 -> "${min / 60} h"; else -> "${min / 60} h ${min % 60} min" }
    fun clock(ms: Long): String { val s = (ms + 999) / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
}
