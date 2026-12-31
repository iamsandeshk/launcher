package com.uxlancher.launcher

import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.layouts.*
import com.uxlancher.launcher.settings.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val g get() = rule.activity.graph; private val now get() = System.currentTimeMillis()
    private fun shot(n: String) = rule.onRoot().captureRoboImage("build/screens/$n.png")
    private fun until(what: String, f: () -> Boolean) = rule.waitUntil(what, 10_000) { shadowOf(Looper.getMainLooper()).idle(); f() }
    @Before fun ready() { until("stores") { g.settings.state.value != null && g.focus.state.value != null } }
    @Composable private fun Frame(s: LauncherSettings = LauncherSettings(), content: @Composable BoxScope.() -> Unit) = UxTheme(s) { val b = rememberBackdrop(); CompositionLocalProvider(LocalBackdrop provides b) { Box(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().backdropSource(b)) { WallpaperView(s.wallpaper) }; content() } } }
    private fun running(id: String, f: (FocusMode) -> FocusMode = { it }) = FocusEngine.start(FocusState().let { s -> s.copy(modes = s.modes.map { if (it.id == id) f(it) else it }) }, id, now - 8 * 60_000)

    @Test fun cardOnTheSmartPage() {
        val a = FakeSmart(); val s = running("study").let { it.copy(session = it.session!!.copy(goal = "Chapter four")) }
        rule.setContent { Frame(LauncherSettings(wallpaper = "preset:lagoon")) { SmartHome(Sample.smart().copy(focus = s), a, false, Modifier.padding(vertical = 28.dp)) } }; rule.waitForIdle(); shot("focus-home")
        rule.onNodeWithText("In focus").assertExists(); rule.onNodeWithText("Round 1 of 4 · Chapter four").assertExists(); rule.onNodeWithText("Pause").performClick(); assertEquals(listOf("pause true"), a.log)
    }
    @Test fun pillSaysEverything() { rule.setContent { Frame(LauncherSettings(wallpaper = "preset:midnight", theme = ThemeMode.DARK)) { FocusPill(running("work").copy(timer = TimerRun(TimerPlan(), now, now)), Modifier.align(Alignment.Center)) {} } }; shot("focus-pill"); rule.onNodeWithContentDescription("Work, Round 1 of 4, paused, 25:00").assertHasClickAction() }

    private val act by lazy { Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)).get() }
    private fun showPage(wallpaper: String = "preset:silk") { rule.setContent { Frame(LauncherSettings(wallpaper = wallpaper)) { Box(Modifier.fillMaxSize().then(if (g.focus.state.collectAsState().value!!.session != null) Modifier.background(androidx.compose.ui.graphics.Color.Black) else Modifier)) { FocusPage(g, act, false) } } }; rule.waitForIdle() }
    private val st get() = g.focus.state.value!!

    @Test fun aStrictFocusIsConfirmedAndEndsWithATokenOnly() {
        runBlocking { g.tasks.add("Write report", null, false) }; showPage(); shot("focus-page")
        rule.onNodeWithText("Work").performScrollTo().performClick(); rule.waitForIdle(); assertNull("only asked so far", st.session); shot("focus-start")
        rule.onNodeWithText("No end").assertDoesNotExist(); rule.onNodeWithText("8 h").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("+ 5").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Start Work").performScrollTo().performClick(); until("work") { st.session != null }; assertEquals("work", st.session!!.mode); assertEquals(480 * 60_000L, st.session!!.endsAt!! - st.session!!.startedAt)
        rule.waitForIdle(); rule.onNodeWithText("Work session").assertExists(); shot("session-ring")
        for (n in TimerFace.entries.drop(1)) { rule.runOnIdle { runBlocking { g.focus.change { it.copy(face = n) } } }; until("face") { st.face == n }; rule.waitForIdle(); shot("session-" + n.name.lowercase()) }
        rule.onNodeWithText("Tasks").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("Write report").performScrollTo().performClick(); until("goal") { st.session?.goal == "Write report" }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Mark Write report as done").performScrollTo().performClick(); until("task done") { runBlocking { g.tasks.allNow() }.single().state == TaskState.DONE }; rule.waitForIdle()
        rule.onNodeWithText("Exit token (3)").performClick(); rule.waitForIdle(); shot("session-token"); rule.onNodeWithText("Stay focused").performScrollTo().performClick(); rule.waitForIdle(); assertNotNull(st.session)
        rule.onNodeWithText("Exit token (3)").performClick(); rule.waitForIdle(); rule.onNodeWithText("Use token and end").performScrollTo().performClick(); until("ended") { st.session == null }; assertEquals(2, FocusEngine.tokensLeft(st, now))
        // With all of them used there is no way to end it.
        runBlocking { g.focus.change { it.copy(tokensUsed = List(3) { now }) }; g.focus.start("work", 60) }; until("again") { st.session != null }; rule.waitForIdle(); rule.onNodeWithText("Exit token (0)").performClick(); rule.waitForIdle(); rule.onNodeWithText("No exit tokens left").assertExists(); rule.onNodeWithText("Use token and end").assertDoesNotExist()
    }
    @Test fun sleepHasATimeANoteAndThePhoneOnly() {
        showPage(); rule.onNodeWithText("Sleep").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("1 h").performScrollTo().performClick(); rule.waitForIdle(); shot("sleep-start"); rule.onNodeWithText("− 30").assertIsNotEnabled()
        rule.onNodeWithText("Start Sleep").performScrollTo().performClick(); until("sleep") { st.sleeping }; assertEquals(60 * 60_000L, st.session!!.endsAt!! - st.session!!.startedAt); rule.waitForIdle()
        rule.onNodeWithText("Phone").assertHasClickAction(); rule.onNodeWithText("Tasks").assertDoesNotExist(); rule.onNodeWithText("Focus apps").assertDoesNotExist()
        rule.onNodeWithContentDescription("Night note").performScrollTo().performTextInput("Water the plants"); until("note") { rule.mainClock.advanceTimeBy(700); st.nights.singleOrNull()?.text == "Water the plants" }; rule.waitForIdle(); shot("sleep")
        runBlocking { g.focus.useToken() }; until("awake") { st.session == null }; rule.waitForIdle(); rule.onNodeWithText("Water the plants").performScrollTo().assertIsDisplayed(); shot("night-notes")
        rule.onNodeWithContentDescription("Delete this note").performScrollTo().performClick(); rule.waitForIdle(); assertEquals(1, st.nights.size); rule.onNodeWithText("Delete").performClick(); until("deleted") { st.nights.isEmpty() }
    }
    @Test fun aLooseFocusStillAsksFirst() {
        runBlocking { g.focus.mode("work") { it.copy(strict = false, exit = ExitLock.PHRASE) }; g.focus.start("work") }; until("on") { st.guarded }; showPage()
        rule.onNodeWithText("End Work").performClick(); rule.waitForIdle(); shot("focus-exit"); rule.onNodeWithText("End focus").assertIsNotEnabled()
        val r = ActionRunner(rule.activity, g, {}, {}); assertTrue(r.run(com.uxlancher.launcher.ai.AssistantAction.Focus("sleep")).contains("locked")); assertEquals("work", st.session?.mode)
        rule.onNodeWithContentDescription("Sentence").performScrollTo().performTextInput(EXIT_PHRASE); rule.waitForIdle(); rule.onNodeWithText("End focus").performScrollTo().performClick(); until("ended") { st.session == null }
        // The assistant never starts a strict focus without a tap on the page.
        r.run(com.uxlancher.launcher.ai.AssistantAction.Focus("reading", 45)); assertNull(st.session); assertEquals("reading" to 45, g.toStart.value); g.toStart.value = null
    }
    @Test fun aTimerAloneRunsAndStops() {
        showPage(); rule.onNodeWithText("Start timer").performScrollTo().performClick(); until("timer") { st.timer != null }; rule.waitForIdle(); rule.onNodeWithText("Pause").performScrollTo().performClick(); until("paused") { st.timer!!.pausedAt != null }
        rule.waitForIdle(); rule.onNodeWithText("Stop timer").performClick(); until("stopped") { st.timer == null }
    }
    @Test fun theNoteIsSaved() { showPage(); rule.onNodeWithContentDescription("Quick note").performScrollTo().performTextInput("Call the bank"); until("note") { rule.mainClock.advanceTimeBy(700); st.note == "Call the bank" } }

    @Test fun blockScreens() {
        var gate by mutableStateOf<Gate>(Gate.Focus(FocusMode.presets[0].copy(strict = false))); val opened = ArrayList<Int>(); var home = 0; rule.mainClock.autoAdvance = false
        rule.setContent { Frame(LauncherSettings(wallpaper = "preset:aurora")) { BlockCard(gate, "Chess", {}, { home++ }, {}, { opened += it }) } }; rule.mainClock.advanceTimeBy(500); shot("block-focus")
        rule.onNodeWithText("5 more min").assertIsNotEnabled(); repeat(11) { rule.mainClock.advanceTimeBy(1000) }; rule.onNodeWithText("5 more min").assertIsEnabled().performClick(); assertEquals(listOf(5), opened)
        gate = Gate.Limit(AppRule(30, strict = true), 42); rule.mainClock.advanceTimeBy(1000); rule.onNodeWithText("You used it for 42 min. Your limit is 30 min a day.").assertExists(); rule.onNodeWithText("5 more min").assertDoesNotExist(); shot("block-limit")
        gate = Gate.Lock; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeBy(1000); rule.onNodeWithText("Unlock").performClick(); assertEquals(0, opened.last()); rule.onNodeWithText("Back to Home").performClick(); assertEquals(1, home)
    }
    /** From the saved focus to what Home shows, and back. */
    @Test fun homeFollowsTheFocus() {
        // Android's app list is the only part that is made up here.
        @Suppress("UNCHECKED_CAST") val apps = AppRepository::class.java.getDeclaredField("_apps").apply { isAccessible = true }.get(g.apps) as kotlinx.coroutines.flow.MutableStateFlow<List<AppInfo>?>
        until("first load") { apps.value != null }; apps.value = listOf("p.social", "p.doc").map { AppInfo(AppKey(it, "$it.Main"), it, android.os.Process.myUserHandle()) }; until("apps") { g.home.value?.apps?.size == 2 }
        val social = g.home.value!!.apps.keys.first { "social" in it }; val doc = g.home.value!!.apps.keys.first { "doc" in it }
        runBlocking { g.base.add(ItemEntity(type = ItemType.APP, container = Container.DESKTOP, app = social), 4, 6); g.base.add(ItemEntity(type = ItemType.APP, container = Container.DESKTOP, app = doc), 4, 6) }
        until("items") { g.home.value!!.layout.items.size >= 2 }; val usual = g.home.value!!
        runBlocking { g.focus.change { s -> s.copy(modes = listOf(FocusMode("a", "Aim", wallpaper = "preset:midnight", filter = AppFilter.ONLY, apps = setOf(doc), strict = false), FocusMode("b", "Own", filter = AppFilter.ONLY, apps = setOf(doc), ownHome = true), FocusMode("c", "Hard", filter = AppFilter.ONLY, apps = setOf(doc)))) }; g.focus.start("a") }
        until("focus") { g.home.value!!.lockedBy == "Aim" }; g.home.value!!.let { m -> assertEquals(setOf(social), m.hidden); assertEquals(listOf(doc), m.layout.items.mapNotNull { it.app }); assertEquals("preset:midnight", m.settings.wallpaper); assertEquals(ThemeMode.DARK, m.settings.theme); assertTrue(m.settings.layoutLocked); assertEquals("", m.space) }
        // Opening from Home: the hidden app is held back, the other one opens.
        val held = ArrayList<String>()
        fun check(k: String) { g.enforcer.check(g.home.value!!.apps.getValue(k), { held.add("open") }) { held.add("block") } }
        check(social); until("gate") { held.size == 1 }; check(doc); until("gate 2") { held.size == 2 }; assertEquals(listOf("block", "open"), held)
        // A strict one opens nothing and offers nothing, not even with extra minutes left over.
        runBlocking { g.focus.stop(); g.focus.start("c", 60); g.focus.allow("p.social", 15) }; until("strict") { g.home.value!!.lockedBy == "Hard" }; held.clear(); check(social); check(doc); until("doc") { held.isNotEmpty() }; repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }; assertEquals(listOf("open"), held)
        assertTrue(runBlocking { g.enforcer.gate(g.home.value!!.apps.getValue(social)) } is Gate.Focus); runBlocking { g.focus.stop() }
        runBlocking { g.focus.start("b") }; until("own pages") { g.home.value!!.space == "b" }; assertNotSame(g.base, g.layout)
        g.home.value!!.let { m -> assertNull(m.lockedBy); assertEquals(setOf(social), m.hidden); assertEquals(listOf(doc), m.layout.items.mapNotNull { it.app }) }
        runBlocking { g.layout.remove(g.layout.items().map { it.id }); g.focus.stop() }; until("usual") { g.home.value!!.space == "" && g.home.value!!.hidden.isEmpty() }
        assertEquals("nothing done in a focus touches the usual pages", usual.layout, g.home.value!!.layout); assertEquals(usual.settings, g.home.value!!.settings)
        g.deleteMode("b"); until("deleted") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); !g.spaces.exists("b") }
    }
    @Test fun choosingAppsAndLimits() {
        rule.setContent { Frame { SettingsScreen(g.settingsDeps(), "mode:work") {} } }; rule.waitForIdle()
        rule.onNodeWithText("Own pages and dock").performScrollTo().performClick(); until("own") { g.focus.state.value!!.modes.first().ownHome }
        rule.onNodeWithText("Start by itself").performScrollTo().performClick(); until("schedule") { g.focus.state.value!!.modes.first().schedule.on }; rule.waitForIdle(); rule.onNodeWithContentDescription("Saturday").performScrollTo().performClick(); until("saturday") { 6 in g.focus.state.value!!.modes.first().schedule.days }; shot("settings-mode-schedule")
        runBlocking { g.focus.stop() }
    }
}
