package com.uxlancher.launcher.search

import com.uxlancher.launcher.core.AppDao
import com.uxlancher.launcher.core.DefaultHttp
import com.uxlancher.launcher.core.HttpGet
import com.uxlancher.launcher.core.LauncherJson
import com.uxlancher.launcher.core.RateEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.Currency
import java.util.Locale

data class MoneyQuery(val amount: Double, val from: String, val to: String)
data class MoneyResult(val query: MoneyQuery, val value: Double, val fetchedAt: Long, val asOf: String, val stale: Boolean)

object MoneyParser {
    private val words = mapOf("$" to "USD", "€" to "EUR", "£" to "GBP", "¥" to "JPY", "₹" to "INR", "₩" to "KRW", "dollar" to "USD", "dollars" to "USD", "buck" to "USD", "bucks" to "USD", "euro" to "EUR", "euros" to "EUR",
        "pound sterling" to "GBP", "quid" to "GBP", "yen" to "JPY", "rupee" to "INR", "rupees" to "INR", "yuan" to "CNY", "rmb" to "CNY", "won" to "KRW", "franc" to "CHF", "francs" to "CHF", "pesos" to "MXN", "peso" to "MXN", "real" to "BRL", "reais" to "BRL", "lira" to "TRY", "rand" to "ZAR", "zloty" to "PLN", "krona" to "SEK", "baht" to "THB", "rupiah" to "IDR", "ringgit" to "MYR")
    private val codes by lazy { Currency.getAvailableCurrencies().map { it.currencyCode }.toSet() }
    private val rx = Regex("""^(?:([$€£¥₹₩])\s*([\d.,]+)\s*([km]?)|([\d.,]+)\s*([$€£¥₹₩]|[a-z ]+?))(?:\s+(?:to|in|into|as)\s+(.+))?$""")

    fun parse(q: String, home: String = localCurrency()): MoneyQuery? {
        val s = q.lowercase(Locale.ROOT).trim().removePrefix("convert ").removePrefix("how much is ").removePrefix("what is ").removePrefix("what's ").trimEnd('?', ' ')
        val m = rx.find(s) ?: return null
        val g = m.groupValues
        val mult = when (g[3]) { "k" -> 1e3; "m" -> 1e6; else -> 1.0 }
        val amount = (Units.number(g[2].ifEmpty { g[4] }) ?: return null) * mult
        val from = code(g[1].ifEmpty { g[5] }, explicit = g[6].isNotEmpty()) ?: return null
        val to = if (g[6].isNotEmpty()) code(g[6], true) ?: return null else home
        return if (from == to || amount < 0) null else MoneyQuery(amount, from, to)
    }
    /** "20 all" or "3 top" are words; without a target currency only well-known codes and symbols count. */
    private fun code(s: String, explicit: Boolean): String? {
        val t = s.trim(); words[t]?.let { return it }
        if (t == "pound" || t == "pounds") return if (explicit) "GBP" else null
        val c = t.uppercase(Locale.ROOT)
        return c.takeIf { it.length == 3 && it in codes && (explicit || it in common) }
    }
    private val common = setOf("USD", "EUR", "GBP", "JPY", "INR", "CNY", "CHF", "CAD", "AUD", "NZD", "SGD", "HKD", "AED", "SEK", "NOK", "DKK", "BRL", "MXN", "ZAR", "KRW", "PLN", "THB")
    fun localCurrency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("USD")
}

/** Rates are cached in Room and refreshed at most every 12 hours. Old rates are still used, clearly dated. */
class CurrencyRepository(private val dao: AppDao, private val http: HttpGet = DefaultHttp, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable internal data class Row(val date: String, val base: String, val quote: String, val rate: Double)
    private val lock = Mutex()
    private var lastTry = 0L

    suspend fun convert(q: MoneyQuery): MoneyResult? = lock.withLock {
        var rates = dao.rates().associateBy { it.code }
        val age = rates.values.maxOfOrNull { it.fetchedAt }?.let { now() - it }
        if ((age == null || age !in 0 until FRESH) && now() - lastTry > 60_000) {
            lastTry = now()
            try { dao.putRates(parse(http.get(URL), now())); rates = dao.rates().associateBy { it.code } } catch (e: java.io.IOException) { /* offline: use the cache */ } catch (e: IllegalArgumentException) { android.util.Log.w("CurrencyRepository", "Unexpected reply", e) }
        }
        val f = rates[q.from] ?: return null; val t = rates[q.to] ?: return null
        MoneyResult(q, q.amount / f.perEur * t.perEur, t.fetchedAt, t.asOf, now() - t.fetchedAt >= FRESH)
    }

    companion object {
        const val URL = "https://api.frankfurter.dev/v2/rates?base=EUR"
        private const val FRESH = 12 * 3600_000L
        fun parse(json: String, now: Long): List<RateEntity> {
            val rows = LauncherJson.decodeFromString<List<Row>>(json).filter { it.base == "EUR" && it.rate > 0 && it.rate.isFinite() }
            require(rows.isNotEmpty())
            return rows.map { RateEntity(it.quote, it.rate, now, it.date) } + RateEntity("EUR", 1.0, now, rows.maxOf { it.date })
        }
    }
}
