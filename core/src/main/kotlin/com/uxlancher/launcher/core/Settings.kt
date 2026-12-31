package com.uxlancher.launcher.core

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable data class GestureBinding(val action: LauncherAction, val app: AppKey? = null)

@Serializable
data class LauncherSettings(
    val onboarded: Boolean = false,
    // Look
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val glass: Boolean = true,
    val glassBlur: Float = 18f,
    val glassRefraction: Float = 0.6f,
    /** 0 is clear, 1 is milky. */
    val glassMilk: Float = 0.5f,
    val reduceMotion: Boolean = false,
    val wallpaper: String = "preset:silk",
    val wallpaperParallax: Boolean = true,
    val wallpaperDepth: Boolean = true,
    // Home
    val columns: Int = 4,
    val rows: Int = 6,
    val dockCount: Int = 4,
    val dockAppsButton: Boolean = true,
    val layoutLocked: Boolean = false,
    val transition: PageTransition = PageTransition.SLIDE,
    // Icons
    val iconPack: String = "",
    val iconShape: IconShape = IconShape.CIRCLE,
    val iconSize: Float = 1f,
    val showLabels: Boolean = true,
    val labelSize: Float = 12f,
    val notificationDots: Boolean = true,
    // Drawer
    val drawer: DrawerLayout = DrawerLayout.BUBBLES,
    val drawerColumns: Int = 4,
    val gestures: Map<LauncherGesture, GestureBinding> = DEFAULT_GESTURES,
    // Search
    val searchContacts: Boolean = true,
    val searchFiles: Boolean = true,
    val searchMessages: Boolean = true,
    val searchWeb: Boolean = true,
    val webSearchUrl: String = "https://www.google.com/search?q=%s",
    // Assistant and daily flow
    val aiEngine: AiEnginePref = AiEnginePref.AUTO,
    val clipboardChips: Boolean = true,
    val dailyFlow: Boolean = true,
    val contextCards: Boolean = true,
    val morningHour: Int = 6,
    val eveningHour: Int = 20,
    val quietStart: Int = 22,
    val quietEnd: Int = 6,
    val userName: String = "",
    // Weather
    val weatherEnabled: Boolean = true,
    val weatherCity: String = "",
    val weatherLat: Double? = null,
    val weatherLon: Double? = null,
    val fahrenheit: Boolean = false,
) {
    /** Clamp values which may come from an old backup or a hand-edited file. */
    fun sanitized() = copy(wallpaper = currentWallpaper(wallpaper),
        columns = columns.coerceIn(3, 8), rows = rows.coerceIn(3, 8), dockCount = dockCount.coerceIn(3, 7),
        drawerColumns = drawerColumns.coerceIn(3, 7), iconSize = iconSize.finite(1f).coerceIn(0.6f, 1.4f),
        labelSize = labelSize.finite(12f).coerceIn(9f, 18f), glassBlur = glassBlur.finite(18f).coerceIn(0f, 40f),
        glassRefraction = glassRefraction.finite(0.6f).coerceIn(0f, 1f), glassMilk = glassMilk.finite(0.5f).coerceIn(0f, 1f), morningHour = morningHour.coerceIn(0, 23),
        eveningHour = eveningHour.coerceIn(0, 23), quietStart = quietStart.coerceIn(0, 23), quietEnd = quietEnd.coerceIn(0, 23),
        webSearchUrl = webSearchUrl.takeIf { it.startsWith("https://") && "%s" in it } ?: "https://www.google.com/search?q=%s",
        weatherLat = weatherLat?.takeIf { it in -90.0..90.0 }, weatherLon = weatherLon?.takeIf { it in -180.0..180.0 },
        gestures = DEFAULT_GESTURES + gestures,
    )

    fun binding(g: LauncherGesture) = gestures[g] ?: DEFAULT_GESTURES.getValue(g)

    /** Quiet hours may wrap past midnight; equal bounds mean "off". */
    fun isQuiet(hour: Int) = when {
        quietStart == quietEnd -> false
        quietStart < quietEnd -> hour in quietStart until quietEnd
        else -> hour >= quietStart || hour < quietEnd
    }

    companion object {
        val DEFAULT_GESTURES = mapOf(
            LauncherGesture.SWIPE_UP to GestureBinding(LauncherAction.APP_DRAWER),
            LauncherGesture.SWIPE_DOWN to GestureBinding(LauncherAction.SEARCH),
            LauncherGesture.TWO_FINGER_UP to GestureBinding(LauncherAction.SETTINGS),
            LauncherGesture.TWO_FINGER_DOWN to GestureBinding(LauncherAction.ASSISTANT),
            LauncherGesture.DOUBLE_TAP to GestureBinding(LauncherAction.NONE),
            LauncherGesture.PINCH_IN to GestureBinding(LauncherAction.HOME_MENU),
            LauncherGesture.PINCH_OUT to GestureBinding(LauncherAction.FOCUS),
            LauncherGesture.LONG_PRESS to GestureBinding(LauncherAction.HOME_MENU),
        )
    }
}

private fun Float.finite(fallback: Float) = if (isFinite()) this else fallback

/** The grey "Frost" of versions 1.0 and 1.1 became "Silk". */
fun currentWallpaper(id: String) = if (id == "preset:frost") "preset:silk" else id

val LauncherJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

internal object SettingsSerializer : Serializer<LauncherSettings> {
    override val defaultValue = LauncherSettings()
    override suspend fun readFrom(input: InputStream): LauncherSettings = try {
        LauncherJson.decodeFromString<LauncherSettings>(input.readBytes().decodeToString()).sanitized()
    } catch (e: SerializationException) {
        throw CorruptionException("Settings unreadable", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("Settings unreadable", e)
    }
    override suspend fun writeTo(t: LauncherSettings, output: OutputStream) =
        output.write(LauncherJson.encodeToString(LauncherSettings.serializer(), t).encodeToByteArray())
}

class SettingsStore(private val store: DataStore<LauncherSettings>, scope: CoroutineScope) {
    constructor(context: Context, scope: CoroutineScope) : this(
        DataStoreFactory.create(SettingsSerializer, ReplaceFileCorruptionHandler { LauncherSettings(onboarded = true) }, scope = scope) {
            context.dataStoreFile("settings.json")
        }, scope,
    )

    /** Null until the first read, so the UI never flashes default values. */
    val state: StateFlow<LauncherSettings?> = store.data.stateIn(scope, SharingStarted.Eagerly, null)
    suspend fun current() = store.data.first()
    suspend fun update(f: (LauncherSettings) -> LauncherSettings) { store.updateData { f(it).sanitized() } }
}
