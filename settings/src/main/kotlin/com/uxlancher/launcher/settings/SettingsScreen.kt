package com.uxlancher.launcher.settings

import android.app.WallpaperManager
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.widgets.*
import kotlinx.coroutines.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

class SettingsDeps(
    val store: SettingsStore, val apps: AppRepository, val icons: IconLoader, val layout: LayoutRepository, val appDao: AppDao, val weather: WeatherRepository,
    val nano: NanoEngine, val gemma: GemmaModel, val backup: BackupManager, val extraAccess: List<Access>, val full: Boolean, val version: String, val licences: String,
    /** Outlives the screen, so leaving a page never cuts off a save. */
    val scope: CoroutineScope,
    val wallpaperChanged: () -> Unit, val addSmartPage: suspend () -> Unit, val afterRestore: suspend () -> Unit,
    val focus: FocusRepository, val screenTime: ScreenTime, val deleteMode: (String) -> Unit, val canRestrict: (String) -> Boolean, val confirm: (android.app.Activity, () -> Unit) -> Unit,
) {
    fun set(f: (LauncherSettings) -> LauncherSettings) { scope.launch { store.update(f) } }
    fun pref(app: String, f: (AppPref) -> AppPref) { scope.launch { appDao.upsert(f(appDao.pref(app) ?: AppPref(app))) } }
}

@Composable
fun SettingsScreen(d: SettingsDeps, start: String, onClose: () -> Unit) {
    val s = d.store.state.collectAsState().value ?: return
    var stack by rememberSaveable { mutableStateOf(listOf(start)) }
    fun go(r: String) { stack = stack + r }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) else onClose() }
    val r = stack.last()
    key(r) {
        when {
            r == "look" -> Look(d, s, ::back); r == "wallpaper" -> Wallpapers(d, s, ::back); r == "home" -> Home(d, s, ::back); r == "icons" -> Icons(d, s, ::go, ::back)
            r == "drawer" -> Drawer(d, s, ::go, ::back); r == "gestures" -> Gestures(d, s, ::back); r == "search" -> Search(d, s, ::back); r == "assistant" -> AssistantPage(d, s, ::go, ::back)
            r == "weather" -> WeatherPage(d, s, ::back); r == "permissions" -> Permissions(d, ::back); r == "backup" -> BackupPage(d, ::back); r == "hidden" -> Hidden(d, ::back); r == "iconlist" -> IconList(d, ::go, ::back)
            r == "focus" -> FocusPage(d, ::go, ::back); r.startsWith("mode:") -> ModePage(d, r.removePrefix("mode:"), ::go, ::back); r.startsWith("modeapps:") -> ModeAppsPage(d, r.removePrefix("modeapps:"), ::back)
            r == "limits" -> LimitsPage(d, ::go, ::back); r.startsWith("limit:") -> LimitPage(d, r.removePrefix("limit:"), ::back)
            r == "about" -> About(d, ::back); r.startsWith("icon:") -> IconEditor(d, r.removePrefix("icon:"), ::back)
            else -> Root(d, s, ::go, ::back)
        }
    }
}

