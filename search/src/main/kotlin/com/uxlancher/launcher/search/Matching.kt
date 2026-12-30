package com.uxlancher.launcher.search

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object Fuzzy {
    private val marks = Regex("\\p{M}+")
    private val split = Regex("[\\s\\-_.:/&+]+")
    fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT).trim()

    /** 0 is no match, 1 is exact. Order: exact, prefix, word prefix, initials, inside, one typo, scattered letters. */
    fun score(query: String, text: String): Float {
        val q = fold(query); val t = fold(text)
        if (q.isEmpty() || t.isEmpty()) return 0f
        if (q == t) return 1f
        val tight = q.length.toFloat() / t.length
        if (t.startsWith(q)) return 0.9f + 0.08f * tight
        val words = t.split(split).filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 0.8f + 0.08f * tight
        val qw = q.split(split).filter { it.isNotEmpty() }
        if (qw.size > 1 && qw.all { p -> words.any { it.startsWith(p) } }) return 0.78f
        if (q.length in 2..5 && words.size > 1 && words.joinToString("") { it.take(1) }.startsWith(q)) return 0.72f
        if (q.length >= 2 && q in t) return 0.6f + 0.08f * tight
        if (q.length >= 4 && (words + t).any { w -> typo(q, w.take(q.length + 1)) || typo(q, w.take(q.length)) || (w.length >= q.length - 1 && typo(q, w.take(q.length - 1))) }) return 0.5f
        if (q.length >= 3 && t[0] == q[0]) {
            var i = 0; for (c in t) if (i < q.length && c == q[i]) i++
            if (i == q.length && tight > 0.35f) return 0.25f + 0.1f * tight
        }
        return 0f
    }

    /** One insertion, deletion, substitution or swap of neighbours. */
    internal fun typo(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++
        var x = a.length - 1; var y = b.length - 1
        while (x >= i && y >= i && a[x] == b[y]) { x--; y-- }
        val da = x - i + 1; val db = y - i + 1
        return da <= 1 && db <= 1 || da == 2 && db == 2 && a[i] == b[i + 1] && a[i + 1] == b[i]
    }
}

enum class FileKind(val mime: String, val ext: Set<String>) {
    PHOTO("image/", setOf("jpg", "jpeg", "png", "webp", "heic", "gif")), VIDEO("video/", setOf("mp4", "mkv", "webm", "mov")), AUDIO("audio/", setOf("mp3", "m4a", "flac", "ogg", "wav")),
    DOCUMENT("application/", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "odt", "epub")),
}
enum class Scope { ALL, APPS, CONTACTS, FILES, MESSAGES, SETTINGS, WEB }

/** What a sentence means for search. [text] is what is left to match on. */
data class Intent(val scope: Scope, val text: String, val kind: FileKind? = null, val from: LocalDate? = null, val to: LocalDate? = null)

/** Natural-language queries: "photos from last week", "messages from Anna", "settings for battery", "search the web for ramen". */
object QueryUnderstanding {
    private val kinds = mapOf(FileKind.PHOTO to "photos?|pictures?|pics?|images?|screenshots?", FileKind.VIDEO to "videos?|movies?|clips?", FileKind.AUDIO to "songs?|music|audio|recordings?", FileKind.DOCUMENT to "documents?|docs?|pdfs?|spreadsheets?|presentations?")
    private val polite = Regex("^(please |can you |could you |show me |show |find me |find |look for |search for |search |where is |where are |where's |my |the |all )+")

