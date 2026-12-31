package com.uxlancher.launcher.layouts

import android.content.pm.ShortcutInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.Container
import com.uxlancher.launcher.core.ItemType
import com.uxlancher.launcher.core.PageKind
import com.uxlancher.launcher.design.Chip
import com.uxlancher.launcher.design.GlassCard
import com.uxlancher.launcher.design.Glyph
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.design.LocalUx
import com.uxlancher.launcher.design.RoundButton
import com.uxlancher.launcher.design.Springs
import com.uxlancher.launcher.design.pressable
import com.uxlancher.launcher.widgets.AppIcon
import kotlin.math.roundToInt

private class Entry(val icon: ImageVector, val text: String, val danger: Boolean = false, val run: () -> Unit)

/** The long-press popup. It shows while the finger is still down and closes by itself if the finger starts a drag. */
@Composable
fun ItemPopup(m: HomeModel, st: HomeState, act: HomeActions, onPicked: () -> Unit = {}) {
    if (!st.drag.menuVisible) return
    val p = st.drag.payload ?: return
    val i = p.item; val app = p.app; val src = st.drag.source; val ux = LocalUx.current; val locked = m.settings.layoutLocked
    val shortcuts by produceState<List<ShortcutInfo>>(emptyList(), app?.key) { value = if (app != null && i.type == ItemType.APP) act.shortcuts(app).take(5) else emptyList() }
    val entries = buildList {
        if (p.fromDrawer && app != null) { if (!locked) add(Entry(Glyphs.Plus, "Add to Home") { act.addToHome(app) }); add(Entry(Glyphs.Edit, "Edit icon") { act.editIcon(app) }); add(Entry(Glyphs.Eye, "Hide app") { act.hide(app) }) }
        else if (!locked) {
            if (i.type == ItemType.APP && app != null) add(Entry(Glyphs.Edit, "Edit") { act.editIcon(app) })
            if (i.type == ItemType.FOLDER) add(Entry(Glyphs.Edit, "Rename") { st.folderFrom = src; st.openFolder = i.id })
            if (i.container == Container.DESKTOP) add(Entry(Glyphs.Select, "Select more") { st.selecting = true; st.selection.clear(); st.selection.add(i.id) })
            if (i.type == ItemType.WIDGET || i.type == ItemType.STACK) if (i.container == Container.DESKTOP) add(Entry(Glyphs.Shortcut, "Resize") { st.resizing = i.id })
            if (i.type == ItemType.WIDGET && act.canReconfigure(i)) add(Entry(Glyphs.Settings, "Configure") { act.reconfigure(i) })
            if (i.type == ItemType.STACK) m.layout.children(i.id).forEach { w -> add(Entry(Glyphs.Widgets, "Take out ${m.label(w).replaceFirstChar(Char::uppercase)}") { act.unstack(i.id, w.id) }) }
            add(Entry(Glyphs.Remove, if (i.type == ItemType.STACK) "Remove stack" else "Remove") { act.remove(listOf(i.id)) })
        }
        if (app != null) { add(Entry(Glyphs.Info, "App info") { act.appInfo(app, src) }); if (!app.isSystem) add(Entry(Glyphs.Trash, "Uninstall", true) { act.uninstall(app) }) }
    }
    val grow = remember(p) { Animatable(0f) }
    val spec = Springs.pick(Springs.bouncy<Float>())
    LaunchedEffect(p) { grow.animateTo(1f, spec) }
    val d = LocalDensity.current
    Box(Modifier.fillMaxSize().pointerInput(p) { detectTapGestures { st.drag.dismissMenu() } }.semantics { paneTitle = "Options for ${m.label(i)}" }) {
        val margin = with(d) { 10.dp.roundToPx() }
        GlassCard(Modifier.layout { ms, c ->
            val pl = ms.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = (c.maxHeight - margin * 6).coerceAtLeast(0)))
            layout(c.maxWidth, c.maxHeight) {
                val below = src.bottom + margin + pl.height <= c.maxHeight - margin * 3
                val y = if (below) src.bottom + margin else src.top - margin - pl.height
                pl.placeWithLayer((src.center.x - pl.width / 2f).roundToInt().coerceIn(margin, maxOf(margin, c.maxWidth - pl.width - margin)), y.roundToInt().coerceIn(margin * 3, maxOf(margin * 3, c.maxHeight - pl.height - margin))) {
                    val g = grow.value; scaleX = 0.6f + 0.4f * g; scaleY = scaleX; alpha = g.coerceIn(0f, 1f); transformOrigin = TransformOrigin(0.5f, if (below) 0f else 1f)
                }
            }
        }.width(248.dp), 26.dp, ux.glassStrong) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { if (app != null && i.type == ItemType.APP) AppIcon(app, 34.dp); Text(m.label(i), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                for (s in shortcuts) key(s.id) { PopupRow(null, (s.shortLabel ?: s.longLabel ?: "").toString(), false, { ShortcutIcon(s, app, act) }, trail = if (locked) null else ({ RoundButton(Glyphs.Plus, "Add to Home", size = 40.dp) { st.drag.dismissMenu(); act.addShortcut(s) } })) { st.drag.dismissMenu(); act.launchShortcut(s, src); onPicked() } }
                if (shortcuts.isNotEmpty()) Box(Modifier.padding(horizontal = 18.dp, vertical = 5.dp).fillMaxWidth().heightIn(max = 1.dp).background(ux.inkSoft.copy(alpha = 0.25f)).size(1.dp))
                for (e in entries) PopupRow(e.icon, e.text, e.danger) { st.drag.dismissMenu(); e.run() }
            }
        }
    }
}