@Composable
private fun Root(d: SettingsDeps, s: LauncherSettings, go: (String) -> Unit, back: () -> Unit) = Page("Launcher settings", back) {
    val n = rememberResumes(); var asked by remember { mutableIntStateOf(0) }; val default = remember(n, asked) { d.apps.isDefaultLauncher() }; val ask = rememberDefaultLauncherAsk { asked++ }
    if (!default) Group { NavRow("Make UX Launcher your Home app", "App shortcuts and the Home button need this.", Glyphs.Hand, tile = Color(0xFF0B6BCB), onClick = ask) }
    Group { NavRow("Focus", "Modes, timer and focus time", Glyphs.Focus, tile = Color(0xFF5B4BC4)) { go("focus") }; NavRow("App limits and locks", "Daily time, a pause, screen lock", Glyphs.Hourglass, tile = Color(0xFFB4520E)) { go("limits") } }
    Group {
        NavRow("Look and motion", s.theme.title, Glyphs.Sun, tile = Color(0xFFA8268B)) { go("look") }; NavRow("Wallpaper", "Backgrounds, photos and depth", Glyphs.Image, tile = Color(0xFF0B7A8F)) { go("wallpaper") }
        NavRow("Home Screen", "${s.columns} × ${s.rows}, ${s.transition.title}", Glyphs.Pages, tile = Color(0xFF0B6BCB)) { go("home") }; NavRow("Icons", "Icon pack, shape, size and labels", Glyphs.Apps, tile = Color(0xFF5B4BC4)) { go("icons") }
        NavRow("App drawer", s.drawer.title, Glyphs.Folder, tile = Color(0xFF2E7D4F)) { go("drawer") }; NavRow("Gestures", "Swipes, pinch and double tap", Glyphs.Hand, tile = Color(0xFFB4520E)) { go("gestures") }
    }
    Group {
        NavRow("Search", "Choose what is searched", Glyphs.Search, tile = Color(0xFF0B6BCB)) { go("search") }; NavRow("Assistant and daily flow", s.aiEngine.title, Glyphs.Spark, tile = Color(0xFF7A3FC2)) { go("assistant") }; NavRow("Weather", s.weatherCity.ifBlank { "Location, city and units" }, Glyphs.Cloud, tile = Color(0xFF0B7A8F)) { go("weather") }
    }
    Group { NavRow("Permissions", "What each one is for", Glyphs.Lock, tile = Color(0xFFB3261E)) { go("permissions") }; NavRow("Backup and restore", null, Glyphs.Download, tile = Color(0xFF2E7D4F)) { go("backup") }; NavRow("About and licences", d.version, Glyphs.Info, tile = Color(0xFF59606F)) { go("about") } }
}

@Composable
private fun Look(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Look and motion", back) {
    Group("Colour") {
        ChoiceRow("Theme", ThemeMode.entries, s.theme, { it.title }) { v -> d.set { it.copy(theme = v) } }
        SwitchRow("Colours from wallpaper", if (android.os.Build.VERSION.SDK_INT >= 31) "Uses Android's Material You colours." else "Needs Android 12 or later.", s.dynamicColor, android.os.Build.VERSION.SDK_INT >= 31) { v -> d.set { it.copy(dynamicColor = v) } }
    }
    Group("Liquid Glass") {
        SwitchRow("Glass effect", when (glassLevel(GlassConfig(s.glass), true)) { GlassLevel.REFRACT -> "Blur, refraction and highlights."; GlassLevel.BLUR -> "This Android version supports blur without refraction."; GlassLevel.TINT -> if (s.glass) "This Android version shows a translucent look." else "Solid surfaces. Uses the least power." }, s.glass) { v -> d.set { it.copy(glass = v) } }
        if (s.glass) { SliderRow("Blur", s.glassBlur, 0f..40f, 0, { "${it.roundToInt()}" }) { v -> d.set { it.copy(glassBlur = v) } }; SliderRow("Refraction", s.glassRefraction, 0f..1f, 0, { "${(it * 100).roundToInt()}%" }) { v -> d.set { it.copy(glassRefraction = v) } }; SliderRow("Clear to milky", s.glassMilk, 0f..1f, 0, { if (it < 0.34f) "Clear" else if (it < 0.67f) "Balanced" else "Milky" }) { v -> d.set { it.copy(glassMilk = v) } } }
    }
    Group("Motion") { SwitchRow("Reduce motion", "Shorter, simpler animations. Android's own setting also turns this on.", s.reduceMotion) { v -> d.set { it.copy(reduceMotion = v) } } }
}

