package com.uxlancher.launcher.layouts

import android.appwidget.AppWidgetProviderInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.uxlancher.launcher.core.Container
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.ItemType
import com.uxlancher.launcher.core.PageKind
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.widgets.AppIcon
import com.uxlancher.launcher.widgets.WidgetHost
import com.uxlancher.launcher.widgets.WidgetSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A bottom sheet of glass over home. */
@Composable
fun HomeSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)).pointerInput(Unit) { detectTapGestures { onClose() } }.semantics { paneTitle = title }, Alignment.BottomCenter) {
        GlassCard(Modifier.navigationBarsPadding().imePadding().padding(10.dp).widthIn(max = 560.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }, 34.dp, LocalUx.current.glassStrong) { Column(Modifier.padding(18.dp), Arrangement.spacedBy(12.dp), content = content) }
    }
}

@Composable
fun HomeMenu(locked: Boolean, lockedBy: String?, onFocus: () -> Unit, onWallpaper: () -> Unit, onWidgets: () -> Unit, onPages: () -> Unit, onSettings: () -> Unit, onLock: () -> Unit, onClose: () -> Unit) = HomeSheet("Home menu", onClose) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        MenuTile(Glyphs.Image, "Wallpaper") { onClose(); onWallpaper() }; MenuTile(Glyphs.Widgets, "Widgets", !locked) { onClose(); onWidgets() }
        MenuTile(Glyphs.Pages, "Pages", !locked) { onClose(); onPages() }; MenuTile(Glyphs.Settings, "Settings") { onClose(); onSettings() }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        PillButton("Focus", Modifier.weight(1f), Glyphs.Focus) { onClose(); onFocus() }
        PillButton(if (lockedBy != null) "Locked by $lockedBy" else if (locked) "Unlock layout" else "Lock layout", Modifier.weight(1f), Glyphs.Lock, primary = false, enabled = lockedBy == null) { onLock() }
    }
}

@Composable
private fun MenuTile(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) = Column(Modifier.width(78.dp).pressable(enabled = enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.4f }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Box(Modifier.size(60.dp).clip(RoundedCornerShape(22.dp)).background(LocalUx.current.glassTint).border(1.dp, LocalUx.current.glassEdge, RoundedCornerShape(22.dp)), Alignment.Center) { Box(Modifier.fillMaxSize().touchGlow()); Glyph(icon, null, size = 26.dp) }
    Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}

@Composable
fun PageEditor(m: HomeModel, current: Long?, onAdd: () -> Unit, onDelete: (Long) -> Unit, onMove: (Long, Int) -> Unit, onOpen: (Int) -> Unit, onClose: () -> Unit) = HomeSheet("Pages", onClose) {
    var confirm by remember { mutableStateOf<Long?>(null) }
    val pages = m.layout.pages; val ux = LocalUx.current
    Text("Pages", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        pages.forEachIndexed { i, p -> key(p.id) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(108.dp, 176.dp).pressable("Open page ${i + 1}") { onOpen(i) }.clip(RoundedCornerShape(20.dp)).background(ux.glassTint).border(if (p.id == current) 2.5.dp else 1.dp, if (p.id == current) ux.accent else ux.glassEdge, RoundedCornerShape(20.dp)).semantics { contentDescription = "Page ${i + 1}, ${if (p.kind == PageKind.SMART) "Smart page" else "${m.layout.page(p.id).size} items"}" }) {
                    if (p.kind == PageKind.SMART) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Orb(Modifier.size(30.dp)); Text("Smart", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium) }
                    else { val cw = 104.dp / m.settings.columns; val ch = 172.dp / m.settings.rows
                        for (it in m.layout.page(p.id)) Box(Modifier.offset(2.dp + cw * it.x, 2.dp + ch * it.y).size(cw * it.w, ch * it.h).padding(1.5.dp), Alignment.Center) { if (it.type == ItemType.APP || it.type == ItemType.SHORTCUT) AppIcon(m.app(it), minOf(cw, ch) * 0.82f) else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(5.dp)).background(ux.glassStrong)) } }
                }
                Row { RoundButton(Glyphs.Back, "Move page ${i + 1} left", size = 40.dp, enabled = i > 0, tint = ux.ink.copy(alpha = if (i > 0) 1f else 0.3f)) { onMove(p.id, i - 1) }
                    RoundButton(Glyphs.Trash, "Delete page ${i + 1}", size = 40.dp, enabled = pages.size > 1, tint = ux.ink.copy(alpha = if (pages.size > 1) 1f else 0.3f)) { if (m.layout.page(p.id).isEmpty()) onDelete(p.id) else confirm = p.id }
                    RoundButton(Glyphs.Forward, "Move page ${i + 1} right", size = 40.dp, enabled = i < pages.lastIndex, tint = ux.ink.copy(alpha = if (i < pages.lastIndex) 1f else 0.3f)) { onMove(p.id, i + 1) } }
            }
        } }
        Box(Modifier.size(108.dp, 176.dp).pressable("Add page", onClick = onAdd).border(1.5.dp, ux.inkSoft.copy(alpha = 0.6f), RoundedCornerShape(20.dp)), Alignment.Center) { Glyph(Glyphs.Plus, "Add page") }
    }
    val c = confirm
    if (c != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("Delete this page and its ${m.layout.page(c).size} items? Apps stay installed.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        PillButton("Keep", primary = false) { confirm = null }; PillButton("Delete") { confirm = null; onDelete(c) }
    }
    if (pages.none { it.kind == PageKind.SMART }) Text("The Smart page was removed. You can bring it back in Settings, Home Screen.", color = ux.inkSoft, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun WidgetPicker(host: WidgetHost, m: HomeModel, st: HomeState, cell: DpSize, onPick: (AppWidgetProviderInfo, WidgetSpan) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val ctx = LocalContext.current; val ux = LocalUx.current; var query by remember { mutableStateOf("") }
    val groups by produceState<List<Pair<String, List<AppWidgetProviderInfo>>>?>(null) {
        value = withContext(Dispatchers.IO) {
            host.providers().groupBy { it.provider.packageName to it.profile }.map { (k, v) -> (m.apps.values.firstOrNull { it.key.pkg == k.first && it.userHandle == k.second }?.let(m::label) ?: runCatching { ctx.packageManager.run { getApplicationLabel(getApplicationInfo(k.first, 0)) }.toString() }.getOrDefault(k.first)) to v }.sortedBy { it.first.lowercase() }
        }
    }
    Column(Modifier.fillMaxSize().background(ux.drawer).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().semantics { paneTitle = "Widgets" }) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Glyphs.Back, "Close widgets", onClick = onClose); Text("Widgets", Modifier.weight(1f).semantics { heading() }, color = ux.ink, style = MaterialTheme.typography.titleLarge) }
        SearchField(query, "Search widgets", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { query = it }
        val g = groups
        if (g != null && g.isEmpty()) Text("No app on this phone offers widgets.", Modifier.padding(24.dp), color = ux.inkSoft)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            items(g.orEmpty().filter { (n, l) -> query.isBlank() || n.contains(query, true) || l.any { it.loadLabel(ctx.packageManager).contains(query, true) } }, key = { it.first + it.second.first().provider.flattenToShortString() + it.second.first().profile.hashCode() }) { (name, list) ->
                Column(Modifier.padding(16.dp, 10.dp)) {
                    Text(name, Modifier.semantics { heading() }, color = ux.ink, style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(12.dp)) { list.forEach { i -> key(i.provider) { WidgetPreview(i, host.span(i, cell, m.settings.columns, m.settings.rows), st) { s -> onPick(i, s) } } } }
                }
            }
        }
    }
}

