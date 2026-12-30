package com.uxlancher.launcher.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

enum class Sky(val label: String) { CLEAR("Clear"), CLOUDY("Cloudy"), FOG("Fog"), RAIN("Rain"), SNOW("Snow"), STORM("Storm") }

@Serializable
data class Weather(val tempC: Double, val feelsC: Double, val code: Int, val isDay: Boolean, val highC: Double, val lowC: Double, val rainChance: Int, val place: String, val fetchedAt: Long) {
    // WMO weather interpretation codes, as documented by Open-Meteo.
    val sky get() = when (code) {
        0, 1 -> Sky.CLEAR
        2, 3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        95, 96, 99 -> Sky.STORM
        in 51..82 -> Sky.RAIN
        else -> Sky.CLOUDY
    }
    fun temp(f: Boolean, c: Double = tempC) = (if (f) c * 9 / 5 + 32 else c).roundToInt()
}

@Serializable data class City(val name: String, val latitude: Double, val longitude: Double, val country: String? = null, val admin1: String? = null)

class WeatherRepository(
    private val context: Context, private val settings: SettingsStore, private val scope: CoroutineScope,
    private val http: HttpGet = DefaultHttp, private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable private data class Current(@SerialName("temperature_2m") val t: Double, @SerialName("apparent_temperature") val feels: Double, @SerialName("weather_code") val code: Int, @SerialName("is_day") val day: Int)
    @Serializable private data class Daily(@SerialName("temperature_2m_max") val max: List<Double?>, @SerialName("temperature_2m_min") val min: List<Double?>, @SerialName("precipitation_probability_max") val rain: List<Int?> = emptyList())
    @Serializable private data class Reply(val current: Current, val daily: Daily)
    @Serializable private data class Cities(val results: List<City> = emptyList())

    private val file = File(context.filesDir, "weather.json")
    private val _state = MutableStateFlow(runCatching { LauncherJson.decodeFromString<Weather>(file.readText()) }.getOrNull())
    val state = _state.asStateFlow()
    private val lock = Mutex()
    private var lastTry = 0L

    /** Called when home becomes visible. At most one request every 30 minutes; nothing runs in the background. */
    fun refreshIfStale() { scope.launch { refresh(force = false) } }

    suspend fun refresh(force: Boolean): Boolean {
        val s = settings.current()
        if (!s.weatherEnabled || !lock.tryLock()) return false
        try {
            val age = now() - (_state.value?.fetchedAt ?: 0)
            if (!force && (age in 0 until STALE || now() - lastTry < RETRY)) return false
            lastTry = now()
            val (lat, lon, place) = position(s) ?: return false
            val w = parse(http.get(url(lat, lon)), place, now())
            _state.value = w
            runCatching { file.writeText(LauncherJson.encodeToString(Weather.serializer(), w)) }
            return true
        } catch (e: java.io.IOException) { return false } catch (e: IllegalArgumentException) { android.util.Log.w("WeatherRepository", "Unexpected reply", e); return false } finally { lock.unlock() }
    }

    suspend fun findCity(q: String): List<City> = runCatching {
        LauncherJson.decodeFromString<Cities>(http.get("https://geocoding-api.open-meteo.com/v1/search?count=6&format=json&name=" + URLEncoder.encode(q, "UTF-8"))).results
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    private fun position(s: LauncherSettings): Triple<Double, Double, String>? {
        val lat = s.weatherLat; val lon = s.weatherLon
        if (lat != null && lon != null) return Triple(lat, lon, s.weatherCity)
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        // The last known coarse fix is plenty for weather and costs no battery.
        val l = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return null
        return Triple(l.latitude, l.longitude, "")
    }

    companion object {
        private const val STALE = 30 * 60_000L
        private const val RETRY = 60_000L
        /** Two decimals (about 1 km) is all the forecast needs, so that is all that is sent. */
        fun url(lat: Double, lon: Double) = String.format(Locale.ROOT,
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,apparent_temperature,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1", lat, lon)

        fun parse(json: String, place: String, now: Long): Weather = LauncherJson.decodeFromString<Reply>(json).let { r ->
            Weather(r.current.t, r.current.feels, r.current.code, r.current.day == 1, r.daily.max.firstOrNull() ?: r.current.t,
                r.daily.min.firstOrNull() ?: r.current.t, r.daily.rain.firstOrNull() ?: 0, place, now)
        }
    }
}