@Composable
private fun Wallpapers(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Wallpaper", back) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }; var version by remember { mutableIntStateOf(0) }
    fun use(id: String) { d.set { it.copy(wallpaper = id) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { busy = true; val ok = WallpaperFiles.import(ctx, u); busy = false; if (ok) { version++; d.wallpaperChanged(); use("photo"); msg = null } else msg = "This photo could not be opened." } }
    val hasPhoto = remember(version) { java.io.File(ctx.filesDir, "wallpaper.webp").exists() }
    val options = Preset.entries.map { it.id to it.title } + listOfNotNull(if (hasPhoto) "photo" to "Your photo" else null, "system" to "Android wallpaper")
    options.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { row.forEach { (id, title) ->
        Column(Modifier.weight(1f).selectable(s.wallpaper == id, role = Role.RadioButton) { use(id) }.semantics { contentDescription = title }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.62f).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(if (s.wallpaper == id) 3.dp else 0.dp, if (s.wallpaper == id) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(20.dp)), Alignment.Center) { if (id == "system") Glyph(Glyphs.Image, null, size = 30.dp) else WallpaperView(id, version = version, depth = false) }
            Text(title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
    Actions {
        PillButton(if (busy) "Opening…" else "Choose photo", icon = Glyphs.Image, enabled = !busy) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (s.wallpaper == "system") PillButton("Change Android wallpaper", primary = false) { runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) } }
        if (s.wallpaper == "photo" && hasPhoto) PillButton("Also use on lock screen", primary = false) { scope.launch { msg = withContext(Dispatchers.IO) { runCatching { WallpaperManager.getInstance(ctx).setBitmap(WallpaperFiles.load(ctx)!!.asAndroidBitmap(), null, true, WallpaperManager.FLAG_LOCK) }.fold({ "Lock screen wallpaper changed." }, { "Android did not allow this change." }) } } }
    }
    msg?.let { Note(it) }
    Group { SwitchRow("Parallax", "The background moves slightly as you tilt the phone and change pages.", s.wallpaperParallax) { v -> d.set { it.copy(wallpaperParallax = v) } }; SwitchRow("Depth", "Near parts move more than far ones. On photos the depth is estimated, which needs Android 13.", s.wallpaperDepth) { v -> d.set { it.copy(wallpaperDepth = v) } } }
    if (s.wallpaper == "system") Note("Android does not let apps read the system wallpaper, so glass cannot bend it. Glass looks best with a background from this page.")
}

@Composable
private fun Home(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Home Screen", back) {
    val layout by d.layout.layout.collectAsState(null)
    Group("Grid") {
        SliderRow("Columns", s.columns.toFloat(), 3f..8f, 4, { "${it.roundToInt()}" }) { v -> resizeGrid(d, v.roundToInt(), null) }; SliderRow("Rows", s.rows.toFloat(), 3f..8f, 4, { "${it.roundToInt()}" }) { v -> resizeGrid(d, null, v.roundToInt()) }
        SliderRow("Icons in dock", s.dockCount.toFloat(), 3f..7f, 3, { "${it.roundToInt()}" }) { v -> d.set { it.copy(dockCount = v.roundToInt()) } }
        SwitchRow("Apps button in dock", "Opens the app drawer without a swipe.", s.dockAppsButton) { v -> d.set { it.copy(dockAppsButton = v) } }
    }
    Note("With a smaller grid, items that no longer fit move to the next free place or a new page. Nothing is deleted.")
    Group("Pages") {
        ChoiceRow("Page transition", PageTransition.entries, s.transition, { it.title }) { v -> d.set { it.copy(transition = v) } }
        SwitchRow("Lock layout", "Icons and widgets cannot be moved or removed.", s.layoutLocked) { v -> d.set { it.copy(layoutLocked = v) } }
        if (layout?.pages?.none { it.kind == PageKind.SMART } == true) NavRow("Add Smart page", "Clock, weather, events and the assistant.") { d.scope.launch { d.addSmartPage() } }
    }
}
private fun resizeGrid(d: SettingsDeps, cols: Int?, rows: Int?) { d.scope.launch { d.store.update { it.copy(columns = cols ?: it.columns, rows = rows ?: it.rows) }; d.afterRestore() } }

@Composable
private fun Icons(d: SettingsDeps, s: LauncherSettings, go: (String) -> Unit, back: () -> Unit) = Page("Icons", back) {
    val packs by produceState<List<IconPackInfo>?>(null, rememberResumes()) { value = d.icons.packs.installed() }; val all by d.apps.apps.collectAsState()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp), Arrangement.SpaceEvenly) { all.orEmpty().take(4).forEach { AppIcon(it, 54.dp * s.iconSize) } }
    Group {
        ChoiceRow("Icon pack", listOf("") + packs.orEmpty().map { it.pkg }, s.iconPack, { p -> if (p.isEmpty()) "App icons" else packs?.firstOrNull { it.pkg == p }?.label ?: "Removed icon pack" }, if (packs?.isEmpty() == true) "Install any icon pack made for ADW, Nova, Apex or Go to see it here." else null) { v -> d.set { it.copy(iconPack = v) } }
        ChoiceRow("Shape", IconShape.entries, s.iconShape, { it.title }) { v -> d.set { it.copy(iconShape = v) } }; SliderRow("Size", s.iconSize, 0.6f..1.4f, 0, { "${(it * 100).roundToInt()}%" }) { v -> d.set { it.copy(iconSize = v) } }
        NavRow("Change one app", "Pick another icon, name or category.") { go("iconlist") }
    }
    Group { SwitchRow("Labels", null, s.showLabels) { v -> d.set { it.copy(showLabels = v) } }; if (s.showLabels) SliderRow("Label size", s.labelSize, 9f..18f, 8, { "${it.roundToInt()}" }) { v -> d.set { it.copy(labelSize = v) } }
        SwitchRow("Notification dots", if (NotificationDots.hasAccess(LocalContext.current)) null else "Needs notification access. See Permissions.", s.notificationDots) { v -> d.set { it.copy(notificationDots = v) } } }
}

