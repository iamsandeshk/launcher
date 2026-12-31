package com.uxlancher.launcher.layouts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.GridRect
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.PageKind
import com.uxlancher.launcher.design.GlassCard
import com.uxlancher.launcher.design.Glyph
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.design.LocalReduceMotion
import com.uxlancher.launcher.design.pressable
import com.uxlancher.launcher.design.LocalUx
import com.uxlancher.launcher.design.Springs
import com.uxlancher.launcher.gestures.emptySpaceTaps
import com.uxlancher.launcher.core.LauncherGesture
import com.uxlancher.launcher.layouts.PageTransitions.apply
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

fun iconSize(cell: DpSize, scale: Float, label: Boolean): Dp = minOf(58.dp * scale, cell.width * 0.86f, (cell.height - if (label) 24.dp else 6.dp) * 0.92f).coerceAtLeast(20.dp)

/** Stands for the Focus page in the row of pages. Never stored. */
val LeadPage = com.uxlancher.launcher.core.PageEntity(-1, -1, PageKind.FOCUS)

@Composable
fun Workspace(m: HomeModel, st: HomeState, act: HomeActions, pager: PagerState, light: Boolean, onEmpty: (LauncherGesture) -> Unit, modifier: Modifier = Modifier, /** Kept free below the pages for the dots and the dock. */ foot: Dp = 0.dp, /** Drawn on a page of its own, left of the first one. */ lead: (@Composable () -> Unit)? = null, smart: @Composable () -> Unit) {
    val pages = if (lead != null) listOf(LeadPage) + m.layout.pages else m.layout.pages; val before = if (lead != null) 1 else 0
    val reduce = LocalReduceMotion.current; val footPx = with(LocalDensity.current) { foot.toPx() }
    HorizontalPager(pager, modifier.fillMaxSize().onGloballyPositioned { st.pageRect = it.boundsInRoot().let { r -> r.copy(bottom = r.bottom - footPx) } }, key = { pages.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 1,
        userScrollEnabled = !st.drag.dragging && st.resizing == null, snapPosition = SnapPosition.Start) { index ->
        val p = pages.getOrNull(index) ?: return@HorizontalPager
        Box(Modifier.fillMaxSize().graphicsLayer {
            apply(PageTransitions.of(m.settings.transition, pager.currentPage - index + pager.currentPageOffsetFraction, reduce))
        }.padding(bottom = if (index < before) 0.dp else foot).emptySpaceTaps(p.id, { st.resizing = null }, onEmpty).semantics { contentDescription = if (index < before) "Focus page" else "Home page ${index + 1 - before} of ${pages.size - before}" }) {
            if (p.kind == PageKind.FOCUS) lead?.invoke() else if (p.kind == PageKind.SMART) smart() else GridPage(p.id, m, st, act, light)
        }
    }
}

@Composable
private fun GridPage(pageId: Long, m: HomeModel, st: HomeState, act: HomeActions, light: Boolean) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val s = m.settings
    val cell = DpSize(maxWidth / s.columns, maxHeight / s.rows)
    val icon = iconSize(cell, s.iconSize, s.showLabels)
    val target = st.target
    val preview = (target as? DropTarget.Cell)?.takeIf { it.pageId == pageId && st.drag.dragging }
    if (preview != null) preview.rect.let { r ->
        Box(Modifier.offset(cell.width * r.x, cell.height * r.y).size(cell.width * r.w, cell.height * r.h).padding(5.dp).clip(RoundedCornerShape(22.dp)).background(LocalUx.current.glassTint).border(1.dp, LocalUx.current.glassEdge, RoundedCornerShape(22.dp)))
    }
    val held = st.drag.payload?.item?.id?.takeIf { st.drag.dragging }
    for (i in m.layout.page(pageId)) key(i.id) {
        val r = preview?.layout?.get(i.id)?.takeIf { i.id != held } ?: i.rect
        val px = with(LocalDensity.current) { IntOffset((cell.width * r.x).roundToPx(), (cell.height * r.y).roundToPx()) }
        val at by animateIntOffsetAsState(px, Springs.pick(Springs.settle()), label = "cell")
        val hover = target is DropTarget.Combine && target.id == i.id && st.drag.dragging
        val grow by animateFloatAsState(if (hover) 1.16f else 1f, Springs.pick(Springs.bouncy()), label = "hover")
        val size = DpSize(cell.width * i.w, cell.height * i.h)
        Box(Modifier.offset { at }.size(size).graphicsLayer { alpha = if (i.id == held || st.returning == i.id) 0f else 1f; scaleX = grow; scaleY = grow }) {
            HomeItem(i, m, st, act, size, icon, light, Modifier.fillMaxSize())
        }
    }
    val rs = st.resizing?.let { id -> m.layout.page(pageId).firstOrNull { it.id == id } }
    if (rs != null) ResizeFrame(rs, cell, act)
}

