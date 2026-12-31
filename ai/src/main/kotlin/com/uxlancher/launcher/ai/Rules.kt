package com.uxlancher.launcher.ai

import com.uxlancher.launcher.core.DrawerLayout
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Finds dates and times in English text. */
object TimeText {
    data class Found(val at: LocalDateTime, val rest: String, val hasTime: Boolean, val hasDate: Boolean)

    private const val DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"
    private const val MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val rel = Regex("\\bin (?:(an?|half an|\\d{1,3}) )(minutes?|mins?|hours?|hrs?|days?|weeks?)\\b", RegexOption.IGNORE_CASE)
    private val clock = Regex("(?:\\b(?:at|by|around) )?\\b(?:(\\d{1,2}):([0-5]\\d)(?!\\d)\\s*([ap]\\.?m\\b\\.?)?|(\\d{1,2})\\s*([ap]\\.?m\\b\\.?))", RegexOption.IGNORE_CASE)
    private val dotted = Regex("\\b(\\d{1,2})\\.([0-5]\\d)(?=\\s*[ap]\\.?m\\b)", RegexOption.IGNORE_CASE)
    private val bare = Regex("\\bat (\\d{1,2})(?: o'?clock)?\\b(?![:./\\d])", RegexOption.IGNORE_CASE)
    private val named = Regex("\\b(?:at |in the |this )?(noon|midday|midnight|morning|afternoon|evening|tonight)\\b", RegexOption.IGNORE_CASE)
    private val day = Regex("\\b(?:on )?(?:(day after tomorrow|tomorrow|today)|(?:(next|this) )?($DAYS)|next week)\\b", RegexOption.IGNORE_CASE)
    private val iso = Regex("\\b(?:on )?(20\\d\\d)-(\\d{1,2})-(\\d{1,2})\\b")
    private val md = Regex("\\b(?:on )?(?:($MONTHS)\\.? (\\d{1,2})(?:st|nd|rd|th)?|(\\d{1,2})(?:st|nd|rd|th)? (?:of )?($MONTHS))(?:,? (20\\d\\d))?\\b", RegexOption.IGNORE_CASE)

    fun duration(s: String): Int? {
        var total = 0.0; var hit = false
        val t = s.lowercase(Locale.ROOT).replace("half an hour", "30 minutes").replace("an hour and a half", "90 minutes").replace(Regex("\\ban? (?=hour|minute|second)"), "1 ").replace(Regex("(\\d+) and a half hours?")) { "${it.groupValues[1].toInt() * 60 + 30} minutes" }
        for (m in Regex("(\\d+(?:\\.\\d+)?)\\s*-?\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b").findAll(t)) { hit = true; total += m.groupValues[1].toDouble() * when (m.groupValues[2][0]) { 'h' -> 3600; 'm' -> 60; else -> 1 } }
        return total.toInt().takeIf { hit && it in 1..86_400 }
    }

