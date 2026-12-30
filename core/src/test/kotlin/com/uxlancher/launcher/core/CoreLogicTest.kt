package com.uxlancher.launcher.core

import android.content.pm.ApplicationInfo
import org.junit.Assert.*
import org.junit.Test

class CoreLogicTest {
    @Test fun appKeyRoundTrips() {
        val k = AppKey("com.a", "com.a.Main\$Inner", 10)
        assertEquals(k, AppKey.parse(k.toString()))
        listOf("", "a", "/b#0", "a/b", "a/#0", "a/b#x").forEach { assertNull(it, AppKey.parse(it)) }
    }
    @Test fun quietHoursWrapMidnight() {
        val s = LauncherSettings(quietStart = 22, quietEnd = 6)
        assertTrue(s.isQuiet(23)); assertTrue(s.isQuiet(0)); assertFalse(s.isQuiet(6)); assertFalse(s.isQuiet(12))
        assertFalse(s.copy(quietStart = 5, quietEnd = 5).isQuiet(5))
        assertTrue(s.copy(quietStart = 1, quietEnd = 4).isQuiet(2))
    }
    @Test fun settingsAreSanitized() {
        val s = LauncherSettings(columns = 99, rows = 0, iconSize = Float.NaN, webSearchUrl = "javascript:%s", weatherLat = 400.0, gestures = emptyMap()).sanitized()
        assertEquals(8, s.columns); assertEquals(3, s.rows); assertEquals(1f, s.iconSize); assertTrue(s.webSearchUrl.startsWith("https://"))
        assertNull(s.weatherLat); assertEquals(LauncherGesture.entries.size, s.gestures.size)
    }
    @Test fun categories() {
        assertEquals(AppCategory.GAMES, AppCategorizer.categorize("x.y", ApplicationInfo.CATEGORY_GAME))
        assertEquals(AppCategory.SOCIAL, AppCategorizer.categorize("com.whatsapp", -1))
        assertEquals(AppCategory.UTILITIES, AppCategorizer.categorize("com.android.settings", -1))
        assertEquals(AppCategory.OTHER, AppCategorizer.categorize("com.display.thing", -1))
        assertEquals(AppCategory.UTILITIES, AppCategorizer.categorize("com.qq.zz", -1, ApplicationInfo.FLAG_SYSTEM))
    }
    @Test fun weatherParses() {
        val w = WeatherRepository.parse("""{"latitude":1,"current":{"time":"x","temperature_2m":25.6,"apparent_temperature":27.1,"weather_code":61,"is_day":1},"daily":{"temperature_2m_max":[28.0],"temperature_2m_min":[19.4],"precipitation_probability_max":[null]}}""", "Pune", 5)
        assertEquals(26, w.temp(false)); assertEquals(78, w.temp(true)); assertEquals(Sky.RAIN, w.sky); assertEquals(0, w.rainChance)
        assertTrue(WeatherRepository.url(37.77493, -122.41942).contains("latitude=37.77&longitude=-122.42"))
    }
}
