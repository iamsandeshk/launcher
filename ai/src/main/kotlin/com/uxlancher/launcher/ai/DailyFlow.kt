package com.uxlancher.launcher.ai

import com.uxlancher.launcher.core.LauncherSettings
import com.uxlancher.launcher.core.TaskEntity
import com.uxlancher.launcher.core.TaskState
import com.uxlancher.launcher.core.Weather
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class Event(val id: Long, val title: String, val start: Long, val end: Long, val allDay: Boolean, val location: String = "", val calendar: String = "", val color: Int = 0)

/** Which steps the user has already finished today. Resets by itself on a new date. */
@Serializable data class FlowProgress(val day: String = "", val step: Int = 0, val evening: Boolean = false)

sealed interface FlowCard {
    data class Greeting(val text: String, val tasks: Int, val events: Int) : FlowCard
    data class WeatherStep(val weather: Weather) : FlowCard
    data class Agenda(val events: List<Event>) : FlowCard
    data class Task(val task: TaskEntity, val position: Int, val total: Int) : FlowCard
    data class Evening(val done: List<TaskEntity>, val open: List<TaskEntity>) : FlowCard
}

/** Decides the one card to show now. Pure, so the whole day can be tested. */
object DailyFlow {
    const val STEP_GREETING = 0; const val STEP_WEATHER = 1; const val STEP_AGENDA = 2; const val STEP_TASKS = 3

    fun current(p: FlowProgress, today: LocalDate) = if (p.day == today.toString()) p else FlowProgress(today.toString())
    private fun millis(d: LocalDateTime, z: ZoneId) = d.atZone(z).toInstant().toEpochMilli()

    fun dueToday(tasks: List<TaskEntity>, now: LocalDateTime, zone: ZoneId): List<TaskEntity> {
        val endOfDay = millis(now.toLocalDate().plusDays(1).atStartOfDay(), zone); val ms = millis(now, zone)
        return tasks.filter { it.state == TaskState.OPEN && (it.dueAt ?: 0) < endOfDay && it.snoozedUntil <= ms }.sortedWith(compareBy({ it.dueAt ?: Long.MAX_VALUE }, { it.id }))
    }

    fun card(now: LocalDateTime, s: LauncherSettings, progress: FlowProgress, tasks: List<TaskEntity>, weather: Weather?, events: List<Event>, zone: ZoneId = ZoneId.systemDefault()): FlowCard? {
        if (!s.dailyFlow || s.isQuiet(now.hour) || now.hour < s.morningHour) return null
        val p = current(progress, now.toLocalDate())
        val due = dueToday(tasks, now, zone)
        val dayStart = millis(now.toLocalDate().atStartOfDay(), zone); val dayEnd = millis(now.toLocalDate().plusDays(1).atStartOfDay(), zone)
        val finished = tasks.filter { it.state == TaskState.DONE && (it.finishedAt ?: 0) in dayStart until dayEnd }
        if (now.hour >= s.eveningHour) {
            val open = tasks.filter { it.state == TaskState.OPEN && (it.dueAt ?: 0) < dayEnd && it.snoozedUntil < dayEnd }
            return if (p.evening || finished.isEmpty() && open.isEmpty()) null else FlowCard.Evening(finished, open)
        }
        val today = events.filter { it.end > millis(now, zone) && it.start < dayEnd }
        // Morning steps are for the morning; opening the phone at 3 pm should not say good morning.
        if (now.hour < 12) {
            if (p.step <= STEP_GREETING) return FlowCard.Greeting("Good morning" + if (s.userName.isBlank()) "" else ", ${s.userName}", due.size, today.size)
            if (p.step <= STEP_WEATHER && weather != null) return FlowCard.WeatherStep(weather)
            if (p.step <= STEP_AGENDA && today.isNotEmpty()) return FlowCard.Agenda(today)
        }
        if (due.isEmpty()) return null
        val handled = tasks.count { it.state != TaskState.OPEN && (it.finishedAt ?: 0) in dayStart until dayEnd }
        return FlowCard.Task(due.first(), handled + 1, handled + due.size)
    }

    fun advance(p: FlowProgress, card: FlowCard, today: LocalDate): FlowProgress = current(p, today).let {
        when (card) { is FlowCard.Greeting -> it.copy(step = STEP_WEATHER); is FlowCard.WeatherStep -> it.copy(step = STEP_AGENDA); is FlowCard.Agenda -> it.copy(step = STEP_TASKS); is FlowCard.Evening -> it.copy(evening = true); is FlowCard.Task -> it }
    }

    /** "Later" means two hours from now, but never past the evening review or into quiet hours: then it is tomorrow morning. */
    fun later(now: LocalDateTime, s: LauncherSettings, zone: ZoneId = ZoneId.systemDefault()): Long {
        val soon = now.plusHours(2)
        val ok = soon.toLocalDate() == now.toLocalDate() && soon.hour < s.eveningHour && !s.isQuiet(soon.hour)
        return millis(if (ok) soon else now.toLocalDate().plusDays(1).atTime(LocalTime.of(s.morningHour, 0)), zone)
    }
    fun greeting(hour: Int) = when (hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening" }
}