    fun find(text: String, now: LocalDateTime): Found? {
        // "7.30 pm" is a time; a plain "3.14" is a number.
        var rest = text.replace(dotted, "$1:$2")
        fun cut(r: IntRange) { rest = rest.removeRange(r) }
        rel.find(rest)?.let { m ->
            val n = when (m.groupValues[1].lowercase()) { "a", "an" -> 1L; "half an" -> 0L; else -> m.groupValues[1].toLong() }
            val at = when (m.groupValues[2].lowercase().take(1)) { "m" -> now.plusMinutes(n); "h" -> if (n == 0L) now.plusMinutes(30) else now.plusHours(n); "d" -> now.plusDays(n); else -> now.plusWeeks(n) }
            cut(m.range); return Found(at.withSecond(0).withNano(0), tidy(rest), true, m.groupValues[2].lowercase()[0] in "dw")
        }
        var date: LocalDate? = null; var time: LocalTime? = null; var pmHint = false
        iso.find(rest)?.let { m -> runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()?.let { date = it; cut(m.range) } }
        if (date == null) md.find(rest)?.let { m ->
            val mo = (m.groupValues[1] + m.groupValues[4]).lowercase().take(3); val d = (m.groupValues[2] + m.groupValues[3]).toInt()
            val month = java.time.Month.entries.first { it.name.lowercase().startsWith(mo) }
            runCatching { val y = m.groupValues[5].toIntOrNull(); LocalDate.of(y ?: now.year, month, d).let { if (y == null && it < now.toLocalDate()) it.plusYears(1) else it } }.getOrNull()?.let { date = it; cut(m.range) }
        }
        if (date == null) day.find(rest)?.let { m ->
            val today = now.toLocalDate(); val w = m.groupValues[1].lowercase()
            date = when { w == "today" -> today; w == "tomorrow" -> today.plusDays(1); w.isNotEmpty() -> today.plusDays(2)
                m.groupValues[3].isNotEmpty() -> today.with(TemporalAdjusters.next(DayOfWeek.valueOf(m.groupValues[3].uppercase()))); else -> today.plusWeeks(1) }
            cut(m.range)
        }
        clock.find(rest)?.let { m ->
            val h = (m.groupValues[1] + m.groupValues[4]).toInt(); val mi = m.groupValues[2].toIntOrNull() ?: 0; val ap = (m.groupValues[3] + m.groupValues[5]).lowercase()
            val hour = if (ap.isEmpty()) h else if (h !in 1..12) -1 else h % 12 + if (ap[0] == 'p') 12 else 0
            if (hour in 0..23) { time = LocalTime.of(hour, mi); cut(m.range) }
        }
        named.find(rest)?.let { m ->
            val w = m.groupValues[1].lowercase()
            if (time == null) time = when (w) { "noon", "midday" -> LocalTime.NOON; "midnight" -> LocalTime.MIDNIGHT; "morning" -> LocalTime.of(9, 0); "afternoon" -> LocalTime.of(15, 0); "evening" -> LocalTime.of(19, 0); else -> LocalTime.of(20, 0) }.also { pmHint = w in setOf("afternoon", "evening", "tonight") }
            else if (w in setOf("afternoon", "evening", "tonight") && time!!.hour in 1..11) time = time!!.plusHours(12)
            if (date == null && w == "midnight") date = now.toLocalDate().plusDays(1)
            if (date == null && w in setOf("tonight", "evening", "afternoon")) date = now.toLocalDate()
            cut(m.range)
        }
        bare.find(rest)?.let { m ->
            val h = m.groupValues[1].toInt()
            if ((time == null || pmHint) && h in 0..23) {
                // "at 5" with no am or pm: pick the next one that is still to come, and favour daytime.
                time = LocalTime.of(when { h >= 12 || h == 0 -> h; pmHint || h < 7 -> h + 12; date == null && LocalTime.of(h, 0) <= now.toLocalTime() -> h + 12; else -> h }, 0); cut(m.range)
            }
        }
        if (date == null && time == null) return null
        val t = time ?: LocalTime.of(9, 0)
        var at = (date ?: now.toLocalDate()).atTime(t)
        if (date == null && at <= now) at = at.plusDays(1)
        return Found(at, tidy(rest), time != null, date != null)
    }
    private fun tidy(s: String) = s.replace(Regex("\\s+"), " ").replace(Regex("\\b(?:at|on|by|for)$", RegexOption.IGNORE_CASE), "").trim(' ', ',', '.')
}

/** Works on every phone with no model. Also the safety net when a model is missing, slow or wrong. */
object RuleParser {
    private fun rx(p: String) = Regex("^(?:please |hey |can you |could you |i want to |i need to )*$p[.!?]?$", RegexOption.IGNORE_CASE)
    private val timer = rx("(?:set |start )?(?:a |an )?(?:(.+?) timer|timer (?:for |of )?(.+?))(?: (?:for|called|named) (.+?))?")
    private val alarm = rx("(?:(?:set |create )?(?:an? )?alarm|wake me(?: up)?) ?(.+?)")
    private val remind = rx("(?:remind me|set a reminder|add a reminder|reminder)(?: to| about| that| for)? (.+?)")
    private val task = rx("(?:add|create|new)(?: a)?(?: new)? (?:task|to-?do)(?: to)?:? (.+?)")
    private val event = rx("(?:(?:add|create|schedule|new|make|put|set up|book)(?: an?| a new)? (?:calendar )?(?:event|meeting|appointment)|schedule|add to (?:my )?calendar):? (.+?)")
    private val call = rx("(?:call|phone|ring|dial) (.+?)")
    private val email = rx("(?:(?:send|write|compose) an? )?e-?mail(?: to)? (.+?)(?: (?:about|with subject|saying) (.+?))?")
    private val nav = rx("(?:navigate to|directions to|take me to|get me to|how do i get to|drive to|walk to) (.+?)")
    private val map = rx("(?:show (?:me )?|find )?(?:(.+?) on (?:the |a )?map|(?:map of|where is|where's) (.+?))")
    private val open = rx("(?:open|launch|start|run) (?:the )?(.+?)(?: app)?")
    private val layout = rx("(?:switch to|change to|use|show|toggle|turn on)(?: the)? (.+?)(?: (?:layout|view|drawer|mode))?")
    private val web = rx("(?:google|search the web for|web search|look up) (.+?)")
    private val search = rx("(?:search|find|look)(?: for)? (.+?)")
    private val endFocus = rx("(?:stop|end|finish|turn off|cancel|leave)(?: the| my)? (?:.+ )?focus(?: mode| timer)?")
    private val focusFor = rx("(?:(start|begin|set) )?(?:a |an |the |my )?(?:(.+?) )?focus(?: mode| timer| session)?(?: for (.+?))?")
    private val focusOn = rx("(?:turn on|switch to|enter|go into)(?: the| my)? (.+?) focus(?: mode)?(?: for (.+?))?")
    private val note = rx("(?:note|note down|take a note|make a note|write down)(?: that|:)? (.+?)")
    private val layouts = mapOf("bubble" to DrawerLayout.BUBBLES, "cloud" to DrawerLayout.BUBBLES, "library" to DrawerLayout.APP_LIBRARY, "a-z" to DrawerLayout.A_Z, "alphabet" to DrawerLayout.A_Z, "list" to DrawerLayout.A_Z,
        "paged" to DrawerLayout.PAGED, "pages" to DrawerLayout.PAGED, "vertical" to DrawerLayout.VERTICAL, "grid" to DrawerLayout.VERTICAL, "home screen only" to DrawerLayout.HOME_ONLY, "home only" to DrawerLayout.HOME_ONLY)

