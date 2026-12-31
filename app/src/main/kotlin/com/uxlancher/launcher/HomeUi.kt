package com.uxlancher.launcher

import android.app.WallpaperManager
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.gestures.DragController
import com.uxlancher.launcher.gestures.GestureClassifier
import com.uxlancher.launcher.gestures.HomeGestureCallbacks
import com.uxlancher.launcher.gestures.dragHost
import com.uxlancher.launcher.gestures.homeGestures
import com.uxlancher.launcher.layouts.*
import com.uxlancher.launcher.search.Target
import com.uxlancher.launcher.settings.Accesses
import com.uxlancher.launcher.settings.Onboarding
import com.uxlancher.launcher.settings.rememberAsk
import com.uxlancher.launcher.widgets.AppIcon
import com.uxlancher.launcher.widgets.LocalWidgetHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

enum class Layer { NONE, SEARCH, ASSISTANT, MENU, PAGES, WIDGETS, TASKS }

/** What is open on top of home. Survives configuration changes because the activity does. */
@Stable
class HomeUi {
    val st = HomeState()
    var layer by mutableStateOf(Layer.NONE)
    var query by mutableStateOf("")
    var voice by mutableStateOf(false)
    var firstQuestion by mutableStateOf<String?>(null)
    val drawer = Animatable(0f)
    /** Asks for the Focus page, which is left of the first one. */
    var toFocus by mutableStateOf(false)
    var settle by mutableStateOf<Long?>(null)
    var resumes by mutableIntStateOf(0)
    var pager: PagerState? = null; var scope: CoroutineScope? = null; var pages: List<PageEntity> = emptyList()
    val pageId: Long? get() = pager?.currentPage?.let(pages::getOrNull)?.takeIf { it.kind == PageKind.GRID }?.id
    var spring: androidx.compose.animation.core.SpringSpec<Float> = Springs.settle()

    fun openSearch(q: String = "") { query = q; layer = Layer.SEARCH }
    fun openAssistant(withVoice: Boolean = false, question: String? = null) { voice = withVoice; firstQuestion = question; layer = Layer.ASSISTANT }
    fun openDrawer(v: Float = 0f) { scope?.launch { drawer.animateTo(1f, spring, v) } }
    fun closeDrawer(v: Float = 0f) { scope?.launch { drawer.animateTo(0f, spring, v) } }
    fun closeDrawerNow() { scope?.launch { drawer.snapTo(0f) } }
    /** The Home button: close everything, and go to the first page if nothing was open. */
    fun home(reset: Boolean) {
        val busy = layer != Layer.NONE || drawer.targetValue > 0f || st.openFolder != null || st.selecting || st.drag.menuVisible || st.resizing != null
        while (st.back()) Unit
        layer = Layer.NONE; closeDrawer()
        if (reset && !busy) scope?.launch { pager?.animateScrollToPage(HOME) }
    }
    companion object { /** Where the first page is, after the Focus page. */ const val HOME = 1 }
    fun findIcon(m: HomeModel, app: String): ItemEntity? = findIcon(m) { it.app == app }
    /** Only icons that are on screen now: this page or the dock, including folders there. */
    fun findIcon(m: HomeModel, match: (ItemEntity) -> Boolean): ItemEntity? {
        val here = pageId?.let(m.layout::page).orEmpty() + m.layout.dock
        return here.firstOrNull { it.type == ItemType.APP && match(it) } ?: here.firstOrNull { f -> f.type == ItemType.FOLDER && m.layout.children(f.id).any(match) }
    }
}

@Composable
private fun rememberMinute(): State<LocalDateTime> {
    val now = remember { mutableStateOf(LocalDateTime.now()) }; val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { now.value = LocalDateTime.now(); delay(60_000L - System.currentTimeMillis() % 60_000 + 20) } } }
    return now
}

