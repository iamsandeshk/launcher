package com.uxlancher.launcher

import android.content.Intent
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real Home activity from its first start. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActivityTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun homeButtonGoesToTheFirstPage() {
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); val a = c.get()
        runBlocking { a.graph.settings.update { it.copy(onboarded = true) } }
        c.setup(); rule.waitUntil("layout", 15_000) { a.graph.home.value?.layout?.pages?.size == 2 }; rule.waitForIdle()
        rule.onNodeWithText("How can I help?").assertExists()
        rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * .9f, height * .3f), androidx.compose.ui.geometry.Offset(width * .1f, height * .3f), 150) }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Home page 2 of 2").assertIsDisplayed()
        // What Android does when Home is pressed on the Home app.
        c.windowFocusChanged(true).pause(); c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); c.resume(); rule.waitForIdle()
        rule.onNodeWithText("How can I help?").assertIsDisplayed(); rule.onNodeWithContentDescription("Home page 2 of 2").assertIsNotDisplayed()
        c.pause().stop().destroy()
    }
}