    fun parse(raw: String, today: LocalDate): Intent {
        val full = Fuzzy.fold(raw).trimEnd('?', '.', '!')
        Regex("^(?:google|search (?:the )?web for|web search|look up) (.+)").find(full)?.let { return Intent(Scope.WEB, it.groupValues[1]) }
        val s = full.replace(polite, "")
        val asked = s != full
        Regex("^(?:messages?|texts?|sms)(?: (?:from|with|about|containing|to))? (.+)").find(s)?.let { return Intent(Scope.MESSAGES, it.groupValues[1]) }
        Regex("^(?:settings? (?:for|of)|change|turn (?:on|off)) (.+)").find(s)?.let { return Intent(Scope.SETTINGS, it.groupValues[1]) }
        Regex("^(.+) settings?$").find(s)?.let { return Intent(Scope.ALL, s) }
        Regex("^(?:contact|phone number (?:for|of)|number (?:for|of)|email (?:for|of|address of)) (.+)").find(s)?.let { return Intent(Scope.CONTACTS, it.groupValues[1]) }
        for ((k, words) in kinds) {
            val m = Regex("^(?:(.*?) )?(?:$words)\\b ?(.*)$").find(s) ?: continue
            val (range, rest) = dates("${m.groupValues[1]} ${m.groupValues[2]}".trim(), today)
            // "Photos" alone is probably the app; anything more specific is about files.
            if (!asked && range == null && m.groupValues[2].isEmpty()) break
            return Intent(Scope.FILES, clean(rest), k, range?.first, range?.second)
        }
        Regex("^files? ?(.*)$").find(s)?.let { val (r, rest) = dates(it.groupValues[1], today); if (r != null || rest.isNotBlank()) return Intent(Scope.FILES, clean(rest), null, r?.first, r?.second) }
        return Intent(Scope.ALL, if (asked && s.isNotBlank()) s else raw.trim())
    }

    private fun clean(s: String) = s.replace(Regex("^(from|called|named|about|of|with|in|on)\\b ?"), "").trim()

    internal fun dates(s: String, today: LocalDate): Pair<Pair<LocalDate, LocalDate>?, String> {
        fun cut(r: Regex) = s.replace(r, "").replace(Regex("\\s+"), " ").trim().replace(Regex("\\b(from|on|in|of)$"), "").trim()
        fun rx(w: String) = Regex("(?:\\b(?:from|on|in|of|taken) )?(?:the )?\\b$w\\b")
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        listOf<Pair<Regex, Pair<LocalDate, LocalDate>>>(
            rx("today") to (today to today), rx("yesterday") to (today.minusDays(1) to today.minusDays(1)),
            rx("this week") to (monday to today), rx("last week") to (monday.minusWeeks(1) to monday.minusDays(1)),
            rx("this month") to (today.withDayOfMonth(1) to today), rx("last month") to today.minusMonths(1).let { it.withDayOfMonth(1) to it.withDayOfMonth(it.lengthOfMonth()) },
            rx("this year") to (today.withDayOfYear(1) to today), rx("last year") to today.minusYears(1).let { it.withDayOfYear(1) to it.withDayOfYear(it.lengthOfYear()) },
        ).firstOrNull { it.first.containsMatchIn(s) }?.let { return it.second to cut(it.first) }
        Regex("(?:from )?(?:the )?(?:last|past) (\\d{1,3}) (day|week|month)s?").find(s)?.let { m ->
            val n = m.groupValues[1].toLong(); val f = when (m.groupValues[2]) { "day" -> today.minusDays(n); "week" -> today.minusWeeks(n); else -> today.minusMonths(n) }
            return (f to today) to cut(Regex(Regex.escape(m.value)))
        }
        for (mo in java.time.Month.entries) if (rx(mo.name.lowercase()).containsMatchIn(s)) {
            val y = Regex("\\b(20\\d\\d)\\b").find(s)?.value?.toInt() ?: if (mo.value > today.monthValue) today.year - 1 else today.year
            val f = LocalDate.of(y, mo, 1)
            return (f to f.withDayOfMonth(f.lengthOfMonth())) to cut(Regex("(?:\\b(?:from|on|in|of) )?\\b${mo.name.lowercase()}\\b(?: 20\\d\\d)?"))
        }
        return null to s
    }
}
