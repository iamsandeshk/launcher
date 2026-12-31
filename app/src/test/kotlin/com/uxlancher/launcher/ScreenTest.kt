package com.uxlancher.launcher

import android.app.Application
import android.graphics.drawable.BitmapDrawable
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.gestures.DragController
import com.uxlancher.launcher.gestures.dragHost
import com.uxlancher.launcher.layouts.*
import com.uxlancher.launcher.widgets.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.geometry.Offset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val act = FakeActions(); private val smart = FakeSmart(); private val st = HomeState()

    private fun shot(n: String) = rule.onRoot().captureRoboImage("build/screens/$n.png")

    @Composable private fun Frame(s: LauncherSettings, content: @Composable () -> Unit) {
        val c = androidx.compose.ui.platform.LocalContext.current
        val icons = remember { IconLoader(c, AppRepository(c, CoroutineScope(Dispatchers.Default)), IconPackManager(c)) { a -> BitmapDrawable(c.resources, tile(NAMES.indexOf(a.label), a.label, 192)) }.also { it.configure(IconStyle("", s.iconShape), emptyList()) } }
        UxTheme(s) { val b = rememberBackdrop(); CompositionLocalProvider(LocalIcons provides icons, LocalIconShape provides s.iconShape, LocalBackdrop provides b, LocalGlass provides GlassConfig(s.glass, s.glassBlur, s.glassRefraction), com.uxlancher.launcher.design.LocalFrost provides com.uxlancher.launcher.design.rememberFrost(s.wallpaper)) {
            Box(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().backdropSource(b)) { WallpaperView(s.wallpaper) }; content() } } }
    }

    private fun home(s: LauncherSettings = LauncherSettings(), start: Int = 0, smartModel: SmartModel = Sample.smart(s), tweak: (HomeModel) -> HomeModel = { it }) {
        val m = tweak(Sample.home(s))
        st.drag.listener = object : DragController.Listener<DragPayload> {
            override fun onDragMove(payload: DragPayload, at: Offset) { st.target = st.resolve(payload, st.drag.center, at, m, m.layout.pages[start].id) }
            override fun onDrop(payload: DragPayload, at: Offset) = act.drop(payload, st.target, st.selection.toList())
        }
        rule.setContent { Frame(s) { val pager = rememberPagerState(start) { m.layout.pages.size }; val dark = LocalUx.current.dark
            Box(Modifier.fillMaxSize().dragHost(st.drag)) {
                Column(Modifier.fillMaxSize().padding(top = 28.dp, bottom = 20.dp)) {
                    Workspace(m, st, act, pager, dark, { act.log += "empty $it" }, Modifier.weight(1f)) { SmartHome(smartModel, smart, false) }
                    PageDots(pager, 3, dark, Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally).padding(vertical = 8.dp)); Dock(m, st, act, dark, Modifier.padding(horizontal = 14.dp), frosted = pager.currentPage == 0)
                }
                FolderOverlay(m, st, act); SelectionBar(m, st, act, 2); ItemPopup(m, st, act); DragLayer(m, st)
            } } }
        rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle()
    }

    @Test fun smartHomeLight() { home(); shot("home-light"); rule.onNodeWithText("Directions").performClick(); rule.onNodeWithText("How can I help?").performClick(); assertEquals(listOf("directions Terminal A, Gate A15", "assistant"), smart.log) }
    @Test fun smartHomeDark() { home(LauncherSettings(theme = ThemeMode.DARK)); shot("home-dark") }
    @Test fun gridPage() { home(start = 1); shot("grid"); rule.onNodeWithContentDescription("Messages").performClick(); assertEquals(listOf("launch Messages true"), act.log); rule.onNodeWithContentDescription("Widget needs to be set up again").performClick(); assertEquals("bind 101", act.log.last()) }
    @Test fun folderOpens() { home(start = 1); rule.onNodeWithContentDescription("Play, folder with 6 apps").performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle(); shot("folder"); rule.onNodeWithContentDescription("Radio").performClick(); assertTrue(act.log.last().startsWith("launch Radio")) }

    @Test fun popupThenTap() {
        home(start = 1); rule.onNodeWithContentDescription("Maps").performTouchInput { longClick() }; rule.waitForIdle(); shot("popup")
        assertTrue(st.drag.menuVisible); rule.onNodeWithText("App info").performClick(); assertEquals("info Maps", act.log.single()); assertFalse(st.drag.menuVisible)
    }
    /** The finger never lifts: long-press opens the popup, moving closes it and starts the drag. */
    @Test fun longPressMoveDrags() {
        home(start = 1); val n = rule.onNodeWithContentDescription("Maps")
        n.performTouchInput { down(center); advanceEventTime(700); move() }; rule.waitForIdle(); assertEquals(DragController.Phase.Armed, st.drag.phase); rule.onNodeWithText("App info").assertExists()
        n.performTouchInput { moveBy(Offset(0f, -60f)); moveBy(Offset(130f, -260f)) }; rule.waitForIdle(); assertTrue(st.drag.dragging); rule.onNodeWithText("App info").assertDoesNotExist(); shot("drag")
        n.performTouchInput { moveBy(Offset(140f, -332f)); up() }; rule.waitForIdle(); assertEquals(DragController.Phase.Idle, st.drag.phase); assertTrue("${act.last}", act.last is DropTarget.Cell); assertEquals(1, act.log.size)
    }
    @Test fun lockedLayoutNeverDrags() { home(LauncherSettings(layoutLocked = true), 1); val n = rule.onNodeWithContentDescription("Maps"); n.performTouchInput { down(center); advanceEventTime(700); moveBy(Offset(0f, -300f)); up() }; rule.waitForIdle(); assertFalse(st.drag.dragging); assertTrue(act.log.none { it.startsWith("drop") }); rule.onNodeWithText("Remove").assertDoesNotExist(); rule.onNodeWithText("App info").assertExists() }
    @Test fun multiSelect() {
        home(start = 1); rule.onNodeWithContentDescription("Maps").performTouchInput { longClick() }; rule.onNodeWithText("Select more").performClick(); rule.onNodeWithContentDescription("Notes").performClick(); rule.waitForIdle(); shot("select")
        rule.onNodeWithText("2 selected").assertExists(); rule.onNodeWithText("Folder").performClick(); assertEquals("folder [5, 8]", act.log.single()); assertFalse(st.selecting)
    }
    @Test fun emptySpaceMenu() { home(start = 2); rule.onNodeWithContentDescription("Home page 3 of 3").performTouchInput { longClick() }; assertEquals("empty LONG_PRESS", act.log.single()) }

    private fun drawer(l: DrawerLayout, theme: ThemeMode = ThemeMode.LIGHT) { val s = LauncherSettings(drawer = l, theme = theme); val m = Sample.home(s); rule.setContent { Frame(s) { AppDrawer(m, st, act, { act.log += "search" }) } }; rule.waitForIdle(); Thread.sleep(600); rule.waitForIdle(); shot("drawer-${l.name.lowercase()}-${theme.name.lowercase()}") }
    @Test fun bubbles() { drawer(DrawerLayout.BUBBLES); rule.onNodeWithContentDescription("Search").performClick(); assertEquals("search", act.log.single()) }
    @Test fun bubblesDark() = drawer(DrawerLayout.BUBBLES, ThemeMode.DARK)
    @Test fun library() { drawer(DrawerLayout.APP_LIBRARY); rule.onAllNodesWithText("Suggestions").assertCountEquals(1) }
    @Test fun az() = drawer(DrawerLayout.A_Z)
    @Test fun vertical() = drawer(DrawerLayout.VERTICAL)
    @Test fun paged() = drawer(DrawerLayout.PAGED)
    @Test fun menuAndPages() { val s = LauncherSettings(); var pages by mutableStateOf(false); rule.setContent { Frame(s) { if (pages) PageEditor(Sample.home(s), 2, {}, { act.log += "delete $it" }, { a, b -> act.log += "page $a to $b" }, {}, {}) else HomeMenu(false, null, {}, {}, { pages = true }, {}, {}, {}) } }; shot("menu"); rule.onNodeWithText("Pages").performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle(); shot("pages")
        rule.onNodeWithContentDescription("Move page 2 left").performClick(); assertEquals("page 2 to 0", act.log.last()); rule.onNodeWithContentDescription("Delete page 2").performClick(); assertFalse(act.log.last().startsWith("delete")); rule.onNodeWithText("Delete").performClick(); assertEquals("delete 2", act.log.last()) }
}
