package com.uxlancher.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.layouts.*
import com.uxlancher.launcher.widgets.WidgetSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BarColours(a: Activity, dark: Boolean) { SideEffect { WindowCompat.getInsetsController(a.window, a.window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } } }

class MainActivity : ComponentActivity(), HomeActions {
    val ui = HomeUi()
    private val g by lazy { graph }
    private val s get() = g.home.value?.settings ?: g.settings.state.value ?: LauncherSettings()
    private var launched: String? = null

    // A widget which is being bound or configured. Saved, because the system may close home meanwhile.
    private var widgetId = 0; private var widgetItem: ItemEntity? = null; private var widgetTarget: Triple<Long, Int, Int>? = null; private var widgetStack = 0L
    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) configureWidget() else dropWidget() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); fullBleed()
        window.setFormat(PixelFormat.TRANSLUCENT); fastestDisplayMode()
        b?.let { widgetId = it.getInt("wid"); widgetStack = it.getLong("wstack"); widgetItem = it.getString("witem")?.let { j -> runCatching { LauncherJson.decodeFromString(ItemEntity.serializer(), j) }.getOrNull() }; it.getLongArray("wat")?.let { a -> widgetTarget = Triple(a[0], a[1].toInt(), a[2].toInt()) } }
        setContent { Themed(g, home = true) { set -> SystemWallpaper(set.wallpaper == "system"); LauncherRoot(g, ui, this) } }
        handle(intent, first = b == null)
    }

    @Composable private fun SystemWallpaper(on: Boolean) { DisposableEffect(on) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER); onDispose { } } }

    /** Asks for the highest refresh rate at the current resolution. Displays which adapt by themselves still slow down when idle. */
    private fun fastestDisplayMode() {
        @Suppress("DEPRECATION") val d = (if (Build.VERSION.SDK_INT >= 30) runCatching { display }.getOrNull() else windowManager.defaultDisplay) ?: return
        val now = d.mode; val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        if (best.refreshRate > now.refreshRate + 1) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    override fun onSaveInstanceState(o: Bundle) {
        super.onSaveInstanceState(o); o.putInt("wid", widgetId); o.putLong("wstack", widgetStack); widgetItem?.let { o.putString("witem", LauncherJson.encodeToString(ItemEntity.serializer(), it)) }; widgetTarget?.let { o.putLongArray("wat", longArrayOf(it.first, it.second.toLong(), it.third.toLong())) }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent, first = false) }

    private fun handle(i: Intent, first: Boolean) {
        if (i.action == FocusRepository.ACTION_OPEN) { ui.home(false); ui.layer = Layer.FOCUS; return }
        if (i.action == SEARCH) { ui.openSearch(i.getStringExtra("q").orEmpty()); return }
        val contract = ReturnContract.from(i)
        if (first) { contract?.answer(null) { }; return }
        // Android pauses a visible activity before it delivers the intent, so the lifecycle cannot tell; focus and this flag can.
        val wasHere = hasWindowFocus() && i.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT == 0
        ui.home(reset = wasHere && launched == null)
        if (contract != null) {
            val item = g.home.value?.let { m -> val key = AppKey(contract.component.packageName, contract.component.className, g.apps.serial(contract.user)); ui.findIcon(m, key.toString()) ?: ui.findIcon(m) { it.app?.startsWith(contract.component.packageName + "/") == true } }
            val r = item?.let { ui.st.bounds[it.id] }?.takeIf { !it.isEmpty }
            ui.st.returning = if (r != null) item.id else null; launched = null
            contract.answer(r?.let { RectF(it.left, it.top, it.right, it.bottom) }) { ui.st.returning = null }
            // The other side may never answer; an icon must not stay hidden.
            window.decorView.postDelayed({ ui.st.returning = null }, 1200)
        }
    }

    override fun onStart() { super.onStart(); g.widgets.start(); g.weather.refreshIfStale(); val key = launched; launched = null; if (key != null) g.home.value?.let { m -> ui.findIcon(m, key)?.let { ui.settle = it.id } } }
    override fun onResume() { super.onResume(); ui.resumes++ }
    override fun onStop() { super.onStop(); g.widgets.stop(); ui.st.drag.cancel(); ui.closeDrawerNow() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); g.apps.refresh() }

    // ---- HomeActions

    private fun android.graphics.Rect.orNull() = takeIf { !it.isEmpty }
    private fun Rect.toAndroid() = android.graphics.Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

    /** Every way of opening an app from Home passes here, so a restriction cannot be missed. */
    private fun allowed(app: AppInfo, shortcut: String? = null, open: () -> Unit) = g.enforcer.check(app, { open(); g.enforcer.opened(app) }) { startActivity(BlockActivity.intent(this, app.key.toString(), shortcut)) }

    override fun launch(app: AppInfo, bounds: Rect) = allowed(app) { openNow(app, bounds) }
    private fun openNow(app: AppInfo, bounds: Rect) {
        if (!g.apps.launch(app.key, window.decorView, bounds.toAndroid().orNull())) { toast(if (app.isWork) "Turn on your work apps first." else "This app cannot be opened right now."); return }
        launched = app.key.toString(); g.scope.launch { g.db.apps().touch(app.key.toString(), System.currentTimeMillis()) }
    }
    override fun launchShortcut(item: ItemEntity, bounds: Rect) {
        val k = item.appKey ?: return; val u = g.apps.user(k.user) ?: return; val app = g.home.value?.apps?.get(k.toString()) ?: return toast("This app is no longer installed.")
        allowed(app, item.shortcutId) { if (!g.apps.launchShortcut(k.pkg, item.shortcutId.orEmpty(), u, window.decorView, bounds.toAndroid().orNull())) toast(if (g.apps.canReadShortcuts) "This shortcut is no longer available." else "Shortcuts work only while UX Launcher is your Home app.") }
    }
    override fun launchShortcut(s: ShortcutInfo, bounds: Rect) = shortcut(s.`package`, s.id, s.userHandle, bounds)
    fun shortcut(pkg: String, id: String, user: android.os.UserHandle, bounds: Rect) {
        val app = g.home.value?.apps?.values?.firstOrNull { it.key.pkg == pkg && it.userHandle == user } ?: return toast("This shortcut is not available.")
        allowed(app, id) { if (!g.apps.launchShortcut(pkg, id, user, window.decorView, bounds.toAndroid().orNull())) toast("This shortcut is not available.") }
    }
    override suspend fun shortcuts(app: AppInfo) = g.apps.shortcuts(app.key.pkg, app.userHandle)
    override suspend fun shortcutImage(item: ItemEntity): ImageBitmap? { val k = item.appKey ?: return null; val u = g.apps.user(k.user) ?: return null
        return g.apps.shortcuts(k.pkg, u, pinnedOnly = true).firstOrNull { it.id == item.shortcutId }?.let { shortcutImage(it) } }
    override suspend fun shortcutImage(s: ShortcutInfo): ImageBitmap? = withContext(Dispatchers.IO) { g.apps.shortcutIcon(s)?.toBitmap(192, 192)?.asImageBitmap() }
    override fun addShortcut(s: ShortcutInfo) = edit { val u = g.apps.serial(s.userHandle); val key = g.apps.apps.value?.firstOrNull { it.key.pkg == s.`package` && it.key.user == u }?.key ?: return@edit
        if (g.apps.pinShortcut(s)) { g.layout.add(ItemEntity(type = ItemType.SHORTCUT, container = Container.DESKTOP, app = key.toString(), shortcutId = s.id, title = (s.shortLabel ?: s.longLabel)?.toString()), it.columns, it.rows, ui.pageId); toast("Added to Home.") } else toast("Android did not allow this.") }
    override fun openDrawer() = ui.openDrawer()

    private fun edit(f: suspend (LauncherSettings) -> Unit) { g.scope.launch { f(g.settings.current()) } }
    private fun release(ids: List<Int>?) = ids.orEmpty().forEach(g.widgets::release)

    override fun drop(p: DragPayload, target: DropTarget, selection: List<Long>) {
        val i = p.item; val many = selection.takeIf { it.size > 1 && i.id in it }
        when (target) {
            is DropTarget.Cell -> if (i.id == 0L && i.type == ItemType.WIDGET) newWidget(i, target.pageId, target.rect.x, target.rect.y) else edit { s ->
                if (many != null) { g.layout.dropOnPage(i, target.pageId, target.rect, s.columns, s.rows); g.layout.moveManyToPage(many - i.id, target.pageId, s.columns, s.rows); ui.st.endSelection() } else g.layout.dropOnPage(i, target.pageId, target.rect, s.columns, s.rows) }
            is DropTarget.Combine -> if (i.id == 0L && i.type == ItemType.WIDGET) newWidget(i, 0, 0, 0, target.id) else edit { if (many != null) { many.forEach { id -> g.layout.item(id)?.let { x -> g.layout.combine(x, target.id) } }; ui.st.endSelection() } else g.layout.combine(i, target.id) }
            is DropTarget.Dock -> edit { if (!g.layout.dropOnDock(i, target.index, it.dockCount)) toast("The dock is full.") }
            is DropTarget.InFolder -> edit { g.layout.reorderIn(target.folder, i.id, target.index) }
            DropTarget.Remove -> remove(many ?: listOf(i.id)); DropTarget.Uninstall -> p.app?.let(::uninstall); DropTarget.None -> Unit
        }
    }
    override fun remove(ids: List<Long>) = edit { s ->
        val m = g.home.value
        // Without a drawer a removed app would be unreachable, so it goes to the hidden list, where it can be brought back.
        if (s.drawer == DrawerLayout.HOME_ONLY && m != null && m.space.isEmpty()) { val gone = ids.flatMap { id -> listOfNotNull(m.layout.item(id)) + m.layout.children(id) }.filter { it.type == ItemType.APP }.mapNotNull { it.app }.toSet()
            gone.forEach { k -> g.db.apps().upsert((g.db.apps().pref(k) ?: AppPref(k)).copy(hidden = true)) }; if (gone.isNotEmpty()) toast("Hidden. You can bring it back in Settings, Hidden apps.") }
        release(g.layout.remove(ids.filter { it != 0L })); if (ids.any { it in ui.st.selection }) ui.st.endSelection()
    }
    override fun rename(id: Long, title: String) = edit { g.layout.rename(id, title) }
    override fun makeFolder(ids: List<Long>, pageId: Long) = edit { if (!g.layout.makeFolder(ids, "", pageId, it.columns, it.rows)) toast("Only apps and shortcuts can go into a folder.") }
    override fun moveToPage(ids: List<Long>, pageId: Long) = edit { g.layout.moveManyToPage(ids, pageId, it.columns, it.rows) }
    override fun resize(id: Long, to: GridRect) = edit { s -> val i = g.layout.item(id) ?: return@edit
        val kids = if (i.type == ItemType.STACK) g.layout.children(id) else listOf(i); val spans = kids.mapNotNull { k -> g.widgets.info(k.widgetId)?.let { g.widgets.span(it, cell(), s.columns, s.rows) } }
        g.layout.resize(id, to, s.columns, s.rows, spans.maxOfOrNull { it.minW } ?: 1, spans.maxOfOrNull { it.minH } ?: 1) }
    override fun canReconfigure(item: ItemEntity) = g.widgets.info(item.widgetId)?.let(g.widgets::canReconfigure) ?: false
    override fun reconfigure(item: ItemEntity) { if (!g.widgets.configure(this, item.widgetId, RECONFIGURE)) toast("This widget has no settings.") }
    override fun editIcon(app: AppInfo) = settings("icon:${app.key}")
    override fun appInfo(app: AppInfo, bounds: Rect) = g.apps.openAppInfo(app.key, bounds.toAndroid())
    override fun uninstall(app: AppInfo) { if (!g.apps.requestUninstall(app.key)) toast("This app cannot be uninstalled.") }
    override fun hide(app: AppInfo) = edit { val k = app.key.toString(); g.db.apps().upsert((g.db.apps().pref(k) ?: AppPref(k)).copy(hidden = true)); toast("Hidden. You can bring it back in Settings, Hidden apps.") }
    override fun addToHome(app: AppInfo) = edit { g.layout.add(newItem(app), it.columns, it.rows, ui.pageId); toast("Added to Home.") }
    override fun addPage() = edit { g.layout.addPage() }
    override fun unstack(stackId: Long, childId: Long) = edit { s -> g.layout.item(childId)?.let { c -> g.layout.add(c, s.columns, s.rows, ui.pageId) } }

    fun deletePage(id: Long) = edit { release(g.layout.deletePage(id)) }
    fun movePage(id: Long, to: Int) = edit { g.layout.movePage(id, to) }
    fun settings(route: String = "") { open(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.ROUTE, route)) }
    fun cell(): DpSize { val d = resources.displayMetrics.density; val r = ui.st.pageRect; return if (r.isEmpty) DpSize(90.dp, 96.dp) else DpSize((r.width / d / s.columns).dp, (r.height / d / s.rows).dp) }

    // ---- Widgets: allocate, bind (Android may ask), configure (the widget may ask), then save. Any "no" frees the id again.

    fun pickWidget(i: AppWidgetProviderInfo, sp: WidgetSpan) = newWidget(ItemEntity(type = ItemType.WIDGET, container = Container.DESKTOP, w = sp.w, h = sp.h, widgetProvider = i.provider.flattenToString(), title = i.loadLabel(packageManager)), ui.pageId ?: 0, -1, -1, provider = i)
    override fun bindRestored(item: ItemEntity) = newWidget(item, 0, -1, -1)

    private fun newWidget(item: ItemEntity, page: Long, x: Int, y: Int, stack: Long = 0, provider: AppWidgetProviderInfo? = null) {
        val info = provider ?: item.widgetProvider?.let(g.widgets::find)
        if (info == null) { toast("The app for this widget is not installed."); return }
        dropWidget(); widgetId = g.widgets.allocate(); widgetItem = item; widgetTarget = Triple(page, x, y); widgetStack = stack; val c = cell()
        if (g.widgets.bind(widgetId, info, DpSize(c.width * item.w, c.height * item.h))) configureWidget() else runCatching { bind.launch(g.widgets.bindIntent(widgetId, info)) }.onFailure { dropWidget(); toast("Android did not allow this widget.") }
    }
    private fun configureWidget() { val info = g.widgets.info(widgetId); if (info == null) { dropWidget(); return }; if (!g.widgets.needsConfiguration(info)) saveWidget() else if (!g.widgets.configure(this, widgetId, CONFIGURE)) { dropWidget(); toast("This widget could not be set up.") } }
    private fun dropWidget() { if (widgetId != 0) g.widgets.release(widgetId); clearWidget() }
    private fun clearWidget() { widgetId = 0; widgetItem = null; widgetTarget = null; widgetStack = 0 }
    private fun saveWidget() {
        val item = widgetItem ?: return dropWidget(); val id = widgetId; val at = widgetTarget; val stack = widgetStack; clearWidget()
        edit { s ->
            if (item.id != 0L) { g.layout.bindWidget(item.id, id); return@edit }
            val w = item.copy(widgetId = id)
            val done = stack != 0L && g.layout.combine(w, stack) || at != null && at.second >= 0 && g.layout.dropOnPage(w, at.first, GridRect(at.second, at.third, w.w, w.h), s.columns, s.rows)
            if (!done) g.layout.add(w, s.columns, s.rows, at?.first?.takeIf { it > 0 })
        }
    }
    @SuppressLint("MissingSuperCall") @Deprecated("The widget host only supports this callback")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == CONFIGURE) { if (result == Activity.RESULT_OK) saveWidget() else dropWidget() } else if (request != RECONFIGURE) @Suppress("DEPRECATION") super.onActivityResult(request, result, data)
    }

    companion object { const val SEARCH = "com.uxlancher.launcher.SEARCH"; private const val CONFIGURE = 41; private const val RECONFIGURE = 42 }
}
