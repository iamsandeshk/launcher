package com.uxlancher.launcher.ai

import java.time.LocalDateTime

enum class EntityType { PHONE, EMAIL, LINK, ADDRESS, DATE }
data class Entity(val type: EntityType, val text: String, val at: LocalDateTime? = null)

/** Finds actionable things in copied or shared text. Pure and in-memory: nothing is written or sent. */
object EntityDetector {
    private val email = Regex("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63}){0,5}\\.[A-Za-z]{2,}")
    private val link = Regex("\\bhttps?://[^\\s<>\"]+|\\b(?:www\\.)[^\\s<>\"]+|(?<![\\w.-])(?:[a-z0-9-]{1,63}\\.){1,6}(?:com|org|net|io|dev|app|co|in|uk|de|fr|edu|gov|info|me|ai)(?:/[^\\s<>\"]*)?(?![\\w.@-])", RegexOption.IGNORE_CASE)
    private val phone = Regex("(?<![\\w.,/-])(?:\\+|00)?\\(?\\d[\\d\\s().-]{5,18}\\d(?![\\w/-]|\\.\\d)")
    private const val STREET = "street|st|avenue|ave|road|rd|boulevard|blvd|lane|ln|drive|dr|court|ct|square|sq|place|pl|way|highway|hwy|parkway|pkwy|nagar|marg|terrace|close"
    private val address = Regex("\\b\\d{1,5}[A-Za-z]?,? (?:[A-Z][\\w'.-]*,? ){1,5}(?:$STREET)\\b\\.?(?:,? (?:apt|suite|unit|floor|#) ?\\w+)?(?:, ?[A-Z][\\w .'-]+){0,3}(?: \\d{4,6}(?:-\\d{4})?)?", RegexOption.IGNORE_CASE)
    private val euAddress = Regex("\\b[A-ZÄÖÜ][\\wäöüß.-]+(?:straße|strasse|str\\.|allee|platz|weg|gasse) \\d{1,4}[a-z]?(?:, ?\\d{5} [A-ZÄÖÜ][\\wäöüß-]+)?")

    fun find(raw: String, now: LocalDateTime, limit: Int = 6): List<Entity> {
        // Bounded input keeps the worst case fast on a very large copy.
        val text = raw.take(4000)
        val used = ArrayList<IntRange>(); val out = ArrayList<Pair<Int, Entity>>()
        fun free(r: IntRange) = used.none { it.first <= r.last && r.first <= it.last }
        fun add(t: EntityType, r: IntRange, v: String, at: LocalDateTime? = null) { if (free(r) && out.none { it.second.type == t && it.second.text == v }) { used += r; out += r.first to Entity(t, v, at) } }
        email.findAll(text).forEach { add(EntityType.EMAIL, it.range, it.value) }
        link.findAll(text).forEach { m -> val v = m.value.trimEnd('.', ',', ')', ';', '!', '?', '\''); add(EntityType.LINK, m.range.first until m.range.first + v.length, v) }
        (address.findAll(text) + euAddress.findAll(text)).forEach { m -> add(EntityType.ADDRESS, m.range, m.value.trim().trimEnd(',', '.')) }
        phone.findAll(text).forEach { m -> if (isPhone(m.value)) add(EntityType.PHONE, m.range, m.value.trim()) }
        for (line in text.lineSequence().filter { it.length < 300 }.take(20)) {
            val clean = listOf(email, link).fold(line) { s, r -> s.replace(r, " ") }
            TimeText.find(clean, now)?.let { f -> if ((f.hasDate || f.hasTime) && (f.hasDate || out.isEmpty()) && out.none { it.second.type == EntityType.DATE }) out += text.length to Entity(EntityType.DATE, line.trim().take(120), f.at) }
        }
        return out.sortedBy { it.first }.map { it.second }.take(limit)
    }

    private fun isPhone(s: String): Boolean {
        val d = s.count(Char::isDigit)
        if (d !in 7..15) return false
        val t = s.trim()
        // Dates, decimals, card-like groups and plain long numbers are not phone numbers.
        if (Regex("\\d{4}[-./ ]\\d{1,2}[-./ ]\\d{1,2}|\\d{1,2}[-./]\\d{1,2}[-./]\\d{2,4}|\\d+\\.\\d+|(?:\\d{4}[ -]){3}\\d{1,4}").matches(t)) return false
        return t.startsWith("+") || t.startsWith("00") || t.any { it in " -()." } || d in 10..11
    }
}
