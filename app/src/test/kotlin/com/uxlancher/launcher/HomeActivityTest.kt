package com.uxlancher.launcher

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.*
import com.uxlancher.launcher.core.PageKind
import com.uxlancher.launcher.layouts.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real Home activity from its first start. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActivityTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** Robolectric runs the main thread's queue only when asked, and first-run setup hops through it between database steps. */
    private fun awaitLayout(a: MainActivity) {
        rule.waitUntil("layout", 15_000) { shadowOf(Looper.getMainLooper()).idle(); a.graph.home.value?.layout?.pages?.size == 2 }; rule.waitForIdle()
    }

    @Test fun homeButtonGoesToTheFirstPage() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); val a = c.get()
        runBlocking { a.graph.settings.update { it.copy(onboarded = true) } }
        c.setup(); awaitLayout(a)
        rule.onNodeWithText("How can I help?").assertExists()
        rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * .9f, height * .3f), androidx.compose.ui.geometry.Offset(width * .1f, height * .3f), 150) }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Home page 2 of 2").assertIsDisplayed()
        // What Android does when Home is pressed on the Home app.
        c.windowFocusChanged(true).pause(); c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); c.resume(); rule.waitForIdle()
        rule.onNodeWithText("How can I help?").assertIsDisplayed(); rule.onNodeWithContentDescription("Home page 2 of 2").assertIsNotDisplayed()
        c.pause().stop().destroy()
    }

    @Test fun theFocusPageIsLeftOfTheFirstOneAndSleepClosesHome() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); val a = c.get()
        runBlocking { a.graph.settings.update { it.copy(onboarded = true) } }
        c.setup(); awaitLayout(a)
        fun swipe(from: Float, to: Float, y: Float) { rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * from, height * y), androidx.compose.ui.geometry.Offset(width * to, height * y), 150) }; rule.waitForIdle() }
        // Also over the time widget and over the empty space below it.
        for (y in listOf(.12f, .3f)) { swipe(.15f, .9f, y); rule.onNodeWithContentDescription("Focus page").assertIsDisplayed(); rule.onNodeWithText("Timer only").assertExists(); rule.onNodeWithContentDescription("Open all apps").assertDoesNotExist(); swipe(.9f, .1f, .05f); rule.onNodeWithText("How can I help?").assertIsDisplayed() }
        a.ui.toFocus = true; rule.waitForIdle(); rule.onNodeWithText("Timer only").assertExists(); assertEquals(0, a.ui.pager!!.currentPage)
        c.windowFocusChanged(true).pause(); c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); c.resume(); rule.waitForIdle(); assertEquals(HomeUi.HOME, a.ui.pager!!.currentPage)

        runBlocking { a.graph.focus.start("sleep", 60) }; rule.waitUntil("sleep", 10_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); a.graph.focus.state.value!!.sleeping }; rule.waitForIdle()
        rule.onNodeWithText("Sleep session").assertIsDisplayed(); rule.onNodeWithText("How can I help?").assertDoesNotExist(); rule.onNodeWithText("Focus apps").assertDoesNotExist()
        swipe(.9f, .1f, .5f); rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * .5f, height * .9f), androidx.compose.ui.geometry.Offset(width * .5f, height * .1f), 150) }; a.onBackPressedDispatcher.onBackPressed(); rule.waitForIdle()
        rule.onNodeWithText("Sleep session").assertIsDisplayed(); assertEquals(0f, a.ui.drawer.value); rule.onNodeWithContentDescription("Search").assertDoesNotExist()
        runBlocking { a.graph.focus.useToken() }; rule.waitUntil("awake", 10_000) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); !a.graph.focus.state.value!!.sleeping }; rule.waitForIdle(); rule.onNodeWithText("Timer only").assertExists()
        c.pause().stop().destroy()
    }

    /** A flick over a card, delivered in a few large steps as on a phone that is busy. */
    @OptIn(ExperimentalTestApi::class)
    @Test fun aQuickFlickOpensTheDrawer() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); val a = c.get()
        runBlocking { a.graph.settings.update { it.copy(onboarded = true) } }
        c.setup(); awaitLayout(a)
        rule.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * .5f, height * .58f))
            updatePointerBy(0, androidx.compose.ui.geometry.Offset(0f, -height * .2f)); moveWithHistory(listOf(-60L, -40L, -20L).map { it }, listOf(.15f, .10f, .05f).map { androidx.compose.ui.geometry.Offset(width * .5f, height * (.38f + it)) }, 80)
            up()
        }
        rule.waitForIdle(); rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        c.pause().stop().destroy()
    }

    /** Seen on a slow device: half of the movement arrives with the lift, a second late and so without speed. */
    @Test fun movementThatArrivesWithTheLiftCounts() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); val a = c.get()
        runBlocking { a.graph.settings.update { it.copy(onboarded = true) } }
        c.setup(); awaitLayout(a)
        rule.onRoot().performTouchInput {
            val x = width * .5f; down(androidx.compose.ui.geometry.Offset(x, height * .6f)); moveTo(androidx.compose.ui.geometry.Offset(x, height * .5f), 100); moveTo(androidx.compose.ui.geometry.Offset(x, height * .45f), 100)
            updatePointerTo(0, androidx.compose.ui.geometry.Offset(x, height * .2f)); advanceEventTime(1000); up()
        }
        rule.waitForIdle(); rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        c.pause().stop().destroy()
    }

    @Test fun noStripBehindTheNavigationButtonsAfterDarkModeChanges() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup(); val a = c.get()
        assertFalse(a.window.isNavigationBarContrastEnforced)
        for (mode in listOf(android.content.res.Configuration.UI_MODE_NIGHT_YES, android.content.res.Configuration.UI_MODE_NIGHT_NO)) {
            c.configurationChange(android.content.res.Configuration(a.resources.configuration).apply { uiMode = mode or android.content.res.Configuration.UI_MODE_TYPE_NORMAL })
            shadowOf(Looper.getMainLooper()).idle(); assertSame("handled without a restart", a, c.get()); assertFalse(a.window.isNavigationBarContrastEnforced)
        }
        c.pause().stop().destroy()
    }
}