@Composable
internal fun AppRows(d: SettingsDeps, empty: String = "", first: ((AppInfo) -> Long)? = null, row: @Composable (AppInfo, AppPref?) -> Unit) {
    val all by d.apps.apps.collectAsState(); val prefs by d.appDao.prefs().collectAsState(emptyList()); var q by remember { mutableStateOf("") }; val by = remember(prefs) { prefs.associateBy { it.app } }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Find an app") }, singleLine = true, shape = RoundedCornerShape(20.dp))
    if (empty.isNotEmpty()) Note(empty)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) { items(all.orEmpty().let { l -> if (first == null) l else l.sortedBy(first) }.filter { q.isBlank() || it.label.contains(q.trim(), true) || by[it.key.toString()]?.label?.contains(q.trim(), true) == true }, key = { it.key.toString() }) { row(it, by[it.key.toString()]) } }
}

@Composable private fun Hidden(d: SettingsDeps, back: () -> Unit) = Page("Hidden apps", back, false) {
    AppRows(d, "Hidden apps leave the drawer, search and suggestions. They stay installed, and icons already on a page stay there.") { a, p -> Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(a, 40.dp); Box(Modifier.weight(1f)) { SwitchRow(p?.label ?: a.label, if (a.isWork) "Work" else null, p?.hidden == true) { v -> d.pref(a.key.toString()) { it.copy(hidden = v) } } } } }
}
@Composable private fun IconList(d: SettingsDeps, go: (String) -> Unit, back: () -> Unit) = Page("Change one app", back, false) { AppRows(d) { a, p -> Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(a, 40.dp); Box(Modifier.weight(1f)) { NavRow(p?.label ?: a.label, if (p?.iconDrawable != null || p?.label != null || p?.category != null) "Changed" else null) { go("icon:${a.key}") } } } } }

@Composable
private fun IconEditor(d: SettingsDeps, key: String, back: () -> Unit) = Page("Edit app", back, false) {
    val app = d.apps.apps.collectAsState().value?.firstOrNull { it.key.toString() == key }; val pref = d.appDao.prefs().collectAsState(null).value
    if (app == null || pref == null) { Note("This app is no longer installed."); return@Page }
    val p = pref.firstOrNull { it.app == key }; val packs by produceState(emptyList<IconPackInfo>()) { value = d.icons.packs.installed() }
    var name by rememberSaveable(key) { mutableStateOf(p?.label.orEmpty()) }; var pack by rememberSaveable { mutableStateOf(p?.iconPack.orEmpty()) }; var q by remember { mutableStateOf("") }
    LaunchedEffect(packs) { if (pack.isEmpty() && packs.isNotEmpty()) pack = packs.first().pkg }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { AppIcon(app, 72.dp); OutlinedTextField(name, { name = it.take(40); d.pref(key) { x -> x.copy(label = name.trim().ifEmpty { null }) } }, Modifier.weight(1f), label = { Text("Name") }, placeholder = { Text(app.label) }, singleLine = true, shape = RoundedCornerShape(20.dp)) }
    Group { ChoiceRow("Category", listOf("") + AppCategory.entries.map { it.name }, p?.category.orEmpty(), { c -> AppCategory.entries.firstOrNull { it.name == c }?.title ?: "Automatic (${app.category.title})" }) { v -> d.pref(key) { it.copy(category = v.ifEmpty { null }) } } }
    if (p?.iconDrawable != null || p?.label != null || p?.category != null) PillButton("Reset to original", primary = false) { name = ""; d.pref(key) { it.copy(label = null, iconPack = null, iconDrawable = null, category = null) } }
    if (packs.isEmpty()) Note("Install an icon pack to choose a different icon.") else {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Group { ChoiceRow("Icon pack", packs.map { it.pkg }, pack, { x -> packs.firstOrNull { it.pkg == x }?.label.orEmpty() }) { pack = it } } } }
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Find an icon") }, singleLine = true, shape = RoundedCornerShape(20.dp))
        val loaded by produceState<IconPack?>(null, pack) { value = d.icons.packs.load(pack) }
        val names by produceState(emptyList<String>(), loaded, q) { val l = loaded; value = if (l == null) emptyList() else withContext(Dispatchers.IO) { l.names.filter { q.isBlank() || it.contains(q.trim().replace(' ', '_'), true) } } }
        LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) { items(names, key = { it }) { n ->
            val img by produceState<ImageBitmap?>(null, n, loaded) { value = withContext(Dispatchers.IO) { runCatching { loaded?.drawable(n)?.toBitmap(128, 128)?.asImageBitmap() }.getOrNull() } }
            Box(Modifier.aspectRatio(1f).padding(6.dp).pressable("Use ${n.replace('_', ' ')}") { d.pref(key) { it.copy(iconPack = pack, iconDrawable = n) } }) { img?.let { Image(it, n.replace('_', ' '), Modifier.fillMaxSize()) } }
        } }
    }
}