@Composable
private fun PopupRow(icon: ImageVector?, text: String, danger: Boolean, lead: (@Composable () -> Unit)? = null, trail: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = if (danger) (if (LocalUx.current.dark) Color(0xFFFF9AA2) else Color(0xFFB3141F)) else LocalUx.current.ink
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(onClick = onClick).padding(horizontal = 18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, null, size = 22.dp, tint = c) else lead?.invoke()
        Text(text, Modifier.weight(1f), color = c, style = MaterialTheme.typography.bodyLarge, maxLines = 1); trail?.invoke()
    }
}

@Composable
fun FolderOverlay(m: HomeModel, st: HomeState, act: HomeActions) {
    val id = st.openFolder ?: return
    val folder = m.layout.item(id)
    if (folder == null || folder.type != ItemType.FOLDER) { LaunchedEffect(id) { st.openFolder = null }; return }
    val kids = m.layout.children(id); val ux = LocalUx.current
    val t = remember(id) { Animatable(0f) }; val spec = Springs.pick(Springs.settle<Float>())
    LaunchedEffect(id) { t.animateTo(1f, spec) }
    var name by remember(id) { mutableStateOf(folder.title.orEmpty()) }
    val focus = LocalFocusManager.current
    fun save() { if (name != folder.title.orEmpty()) act.rename(id, name.trim()) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)).pointerInput(id) { detectTapGestures { save(); st.openFolder = null } }.semantics { paneTitle = "Folder ${m.label(folder)}" }, Alignment.Center) {
        val w = minOf(maxWidth - 32.dp, 400.dp); val roomy = maxHeight * 0.6f; val from = st.folderFrom; var panel by remember { mutableStateOf(Rect.Zero) }
        GlassCard(Modifier.onGloballyPositioned { if (t.value > 0.98f || panel == Rect.Zero) panel = it.boundsInRoot(); st.folderPanel = it.boundsInRoot() }.graphicsLayer {
            // Grow out of the folder's icon and fall back into it.
            val v = t.value; val s0 = if (size.width > 0) (from.width / size.width).coerceIn(0.05f, 1f) else 0.2f
            scaleX = s0 + (1 - s0) * v; scaleY = scaleX; alpha = (v * 2).coerceIn(0f, 1f)
            val c = if (panel == Rect.Zero) Offset(size.width / 2, size.height / 2) else panel.center
            translationX = (from.center.x - c.x) * (1 - v); translationY = (from.center.y - c.y) * (1 - v)
        }.width(w).pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }, 36.dp, ux.glassStrong) {
            Column(Modifier.padding(18.dp), Arrangement.spacedBy(10.dp)) {
                BasicTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics { contentDescription = "Folder name" }, textStyle = MaterialTheme.typography.titleLarge.copy(color = ux.ink, textAlign = TextAlign.Center), singleLine = true, readOnly = m.settings.layoutLocked,
                    cursorBrush = SolidColor(ux.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save(); focus.clearFocus() }), decorationBox = { f -> Box(contentAlignment = Alignment.Center) { if (name.isEmpty()) Text("Name this folder", color = ux.inkSoft, style = MaterialTheme.typography.titleLarge); f() } })
                val cell = DpSize((w - 36.dp) / 4, 92.dp); st.folderCell = with(LocalDensity.current) { 92.dp.toPx() }
                Column(Modifier.heightIn(max = roomy).verticalScroll(rememberScrollState(), enabled = !st.drag.dragging).onGloballyPositioned { st.folderGrid = it.boundsInRoot() }) {
                    kids.chunked(4).forEach { row -> Row { row.forEach { k -> key(k.id) { HomeItem(k, m, st, act, cell, iconSize(cell, m.settings.iconSize, true), false, Modifier.size(cell).graphicsLayer { alpha = if (st.drag.dragging && st.drag.payload?.item?.id == k.id) 0f else 1f }, showLabel = true) } } } }
                }
            }
        }
    }
}