    fun parse(raw: String, now: LocalDateTime): AssistantAction? {
        val s = raw.trim().replace('’', '\'')
        if (s.isEmpty() || s.length > 500) return null
        fun g(r: Regex) = r.matchEntire(s)?.groupValues
        g(timer)?.let { m -> val spec = m[1].ifEmpty { m[2] }; TimeText.duration(spec)?.let { return AssistantAction.Timer(it, m[3]) } ?: TimeText.duration(m[3])?.let { return AssistantAction.Timer(it, m[1].ifEmpty { m[2] }) } }
        g(alarm)?.let { m ->
            val spec = m[1].replace(Regex("^(?:for|at) "), "at ")
            val f = TimeText.find(if (spec.first().isDigit()) "at $spec" else spec, now)
            // "wake me at 6" means the morning.
            if (f != null && f.hasTime) { val b = Regex("^(?:at )?(\\d{1,2})$").find(spec)?.groupValues?.get(1)?.toInt(); return AssistantAction.Alarm(if (b != null && b in 1..11) LocalTime.of(b, 0) else f.at.toLocalTime(), f.rest.removePrefix("for ").trim()) }
        }
        if (g(endFocus) != null) return AssistantAction.Focus("", stop = true)
        (g(focusOn)?.let { listOf("on", it[1], it[2]) } ?: g(focusFor)?.drop(1))?.let { (verb, first, second) ->
            // "a 25 minute focus": the length may come first. "Ford Focus" has neither a verb nor a length, so it is a search.
            val len = TimeText.duration(second) ?: TimeText.duration(first); val name = if (TimeText.duration(first) != null) "" else first
            if (len != null || second.isEmpty() && (verb.isNotEmpty() || first.isEmpty())) return AssistantAction.Focus(name, len?.let { (it / 60).coerceIn(1, 1440) })
        }
        g(note)?.let { return AssistantAction.Note(it[1].replaceFirstChar(Char::uppercase)) }
        (g(remind) ?: g(task))?.let { m -> val f = TimeText.find(m[1], now); val title = (f?.rest ?: m[1]).removePrefix("to ").removePrefix("about ").trim(); if (title.isNotEmpty()) return AssistantAction.Reminder(title.replaceFirstChar(Char::uppercase), f?.at) }
        g(event)?.let { m -> TimeText.find(m[1], now)?.let { f ->
            val len = Regex(" for (.+)$").find(f.rest)?.let { d -> TimeText.duration(d.groupValues[1])?.let { it / 60 to f.rest.removeRange(d.range) } }
            val body = len?.second ?: f.rest
            val place = Regex("^(.+?) (?:at|in) ([A-Z].*)$").find(body)
            val title = (place?.groupValues?.get(1) ?: body).removePrefix("called ").removePrefix("for ").trim()
            return AssistantAction.CalendarEvent(title.ifEmpty { "Event" }.replaceFirstChar(Char::uppercase), f.at, (len?.first ?: 60).coerceIn(5, 1440), place?.groupValues?.get(2).orEmpty())
        } }
        g(call)?.let { return AssistantAction.Call(it[1]) }
        g(email)?.let { return AssistantAction.Email(it[1], it[2]) }
        g(nav)?.let { return AssistantAction.Maps(it[1], true) }
        g(map)?.let { return AssistantAction.Maps(it[1].ifEmpty { it[2] }) }
        g(web)?.let { return AssistantAction.Search(it[1], true) }
        g(layout)?.let { m -> layouts.entries.firstOrNull { it.key in m[1].lowercase() }?.let { return AssistantAction.ToggleLayout(it.value) } }
        g(open)?.let { return AssistantAction.OpenApp(it[1]) }
        g(search)?.let { return AssistantAction.Search(it[1]) }
        return null
    }
}
