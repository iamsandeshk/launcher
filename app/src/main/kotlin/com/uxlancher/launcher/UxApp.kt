package com.uxlancher.launcher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import androidx.room.Room
import com.uxlancher.launcher.ai.Assistant
import com.uxlancher.launcher.ai.FlowProgress
import com.uxlancher.launcher.ai.GemmaEngine
import com.uxlancher.launcher.ai.GemmaModel
import com.uxlancher.launcher.ai.NanoEngine
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.Preset
import com.uxlancher.launcher.layouts.HomeModel
import com.uxlancher.launcher.search.CurrencyRepository
import com.uxlancher.launcher.search.PickedFolders
import com.uxlancher.launcher.search.SearchEngine
import com.uxlancher.launcher.settings.SettingsDeps
import com.uxlancher.launcher.widgets.IconLoader
import com.uxlancher.launcher.widgets.IconPackManager
import com.uxlancher.launcher.widgets.IconStyle
import com.uxlancher.launcher.widgets.WidgetHost
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

class UxApp : Application(), LauncherAppContext {
    lateinit var graph: Graph; private set
    override val tasks get() = graph.tasks
    override val focus get() = graph.focus
    override fun onCreate() { super.onCreate(); graph = Graph(this) }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); graph.trim(level) }
}

val Context.graph get() = (applicationContext as UxApp).graph

