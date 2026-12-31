package com.uxlancher.launcher.core

import android.content.ComponentName
import android.os.UserHandle
import kotlinx.serialization.Serializable

/** Stable identity of a launchable activity. [user] is the serial number, which survives reboots and backups. */
@Serializable
data class AppKey(val pkg: String, val cls: String, val user: Long = 0) {
    val component get() = ComponentName(pkg, cls)
    override fun toString() = "$pkg/$cls#$user"

    companion object {
        fun parse(s: String): AppKey? {
            val slash = s.indexOf('/')
            val hash = s.lastIndexOf('#')
            if (slash <= 0 || hash <= slash + 1) return null
            return AppKey(s.substring(0, slash), s.substring(slash + 1, hash), s.substring(hash + 1).toLongOrNull() ?: return null)
        }
    }
}

data class AppInfo(
    val key: AppKey,
    val label: String,
    val userHandle: UserHandle,
    val category: AppCategory = AppCategory.OTHER,
    val isWork: Boolean = false,
    val isSuspended: Boolean = false,
    val isSystem: Boolean = false,
    val installedAt: Long = 0,
    /** Changes whenever the package is updated, so cached icons can be invalidated. */
    val updatedAt: Long = 0,
)

enum class AppCategory(val title: String) {
    SOCIAL("Social"), PRODUCTIVITY("Productivity"), ENTERTAINMENT("Entertainment"), PHOTOS("Photo & Video"),
    AUDIO("Music & Audio"), GAMES("Games"), TRAVEL("Travel"), NEWS("News & Reading"), SHOPPING("Shopping"),
    FINANCE("Finance"), HEALTH("Health"), UTILITIES("Utilities"), OTHER("Other"),
}

@Serializable enum class ItemType { APP, SHORTCUT, FOLDER, WIDGET, STACK }
@Serializable enum class PageKind { SMART, GRID, /** The page left of the first one. Always there and never stored. */ FOCUS }

object Container {
    const val DESKTOP = -100L
    const val DOCK = -101L
    // Any value > 0 is the id of the folder or widget stack which holds the item.
}

@Serializable
data class GridRect(val x: Int, val y: Int, val w: Int = 1, val h: Int = 1) {
    val right get() = x + w
    val bottom get() = y + h
    fun overlaps(o: GridRect) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
    fun inside(cols: Int, rows: Int) = x >= 0 && y >= 0 && w > 0 && h > 0 && right <= cols && bottom <= rows
}

enum class DrawerLayout(val title: String) {
    APP_LIBRARY("App Library"), A_Z("A–Z list"), VERTICAL("Vertical grid"), PAGED("Paged grid"),
    BUBBLES("Bubble cloud"), HOME_ONLY("Home Screen only"),
}

enum class PageTransition(val title: String) {
    SLIDE("Slide"), CUBE("Cube"), STACK("Stack"), DEPTH("Depth"), ZOOM("Zoom out"),
    FLIP("Flip"), CAROUSEL("Carousel"), FADE("Cross-fade"),
}

enum class IconShape(val title: String) {
    CIRCLE("Circle"), SQUIRCLE("Squircle"), ROUNDED("Rounded square"), TEARDROP("Teardrop"),
    HEXAGON("Hexagon"), SQUARE("Square"), ORIGINAL("Original"),
}

enum class ThemeMode(val title: String) { SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark") }
enum class AiEnginePref(val title: String) { AUTO("Best available"), NANO("Gemini Nano"), GEMMA("Gemma (download)"), RULES("Rules only") }

enum class LauncherGesture(val title: String) {
    SWIPE_UP("Swipe up"), SWIPE_DOWN("Swipe down"), TWO_FINGER_UP("Two-finger swipe up"),
    TWO_FINGER_DOWN("Two-finger swipe down"), DOUBLE_TAP("Double tap"),
    PINCH_IN("Pinch in"), PINCH_OUT("Pinch out"), LONG_PRESS("Long-press empty space"),
}

enum class LauncherAction(val title: String, val fullOnly: Boolean = false) {
    NONE("Do nothing"), APP_DRAWER("Open apps"), SEARCH("Search"), ASSISTANT("Assistant"),
    HOME_MENU("Home menu"), SETTINGS("Launcher settings"), WALLPAPER("Wallpaper"), WIDGETS("Widgets"),
    TOGGLE_DARK("Toggle dark theme"), TOGGLE_LOCK("Lock or unlock layout"), OPEN_APP("Open an app"),
    FOCUS("Focus page"),
    NOTIFICATIONS("Open notifications", true), QUICK_SETTINGS("Open quick settings", true),
    LOCK_SCREEN("Lock the screen", true), RECENTS("Recent apps", true),
}
