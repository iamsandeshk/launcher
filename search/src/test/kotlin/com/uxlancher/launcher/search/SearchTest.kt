package com.uxlancher.launcher.search

import android.app.Application
import android.os.Process
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.AppKey
import com.uxlancher.launcher.core.LauncherDb
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SearchTest {
    private fun calc(s: String) = Calculator.eval(s)?.let { Calculator.format(it, Locale.US) }

    @Test fun calculator() {
        val ok = mapOf("2+2*3" to "8", "(2+2)*3" to "12", "2^3^2" to "512", "-2^2" to "-4", "0.1+0.2" to "0.3", "20% of 50" to "10", "15% off 80" to "68", "200 + 10%" to "220", "200-10%+5" to "185", "10%3" to "1", "50%" to "0.5",
            "1,000 * 2" to "2,000", "sqrt(16)" to "4", "√9" to "3", "sin(30)" to "0.5", "what is 5 times 6?" to "30", "3 x 4" to "12", "2(3+4)" to "14", "2pi" to "6.283185307", "9 divided by 2" to "4.5", "1/3" to "0.3333333333", "2^-1" to "0.5")
        for ((q, a) in ok) assertEquals(q, a, calc(q))
        for (q in listOf("", "hello", "42", "5/0", "2+", "(2", "2026-12-30", "555-123-4567", "+14155550100", "tan(90)", "wi-fi", "a+b", "(".repeat(150) + "1", "1..2+3")) assertNull(q, calc(q))
    }
    @Test fun units() {
        fun c(q: String) = Units.convert(q)?.let { "%.4f %s".format(Locale.US, it.to, it.toUnit) }
        assertEquals("8.0467 km", c("5 miles in km")); assertEquals("212.0000 °F", c("100 c to f")); assertEquals("-40.0000 °F", c("-40 celsius to fahrenheit")); assertEquals("0.0000 K", c("-273.15 c in kelvin"))
        assertEquals("5280.0000 ft", c("how many feet in a mile")); assertEquals("2.2046 lb", c("1 kg")); assertEquals("1000.0000 MB", c("1 gb to mb")); assertEquals("1609.3440 m", c("convert 1 mile to meters")); assertEquals("1.5000 h", c("90 min in hours"))
        for (q in listOf("5 miles in kg", "-300 c to f", "km", "5 apples in km", "5 km in km")) assertNull(q, c(q))
    }
    @Test fun money() {
        assertEquals(MoneyQuery(20.0, "USD", "EUR"), MoneyParser.parse("20 usd to eur")); assertEquals(MoneyQuery(20.0, "USD", "EUR"), MoneyParser.parse("$20 in euros")); assertEquals(MoneyQuery(1500.0, "GBP", "INR"), MoneyParser.parse("how much is £1.5k in rupees?"))
        assertEquals(MoneyQuery(5.0, "EUR", "USD"), MoneyParser.parse("5 euros", "USD")); assertEquals(MoneyQuery(3.0, "GBP", "USD"), MoneyParser.parse("3 pounds in dollars"))
        for (q in listOf("20 usd to usd", "20 all", "3 pounds", "usd", "5 km to mi", "20 dollars in kg")) assertNull(q, MoneyParser.parse(q, "USD"))
    }
    private val body = """[{"date":"2026-12-29","base":"EUR","quote":"USD","rate":1.25},{"date":"2026-12-29","base":"EUR","quote":"GBP","rate":0.8}]"""

    @Test fun ratesAreCachedAndDated() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), LauncherDb::class.java).build()
        var t = 1_000_000L; var calls = 0; var online = true
        val r = CurrencyRepository(db.apps(), { calls++; if (online) body else throw IOException("offline") }, { t })
        val q = MoneyQuery(10.0, "USD", "GBP")
        val a = r.convert(q)!!; assertEquals(6.4, a.value, 1e-9); assertFalse(a.stale); assertEquals("2026-12-29", a.asOf); assertEquals(1_000_000L, a.fetchedAt)
        t += 3600_000; r.convert(q); assertEquals("fresh rates come from the cache", 1, calls)
        t += 13 * 3600_000; online = false
        val old = r.convert(q)!!; assertEquals(2, calls); assertTrue(old.stale); assertEquals(1_000_000L, old.fetchedAt); assertNull(r.convert(q.copy(to = "XXX")))
        db.close()
    }
    @Test fun offlineWithoutCacheGivesNoAnswer() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), LauncherDb::class.java).build()
        for (reply in listOf<String?>(null, "[]", "<html>")) assertNull(CurrencyRepository(db.apps(), { reply ?: throw IOException() }).convert(MoneyQuery(1.0, "USD", "EUR")))
        db.close()
    }

    @Test fun fuzzyOrder() {
        val s = listOf("maps" to "Maps", "ma" to "Maps", "map" to "Google Maps", "gm" to "Google Maps", "oogle" to "Google", "calender" to "Calendar", "wtsp" to "WhatsApp").map { Fuzzy.score(it.first, it.second) }
        assertTrue(s.zipWithNext().all { it.first > it.second } || s.toString().isEmpty()); assertTrue(s.last() > 0)
        assertEquals(1f, Fuzzy.score("cafe", "Café")); assertEquals(0f, Fuzzy.score("xyz", "Camera")); assertTrue(Fuzzy.typo("teh", "the")); assertFalse(Fuzzy.typo("abcd", "badc")); assertTrue(Fuzzy.score("instagrm", "Instagram") > 0)
    }
    private fun app(l: String, p: String = "com.x.${l.lowercase()}") = AppInfo(AppKey(p, "c"), l, Process.myUserHandle())
    @Test fun usageOnlyBreaksTies() {
        val a = listOf(app("Calendar"), app("Calculator"), app("Local"))
        assertEquals("Calculator", SearchEngine.rankApps("cal", a, mapOf("com.x.calculator/c#0" to 50)).first().first.label); assertEquals("Local", SearchEngine.rankApps("local", a, mapOf("com.x.calculator/c#0" to 5000)).first().first.label)
    }

    private val today = LocalDate.of(2026, 12, 30)
    private fun nl(q: String) = QueryUnderstanding.parse(q, today)
    @Test fun naturalLanguage() {
        nl("photos from last week").let { assertEquals(Intent(Scope.FILES, "", FileKind.PHOTO, LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27)), it) }
        nl("show me pdfs about taxes from yesterday").let { assertEquals("taxes", it.text); assertEquals(FileKind.DOCUMENT, it.kind); assertEquals(today.minusDays(1), it.from) }
        nl("beach photos from july").let { assertEquals("beach", it.text); assertEquals(LocalDate.of(2026, 7, 1), it.from); assertEquals(LocalDate.of(2026, 7, 31), it.to) }
        assertEquals(today.minusDays(3), nl("videos from the last 3 days").from)
        assertEquals(Intent(Scope.MESSAGES, "anna"), nl("messages from Anna")); assertEquals(Intent(Scope.WEB, "ramen near me"), nl("search the web for ramen near me")); assertEquals(Intent(Scope.SETTINGS, "battery"), nl("settings for battery")); assertEquals(Intent(Scope.CONTACTS, "mom"), nl("phone number for Mom"))
        assertEquals(Scope.ALL, nl("photos").scope); assertEquals(Scope.ALL, nl("Camera").scope); assertEquals("Camera", nl("Camera").text); assertEquals(Scope.ALL, nl("may").scope)
    }
    @Test fun settingsAndWeb() {
        assertEquals("Wi-Fi", SettingsIndex.find("wifi").firstOrNull()?.title ?: SettingsIndex.find("wi-fi").first().title); assertEquals("Display", SettingsIndex.find("brightness").first().title); assertTrue(SettingsIndex.find("zzzz").isEmpty()); assertEquals("Launcher: Gestures", SettingsIndex.find("double").first().title)
        val t = "https://e.org/?q=%s"
        assertEquals("https://e.org/?q=a%26b+c", (SearchEngine.web("a&b c", t).target as Target.Open).intent.dataString); assertEquals("https://kotlinlang.org", (SearchEngine.web("kotlinlang.org", t).target as Target.Open).intent.dataString); assertTrue(SearchEngine.web("javascript:alert(1)", t).title.startsWith("Search"))
    }
    @Test fun fileFilter() {
        val now = System.currentTimeMillis(); val q = FileQuery("tax", FileKind.DOCUMENT, LocalDate.now().minusDays(1), LocalDate.now())
        assertTrue(q.matches("Tax 2026.pdf", "application/pdf", now)); assertFalse(q.matches("Tax.jpg", "image/jpeg", now)); assertFalse(q.matches("Tax.pdf", null, now - 5 * 86400_000L)); assertFalse(q.matches("Bill.pdf", null, now)); assertFalse(q.matches("tax.apk", "application/vnd.android.package-archive", now))
    }
}
