package com.uxlancher.launcher.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/** Recursive-descent arithmetic: + - × ÷ ^ % ( ), square roots, trig in degrees, "20% of 50", "15% off 80". Never evaluates code. */
object Calculator {
    private class Bad : Exception()

    /** Null when [input] is not a calculation, so plain words and numbers never produce a card. */
    fun eval(input: String): Double? {
        val s = normalize(input)
        if (s.length > 200 || s.none(Char::isDigit) && "pi" !in s) return null
        if (s.toDoubleOrNull() != null) return null
        if (!Regex(".*([-+*/^%(]|sqrt|sin|cos|tan|log|ln|pi).*").matches(s)) return null
        // 2026-12-30 and 555-123-4567 are dates and phone numbers, not subtractions.
        if (Regex("""\d{4}-\d{1,2}-\d{1,2}|\+?\d{2,4}(-\d{2,4}){2,}|\+\d+""").matches(s)) return null
        return try { val p = Parser(s); val v = p.expr(); if (p.done && v.isFinite()) v else null } catch (e: Bad) { null }
    }

    private fun normalize(i: String): String {
        var s = i.lowercase(Locale.ROOT).trim().removePrefix("what is ").removePrefix("what's ").removePrefix("calculate ").removePrefix("how much is ").trimEnd('?', '=', ' ')
        s = s.replace(Regex("""(\d),(?=\d{3}(\D|$))"""), "$1")
        s = s.replace(Regex("""([\d.]+)\s*%\s*off\s+(?:of\s+)?([\d.]+)"""), "($2*(1-$1/100))").replace(Regex("""([\d.]+)\s*%\s*of\s+"""), "$1/100*")
        for ((a, b) in listOf("multiplied by" to "*", "divided by" to "/", "to the power of" to "^", "plus" to "+", "minus" to "-", "times" to "*", "over" to "/", "square root of" to "sqrt",
            "×" to "*", "÷" to "/", "−" to "-", "√" to "sqrt", "π" to "pi")) s = s.replace(a, b)
        s = s.replace(Regex("""(?<=[\d)])\s*x\s*(?=[\d(])"""), "*")
        return s.replace(" ", "")
    }

    private class Parser(val s: String) {
        var i = 0; var depth = 0
        val done get() = i == s.length
        fun eat(c: Char) = (i < s.length && s[i] == c).also { if (it) i++ }
        fun word(w: String) = s.startsWith(w, i).also { if (it) i += w.length }
        fun expr(): Double { if (++depth > 40) throw Bad(); var v = term(); while (true) v = when { eat('+') -> pct(v, 1); eat('-') -> pct(v, -1); else -> { depth--; return v } } }
        /** "200 + 10%" adds ten percent of 200, as pocket calculators do. */
        private fun pct(v: Double, sign: Int): Double {
            val at = i; val m = Regex("""[\d.]+%(?=$|[-+)])""").find(s, i)
            if (m != null && m.range.first == at) { i = m.range.last + 1; return v + sign * v * num(m.value.dropLast(1)) / 100 }
            return v + sign * term()
        }
        fun term(): Double { var v = unary(); while (true) v = when { eat('*') -> v * unary(); eat('/') -> v / unary(); i < s.length && (s[i] == '(' || s[i].isLetter()) -> v * unary(); else -> return v } }
        fun unary(): Double { if (++depth > 40) throw Bad(); val v = if (eat('-')) -unary() else if (eat('+')) unary() else power(); depth--; return v }
        fun power(): Double { val b = post(); return if (eat('^')) b.pow(unary()) else b }
        fun post(): Double { var v = atom(); while (true) { if (i < s.length && s[i] == '%' && (i + 1 == s.length || !s[i + 1].isDigit() && s[i + 1] != '(')) { i++; v /= 100 } else if (eat('%')) v %= atom() else return v } }
        fun atom(): Double {
            if (eat('(')) { val v = expr(); if (!eat(')')) throw Bad(); return v }
            if (word("sqrt")) return kotlin.math.sqrt(power())
            if (word("sin")) return trig(power(), Math::sin); if (word("cos")) return trig(power(), Math::cos); if (word("tan")) { val d = power(); if (abs(d % 180) == 90.0) throw Bad(); return trig(d, Math::tan) }
            if (word("log")) return kotlin.math.log10(power()); if (word("ln")) return kotlin.math.ln(power()); if (word("pi")) return Math.PI
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw Bad()
            return num(s.substring(st, i))
        }
        private fun trig(d: Double, f: (Double) -> Double) = f(Math.toRadians(d))
        private fun num(t: String) = t.toDoubleOrNull() ?: throw Bad()
    }

    /** Ten significant digits, which hides binary noise such as 0.30000000000000004. */
    fun format(v: Double, locale: Locale = Locale.getDefault()): String {
        if (v == 0.0) return "0"
        val r = BigDecimal(v).round(MathContext(10, RoundingMode.HALF_UP))
        val sym = DecimalFormatSymbols.getInstance(locale)
        return if (abs(v) >= 1e15 || abs(v) < 1e-6) DecimalFormat("0.######E0", sym).format(r) else DecimalFormat("#,##0.##########", sym).format(r)
    }
}