@Composable
private fun WidgetPreview(i: AppWidgetProviderInfo, s: WidgetSpan, st: HomeState, onPick: (WidgetSpan) -> Unit) {
    val ctx = LocalContext.current; val ux = LocalUx.current; val label = remember(i) { i.loadLabel(ctx.packageManager).orEmpty() }
    val img by produceState<ImageBitmap?>(null, i) { value = withContext(Dispatchers.IO) { runCatching { (i.loadPreviewImage(ctx, 0) ?: i.loadIcon(ctx, 0))?.let { d -> val w = d.intrinsicWidth.coerceIn(1, 480); d.toBitmap(w, (w.toFloat() * d.intrinsicHeight.coerceAtLeast(1) / d.intrinsicWidth.coerceAtLeast(1)).toInt().coerceIn(1, 480)).asImageBitmap() } }.getOrNull() } }
    val item = ItemEntity(type = ItemType.WIDGET, container = Container.DESKTOP, w = s.w, h = s.h, title = label, widgetProvider = i.provider.flattenToString())
    Column(Modifier.width(156.dp).launcherItem("$label, ${s.w} by ${s.h}. Tap to add, hold to drag", onTap = { onPick(s) }, onLong = { b, p -> if (p == null) onPick(s) else st.drag.arm(DragPayload(item, null, true), b, p) }), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(20.dp)).background(if (ux.dark) ux.drawerField else Color(0xFFAEB6C8)).padding(10.dp), Alignment.Center) { img?.let { Image(it, null, contentScale = ContentScale.Fit) } }
        Text(label, Modifier.padding(top = 6.dp), color = ux.ink, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center); Text("${s.w} × ${s.h}", color = ux.inkSoft, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SearchField(value: String, hint: String, modifier: Modifier = Modifier, focus: androidx.compose.ui.focus.FocusRequester? = null, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val ux = LocalUx.current
    // Keeps the caret at the end when the text comes from somewhere else.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))) }
    if (field.text != value) field = androidx.compose.ui.text.input.TextFieldValue(value, androidx.compose.ui.text.TextRange(value.length))
    androidx.compose.foundation.text.BasicTextField(field, { field = it; if (it.text != value) onChange(it.text) }, modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).semantics { contentDescription = hint }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(ux.accent),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onDone() }),
        decorationBox = { f -> Row(Modifier.height(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(ux.drawerField).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(Glyphs.Search, null, size = 18.dp, tint = ux.inkSoft); Box(Modifier.weight(1f)) { if (value.isEmpty()) Text(hint, color = ux.inkSoft); f() }; if (value.isNotEmpty()) RoundButton(Glyphs.Close, "Clear", size = 40.dp) { onChange("") } } })
}