/** Four handles. Each step is committed through the grid engine, which refuses overlaps and sizes below the widget's minimum. */
@Composable
private fun ResizeFrame(i: ItemEntity, cell: DpSize, act: HomeActions) {
    val ux = LocalUx.current
    val item by rememberUpdatedState(i)
    val d = LocalDensity.current
    Box(Modifier.offset(cell.width * i.x, cell.height * i.y).size(cell.width * i.w, cell.height * i.h).border(2.dp, ux.accent, RoundedCornerShape(26.dp)).semantics {
        contentDescription = "Resize, ${i.w} by ${i.h} cells"
        fun a(n: String, r: GridRect) = CustomAccessibilityAction(n) { act.resize(i.id, r); true }
        customActions = listOf(a("Wider", i.rect.copy(w = i.w + 1)), a("Narrower", i.rect.copy(w = i.w - 1)), a("Taller", i.rect.copy(h = i.h + 1)), a("Shorter", i.rect.copy(h = i.h - 1)))
    }) {
        for ((side, align) in listOf(0 to Alignment.CenterStart, 1 to Alignment.TopCenter, 2 to Alignment.CenterEnd, 3 to Alignment.BottomCenter)) {
            Box(Modifier.align(align).size(48.dp).pointerInput(side) {
                val cw = with(d) { cell.width.toPx() }; val ch = with(d) { cell.height.toPx() }
                awaitEachGesture {
                    val down = awaitFirstDown(); down.consume()
                    val start = item.rect; var sum = Offset.Zero; var last = start
                    drag(down.id) { c ->
                        sum += c.positionChange(); c.consume()
                        val dx = (sum.x / cw).roundToInt(); val dy = (sum.y / ch).roundToInt()
                        val want = when (side) { 0 -> start.copy(x = start.x + dx, w = start.w - dx); 1 -> start.copy(y = start.y + dy, h = start.h - dy); 2 -> start.copy(w = start.w + dx); else -> start.copy(h = start.h + dy) }
                        if (want != last && want.w > 0 && want.h > 0 && want.x >= 0 && want.y >= 0) { last = want; act.resize(item.id, want) }
                    }
                }
            }, Alignment.Center) { Box(Modifier.size(14.dp).clip(CircleShape).background(ux.accent).border(2.dp, Color.White, CircleShape)) }
        }
    }
}