/** Whether text on the wallpaper should be white. */
@Composable
private fun rememberLightText(s: LauncherSettings, version: Int, dark: Boolean): Boolean {
    val ctx = LocalContext.current
    val darkPicture by produceState(false, s.wallpaper, version) {
        value = withContext(Dispatchers.IO) { runCatching { when (s.wallpaper) {
            "photo", "photo:${s.wallpaper.substringAfter(':', "")}" -> WallpaperFiles.load(ctx, s.wallpaper)?.asAndroidBitmap()?.let { b -> val t = android.graphics.Bitmap.createScaledBitmap(if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b, 12, 24, true); var sum = 0f; for (y in 0 until 24) for (x in 0 until 12) sum += Color(t.getPixel(x, y)).luminance(); sum / 288 < 0.36f } ?: false
            "system" -> if (Build.VERSION.SDK_INT >= 27) WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()?.let { Color(it).luminance() < 0.36f } ?: true else true
            else -> Preset.of(s.wallpaper)?.night == true } }.getOrDefault(false) }
    }
    return dark || darkPicture
}

@Composable
fun LauncherRoot(g: Graph, ui: HomeUi, act: MainActivity) {
    val m = g.home.collectAsStateWithLifecycle().value ?: return
    if (m.layout.pages.isEmpty()) return
    val s = m.settings; val st = ui.st; val ux = LocalUx.current; val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    val pager = rememberPagerState(HomeUi.HOME) { m.layout.pages.size + HomeUi.HOME }; val backdrop = rememberBackdrop(); val version by g.wallpaperVersion.collectAsState()
    val light = rememberLightText(s, version, ux.dark); val now by rememberMinute(); val owner = LocalLifecycleOwner.current
    val focus by g.focus.state.collectAsStateWithLifecycle()
    ui.pager = pager; ui.scope = scope; ui.pages = listOf(LeadPage) + m.layout.pages; ui.spring = Springs.pick(Springs.settle())
    LaunchedEffect(ui.toFocus) { if (ui.toFocus) { ui.layer = Layer.NONE; ui.closeDrawer(); try { pager.animateScrollToPage(0) } finally { ui.toFocus = false } } }
    val page = ui.pages.getOrNull(pager.currentPage); val model by rememberUpdatedState(m)
    val covered = ui.drawer.value > 0.999f || ui.layer == Layer.SEARCH || ui.layer == Layer.WIDGETS
    val running = focus?.let { it.session != null || it.timer != null } == true; val onFocus = pager.currentPage == 0
    val away by remember { derivedStateOf { pager.currentPage == 0 && pager.currentPageOffsetFraction == 0f } }; var foot by remember { mutableStateOf(112.dp) }; val density = LocalDensity.current
    fun near() = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
    BarColours(act, dark = if (ui.drawer.value > 0.6f || ui.layer == Layer.SEARCH || ui.layer == Layer.WIDGETS) ux.dark else light || onFocus && running)

    fun perform(b: GestureBinding) { when (b.action) {
        LauncherAction.NONE -> Unit; LauncherAction.APP_DRAWER -> if (s.drawer == DrawerLayout.HOME_ONLY) ui.openSearch() else ui.openDrawer(); LauncherAction.SEARCH -> ui.openSearch(); LauncherAction.ASSISTANT -> ui.openAssistant(); LauncherAction.HOME_MENU -> ui.layer = Layer.MENU
        LauncherAction.SETTINGS -> act.settings(); LauncherAction.WALLPAPER -> act.settings("wallpaper"); LauncherAction.WIDGETS -> if (s.layoutLocked) ctx.toast("Your layout is locked.") else ui.layer = Layer.WIDGETS
        LauncherAction.TOGGLE_DARK -> g.scope.launch { g.settings.update { it.copy(theme = if (ux.dark) ThemeMode.LIGHT else ThemeMode.DARK) } }; LauncherAction.FOCUS -> ui.toFocus = true; LauncherAction.TOGGLE_LOCK -> if (m.lockedBy != null) ctx.toast("${m.lockedBy} keeps the layout locked.") else { g.scope.launch { g.settings.update { it.copy(layoutLocked = !s.layoutLocked) } }; ctx.toast(if (s.layoutLocked) "Layout unlocked." else "Layout locked.") }
        LauncherAction.OPEN_APP -> m.apps[b.app?.toString()]?.let { act.launch(it, Rect.Zero) } ?: ctx.toast("This app is no longer installed.")
        else -> if (!Flavor.perform(b.action)) { ctx.toast("Turn on the gesture service first."); act.settings("permissions") }
    } }
    val run by rememberUpdatedState(::perform)
    val height = remember { mutableFloatStateOf(1f) }
    val gestures = remember { object : HomeGestureCallbacks {
        private var from = 0f; private var pulled = 0f
        override fun onSwipeStart(g: LauncherGesture): Boolean { val x = model.settings; if (g != LauncherGesture.SWIPE_UP || x.binding(g).action != LauncherAction.APP_DRAWER || x.drawer == DrawerLayout.HOME_ONLY) return false; from = ui.drawer.value; pulled = 0f; return true }
        private val at get() = (from + pulled / height.floatValue).coerceIn(0f, 1f)
        override fun onDrag(dy: Float) { pulled -= dy; val to = at; scope.launch { ui.drawer.snapTo(to) } }
        // Judged by the finger, since the drawn position is behind it when frames are slow.
        override fun onDragEnd(velocityY: Float) { val v = -velocityY / height.floatValue; if (GestureClassifier.shouldOpen(at * 2.2f, -velocityY)) ui.openDrawer(v) else ui.closeDrawer(v) }
        override fun onGesture(g: LauncherGesture) = run(model.settings.binding(g))
    } }
    DisposableEffect(st) {
        st.drag.listener = object : DragController.Listener<DragPayload> {
            override fun onDragStart(payload: DragPayload) { st.target = DropTarget.None; if (payload.fromDrawer) { ui.closeDrawer(); if (ui.layer == Layer.WIDGETS) ui.layer = Layer.NONE; if (ui.pageId == null) model.layout.pages.indexOfFirst { it.kind == PageKind.GRID }.takeIf { it >= 0 }?.let { scope.launch { pager.animateScrollToPage(it + HomeUi.HOME) } } } }
            override fun onDragMove(payload: DragPayload, at: Offset) { val t = st.resolve(payload, st.drag.center, at, model, ui.pageId); if (t != st.target) st.target = t }
            override fun onDrop(payload: DragPayload, at: Offset) { val t = st.target; st.target = DropTarget.None; act.drop(payload, t, st.selection.toList()) }
            override fun onDragCancel(payload: DragPayload) { st.target = DropTarget.None }
        }
        onDispose { st.drag.listener = null }
    }

    var resumed by remember { mutableStateOf(false) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { resumed = true; try { kotlinx.coroutines.awaitCancellation() } finally { resumed = false } } }
    val tilt = rememberTilt(resumed && !covered && s.wallpaperParallax && s.wallpaper != "system" && !LocalReduceMotion.current)
    val frost = com.uxlancher.launcher.design.rememberFrost(s.wallpaper, version)
    BackHandler { if (st.back()) Unit else if (ui.drawer.targetValue > 0f) ui.closeDrawer() else if (pager.currentPage != HomeUi.HOME) scope.launch { pager.animateScrollToPage(HomeUi.HOME) } }

    CompositionLocalProvider(LocalWidgetHost provides g.widgets, LocalGlass provides GlassConfig(s.glass, s.glassBlur, s.glassRefraction, s.glassMilk), LocalBackdrop provides if (s.wallpaper == "system") null else backdrop, com.uxlancher.launcher.design.LocalFrost provides frost) {
        Box(Modifier.fillMaxSize().dragHost(st.drag)) {
            if (s.wallpaper != "system") Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
                // A focus with its own picture fades in instead of jumping.
                androidx.compose.animation.Crossfade(s.wallpaper, animationSpec = androidx.compose.animation.core.tween(if (LocalReduceMotion.current) 0 else 700), label = "wallpaper") { id -> WallpaperView(id, version = version, scroll = { (pager.currentPage + pager.currentPageOffsetFraction) / m.layout.pages.size }, tilt = { tilt.value }, depth = s.wallpaperDepth) }
                // The running focus is on black, which comes in with its page.
                if (running) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - near() }.background(Color.Black))
                if (WallpaperFiles.isPhoto(s.wallpaper) && ux.dark) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            }
            if (!s.onboarded) { val deps = remember { g.settingsDeps() }; Onboarding(deps) { g.scope.launch { g.settings.update { it.copy(onboarded = true) } } }; return@Box }

            // Sleep: this screen is all there is. Nothing of Home can be reached until it is over.
            focus?.let { f -> if (f.sleeping) {
                LaunchedEffect(Unit) { while (st.back()) Unit; ui.layer = Layer.NONE; ui.closeDrawerNow(); st.drag.cancel(); pager.scrollToPage(0) }
                BarColours(act, dark = true); BackHandler { }
                Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) { OnBlack(g) { RunningFocus(g, act, f, resumed) } }
                return@Box
            } }

            Box(Modifier.fillMaxSize().graphicsLayer { height.floatValue = size.height.coerceAtLeast(1f); val p = ui.drawer.value; alpha = 1f - p * 0.9f; val k = 1f - 0.05f * p; scaleX = k; scaleY = k }
                .homeGestures(Unit, gestures)
                // A keyboard or switch must not reach what is behind an open sheet.
                .focusProperties { onEnter = { if (ui.drawer.targetValue > 0f || ui.layer != Layer.NONE) cancelFocusChange() } }.focusGroup().then(if (ui.drawer.targetValue > 0f || covered) Modifier.clearAndSetSemantics { } else Modifier).statusBarsPadding().navigationBarsPadding()) {
                Workspace(m, st, act, pager, light, { run(model.settings.binding(it)) }, Modifier.fillMaxSize(), foot, lead = { FocusPage(g, act, resumed && pager.currentPage == 0) }) { SmartPage(g, ui, act, m, now, light) }
                // Dots and dock leave with the last ordinary page, so that the Focus page has the whole screen.
                if (!away) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { foot = with(density) { it.height.toDp() } }.graphicsLayer { val n = near(); alpha = n; translationY = (1f - n) * size.height * 0.5f }) {
                focus?.let { f -> AnimatedVisibility((f.mode != null || f.timer != null) && page?.kind == PageKind.GRID, Modifier.align(Alignment.CenterHorizontally), enter = fadeIn() + androidx.compose.animation.scaleIn(Springs.pick(Springs.bouncy()), 0.7f) + androidx.compose.animation.expandVertically(), exit = fadeOut() + androidx.compose.animation.shrinkVertically()) { FocusPill(f, Modifier.padding(top = 6.dp)) { ui.toFocus = true } } }
                PageDots(pager, ui.pages.size, light, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp), lead = true)
                Dock(m, st, act, light, Modifier.padding(horizontal = 14.dp).padding(bottom = 6.dp), frosted = page?.kind != PageKind.GRID)
                }
            }
            EdgeFlip(st, pager, ui.pages.size, HomeUi.HOME, act::addPage)
            if (s.drawer != DrawerLayout.HOME_ONLY) DrawerSheet(ui, height) { work ->
                AppDrawer(m, st, act, { ui.openSearch() }, work = work)
            }
            FolderOverlay(m, st, act)
            SelectionBar(m, st, act, ui.pageId)
            ItemPopup(m, st, act)
            DragLayer(m, st)
            ReturnLayer(m, ui)

            Overlay(ui.layer == Layer.SEARCH) { SearchScreen(m, ui.query, { q -> g.search.search(q, s, m.hidden, m.usage) }, onOpen = { r, b -> when (val t = r.target) {
                is Target.App -> { ui.layer = Layer.NONE; act.launch(t.app, b) }; is Target.Shortcut -> { ui.layer = Layer.NONE; act.shortcut(t.pkg, t.id, t.app.userHandle, Rect.Zero) }
                is Target.Open -> if (ctx.open(t.intent)) ui.layer = Layer.NONE
                is Target.Copy -> { ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Result", t.text)); if (Build.VERSION.SDK_INT < 33) ctx.toast("Copied.") }; is Target.Launcher -> { ui.layer = Layer.NONE; act.settings(t.route) } } },
                onApp = { a, b -> ui.layer = Layer.NONE; act.launch(a, b) }, onCall = { ctx.open(ActionIntents.dial(it)) }, onAction = { a -> ui.layer = Layer.NONE; ctx.toast(runner(act, g, ui).run(a)) }, onAsk = { ui.openAssistant(question = it) }, onClose = { ui.layer = Layer.NONE }) }
            Overlay(ui.layer == Layer.ASSISTANT) { val session = remember { AssistantSession(g, scope, runner(act, g, ui)).also { x -> ui.firstQuestion?.let(x::ask) } }; AssistantSheet(session, s.clipboardChips, ui.voice) { ui.layer = Layer.NONE } }
            Overlay(ui.layer == Layer.MENU) { HomeMenu(s.layoutLocked, m.lockedBy, { act.settings("wallpaper") }, { ui.layer = Layer.WIDGETS }, { ui.layer = Layer.PAGES }, { act.settings() }, { g.scope.launch { g.settings.update { it.copy(layoutLocked = !it.layoutLocked) } } }, { ui.layer = Layer.NONE }) }
            Overlay(ui.layer == Layer.PAGES) { PageEditor(m, page?.id, act::addPage, act::deletePage, act::movePage, { i -> ui.layer = Layer.NONE; scope.launch { pager.animateScrollToPage(i + HomeUi.HOME) } }, { ui.layer = Layer.NONE }) }
            Overlay(ui.layer == Layer.WIDGETS) { WidgetPicker(g.widgets, m, st, act.cell(), { i, sp -> ui.layer = Layer.NONE; act.pickWidget(i, sp) }, { ui.layer = Layer.NONE }) }
            Overlay(ui.layer == Layer.TASKS) { val tasks by g.tasks.all.collectAsState(emptyList()); val ask = rememberAsk(); TasksSheet(g.tasks, tasks, { if (!Accesses.reminders.granted(ctx)) ask(Accesses.reminders) }) { ui.layer = Layer.NONE } }
        }
    }
}

