package com.uxlancher.launcher

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.search.*
import com.uxlancher.launcher.settings.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/** Settings, setup, search and assistant with the real stores behind them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val g get() = rule.activity.graph
    private fun shot(n: String) = rule.onRoot().captureRoboImage("build/screens/$n.png")
    private fun s() = g.settings.state.value!!
    private fun until(what: String, f: () -> Boolean) = rule.waitUntil(what, 10_000) { f() }

    @Before fun ready() { until("settings") { g.settings.state.value != null } }

    @Composable private fun Frame(content: @Composable () -> Unit) { val st by g.settings.state.collectAsState(); st?.let { UxTheme(it) { val b = rememberBackdrop(); CompositionLocalProvider(LocalBackdrop provides b) { Box(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize().backdropSource(b)) { WallpaperView(it.wallpaper) }; content() } } } } }
    private fun settings(route: String) { rule.setContent { Frame { SettingsScreen(g.settingsDeps(), route) {} } }; rule.waitForIdle() }

    @Test fun everySettingsPageOpens() {
        var route by mutableStateOf("root"); val deps = g.settingsDeps()
        rule.setContent { Frame { key(route) { SettingsScreen(deps, route) {} } } }
        val pages = mapOf("root" to "Launcher settings", "look" to "Look and motion", "wallpaper" to "Wallpaper", "home" to "Home Screen", "icons" to "Icons", "drawer" to "App drawer", "gestures" to "Gestures", "search" to "Search", "assistant" to "Assistant and daily flow", "weather" to "Weather", "permissions" to "Permissions", "backup" to "Backup and restore", "hidden" to "Hidden apps", "focus" to "Focus", "mode:study" to "Edit focus", "modeapps:study" to "Choose apps", "limits" to "App limits and locks", "limit:app.none" to "Daily limit", "iconlist" to "Change one app", "about" to "About and licences")
        for ((r, title) in pages) { route = r; rule.waitForIdle(); rule.onAllNodesWithText(title).onFirst().assertIsDisplayed(); shot("settings-${r.replace(':', '-')}") }
    }
    @Test fun settingsAreSaved() {
        settings("home"); val before = s().layoutLocked
        rule.onNodeWithText("Lock layout", substring = true).performScrollTo().performClick(); until("lock") { s().layoutLocked != before }
    }
    @Test fun setupWalksThroughEveryStep() {
        var done = false; rule.setContent { Frame { Onboarding(g.settingsDeps()) { done = true } } }; rule.waitForIdle(); shot("setup-1")
        rule.onNodeWithText("Get started").performClick(); var n = 0
        while (!done && n++ < 20) {
            rule.waitForIdle(); val next = listOf("Go to Home", "Continue", "Allowed. Continue", "Not now").first { rule.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
            if (n == 2 || n == 4) shot("setup-$n"); rule.onAllNodesWithText(next).onFirst().performScrollTo().performClick()
        }
        assertTrue(done); assertTrue("one step for each permission", n >= 8)
    }

    private fun assistant(shared: String? = null): AssistantSession {
        val scope = g.scope; val s = AssistantSession(g, scope, ActionRunner(rule.activity, g, {}, {}), shared)
        rule.setContent { Frame { AssistantSheet(s, true, false) {} } }; rule.waitForIdle(); return s
    }
    private fun started(): Intent? = shadowOf(rule.activity).nextStartedActivity

    @Test fun nothingRunsBeforeATap() {
        val s = assistant(); started(); rule.onNodeWithContentDescription("Ask or tell me something").assertIsFocused()
        s.ask("call +1 650 555 0100"); until("answer") { s.turns.size == 2 && !s.busy }; rule.waitForIdle(); shot("assistant")
        assertNull("no call before a tap", started()); assertEquals("+1 650 555 0100", (s.turns[1].action as AssistantAction.Call).who)
        rule.onNodeWithText("Open dialler").performClick(); rule.waitForIdle()
        // Robolectric has no dialler installed, so the intent itself is what matters.
        val i = started(); assertEquals(Intent.ACTION_DIAL, i?.action)
    }
    @Test fun sharedTextNeverActsByItself() {
        val s = assistant("Call me on +1 650 555 0100 or mail ana@example.com"); shot("shared"); assertNull(started())
        s.ask("open settings"); until("answer") { s.turns.size == 2 && !s.busy }; assertNull(started()); assertFalse(s.turns[1].done)
    }

    @Test fun searchShowsAnswersAndCopies() {
        val got = ArrayList<SearchResult>()
        rule.setContent { Frame { SearchScreen(Sample.home(), "5 miles in km", { q -> g.search.search(q, s(), emptySet(), emptyMap()) }, { r, _ -> got += r }, { _, _ -> }, {}, {}, {}, {}) } }
        until("answer") { rule.onAllNodesWithText("8.04", substring = true).fetchSemanticsNodes().isNotEmpty() }; shot("search")
        rule.onAllNodesWithText("8.04", substring = true).onFirst().performClick(); assertTrue(got.single().target is Target.Copy)
    }
    @Test fun tasksAreParsed() { val now = LocalDateTime.of(2026, 5, 14, 12, 0); val (t, at) = parseTask("water the plants tomorrow at 9", now); assertEquals("Water the plants", t); assertEquals(LocalDateTime.of(2026, 5, 15, 9, 0), at); assertEquals("Buy milk" to null, parseTask("buy milk", now)) }
}