@Composable
fun Dock(m: HomeModel, st: HomeState, act: HomeActions, light: Boolean, modifier: Modifier = Modifier, frosted: Boolean = false, solid: Color? = null) {
    val items = m.layout.dock
    val target = st.target
    val held = st.drag.payload?.item?.id?.takeIf { st.drag.dragging }
    val icon = 54.dp * m.settings.iconSize.coerceAtMost(1.15f) * (if (m.settings.dockCount > 5) 0.86f else 1f)
    val button = m.settings.dockAppsButton && m.settings.drawer != com.uxlancher.launcher.core.DrawerLayout.HOME_ONLY
    val n = items.count { it.id != held }.coerceAtLeast(1)
    val body: @Composable () -> Unit = { Row {
        BoxWithConstraints(Modifier.weight(n.toFloat()).height(76.dp).onGloballyPositioned { st.dockRect = it.boundsInRoot() }) {
            val insert = (target as? DropTarget.Dock)?.index?.takeIf { st.drag.dragging }
            val shown = items.filter { it.id != held }
            val slots = (shown.size + if (insert != null) 1 else 0).coerceAtLeast(1)
            val w = maxWidth / slots
            for ((n, i) in items.withIndex()) key(i.id) {
                val pos = if (i.id == held) n.coerceAtMost(slots - 1) else shown.indexOf(i).let { if (insert != null && it >= insert) it + 1 else it }
                val x = with(LocalDensity.current) { IntOffset((w * pos).roundToPx(), 0) }
                val at by animateIntOffsetAsState(x, Springs.pick(Springs.settle()), label = "dock")
                val hover by animateFloatAsState(if (target is DropTarget.Combine && target.id == i.id && st.drag.dragging) 1.16f else 1f, Springs.pick(Springs.bouncy()), label = "hover")
                Box(Modifier.offset { at }.width(w).fillMaxHeight().graphicsLayer { alpha = if (i.id == held || st.returning == i.id) 0f else 1f; scaleX = hover; scaleY = hover }) {
                    HomeItem(i, m, st, act, DpSize(w, 76.dp), minOf(icon, w * 0.9f), light, Modifier.fillMaxSize(), showLabel = false, mono = frosted)
                }
            }
        }
        if (button) Box(Modifier.weight(1f).height(76.dp).pressable("Open all apps", onClick = act::openDrawer), Alignment.Center) {
            Box(Modifier.size(icon).clip(CircleShape).background(LocalUx.current.pill.copy(alpha = if (LocalUx.current.dark) 0.18f else 0.26f)).border(1.dp, Color.White.copy(alpha = if (LocalUx.current.dark) 0.18f else 0.5f), CircleShape), Alignment.Center) { Glyph(Glyphs.Apps, "All apps", size = icon * 0.46f, tint = Color.White) }
        }
    } }
    if (solid != null) Box(modifier.clip(RoundedCornerShape(30.dp)).background(solid)) { body() }
    else if (frosted) Box(modifier) { body() }
    else GlassCard(modifier, 30.dp) { body() }
}

@Composable
fun PageDots(pager: PagerState, count: Int, light: Boolean, modifier: Modifier = Modifier, lead: Boolean = false) {
    if (count < 2) return
    val c = if (light) Color.White else LocalUx.current.ink
    Row(modifier.semantics { val b = if (lead) 1 else 0; contentDescription = if (pager.currentPage < b) "Focus page" else "Page ${pager.currentPage + 1 - b} of ${count - b}" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val first = if (lead) 1 else 0; fun far(i: Int) = kotlin.math.abs(pager.currentPage + pager.currentPageOffsetFraction - i).coerceAtMost(1f)
        if (lead) Glyph(Glyphs.Focus, null, Modifier.graphicsLayer { alpha = 0.95f - 0.45f * far(0) }, size = 13.dp, tint = c)
        // The current dot is a short bar that flows into the next one with the finger.
        Canvas(Modifier.size(12.dp * (count - first) + 6.dp, 6.dp)) {
            val h = size.height; var x = 0f
            for (i in first until count) { val near = 1f - far(i); val w = h * (1f + 2f * near); drawRoundRect(c, Offset(x, 0f), Size(w, h), CornerRadius(h / 2), alpha = 0.35f + 0.6f * near); x += w + h }
        }
    }
}

/** While an icon is held at the edge, flip to the next page. At the end a new page is made. */
@Composable
fun EdgeFlip(st: HomeState, pager: PagerState, count: Int, first: Int = 0, onNewPage: () -> Unit) {
    var made by remember { mutableStateOf(false) }
    val edge = with(LocalDensity.current) { 26.dp.toPx() }
    val pages by rememberUpdatedState(count); val create by rememberUpdatedState(onNewPage)
    LaunchedEffect(st.drag.dragging) {
        if (!st.drag.dragging) { made = false; return@LaunchedEffect }
        var since = 0
        while (true) {
            delay(50)
            val x = st.drag.position.x; val r = st.pageRect
            val dir = if (x < r.left + edge) -1 else if (x > r.right - edge) 1 else 0
            if (dir == 0) { since = 0; continue }
            since += 50
            if (since < 450) continue
            since = -350
            val next = pager.currentPage + dir
            if (next in first until pages) pager.animateScrollToPage(next)
            else if (dir > 0 && !made) { made = true; create(); delay(150); if (pager.currentPage + 1 < pages) pager.animateScrollToPage(pager.currentPage + 1) }
        }
    }
}