private fun runner(act: MainActivity, g: Graph, ui: HomeUi) = ActionRunner(act, g, { ui.layer = Layer.NONE; act.launch(it, Rect.Zero) }, { ui.openSearch(it) })

@Composable
private fun Overlay(on: Boolean, content: @Composable () -> Unit) { val spec = Springs.pick(Springs.settle<IntOffset>()); AnimatedVisibility(on, enter = fadeIn() + slideInVertically(spec) { it / 8 }, exit = fadeOut() + slideOutVertically(spec) { it / 8 }) { content() } }

/** The drawer follows the finger both ways and can be caught in mid-flight. */
@Composable
private fun DrawerSheet(ui: HomeUi, height: FloatState, content: @Composable (WorkState?) -> Unit) {
    val shown by remember { derivedStateOf { ui.drawer.value > 0.001f || ui.drawer.targetValue > 0f } }
    if (!shown) return
    val scope = rememberCoroutineScope(); val g = LocalContext.current.graph
    val pull = remember { FloatArray(1) { Float.NaN } } // where the finger has put the drawer; NaN when it is not being pulled
    fun move(dy: Float) { val to = ((if (pull[0].isNaN()) ui.drawer.value else pull[0]) - dy / height.floatValue).coerceIn(0f, 1f); pull[0] = to; scope.launch { ui.drawer.snapTo(to) } }
    fun release(v: Float) { val at = if (pull[0].isNaN()) ui.drawer.value else pull[0]; pull[0] = Float.NaN; val open = when { v > 900f -> false; v < -900f -> true; else -> at > 0.72f }; if (open) ui.openDrawer(-v / height.floatValue) else ui.closeDrawer(-v / height.floatValue) }
    val nested = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (source != NestedScrollSource.UserInput || available.y >= 0 || (if (pull[0].isNaN()) ui.drawer.value else pull[0]) >= 1f) return Offset.Zero; move(available.y); return Offset(0f, available.y) }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero; move(available.y); return Offset(0f, available.y) }
        override suspend fun onPreFling(available: Velocity): Velocity { if ((if (pull[0].isNaN()) ui.drawer.value else pull[0]) >= 0.999f) { pull[0] = Float.NaN; return Velocity.Zero }; release(available.y); return available }
    } }
    val apps by g.apps.apps.collectAsState(); var paused by remember { mutableStateOf(false) }; LaunchedEffect(apps, ui.resumes) { paused = g.apps.isWorkPaused() }
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().graphicsLayer { /* a fast flick makes the spring overshoot 1 */ val left = (1f - ui.drawer.value).coerceIn(0f, 1f); translationY = left * size.height; shape = RoundedCornerShape((36 * left * 4).coerceAtMost(36f).dp); clip = ui.drawer.value < 1f }
        .nestedScroll(nested).draggable(rememberDraggableState { move(it) }, Orientation.Vertical, onDragStopped = { release(it) })) {
        content(WorkState(paused) { p -> if (g.apps.setWorkPaused(p)) paused = p else ctx.toast("Android did not allow this. UX Launcher must be your Home app.") })
    }
}

