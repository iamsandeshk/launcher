package com.uxlancher.launcher.layouts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.ItemType
import com.uxlancher.launcher.design.Glyph
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.design.GlassCard
import com.uxlancher.launcher.design.LocalUx
import com.uxlancher.launcher.design.PillButton
import com.uxlancher.launcher.design.Springs
import com.uxlancher.launcher.widgets.AppIcon
import com.uxlancher.launcher.widgets.LocalWidgetHost
import com.uxlancher.launcher.widgets.WidgetView
import kotlinx.coroutines.launch

private class Coords { var c: LayoutCoordinates? = null; val rect get() = c?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero }

/** Tap and long-press for anything that looks like an icon, with the same behaviour for touch and for TalkBack. */
@Composable
fun Modifier.launcherItem(label: String, badge: Int = 0, selected: Boolean? = null, onBounds: ((Rect) -> Unit)? = null, onTap: (Rect) -> Unit, onLong: (Rect, Offset?) -> Unit): Modifier {
    val coords = remember { Coords() }
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(1f) }
    val haptic = LocalHapticFeedback.current
    val tap by rememberUpdatedState(onTap); val long by rememberUpdatedState(onLong); val report by rememberUpdatedState(onBounds)
    val down = Springs.pick(Springs.bouncy<Float>())
    return this
        .onGloballyPositioned { coords.c = it; report?.invoke(it.boundsInRoot()) }
        .graphicsLayer { scaleX = press.value; scaleY = press.value }
        .pointerInput(Unit) {
            detectTapGestures(
                onPress = { scope.launch { press.animateTo(0.88f, down) }; tryAwaitRelease(); scope.launch { press.animateTo(1f, down) } },
                onTap = { tap(coords.rect) },
                onLongPress = { p -> haptic.performHapticFeedback(HapticFeedbackType.LongPress); long(coords.rect, coords.rect.topLeft + p) },
            )
        }
        .clearAndSetSemantics {
            contentDescription = label; role = Role.Button
            if (badge > 0) stateDescription = if (badge == 1) "1 notification" else "$badge notifications"
            if (selected != null) this.selected = selected
            onClick { tap(coords.rect); true }
            onLongClick("Options") { long(coords.rect, null); true }
        }
}

@Composable
fun Dot(count: Int, size: Dp, modifier: Modifier = Modifier) {
    val s by animateFloatAsState(if (count > 0) 1f else 0f, Springs.pick(Springs.bouncy()), label = "dot")
    if (s > 0.01f) Box(modifier.size(size).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape).background(Color(0xFFFF3B4E)).border(1.5.dp, Color.White, CircleShape))
}