/** Everything that lives as long as the process. Expensive parts are created when first used. */
class Graph(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> android.util.Log.e("UxLauncher", "Background work failed", e) })
    val db = Room.databaseBuilder(app, LauncherDb::class.java, "launcher.db").build()
    val settings = SettingsStore(app, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val apps = AppRepository(app, scope)
    /** The usual Home Screen. */
    val base = LayoutRepository(db, File(app.filesDir, "layout-snapshot.json"))
    val focus = FocusRepository(app, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    val spaces = HomeSpaces(app)
    val screenTime = ScreenTime(app)
    val enforcer by lazy { Enforcer(app, this) }
    /** The pages on screen: the usual ones, or those of a running focus that has its own. */
    private val shown: StateFlow<Pair<String, LayoutRepository>> = focus.state.filterNotNull().map { it.mode?.takeIf(FocusMode::ownHome)?.id.orEmpty() }.distinctUntilChanged()
        .map { id -> if (id.isEmpty()) id to base else id to space(id) }.stateIn(scope, SharingStarted.Eagerly, "" to base)
    val layout get() = shown.value.second
    val tasks = TaskRepository(app, db.tasks())
    val weather = WeatherRepository(app, settings, scope)
    val packs = IconPackManager(app)
    val icons = IconLoader(app, apps, packs)
    val widgets by lazy { WidgetHost(app, apps) }
    val folders = PickedFolders(app)
    val search by lazy { SearchEngine(app, apps, CurrencyRepository(db.apps()), listOfNotNull(Flavor.files(app), folders), Flavor.messages(app)) }
    val nano by lazy { NanoEngine() }
    val gemma by lazy { GemmaModel(app, scope).also { it.refresh() } }
    private val gemmaEngine = lazy { GemmaEngine(app, gemma, scope) }
    val assistant by lazy { Assistant(nano, gemmaEngine.value) }
    /** Changes when a new photo was imported under the same name. */
    val wallpaperVersion = MutableStateFlow(0)

    /** A focus, and its minutes if they were asked for, that waits to be confirmed on the Focus page. */
    val toStart = MutableStateFlow<Pair<String, Int?>?>(null)

    private val flowPrefs = app.getSharedPreferences("flow", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(runCatching { LauncherJson.decodeFromString(FlowProgress.serializer(), flowPrefs.getString("p", null)!!) }.getOrDefault(FlowProgress()))
    val flow = _flow.asStateFlow()
    fun setFlow(p: FlowProgress) { _flow.value = p; flowPrefs.edit().putString("p", LauncherJson.encodeToString(FlowProgress.serializer(), p)).apply() }

    private val prefs = db.apps().prefs().distinctUntilChanged()
    private val usage = db.apps().usage().map { l -> l.associate { it.app to it.count } }.distinctUntilChanged()

    /** Null until settings, layout and apps have all been read once, so home is drawn complete or not at all. */
    val home: StateFlow<HomeModel?> = combine(settings.state.filterNotNull(), combine(shown.flatMapLatest { (id, r) -> r.layout.map { id to it } }, focus.state.filterNotNull(), ::Pair), apps.apps.filterNotNull(), prefs, combine(usage, NotificationDots.counts, ::Pair)) { s, (at, f), a, p, (u, dots) ->
        val by = p.associateBy { it.app }
        val infos = a.associate { i -> val k = i.key.toString(); k to (by[k]?.category?.let { c -> AppCategory.entries.firstOrNull { it.name == c } }?.let { i.copy(category = it) } ?: i) }
        val m = f.mode; val limit = f.limiting; val away = if (limit == null) emptySet() else infos.filter { (k, i) -> !limit.allows(k, i.category) && enforcer.canRestrict(i.key.pkg) }.keys
        val shared = m != null && !m.ownHome && m.filter != AppFilter.ALL; val paper = m?.wallpaper ?: s.wallpaper
        HomeModel(s.copy(wallpaper = paper, layoutLocked = s.layoutLocked || shared || m?.lockLayout == true, notificationDots = s.notificationDots && m?.hideDots != true,
            // A bright theme over a night sky would not be readable.
            theme = if (Preset.of(paper)?.night == true) ThemeMode.DARK else s.theme,
            // With only some apps on its pages, a focus needs a drawer to reach the others.
            drawer = if (at.first.isNotEmpty() && s.drawer == DrawerLayout.HOME_ONLY) DrawerLayout.VERTICAL else s.drawer), at.second.without(away), infos,
            p.mapNotNull { x -> x.label?.let { x.app to it } }.toMap(), dots, p.filter { it.hidden }.map { it.app }.toSet() + away, u, if (shared || m?.lockLayout == true) m!!.name else null, at.first)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, null)

    init {
        apps.start()
        scope.launch { combine(settings.state.filterNotNull().map { IconStyle(it.iconPack, it.iconShape) }.distinctUntilChanged(), prefs, ::Pair).collect { (s, p) -> icons.configure(s, p) } }
        scope.launch { apps.changed.collect(icons::packageChanged) }
        scope.launch { apps.removed.collect { g -> layouts().forEach { l -> l.removePackage(g.pkg, g.user).forEach(widgets::release) } } }
        scope.launch { firstLayout() }
        scope.launch { keepAllAppsOnHome() }
        scope.launch { focus.change() }
        enforcer.start()
    }

    /** The usual pages and those of every focus. */
    private suspend fun layouts() = listOf(base) + spaces.all(focus.current().modes.map { it.id }).values

    /** Gives a focus its first pages: the apps it allows, those of the usual Home Screen first. */
    private suspend fun space(id: String): LayoutRepository {
        val r = spaces.of(id); val s = settings.current()
        if (r.isEmpty() && !r.recoverIfEmpty(s.columns, s.rows)) {
            val m = focus.current().modes.first { it.id == id }; val list = apps.apps.filterNotNull().first(); val cats = db.apps().prefsNow().associate { it.app to it.category }; val out = db.apps().prefsNow().filter { it.hidden }.map { it.app }.toSet()
            val ok = list.filter { a -> val k = a.key.toString(); k !in out && m.allows(k, AppCategory.entries.firstOrNull { it.name == cats[k] } ?: a.category) }.map { it.key }.toSet()
            val items = base.items(); fun keys(c: (ItemEntity) -> Boolean) = items.filter { it.type == ItemType.APP && c(it) }.mapNotNull { it.appKey }
            val phone = list.filter { it.key.pkg in enforcer.alwaysShown && !it.isWork }.map { it.key }.take(1)
            val dock = (phone + keys { it.container == Container.DOCK }.filter { it in ok }).distinct().take(s.dockCount - 1)
            val home = (keys { it.container == Container.DESKTOP }.filter { it in ok } + if (m.filter == AppFilter.ONLY) ok.sortedBy { k -> list.first { it.key == k }.label.lowercase() } else emptyList()).distinct() - dock.toSet()
            r.seed(dock, home.take(s.columns * (s.rows - 1)), s.columns, s.rows)
        } else r.repair(s.columns, s.rows)
        return r
    }

    /** Removes a focus with its pages and picture. */
    fun deleteMode(id: String) { scope.launch { focus.change { s -> s.copy(modes = s.modes.filter { it.id != id }, session = s.session?.takeIf { it.mode != id }) }; delay(300); spaces.delete(id).forEach(widgets::release); com.uxlancher.launcher.design.WallpaperFiles.delete(app, "photo:$id") } }

    private suspend fun firstLayout() {
        val s = settings.current(); val list = apps.apps.filterNotNull().first()
        if (base.isEmpty() && !base.recoverIfEmpty(s.columns, s.rows)) {
            val pm = app.packageManager
            fun first(vararg i: Intent): AppKey? = i.firstNotNullOfOrNull { x -> pm.resolveActivity(x, 0)?.activityInfo?.packageName?.let { p -> list.firstOrNull { it.key.pkg == p && !it.isWork }?.key } }
            val dock = listOfNotNull(first(Intent(Intent.ACTION_DIAL)), first(Intent(AlarmClock.ACTION_SHOW_ALARMS)), first(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))).distinct()
            val picks = listOfNotNull(first(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))), first(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))), first(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))), first(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))),
                list.firstOrNull { it.key.pkg == "com.android.vending" }?.key, first(Intent(android.provider.Settings.ACTION_SETTINGS))) + listOf(AppCategory.PHOTOS, AppCategory.AUDIO, AppCategory.PRODUCTIVITY).mapNotNull { c -> list.firstOrNull { it.category == c && !it.isWork }?.key }
            base.seed(dock, picks.distinct().filter { it !in dock }.take(8), s.columns, s.rows)
        } else base.repair(s.columns, s.rows)
        // Ids left over from a crash between "bind" and "save" would otherwise leak.
        val used = layouts().flatMap { it.items() }.map { it.widgetId }.filter { it != 0 }.toSet()
        withContext(Dispatchers.IO) { widgets.releaseOrphans(used) }
    }

    /** In "Home Screen only" mode every visible app has a place on a page, new ones included. */
    private suspend fun keepAllAppsOnHome() {
        home.filterNotNull().filter { it.space.isEmpty() && it.lockedBy == null }.map { m -> if (m.settings.drawer != DrawerLayout.HOME_ONLY) null else m.visible.map { it.key.toString() } }.distinctUntilChanged().collectLatest { all ->
            if (all == null) return@collectLatest
            val s = settings.current(); val have = base.items().filter { it.type == ItemType.APP }.mapNotNull { it.app }.toSet()
            all.filter { it !in have }.forEach { base.add(ItemEntity(type = ItemType.APP, container = Container.DESKTOP, app = it), s.columns, s.rows) }
        }
    }

    fun trim(level: Int) { icons.trim(level); if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && gemmaEngine.isInitialized()) gemmaEngine.value.release() }

    fun settingsDeps() = SettingsDeps(settings, apps, icons, base, db.apps(), weather, nano, gemma, BackupManager(settings, base, db, tasks, focus, spaces), Flavor.access, Flavor.FULL, "Version ${BuildInfo.name(app)}",
        app.resources.openRawResource(R.raw.licences).bufferedReader().use { it.readText() }, scope, { wallpaperVersion.value++ }, { layout.addPage(PageKind.SMART, 0) }, { settings.current().let { s -> layouts().forEach { it.repair(s.columns, s.rows) } } }, focus, screenTime, ::deleteMode, { enforcer.canRestrict(it) }) { a, ok -> confirmScreenLock(a, "Confirm that it is you", ok) }
}

private object BuildInfo { fun name(c: Context) = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty() }
