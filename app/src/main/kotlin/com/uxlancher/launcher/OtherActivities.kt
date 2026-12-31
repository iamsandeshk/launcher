package com.uxlancher.launcher

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.PillButton
import com.uxlancher.launcher.design.UxTheme
import com.uxlancher.launcher.layouts.HomeSheet
import com.uxlancher.launcher.settings.SettingsScreen
import com.uxlancher.launcher.widgets.LocalIconShape
import com.uxlancher.launcher.widgets.LocalIcons
import kotlinx.coroutines.launch

@Composable
fun Themed(g: Graph, home: Boolean = false, content: @Composable (LauncherSettings) -> Unit) { val own = g.settings.state.collectAsState().value ?: return; val now by g.home.collectAsState(); val s = if (home) now?.settings ?: own else own; UxTheme(s) { CompositionLocalProvider(LocalIcons provides g.icons, LocalIconShape provides s.iconShape) { content(s) } } }

class SettingsActivity : ComponentActivity() {
    private var route by mutableStateOf("")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); fullBleed(); route = intent.getStringExtra(ROUTE).orEmpty(); val deps = graph.settingsDeps()
        setContent { Themed(graph) { s -> BarColours(this, com.uxlancher.launcher.design.LocalUx.current.dark); key(route) { SettingsScreen(deps, route) { finish() } } } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); route = i.getStringExtra(ROUTE).orEmpty() }
    companion object { const val ROUTE = "route" }
}

/** "Ask UX" in the text selection menu and in the share sheet. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); fullBleed()
        val text = (intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT))?.toString()?.trim()?.take(8000)
        if (text.isNullOrEmpty()) { toast("There is no text to work with."); finish(); return }
        val g = graph
        val runner = ActionRunner(this, g, { a -> g.enforcer.check(a, { g.apps.launch(a.key, null, null); g.enforcer.opened(a); finish() }) { startActivity(BlockActivity.intent(this, a.key.toString(), null)); finish() } }, { q -> startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.SEARCH).putExtra("q", q)); finish() })
        setContent { Themed(g) { val s = remember { AssistantSession(g, lifecycleScope, runner, text) }; AssistantSheet(s, clipboard = false, startVoice = false) { finish() } } }
    }
}

/** Another app asked to put a shortcut or widget on home. Nothing is added before the user taps. */
class PinActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); fullBleed(); val g = graph
        val r = runCatching { getSystemService(LauncherApps::class.java).getPinItemRequest(intent) }.getOrNull()
        if (r == null || !r.isValid) { finish(); return }
        val shortcut = if (r.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) r.shortcutInfo else null
        val widget = if (r.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET) r.getAppWidgetProviderInfo(this) else null
        if (shortcut == null && widget == null) { finish(); return }
        val name = (shortcut?.shortLabel ?: shortcut?.longLabel ?: widget?.loadLabel(packageManager)).toString()
        val image = (shortcut?.let(g.apps::shortcutIcon) ?: widget?.loadPreviewImage(this, 0) ?: widget?.loadIcon(this, 0))?.toBitmap(256, 256)?.asImageBitmap()
        setContent { Themed(g) { s -> HomeSheet("Add to Home", ::finish) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                if (image != null) Image(image, null, Modifier.size(84.dp)); Text("Add “$name” to your Home Screen?", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                if (s.layoutLocked) Text("Your layout is locked. Unlock it from the Home menu first.") else PillButton("Add", Modifier.fillMaxWidth()) { lifecycleScope.launch { add(g, r, s, name); finish() } }
                PillButton("Cancel", Modifier.fillMaxWidth(), primary = false) { finish() }
            }
        } } }
    }

    private suspend fun add(g: Graph, r: LauncherApps.PinItemRequest, s: LauncherSettings, name: String) {
        val sc = r.shortcutInfo
        if (sc != null) {
            val u = g.apps.serial(sc.userHandle); val key = g.apps.apps.value?.firstOrNull { it.key.pkg == sc.`package` && it.key.user == u }?.key ?: AppKey(sc.`package`, sc.activity?.className ?: sc.`package`, u)
            if (r.isValid && r.accept()) g.layout.add(ItemEntity(type = ItemType.SHORTCUT, container = Container.DESKTOP, app = key.toString(), shortcutId = sc.id, title = name), s.columns, s.rows)
            return
        }
        val info = r.getAppWidgetProviderInfo(this) ?: return
        val m = resources.displayMetrics; val cell = DpSize((m.widthPixels / m.density / s.columns).dp, (m.heightPixels / m.density * 0.75f / s.rows).dp); val span = g.widgets.span(info, cell, s.columns, s.rows); val id = g.widgets.allocate()
        // The home app holds the bind right while it is the default launcher, which this request guarantees.
        if (g.widgets.bind(id, info, DpSize(cell.width * span.w, cell.height * span.h)) && r.isValid && r.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }))
            g.layout.add(ItemEntity(type = ItemType.WIDGET, container = Container.DESKTOP, w = span.w, h = span.h, widgetId = id, widgetProvider = info.provider.flattenToString(), title = name), s.columns, s.rows)
        else { g.widgets.release(id); toast("The widget could not be added.") }
    }
}