@Composable
private fun Drawer(d: SettingsDeps, s: LauncherSettings, go: (String) -> Unit, back: () -> Unit) = Page("App drawer", back) {
    val explain = mapOf(DrawerLayout.APP_LIBRARY to "Apps sorted into categories by themselves.", DrawerLayout.A_Z to "One list with a letter index.", DrawerLayout.VERTICAL to "A scrolling grid.", DrawerLayout.PAGED to "Grid pages, side by side.", DrawerLayout.BUBBLES to "Floating icons in different sizes.", DrawerLayout.HOME_ONLY to "No drawer. Every app lives on a page, and new apps are added there.")
    Group("Layout") { DrawerLayout.entries.forEach { l -> Row(Modifier.fillMaxWidth().selectable(s.drawer == l, role = Role.RadioButton) { d.set { it.copy(drawer = l) } }.heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { RadioButton(s.drawer == l, null); Column { Text(l.title); Text(explain.getValue(l), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } } } }
    if (s.drawer in setOf(DrawerLayout.VERTICAL, DrawerLayout.PAGED, DrawerLayout.APP_LIBRARY)) Group { SliderRow("Columns", s.drawerColumns.toFloat(), 3f..7f, 3, { "${it.roundToInt()}" }) { v -> d.set { it.copy(drawerColumns = v.roundToInt()) } } }
    Group { NavRow("Hidden apps") { go("hidden") } }
}

@Composable
private fun Gestures(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Gestures", back) {
    val all by d.apps.apps.collectAsState(); var pickFor by remember { mutableStateOf<LauncherGesture?>(null) }; val options = LauncherAction.entries.filter { d.full || !it.fullOnly }
    Group { LauncherGesture.entries.forEach { g -> val b = s.binding(g)
        ChoiceRow(g.title, options, b.action, { if (it == LauncherAction.OPEN_APP && it == b.action && b.app != null) "Open ${d.apps.app(b.app)?.label ?: "a removed app"}" else it.title }) { a -> if (a == LauncherAction.OPEN_APP) pickFor = g else d.set { it.copy(gestures = it.gestures + (g to GestureBinding(a))) } } } }
    pickFor?.let { g -> AlertDialog({ pickFor = null }, { TextButton({ pickFor = null }) { Text("Cancel") } }, title = { Text("Open which app?") }, text = { LazyColumn(Modifier.heightIn(max = 420.dp)) { items(all.orEmpty(), key = { it.key.toString() }) { a -> NavRow(a.label, trailing = { AppIcon(a, 32.dp) }) { d.set { it.copy(gestures = it.gestures + (g to GestureBinding(LauncherAction.OPEN_APP, a.key))) }; pickFor = null } } } }) }
    Note(if (d.full) "Opening notifications, quick settings, recent apps and locking the screen use the accessibility service. You turn it on under Permissions." else "Android offers no approved way for Play Store launchers to open the notification shade or lock the screen, so those actions are only in the full version.")
    Note("Long-press on an icon always opens its menu, and a pinch or long-press on empty space can always be set back to the Home menu here.")
}

@Composable
private fun Search(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Search", back) {
    val ctx = LocalContext.current; var n by remember { mutableIntStateOf(0) }
    val folders = remember(n) { ctx.contentResolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map { it.uri } }
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) { runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; n++ } }
    Group("Search in") {
        SwitchRow("Contacts", null, s.searchContacts) { v -> d.set { it.copy(searchContacts = v) } }; SwitchRow("Files", null, s.searchFiles) { v -> d.set { it.copy(searchFiles = v) } }
        if (d.full) SwitchRow("Messages", "Needs the SMS permission.", s.searchMessages) { v -> d.set { it.copy(searchMessages = v) } }; SwitchRow("Web suggestion", "One row that opens your browser. Nothing is sent before you tap it.", s.searchWeb) { v -> d.set { it.copy(searchWeb = v) } }
    }
    Group("Folders to search") {
        folders.forEach { u -> NavRow(DocumentsContract.getTreeDocumentId(u).substringAfter(':').ifBlank { "Storage" }, "Tap to stop searching this folder.", Glyphs.Folder, trailing = { Glyph(Glyphs.Close, "Remove", size = 18.dp) }) { ctx.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); n++ } }
        NavRow("Add a folder", "For example Documents or Pictures.", Glyphs.Plus) { runCatching { add.launch(null) } }
    }
    val engines = listOf("https://www.google.com/search?q=%s" to "Google", "https://duckduckgo.com/?q=%s" to "DuckDuckGo", "https://www.bing.com/search?q=%s" to "Bing", "https://www.startpage.com/sp/search?query=%s" to "Startpage", "https://search.brave.com/search?q=%s" to "Brave")
    Group("Web") { ChoiceRow("Search engine", engines.map { it.first }, s.webSearchUrl, { u -> engines.firstOrNull { it.first == u }?.second ?: "Custom" }) { v -> d.set { it.copy(webSearchUrl = v) } } }
}

