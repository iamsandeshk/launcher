package com.uxlancher.launcher.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class AppFilter(val title: String) { ALL("All apps"), ONLY("Only chosen apps"), EXCEPT("All except chosen apps") }

/** What it takes to end a focus early. */
enum class ExitLock(val title: String, val text: String) {
    NONE("No lock", "One tap ends it."), WAIT("Wait 30 seconds", "Gives you time to think again."), PHRASE("Type a sentence", "A little work before you can leave."),
    SCREEN_LOCK("Screen lock", "Asks for your fingerprint, face or PIN."), UNTIL_END("Until the time is up", "Cannot be ended early. Without an end time you wait 30 seconds instead."),
}
enum class Silence(val title: String) { OFF("Leave as it is"), PRIORITY("Priority only"), ALARMS("Alarms only") }

@Serializable
data class TimerPlan(val work: Int = 25, val rest: Int = 5, val rounds: Int = 4) {
    fun sanitized() = TimerPlan(work.coerceIn(1, 180), rest.coerceIn(1, 60), rounds.coerceIn(1, 12))
    val totalMinutes get() = work * rounds + rest * (rounds - 1)
}

/** [days] are ISO weekdays, 1 for Monday. A window whose end is not after its start runs past midnight. */
@Serializable
data class FocusSchedule(val on: Boolean = false, val days: Set<Int> = setOf(1, 2, 3, 4, 5), val start: Int = 9 * 60, val end: Int = 17 * 60) {
    fun sanitized() = copy(days = days.filter { it in 1..7 }.toSet(), start = start.coerceIn(0, 1439), end = end.coerceIn(0, 1439))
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
    /** Usual length; 0 runs until it is ended. Ignored with a [timer], which has its own length. */
    val minutes: Int = 0, val timer: TimerPlan? = null, val schedule: FocusSchedule = FocusSchedule(),
    /** Sleep, for example, is not focus time. */
    val counts: Boolean = true,
) {
    fun chosen(app: String, category: AppCategory) = (category in categories) != (app in apps)
    fun allows(app: String, category: AppCategory) = when (filter) { AppFilter.ALL -> true; AppFilter.ONLY -> chosen(app, category); AppFilter.EXCEPT -> !chosen(app, category) }
    fun sanitized() = copy(name = name.trim().take(24).ifEmpty { "Focus" }, minutes = minutes.coerceIn(0, 24 * 60), timer = timer?.sanitized(), schedule = schedule.sanitized(), wallpaper = wallpaper?.takeIf { it == "system" || it.startsWith("preset:") || it == photo })
    val photo get() = "photo:$id"

    companion object {
        private val quiet = setOf(AppCategory.SOCIAL, AppCategory.GAMES, AppCategory.ENTERTAINMENT, AppCategory.SHOPPING)
        val presets = listOf(
            FocusMode("work", "Work", "work", 0, "preset:tide", AppFilter.EXCEPT, quiet, lockLayout = true, silence = Silence.PRIORITY, hideDots = true),
            FocusMode("study", "Study", "edit", 1, "preset:dunes", AppFilter.EXCEPT, quiet + AppCategory.NEWS, lockLayout = true, exit = ExitLock.WAIT, silence = Silence.PRIORITY, hideDots = true, openOnBreak = true, timer = TimerPlan()),
            FocusMode("personal", "Personal", "contact", 2, "preset:bloom", AppFilter.EXCEPT, setOf(AppCategory.PRODUCTIVITY, AppCategory.FINANCE), counts = false),
            FocusMode("reading", "Reading", "file", 3, "preset:plain", AppFilter.ONLY, setOf(AppCategory.NEWS, AppCategory.AUDIO), ownHome = true, silence = Silence.PRIORITY, hideDots = true, minutes = 30),
            FocusMode("sleep", "Sleep", "moon", 4, "preset:midnight", AppFilter.ONLY, setOf(AppCategory.AUDIO, AppCategory.HEALTH, AppCategory.UTILITIES), ownHome = true, lockLayout = true, exit = ExitLock.WAIT, silence = Silence.ALARMS, hideDots = true, schedule = FocusSchedule(false, (1..7).toSet(), 22 * 60 + 30, 7 * 60), counts = false),
        )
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
) {
    val mode get() = session?.let { s -> modes.firstOrNull { it.id == s.mode } }
    /** The focus which hides and blocks apps now; none during a break which allows them. */
    val limiting get() = mode?.takeIf { !(it.openOnBreak && timer?.let { t -> t.part % 2 == 1 } == true) }
    /** Settings that would weaken a locked focus cannot be changed while it runs. */
    val guarded get() = mode?.let { it.exit != ExitLock.NONE } == true
    fun sanitized() = copy(modes = modes.filter { FocusMode.validId.matches(it.id) }.distinctBy { it.id }.map { it.sanitized() }, plan = plan.sanitized(), rules = rules.mapValues { it.value.sanitized() }.filterValues { !it.empty },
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
        val run = if (minutes != null) null else (plan ?: m.timer)?.sanitized(); val len = minutes ?: m.minutes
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

    fun startTimer(s: FocusState, plan: TimerPlan, now: Long): FocusState = plan.sanitized().let { p -> stopTimer(s, now).copy(timer = TimerRun(p, now), plan = p, session = s.session?.copy(timed = true, withTimer = false)) }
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
        if (r.session == null) r.modes.firstNotNullOfOrNull { m -> m.schedule.current(now, zone)?.takeIf { (r.skipUntil[m.id] ?: 0) < it.last }?.let { m to it } }?.let { (m, w) -> r = r.copy(session = FocusSession(m.id, now, w.last)); out += FocusEvent.Started(m) }
        val passes = r.passes.filterValues { it > now }; val skips = r.skipUntil.filterValues { it > now }
        if (passes.size != r.passes.size || skips.size != r.skipUntil.size) r = r.copy(passes = passes, skipUntil = skips)
        return r to out
    }

    fun nextWake(s: FocusState, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? = (listOfNotNull(s.timer?.takeIf { it.pausedAt == null }?.let { now + it.at(now).leftMs }, s.session?.endsAt) + s.modes.mapNotNull { it.schedule.nextStart(now, zone) }).filter { it > now }.minOrNull()

    /** [usedMs] is today's screen time of the app, or null when it is unknown; then its daily limit cannot apply. */
    fun gate(s: FocusState, app: String, category: AppCategory, now: Long, usedMs: Long?, unlocked: Boolean = false): Gate? {
        val pkg = app.substringBefore('/'); val rule = s.rules[pkg]
        if ((s.passes[pkg] ?: 0) <= now) {
            s.limiting?.let { if (!it.allows(app, category)) return Gate.Focus(it) }
            if (rule != null && rule.minutes > 0 && usedMs != null && usedMs >= rule.minutes * MIN) return Gate.Limit(rule, (usedMs / MIN).toInt())
        }
        if (rule?.lock == true && !unlocked) return Gate.Lock
        return if (rule?.pause == true && (s.passes[pkg] ?: 0) <= now) Gate.Pause else null
    }
    /** Seconds to wait before an app opens anyway; null when it stays closed. */
    fun patience(g: Gate): Int? = when (g) {
        is Gate.Focus -> when (g.mode.exit) { ExitLock.NONE -> 10; ExitLock.WAIT -> 30; else -> null }
        is Gate.Limit -> if (g.rule.strict) null else 15
        Gate.Lock -> 0; Gate.Pause -> 8
    }
    /** How [m] can be ended now. "Until the time is up" needs a time, or it could lock someone in for good. */
    fun exitLock(s: FocusState): ExitLock { val m = s.mode ?: return ExitLock.NONE; return if (m.exit == ExitLock.UNTIL_END && s.session?.endsAt == null && s.session?.withTimer != true) ExitLock.WAIT else m.exit }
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
