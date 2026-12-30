package com.uxlancher.launcher.baselineprofile

import android.content.Intent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val PKG = "com.uxlancher.launcher"

/** Home, a page swipe, the drawer and back: what people do all day. */
private fun MacrobenchmarkScope.journey() {
    startActivityAndWait(Intent(Intent.ACTION_MAIN).setClassName(PKG, "$PKG.MainActivity"))
    finishSetup()
    val w = device.displayWidth; val h = device.displayHeight
    device.swipe(w * 9 / 10, h / 3, w / 10, h / 3, 12); device.waitForIdle()
    device.swipe(w / 10, h / 3, w * 9 / 10, h / 3, 12); device.waitForIdle()
    device.swipe(w / 2, h * 3 / 4, w / 2, h / 5, 12); device.wait(Until.hasObject(By.desc("Search")), 5_000)
    device.swipe(w / 2, h * 3 / 4, w / 2, h / 3, 12); device.waitForIdle()
    device.pressBack(); device.waitForIdle()
}
private fun MacrobenchmarkScope.finishSetup() {
    if (!device.wait(Until.hasObject(By.text("Get started")), 3_000)) return
    repeat(20) { val b = listOf("Get started", "Go to Home", "Continue", "Not now").firstNotNullOfOrNull { device.findObject(By.text(it)) } ?: return; b.click(); device.waitForIdle() }
}

/** Run `./gradlew :app:generateBaselineProfile` with a phone (Android 13+, or rooted) connected. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()
    @Test fun generate() = rule.collect(PKG, maxIterations = 6, includeInStartupProfile = true) { pressHome(); journey() }
}

/** Startup and frame times. Compare [none] with [profile] on a real phone. */
@RunWith(AndroidJUnit4::class)
class LauncherBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    @Test fun none() = measure(CompilationMode.None())
    @Test fun profile() = measure(CompilationMode.Partial())
    private fun measure(m: CompilationMode) = rule.measureRepeated(PKG, listOf(StartupTimingMetric(), FrameTimingMetric()), m, 8, StartupMode.COLD, setupBlock = { pressHome() }) { journey() }
}