private fun hour(h: Int) = LocalTime.of(h, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun AssistantPage(d: SettingsDeps, s: LauncherSettings, go: (String) -> Unit, back: () -> Unit) = Page("Assistant and daily flow", back) {
    var name by rememberSaveable { mutableStateOf(s.userName) }
    ModelGroup(d)
    Group { ChoiceRow("Use", AiEnginePref.entries, s.aiEngine, { it.title }, "If the chosen model is not ready, built-in rules answer instead.") { v -> d.set { it.copy(aiEngine = v) } }
        SwitchRow("Suggestions for copied text", "When the assistant is open, it looks at the clipboard for a phone number, address, link, email or date. Copied text is never saved or sent.", s.clipboardChips) { v -> d.set { it.copy(clipboardChips = v) } } }
    Group("Daily flow") {
        SwitchRow("Daily flow", "A greeting, the weather, your events and then one task at a time.", s.dailyFlow) { v -> d.set { it.copy(dailyFlow = v) } }; SwitchRow("Context cards", "Cards for charging and headphones.", s.contextCards) { v -> d.set { it.copy(contextCards = v) } }
        OutlinedTextField(name, { name = it.take(30); d.set { x -> x.copy(userName = name.trim()) } }, Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), label = { Text("Your name (optional)") }, singleLine = true, shape = RoundedCornerShape(18.dp))
        val hours = (0..23).toList(); ChoiceRow("Morning starts", hours, s.morningHour, ::hour) { v -> d.set { it.copy(morningHour = v) } }; ChoiceRow("Evening review", hours, s.eveningHour, ::hour) { v -> d.set { it.copy(eveningHour = v) } }
    }
    Group("Quiet hours") { val hours = (0..23).toList(); ChoiceRow("From", hours, s.quietStart, ::hour) { v -> d.set { it.copy(quietStart = v) } }; ChoiceRow("Until", hours, s.quietEnd, ::hour) { v -> d.set { it.copy(quietEnd = v) } } }
    Note("No flow or context cards are shown in quiet hours. Set both to the same time to turn this off. Task reminders you set yourself still arrive.")
}