/** For phones which do not hand over the closing window: the icon lands with a small bounce where the app came from. */
@Composable
private fun ReturnLayer(m: HomeModel, ui: HomeUi) {
    val id = ui.settle ?: return
    val item = m.layout.item(id); val b = ui.st.bounds[id]
    if (item == null || b == null || b.isEmpty || LocalReduceMotion.current) { SideEffect { ui.settle = null }; return }
    val t = remember(id) { Animatable(0f) }
    LaunchedEffect(id) { ui.st.returning = id; try { t.animateTo(1f, Springs.bouncy()) } finally { ui.st.returning = null; ui.settle = null } }
    val size = with(LocalDensity.current) { minOf(b.width, b.height).toDp() }
    Box(Modifier.offset { IntOffset((b.center.x - size.toPx() / 2).roundToInt(), (b.center.y - size.toPx() / 2).roundToInt()) }.size(size).graphicsLayer { val v = t.value; val k = 2.4f - 1.4f * v; scaleX = k; scaleY = k; alpha = (v * 2.5f).coerceIn(0f, 1f) }) {
        if (item.type == ItemType.FOLDER) FolderIcon(m.layout.children(id).take(4).map { m.app(it) }, size) else AppIcon(m.app(item), size)
    }
}

@Composable
private fun SmartPage(g: Graph, ui: HomeUi, act: MainActivity, m: HomeModel, now: LocalDateTime, light: Boolean) {
    val ctx = LocalContext.current; val s = m.settings
    val weather by g.weather.state.collectAsStateWithLifecycle(); val progress by g.flow.collectAsState(); val tasks by g.tasks.all.collectAsStateWithLifecycle(emptyList())
    val focus by g.focus.state.collectAsStateWithLifecycle()
    val device by remember { DeviceSignals.flow(ctx) }.collectAsStateWithLifecycle(DeviceContext())
    var asked by remember { mutableIntStateOf(0) }; val allowed = remember(asked, ui.resumes) { CalendarReader.allowed(ctx) }
    // Calendar is read when home comes back and every five minutes while it is visible.
    val events by produceState(emptyList<Event>(), ui.resumes, asked, now.minute / 5) { value = CalendarReader.upcoming(ctx) }
    val ask = rememberAsk { asked++ }
    val w = weather?.takeIf { s.weatherEnabled && System.currentTimeMillis() - it.fetchedAt < 6 * 3600_000 }
    val card = remember(now, s, progress, tasks, w, events) { DailyFlow.card(now, s, progress, tasks, w, events) }
    val alarm = remember(now, ui.resumes) { ctx.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.triggerTime?.takeIf { it - System.currentTimeMillis() < 24 * 3600_000 } }
    val model = SmartModel(now, DateFormat.is24HourFormat(ctx), w, events, allowed, card, device, tasks.count { it.state == TaskState.OPEN }, s, s.weatherLat != null || Accesses.location.granted(ctx), focus = focus, nextAlarm = alarm)
    val actions = remember(ask, s) { object : SmartActions {
        override fun clock() { ctx.open(Intent(AlarmClock.ACTION_SHOW_ALARMS), "No clock app found.") }
        override fun weather() = act.settings("weather")
        override fun event(e: Event) { ctx.open(Intent(Intent.ACTION_VIEW, android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, e.id)).putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.start).putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, e.end), "No calendar app found.") }
        override fun directions(place: String) { ctx.open(ActionIntents.maps(place, true)) }
        override fun connectCalendar() = ask(Accesses.calendar)
        override fun openCalendar() { ctx.open(Intent(Intent.ACTION_VIEW, android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(System.currentTimeMillis().toString()).build()), "No calendar app found.") }
        override fun openTasks() { ui.layer = Layer.TASKS }
        override fun addNew() { ui.layer = Layer.TASKS }
        override fun assistant() = ui.openAssistant()
        override fun voice() = ui.openAssistant(true)
        override fun flowNext(c: FlowCard) = g.setFlow(DailyFlow.advance(g.flow.value, c, LocalDate.now()))
        override fun taskDone(t: TaskEntity) { g.scope.launch { g.tasks.done(t.id) } }
        override fun taskLater(t: TaskEntity) { g.scope.launch { g.tasks.later(t.id, DailyFlow.later(LocalDateTime.now(), s)) } }
        override fun focus() { ui.toFocus = true }
        override fun focusPause(on: Boolean) { g.scope.launch { g.focus.pause(on) } }
        override fun taskSkip(t: TaskEntity) { g.scope.launch { g.tasks.skip(t.id) } }
    } }
    SmartHome(model, actions, light && !LocalUx.current.dark)
}