/** The icon under the finger, plus the remove and uninstall targets at the top. */
@Composable
fun BoxScope.DragLayer(m: HomeModel, st: HomeState) {
    val p = st.drag.payload; val on = st.drag.dragging
    AnimatedVisibility(on, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (p?.fromDrawer != true) Zone("Remove", Glyphs.Remove, st.target == DropTarget.Remove, Modifier.onGloballyPositioned { st.removeZone = it.boundsInRoot() }) else st.removeZone = Rect.Zero
            if (p?.app?.isSystem == false) Zone("Uninstall", Glyphs.Trash, st.target == DropTarget.Uninstall, Modifier.onGloballyPositioned { st.uninstallZone = it.boundsInRoot() }) else st.uninstallZone = Rect.Zero
        }
    }
    if (!on || p == null) return
    val lift = remember(p) { Animatable(1f) }; val spec = Springs.pick(Springs.bouncy<Float>())
    LaunchedEffect(p) { lift.animateTo(1.14f, spec) }
    val src = st.drag.source; val d = LocalDensity.current
    val single = p.item.type == ItemType.APP || p.item.type == ItemType.SHORTCUT || p.item.type == ItemType.FOLDER
    val sz = with(d) { if (single) DpSize(54.dp, 54.dp) * m.settings.iconSize else DpSize(src.width.toDp(), src.height.toDp()) }
    Box(Modifier.offset { val c = st.drag.center; IntOffset((c.x - sz.width.toPx() / 2).roundToInt(), (c.y - sz.height.toPx() / 2).roundToInt()) }.size(sz).graphicsLayer { scaleX = lift.value; scaleY = lift.value; alpha = 0.94f }) {
        when {
            p.item.type == ItemType.FOLDER -> FolderIcon(m.layout.children(p.item.id).take(4).map { m.app(it) }, sz.width)
            single -> AppIcon(p.app, sz.width)
            else -> GlassCard(Modifier.fillMaxSize(), 24.dp, LocalUx.current.glassStrong) { Text(m.label(p.item), Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleMedium) }
        }
        if (st.selecting && st.selection.size > 1) Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(LocalUx.current.pill), Alignment.Center) { Text("${st.selection.size}", color = LocalUx.current.onPill, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun Zone(text: String, icon: ImageVector, hot: Boolean, modifier: Modifier) = Box(modifier.padding(4.dp).clip(CircleShape).background(if (hot) Color(0xFFC22431) else LocalUx.current.glassStrong)) {
    val c = if (hot) Color.White else LocalUx.current.ink
    Row(Modifier.padding(horizontal = 20.dp, vertical = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(icon, null, size = 18.dp, tint = c); Text(text, color = c, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun BoxScope.SelectionBar(m: HomeModel, st: HomeState, act: HomeActions, pageId: Long?) {
    AnimatedVisibility(st.selecting && !st.drag.dragging, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(8.dp), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        GlassCard(Modifier.fillMaxWidth(), 30.dp, LocalUx.current.glassStrong) {
            val n = st.selection.size; var moving by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Text("$n selected", Modifier.weight(1f).padding(start = 6.dp), fontWeight = FontWeight.SemiBold)
                    Chip("Done", selected = true) { st.endSelection() }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    if (n >= 2 && pageId != null) Chip("Folder", icon = Glyphs.Folder) { act.makeFolder(st.selection.toList(), pageId); st.endSelection() }
                    if (n >= 1) { Chip("Move", icon = Glyphs.Pages, selected = moving) { moving = !moving }; Chip("Remove", icon = Glyphs.Remove) { act.remove(st.selection.toList()); st.endSelection() } }
                }
                if (moving && n >= 1) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { m.layout.pages.forEachIndexed { i, pg -> if (pg.kind == PageKind.GRID && pg.id != pageId) Chip("Page ${i + 1}") { act.moveToPage(st.selection.toList(), pg.id); st.endSelection() } } }
            }
        }
    }
}

/** The shortcut's own picture; the app's icon stands in when it has none. */
@Composable
private fun ShortcutIcon(s: ShortcutInfo, app: AppInfo?, act: HomeActions) {
    val image by produceState<ImageBitmap?>(null, s.id) { value = act.shortcutImage(s) }
    Box(Modifier.size(24.dp)) { image?.let { Image(it, null, Modifier.fillMaxSize().clip(CircleShape)) } ?: AppIcon(app, 24.dp) }
}