/** Status, download and delete for both models. Also used in onboarding. */
@Composable
fun ModelGroup(d: SettingsDeps) {
    val g by d.gemma.state.collectAsState(); val scope = rememberCoroutineScope(); var tick by remember { mutableIntStateOf(0) }; var progress by remember { mutableStateOf<Float?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var confirm by remember { mutableStateOf(false) }
    val nano by produceState<EngineState?>(null, tick) { value = d.nano.state() }
    LaunchedEffect(Unit) { d.gemma.refresh() }
    Group("On-device models") {
        val p = progress
        NavRow("Gemini Nano", when { p != null -> if (p < 0) "Downloading…" else "Downloading ${(p * 100).toInt()}%"; error != null -> error; nano == null -> "Checking…"; else -> nano!!.label + ". Part of Android, managed by Google." }, Glyphs.Spark, enabled = nano != EngineState.UNAVAILABLE, trailing = {
            if (nano == EngineState.DOWNLOADABLE && p == null) TextButton({ error = null; scope.launch { progress = -1f; try { d.nano.download().collect { progress = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { error = "The download failed. Try again later." } finally { progress = null; tick++ } } }) { Text("Download") } }) { tick++ }
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
            Text("Gemma 4 E2B", style = MaterialTheme.typography.bodyLarge)
            Text(when (val x = g) { GemmaState.Unsupported -> "This phone does not have enough memory. About 8 GB is needed."; GemmaState.Missing -> "Optional, 2.5 GB. Works without internet after the download. Gemma is offered under the Apache 2.0 licence."; is GemmaState.Downloading -> (if (x.waiting) "Waiting for a connection, " else "Downloading ") + "${(x.progress * 100).toInt()}%"; GemmaState.Verifying -> "Checking the file…"; GemmaState.Ready -> "Ready, 2.5 GB used."; is GemmaState.Failed -> x.reason }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            (g as? GemmaState.Downloading)?.let { LinearProgressIndicator({ it.progress }, Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
            Row { when (g) { GemmaState.Missing, is GemmaState.Failed -> TextButton({ confirm = true }) { Text("Download") }; is GemmaState.Downloading -> TextButton({ d.gemma.delete() }) { Text("Cancel download") }; GemmaState.Ready -> TextButton({ d.gemma.delete() }) { Text("Delete model") }; else -> Unit } }
        }
    }
    if (confirm) AlertDialog({ confirm = false }, { TextButton({ confirm = false; d.gemma.download(false) }) { Text("Wi-Fi only") } }, dismissButton = { TextButton({ confirm = false; d.gemma.download(true) }) { Text("Any network") } }, title = { Text("Download 2.5 GB?") }, text = { Text("The model comes from Hugging Face. On mobile data this can use up your plan.") })
}

@Composable
private fun WeatherPage(d: SettingsDeps, s: LauncherSettings, back: () -> Unit) = Page("Weather", back) {
    val ctx = LocalContext.current; val n = rememberResumes(); var asked by remember { mutableIntStateOf(0) }; val here = remember(n, asked) { Accesses.location.granted(ctx) }; val scope = rememberCoroutineScope()
    fun set(f: (LauncherSettings) -> LauncherSettings) { d.scope.launch { d.store.update(f); d.weather.refresh(true) } }
    val ask = rememberAsk { asked++; d.scope.launch { d.weather.refresh(true) } }
    var q by rememberSaveable { mutableStateOf("") }; var found by remember { mutableStateOf<List<City>?>(null) }; var busy by remember { mutableStateOf(false) }
    Group { SwitchRow("Show weather", null, s.weatherEnabled) { v -> set { it.copy(weatherEnabled = v) } }; SwitchRow("Fahrenheit", null, s.fahrenheit) { v -> d.set { it.copy(fahrenheit = v) } } }
    Group("Place") {
        NavRow("Where I am", if (s.weatherLat == null && here) "In use" else if (here) "Tap to use" else "Asks for your approximate location", Glyphs.Pin) { if (!here) ask(Accesses.location); set { it.copy(weatherCity = "", weatherLat = null, weatherLon = null) } }
        if (s.weatherLat != null) NavRow(s.weatherCity.ifBlank { "Chosen city" }, "In use", Glyphs.Check) { }
    }
    OutlinedTextField(q, { q = it; found = null }, Modifier.fillMaxWidth(), label = { Text("Find a city") }, singleLine = true, shape = RoundedCornerShape(20.dp), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (q.length > 1) scope.launch { busy = true; found = d.weather.findCity(q.trim()); busy = false } }))
    PillButton(if (busy) "Searching…" else "Search", enabled = !busy && q.length > 1) { scope.launch { busy = true; found = d.weather.findCity(q.trim()); busy = false } }
    found?.let { l -> if (l.isEmpty()) Note("No city found. Check the spelling and your connection.") else Group { l.forEach { c -> NavRow(c.name, listOfNotNull(c.admin1, c.country).joinToString()) { set { it.copy(weatherCity = c.name, weatherLat = c.latitude, weatherLon = c.longitude) }; found = null; q = "" } } } }
    Group { NavRow("Weather data by Open-Meteo.com", "Licensed under CC BY 4.0") { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) } } }
}

@Composable
private fun Permissions(d: SettingsDeps, back: () -> Unit) = Page("Permissions", back) {
    val ctx = LocalContext.current; val n = rememberResumes(); var k by remember { mutableIntStateOf(0) }; val ask = rememberAsk { k++ }
    Note("Everything here is optional. The launcher works without any of them.")
    (Accesses.basic + Accesses.focus + d.extraAccess).filter { it.permission != null || it.screen != null }.forEach { a -> val ok = remember(n, k) { a.granted(ctx) }
        Group { NavRow(a.title, a.why, a.icon, trailing = { Text(if (ok) "On" else "Off", color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }) { if (ok) runCatching { ctx.startActivity(a.screen?.invoke(ctx) ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) } else ask(a) } } }
}

@Composable
private fun BackupPage(d: SettingsDeps, back: () -> Unit) = Page("Backup and restore", back) {
    val ctx = LocalContext.current; var msg by remember { mutableStateOf<String?>(null) }; var pending by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) d.scope.launch {
        val r = runCatching { val j = d.backup.export(); withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(j.encodeToByteArray()) } } }; msg = if (r.isSuccess) "Backup saved." else "The backup could not be saved there." } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) d.scope.launch {
        val r = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { s -> val b = s.readNBytesCompat(8_000_000); b.decodeToString() } } }
        r.onSuccess { j -> try { BackupManager.parse(j); pending = j } catch (e: BackupException) { msg = e.message } }.onFailure { msg = "This file could not be read." } } }
    Note("A backup holds your settings, pages, folders, hidden apps, icon choices, focus modes, limits, note and tasks. It is a plain file, so keep it somewhere safe. Your wallpaper photo, AI models and message or contact data are not in it.")
    Actions { PillButton("Save backup", icon = Glyphs.Download) { runCatching { save.launch("ux-launcher-${java.time.LocalDate.now()}.json") } }; PillButton("Restore", primary = false) { runCatching { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) } } }
    msg?.let { Note(it) }
    pending?.let { j -> AlertDialog({ pending = null }, { TextButton({ pending = null; d.scope.launch { msg = try { d.backup.restore(j); d.afterRestore(); "Restored. Widgets show a button to set them up again." } catch (e: BackupException) { e.message } catch (e: CancellationException) { throw e } catch (e: Exception) { "Nothing was changed, because the backup could not be applied." } } }) { Text("Replace") } }, dismissButton = { TextButton({ pending = null }) { Text("Cancel") } }, title = { Text("Replace your Home Screen?") }, text = { Text("Your current pages, settings and tasks are replaced by the ones in this backup.") }) }
}

/** InputStream.readNBytes(int) needs Android 13. A larger file is certainly not a backup. */
internal fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384); while (true) { val n = read(b); if (n < 0) return o.toByteArray(); o.write(b, 0, n); if (o.size() > max) throw java.io.IOException("Too large") } }

@Composable
private fun About(d: SettingsDeps, back: () -> Unit) = Page("About and licences", back) {
    Group { NavRow("UX Launcher", d.version, trailing = {}) { } }
    Note("No account, no ads and no tracking. The launcher connects to the internet for weather, exchange rates and a model download that you start. Nothing else is sent.")
    Text(d.licences, style = MaterialTheme.typography.bodySmall)
}
