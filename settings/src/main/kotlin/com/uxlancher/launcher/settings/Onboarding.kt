package com.uxlancher.launcher.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.DrawerLayout
import com.uxlancher.launcher.core.ThemeMode
import com.uxlancher.launcher.design.*

/** One question per screen, every one can be skipped, and progress survives rotation and process death. */
@Composable
fun Onboarding(d: SettingsDeps, onDone: () -> Unit) {
    val steps = remember { listOf("welcome", "home", "look", "drawer") + Accesses.basic.filter { it.permission != null || it.screen != null }.map { "p:" + it.id } + listOf("model", "done") }
    var i by rememberSaveable { mutableIntStateOf(0) }; val s = d.store.state.collectAsState().value ?: return
    val ctx = LocalContext.current; val n = rememberResumes(); var k by remember { mutableIntStateOf(0) }
    fun next() { if (i < steps.lastIndex) i++ else onDone() }
    val ask = rememberAsk { k++; val a = Accesses.basic.firstOrNull { "p:" + it.id == steps[i] }; if (a != null && a.granted(ctx)) next() }
    val home = rememberDefaultLauncherAsk { k++ }; val isHome = remember(n, k) { d.apps.isDefaultLauncher() }
    BackHandler(i > 0) { i-- }
    val spec = Springs.pick(Springs.settle<androidx.compose.ui.unit.IntOffset>())
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Alignment.Center) {
        AnimatedContent(steps[i], transitionSpec = { (slideInHorizontally(spec) { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally(spec) { -it / 3 } + fadeOut()) }, label = "step") { step ->
            GlassCard(Modifier.widthIn(max = 460.dp).fillMaxWidth(), 36.dp, LocalUx.current.glassStrong) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    when {
                        step == "welcome" -> { Head(Glyphs.Spark, "Welcome to UX Launcher", "A calm home for your apps, your day and a helper that runs on your phone. Setup takes about a minute."); Buttons("Get started", ::next) }
                        step == "home" -> { Head(Glyphs.Hand, if (isHome) "You are all set as Home" else "Make it your Home app", if (isHome) "The Home button now opens UX Launcher." else "Android will ask you to confirm. You can change back at any time in Android settings."); if (isHome) Buttons("Continue", ::next) else Buttons("Set as Home app", home, "Not now", ::next) }
                        step == "look" -> { Head(Glyphs.Sun, "Choose a look", "This can follow Android's light and dark mode."); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ThemeMode.entries.forEach { t -> Chip(t.title, selected = s.theme == t) { d.set { it.copy(theme = t) } } } }; Buttons("Continue", ::next) }
                        step == "drawer" -> { Head(Glyphs.Apps, "How do you like your apps?", "Swipe up on Home to see all apps. You can change this later."); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { DrawerLayout.entries.forEach { t -> Chip(t.title, selected = s.drawer == t) { d.set { it.copy(drawer = t) } } } }; Buttons("Continue", ::next) }
                        step == "model" -> { Head(Glyphs.Spark, "The assistant", "It works right away with built-in rules. A model on your phone understands more ways of asking. You can also set this up later."); ModelGroup(d); Buttons("Continue", ::next) }
                        step == "done" -> { Head(Glyphs.Check, "Ready", "Swipe up for apps and down for search. Hold an empty spot for wallpaper, widgets and settings."); Buttons("Go to Home", onDone) }
                        else -> Accesses.basic.first { "p:" + it.id == step }.let { a -> val ok = remember(n, k) { a.granted(ctx) }; Head(a.icon, a.title, a.why); Text(a.without, style = MaterialTheme.typography.bodyMedium, color = LocalUx.current.inkSoft, textAlign = TextAlign.Center); if (ok) Buttons("Allowed. Continue", ::next) else Buttons("Allow", { ask(a) }, "Not now", ::next) }
                    }
                }
            }
        }
    }
}

@Composable private fun Head(icon: ImageVector, title: String, text: String) { Glyph(icon, null, size = 40.dp, tint = LocalUx.current.accent); Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center); Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
@Composable private fun Buttons(a: String, onA: () -> Unit, b: String? = null, onB: () -> Unit = {}) = Column(Modifier.fillMaxWidth()) { PillButton(a, Modifier.fillMaxWidth(), onClick = onA); if (b != null) PillButton(b, Modifier.fillMaxWidth(), primary = false, onClick = onB) }