@Composable
fun ItemLabel(text: String, size: Float, light: Boolean, modifier: Modifier = Modifier) = Text(text, modifier.padding(horizontal = 2.dp), fontSize = size.sp, lineHeight = (size * 1.2f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    color = if (light) Color.White else LocalUx.current.ink, style = MaterialTheme.typography.labelMedium.copy(shadow = if (light) Shadow(Color(0x99000000), Offset(0f, 1.5f), 5f) else null))

@Composable
fun IconWithLabel(app: AppInfo?, label: String, size: Dp, showLabel: Boolean, labelSize: Float, light: Boolean, badge: Int, modifier: Modifier = Modifier, selected: Boolean? = null, mono: Boolean = false, shortcut: ItemEntity? = null, image: ImageBitmap? = null) {
    Column(modifier, Arrangement.Center, Alignment.CenterHorizontally) {
        Box {
            if (mono) Box(Modifier.size(size).clip(CircleShape).background(LocalUx.current.pill.copy(alpha = if (LocalUx.current.dark) 0.18f else 0.26f)).border(1.dp, Color.White.copy(alpha = if (LocalUx.current.dark) 0.18f else 0.5f), CircleShape), Alignment.Center) { AppIcon(app, size, mono = true) }
            else if (image != null) Image(image, null, Modifier.size(size).clip(CircleShape).background(Color.White))
            else AppIcon(app, size)
            if (shortcut != null && !mono) Box(Modifier.align(Alignment.BottomEnd).size(size * 0.38f).clip(CircleShape).background(Color.White), Alignment.Center) { if (image != null) AppIcon(app, size * 0.32f) else Glyph(Glyphs.Shortcut, null, size = size * 0.26f, tint = Color(0xFF0B0D12)) }
            Dot(badge, (size * 0.24f).coerceAtLeast(9.dp), Modifier.align(Alignment.TopEnd))
            if (selected != null) Box(Modifier.align(Alignment.TopStart).offset((-4).dp, (-4).dp).size(22.dp).clip(CircleShape).background(if (selected) LocalUx.current.accent else Color(0x66FFFFFF)).border(1.5.dp, Color.White, CircleShape), Alignment.Center) {
                if (selected) Glyph(Glyphs.Check, null, size = 14.dp, tint = if (LocalUx.current.dark) Color.Black else Color.White)
            }
        }
        if (showLabel) ItemLabel(label, labelSize, light, Modifier.padding(top = 5.dp).fillMaxWidth())
    }
}

@Composable
fun FolderIcon(children: List<AppInfo?>, size: Dp, modifier: Modifier = Modifier) = GlassCard(modifier.size(size), radius = size * 0.32f, tint = LocalUx.current.glassStrong) {
    Column(Modifier.fillMaxSize().padding(size * 0.13f), Arrangement.SpaceBetween) {
        for (r in 0..1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (c in 0..1) { val a = children.getOrNull(r * 2 + c); if (a != null) AppIcon(a, size * 0.33f) else Box(Modifier.size(size * 0.33f)) } }
    }
}

/** One thing on the home grid, whatever its type. */
@Composable
fun HomeItem(i: ItemEntity, m: HomeModel, st: HomeState, act: HomeActions, size: DpSize, iconSize: Dp, light: Boolean, modifier: Modifier = Modifier, showLabel: Boolean = m.settings.showLabels, mono: Boolean = false) {
    val locked = m.settings.layoutLocked
    val sel = if (st.selecting) i.id in st.selection else null
    fun arm(b: Rect, p: Offset?) { if (!st.selecting || p != null && i.id in st.selection) st.drag.arm(DragPayload(i, m.app(i)), b, if (locked) null else p) else st.toggle(i.id) }
    when (i.type) {
        ItemType.APP, ItemType.SHORTCUT -> {
            val app = m.app(i); val label = m.label(i); val badge = if (i.type == ItemType.APP) m.badge(i) else 0
            val image by produceState<ImageBitmap?>(null, i.shortcutId, app?.updatedAt) { value = if (i.type == ItemType.SHORTCUT) act.shortcutImage(i) else null }
            IconWithLabel(app, label, iconSize, showLabel, m.settings.labelSize, light, badge, modifier.launcherItem(label, badge, sel, { st.bounds[i.id] = iconRect(it, showLabel) },
                { b -> if (st.selecting) st.toggle(i.id) else if (i.type == ItemType.SHORTCUT) act.launchShortcut(i, iconRect(b, showLabel)) else if (app != null) act.launch(app, iconRect(b, showLabel)) }, ::arm), sel, mono, i.takeIf { it.type == ItemType.SHORTCUT }, image)
        }
        ItemType.FOLDER -> {
            val kids = m.layout.children(i.id); val label = m.label(i); val badge = m.badge(i)
            Column(modifier.launcherItem("$label, folder with ${kids.size} apps", badge, sel, { st.bounds[i.id] = iconRect(it, showLabel) }, { b -> if (st.selecting) st.toggle(i.id) else { st.folderFrom = iconRect(b, showLabel); st.openFolder = i.id } }, ::arm), Arrangement.Center, Alignment.CenterHorizontally) {
                Box { FolderIcon(kids.take(4).map { m.app(it) }, iconSize); Dot(badge, 13.dp, Modifier.align(Alignment.TopEnd)) }
                if (showLabel) ItemLabel(label, m.settings.labelSize, light, Modifier.padding(top = 5.dp).fillMaxWidth())
            }
        }
        ItemType.WIDGET -> WidgetTile(i, m, st, act, size, modifier) { b, p -> arm(b, p) }
        ItemType.STACK -> {
            val kids = m.layout.children(i.id)
            val pager = rememberPagerState { kids.size }
            Box(modifier) {
                // Each page of the stack arms the whole stack, so it moves as one.
                VerticalPager(pager, Modifier.fillMaxSize(), key = { kids.getOrNull(it)?.id ?: it }) { p -> kids.getOrNull(p)?.let { WidgetTile(it, m, st, act, size, Modifier.fillMaxSize()) { b, at -> st.bounds[i.id] = b; arm(b, at) } } }
                Column(Modifier.align(Alignment.CenterEnd).padding(end = 3.dp), Arrangement.spacedBy(4.dp)) { repeat(kids.size) { Box(Modifier.size(5.dp).clip(CircleShape).background(if (light) Color.White else LocalUx.current.ink).graphicsLayer { alpha = if (it == pager.currentPage) 1f else 0.3f }) } }
            }
        }
    }
}

/** The label is not part of the window animation, so the reported rect is only the icon's square. */
internal fun iconRect(b: Rect, label: Boolean): Rect { val s = minOf(b.width, b.height); if (!label) return Rect(b.center, s / 2); val r = minOf(b.width, b.height * 0.72f) / 2; return Rect(Offset(b.center.x, b.center.y - b.height * 0.1f), r) }

@Composable
private fun WidgetTile(i: ItemEntity, m: HomeModel, st: HomeState, act: HomeActions, size: DpSize, modifier: Modifier, arm: (Rect, Offset?) -> Unit) {
    val host = LocalWidgetHost.current
    val coords = remember { Coords() }
    val inner = DpSize(size.width - 8.dp, size.height - 8.dp)
    val ready = host?.info(i.widgetId) != null
    Box(modifier.padding(4.dp).clip(RoundedCornerShape(24.dp)).onGloballyPositioned { coords.c = it; st.bounds[i.id] = it.boundsInRoot() }) {
        if (ready) WidgetView(i.widgetId, inner, Modifier.fillMaxSize()) { x, y -> arm(coords.rect, coords.rect.topLeft + Offset(x, y)) }
        else GlassCard(Modifier.fillMaxSize().launcherItem("Widget needs to be set up again", onTap = { act.bindRestored(i) }, onLong = { b, p -> arm(b, p) }), 24.dp) {
            // Widget ids are private to one installation, so a restored widget needs one tap.
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(i.widgetProvider?.substringBefore('/')?.substringAfterLast('.').orEmpty(), style = MaterialTheme.typography.labelMedium, color = LocalUx.current.inkSoft)
                if (i.h > 1) PillButton("Set up", onClick = { act.bindRestored(i) }) else Text("Tap to set up", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
