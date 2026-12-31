package com.uxlancher.launcher

import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Process
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.layouts.*
import java.time.LocalDateTime
import java.time.ZoneId

val NAMES = listOf("Phone", "Clock", "Camera", "Messages", "Maps", "Music", "Photos", "Notes", "Mail", "Calendar", "Browser", "Files", "Weather", "Books", "Fitness", "Wallet", "Podcasts", "Translate", "Drive", "Chess", "Video", "News", "Shop", "Travel", "Radio", "Paint", "Health", "Contacts", "Recorder", "Tasks", "Compass", "Stocks", "Garden", "Recipes", "Bank", "Puzzle", "Sketch", "Runner", "Movies", "Tickets", "Bikes", "Trains", "Sleep", "Money", "Birds", "Stars", "Home", "Keys")
fun app(i: Int) = AppInfo(AppKey("app.a$i", "app.a$i.Main"), NAMES[i % NAMES.size], Process.myUserHandle(), AppCategory.entries[i % AppCategory.entries.size], installedAt = i.toLong())
val APPS = NAMES.indices.map(::app)

object Sample {
    val now: LocalDateTime = LocalDateTime.of(2026, 5, 14, 12, 37)
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val events = listOf(Event(1, "San Francisco to New York", ms(now.plusMinutes(25)), ms(now.plusHours(6)), false, "Terminal A, Gate A15", "Travel"), Event(2, "Dinner with Ana", ms(now.plusHours(7)), ms(now.plusHours(9)), false, "", "Personal"))
    val weather = Weather(26.0, 27.0, 2, true, 29.0, 18.0, 10, "Lisbon", 0)
    fun smart(s: LauncherSettings = LauncherSettings(), e: List<Event> = events) = SmartModel(now, true, weather, e, true, null, DeviceContext(), 3, s, true)
    fun home(s: LauncherSettings = LauncherSettings()): HomeModel {
        val items = (0..2).map { ItemEntity(it + 1L, ItemType.APP, Container.DOCK, rank = it, app = APPS[it].key.toString()) } +
            (3..12).map { val n = it - 3; ItemEntity(it + 1L, ItemType.APP, Container.DESKTOP, 2, n % 4, 5 - n / 4, app = APPS[it].key.toString()) } +
            ItemEntity(100, ItemType.FOLDER, Container.DESKTOP, 2, 3, 3, title = "Play") + (20..25).map { ItemEntity(it + 200L, ItemType.APP, 100, rank = it, app = APPS[it].key.toString()) } +
            ItemEntity(101, ItemType.WIDGET, Container.DESKTOP, 2, 0, 0, 4, 2, widgetProvider = "com.example.clock/.W")
        return HomeModel(s, HomeLayout(listOf(PageEntity(1, 0, PageKind.SMART), PageEntity(2, 1), PageEntity(3, 2)), items), APPS.associateBy { it.key.toString() }, dots = mapOf(("app.a3" to 0L) to 2), usage = mapOf(APPS[5].key.toString() to 9, APPS[7].key.toString() to 5))
    }
}

/** Records what the UI asked for. */
class FakeActions : HomeActions {
    val log = ArrayList<String>()
    override fun launch(app: AppInfo, bounds: Rect) { log += "launch ${app.label} ${bounds.width > 0}" }
    override fun launchShortcut(item: ItemEntity, bounds: Rect) { log += "shortcut" }
    override fun launchShortcut(s: ShortcutInfo, bounds: Rect) { log += "shortcut" }
    override suspend fun shortcuts(app: AppInfo) = emptyList<ShortcutInfo>()
    override fun drop(p: DragPayload, target: DropTarget, selection: List<Long>) { log += "drop ${p.item.id} $target"; last = target }
    var last: DropTarget? = null
    override fun remove(ids: List<Long>) { log += "remove $ids" }
    override fun rename(id: Long, title: String) { log += "rename $id $title" }
    override fun makeFolder(ids: List<Long>, pageId: Long) { log += "folder $ids" }
    override fun moveToPage(ids: List<Long>, pageId: Long) { log += "move $ids $pageId" }
    override fun resize(id: Long, to: GridRect) { log += "resize $id $to" }
    override fun reconfigure(item: ItemEntity) { log += "reconfigure" }
    override fun canReconfigure(item: ItemEntity) = false
    override fun bindRestored(item: ItemEntity) { log += "bind ${item.id}" }
    override fun editIcon(app: AppInfo) { log += "edit ${app.label}" }
    override fun appInfo(app: AppInfo, bounds: Rect) { log += "info ${app.label}" }
    override fun uninstall(app: AppInfo) { log += "uninstall ${app.label}" }
    override fun hide(app: AppInfo) { log += "hide ${app.label}" }
    override fun addToHome(app: AppInfo) { log += "add ${app.label}" }
    override fun addPage() { log += "page" }
    override fun unstack(stackId: Long, childId: Long) { log += "unstack" }
    override fun openDrawer() { log += "drawer" }
    override fun addShortcut(s: ShortcutInfo) { log += "pin" }
    override suspend fun shortcutImage(item: ItemEntity): ImageBitmap? = null
    override suspend fun shortcutImage(s: ShortcutInfo): ImageBitmap? = null
}
class FakeSmart(val log: MutableList<String> = ArrayList()) : SmartActions {
    override fun clock() { log += "clock" }; override fun weather() { log += "weather" }; override fun event(e: Event) { log += "event" }; override fun directions(place: String) { log += "directions $place" }
    override fun connectCalendar() { log += "calendar" }; override fun openCalendar() { log += "open calendar" }; override fun openTasks() { log += "tasks" }; override fun addNew() { log += "add" }; override fun assistant() { log += "assistant" }; override fun voice() { log += "voice" }
    override fun flowNext(c: FlowCard) { log += "next" }; override fun taskDone(t: TaskEntity) { log += "done" }; override fun taskLater(t: TaskEntity) { log += "later" }; override fun taskSkip(t: TaskEntity) { log += "skip" }
    override fun focus() { log += "focus" }; override fun focusPause(on: Boolean) { log += "pause $on" }
}

/** Coloured tiles with a letter, so screenshots do not depend on installed apps. */
fun tile(i: Int, label: String, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
    val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val hue = i * 47f % 360; val pale = i % 3 == 0
    p.color = android.graphics.Color.HSVToColor(floatArrayOf(hue, if (pale) 0.12f else 0.72f, if (pale) 1f else 0.92f)); c.drawRect(0f, 0f, px.toFloat(), px.toFloat(), p)
    p.color = if (pale) android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.8f, 0.7f)) else android.graphics.Color.WHITE; p.textSize = px * 0.5f; p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true; c.drawText(label.take(1), px / 2f, px * 0.68f, p)
}
