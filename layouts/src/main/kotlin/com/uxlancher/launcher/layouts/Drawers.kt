package com.uxlancher.launcher.layouts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.AppCategory
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.Container
import com.uxlancher.launcher.core.DrawerLayout
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.ItemType
import com.uxlancher.launcher.design.Chip
import com.uxlancher.launcher.design.Glyph
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.design.LocalReduceMotion
import com.uxlancher.launcher.design.LocalUx
import com.uxlancher.launcher.design.frostCard
import com.uxlancher.launcher.design.frostScreen
import com.uxlancher.launcher.design.PillButton
import com.uxlancher.launcher.design.Springs
import com.uxlancher.launcher.design.pressable
import com.uxlancher.launcher.widgets.AppIcon
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

fun newItem(a: AppInfo) = ItemEntity(type = ItemType.APP, container = Container.DESKTOP, app = a.key.toString())

data class WorkState(val paused: Boolean, val onPause: (Boolean) -> Unit)

@Composable
fun AppDrawer(m: HomeModel, st: HomeState, act: HomeActions, onSearch: () -> Unit, modifier: Modifier = Modifier, work: WorkState? = null) {
    val ux = LocalUx.current
    var workTab by remember { mutableStateOf(false) }
    val hasWork = m.visible.any { it.isWork }
    val apps = if (hasWork) m.visible.filter { it.isWork == workTab } else m.visible
    Column(modifier.fillMaxSize().frostScreen().statusBarsPadding().navigationBarsPadding()) {
        // A wide search pill, as in the reference.
        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().height(48.dp).pressable("Search", onClick = onSearch).clip(CircleShape).background(frostCard()), Alignment.Center) { Glyph(Glyphs.Search, "Search", size = 20.dp, tint = ux.ink) }
        if (hasWork) Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip("Personal", selected = !workTab) { workTab = false }; Chip("Work", icon = Glyphs.Work, selected = workTab) { workTab = true }
            if (workTab && work != null) Chip(if (work.paused) "Turn on" else "Pause") { work.onPause(!work.paused) }
        }
        Box(Modifier.weight(1f)) {
            if (apps.isEmpty()) Text(if (workTab) "No work apps" else "No apps to show", Modifier.align(Alignment.Center), color = ux.inkSoft)
            else when (m.settings.drawer) {
                DrawerLayout.APP_LIBRARY -> AppLibrary(apps, m, st, act)
                DrawerLayout.A_Z -> AzList(apps, m, st, act)
                DrawerLayout.VERTICAL, DrawerLayout.HOME_ONLY -> VerticalApps(apps, m, st, act)
                DrawerLayout.PAGED -> PagedApps(apps, m, st, act)
                DrawerLayout.BUBBLES -> BubbleCloud(apps, m, st, act)
            }
        }
        if (m.settings.drawer == DrawerLayout.BUBBLES && m.layout.dock.isNotEmpty()) DrawerDock(m, st, act)
    }
}

/** The dock again, on a flat plate. It does not take drops: a drag closes the drawer first. */
@Composable
private fun DrawerDock(m: HomeModel, st: HomeState, act: HomeActions) = Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(frostCard()).padding(vertical = 10.dp), Arrangement.SpaceEvenly) {
    m.layout.dock.forEach { i -> m.app(i)?.let { a -> DrawerIcon(a, m, st, act, Modifier.size(56.dp), 54.dp, false) } }
}

private fun arm(a: AppInfo, m: HomeModel, st: HomeState): (Rect, Offset?) -> Unit = { b, p -> st.drag.arm(DragPayload(newItem(a), a, true), b, if (m.settings.layoutLocked) null else p) }

@Composable
private fun DrawerIcon(a: AppInfo, m: HomeModel, st: HomeState, act: HomeActions, modifier: Modifier, size: Dp, label: Boolean) {
    val n = m.badge(a)
    IconWithLabel(a, m.label(a), size, label, m.settings.labelSize, false, n, modifier.launcherItem(m.label(a) + if (a.isWork) ", work" else "", n, onTap = { act.launch(a, iconRect(it, label)) }, onLong = arm(a, m, st)))
}

@Composable
private fun VerticalApps(apps: List<AppInfo>, m: HomeModel, st: HomeState, act: HomeActions) = LazyVerticalGrid(GridCells.Fixed(m.settings.drawerColumns), Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp, 8.dp, 10.dp, 24.dp)) {
    items(apps, key = { it.key.toString() }, contentType = { 0 }) { DrawerIcon(it, m, st, act, Modifier.fillMaxWidth().height(98.dp).animateItem(), 56.dp * m.settings.iconSize.coerceAtMost(1.1f), m.settings.showLabels) }
}

@Composable
private fun PagedApps(apps: List<AppInfo>, m: HomeModel, st: HomeState, act: HomeActions) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val cols = m.settings.drawerColumns; val rows = ((maxHeight - 28.dp) / 98.dp).toInt().coerceAtLeast(1); val per = cols * rows
    val pager = rememberPagerState { (apps.size + per - 1) / per }
    val cell = DpSize((maxWidth - 20.dp) / cols, (maxHeight - 28.dp) / rows)
    Column {
        HorizontalPager(pager, Modifier.weight(1f)) { p ->
            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) { apps.drop(p * per).take(per).chunked(cols).forEach { r -> Row { r.forEach { a -> key(a.key) { DrawerIcon(a, m, st, act, Modifier.size(cell), iconSize(cell, m.settings.iconSize, m.settings.showLabels), m.settings.showLabels) } } } } }
        }
        PageDots(pager, pager.pageCount, LocalUx.current.dark, Modifier.align(Alignment.CenterHorizontally).padding(10.dp))
    }
}

internal fun initial(label: String): Char = label.trim().firstOrNull()?.let { java.text.Normalizer.normalize(it.toString(), java.text.Normalizer.Form.NFD).first().uppercaseChar() }?.takeIf { it.isLetter() } ?: '#'

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AzList(apps: List<AppInfo>, m: HomeModel, st: HomeState, act: HomeActions) {
    val groups = remember(apps, m.labels) { apps.groupBy { initial(m.label(it)) }.toSortedMap(compareBy({ it == '#' }, { it })) }
    val index = remember(groups) { var n = 0; groups.map { (c, l) -> (c to n).also { n += l.size + 1 } } }
    val list = rememberLazyListState(); val scope = rememberCoroutineScope(); val ux = LocalUx.current
    var active by remember { mutableStateOf<Char?>(null) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), list, PaddingValues(start = 16.dp, bottom = 24.dp)) {
            groups.forEach { (c, l) ->
                stickyHeader(key = "h$c", contentType = 1) { Box(Modifier.padding(vertical = 5.dp)) { Box(Modifier.size(34.dp).clip(CircleShape).background(ux.drawer), Alignment.Center) { Text(c.toString(), Modifier.semantics { heading() }, color = ux.accent, style = MaterialTheme.typography.titleMedium) } } }
                items(l, { it.key.toString() }, { 0 }) { a ->
                    val n = m.badge(a)
                    Row(Modifier.fillMaxWidth().launcherItem(m.label(a) + if (a.isWork) ", work" else "", n, onTap = { act.launch(a, Rect(it.left, it.top, it.left + it.height, it.bottom)) }, onLong = arm(a, m, st)).heightIn(min = 60.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Box { AppIcon(a, 46.dp); Dot(n, 11.dp, Modifier.align(Alignment.TopEnd)) }
                        Text(m.label(a), color = ux.ink, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    }
                }
            }
        }
        fun jump(y: Float, h: Int) { if (h <= 0 || index.isEmpty()) return; val e = index[(y / h * index.size).toInt().coerceIn(index.indices)]; if (e.first != active) { active = e.first; scope.launch { list.scrollToItem(e.second) } } }
        Column(Modifier.width(34.dp).fillMaxHeight().padding(vertical = 8.dp).semantics { contentDescription = "Letter index" }.pointerInput(index) { detectVerticalDragGestures({ jump(it.y, size.height) }, { active = null }, { active = null }) { c, _ -> jump(c.position.y, size.height) } }
            .pointerInput(index) { detectTapGestures { jump(it.y, size.height); active = null } }, Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
            index.forEach { (c, _) -> Text(c.toString(), color = if (c == active) ux.accent else ux.inkSoft, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelSmall, modifier = Modifier.graphicsLayer { val s = if (c == active) 1.7f else 1f; scaleX = s; scaleY = s }) }
        }
    }
}

@Composable
private fun AppLibrary(apps: List<AppInfo>, m: HomeModel, st: HomeState, act: HomeActions) {
    var open by remember { mutableStateOf<String?>(null) }
    val groups = remember(apps, m.usage) {
        buildList {
            val used = apps.filter { (m.usage[it.key.toString()] ?: 0) > 0 }.sortedByDescending { m.usage[it.key.toString()] }.take(8)
            if (used.isNotEmpty()) add("Suggestions" to used)
            val fresh = apps.filter { !it.isSystem }.sortedByDescending { it.installedAt }.take(8); if (fresh.isNotEmpty()) add("Recently added" to fresh)
            apps.groupBy { it.category }.toSortedMap(compareBy<AppCategory> { it.ordinal }).forEach { (c, l) -> add(c.title to l.sortedByDescending { m.usage[it.key.toString()] ?: 0 }) }
        }
    }
    val ux = LocalUx.current; val shown = groups.firstOrNull { it.first == open }
    if (shown != null) {
        androidx.activity.compose.BackHandler { open = null }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable("Back to categories") { open = null }.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(Glyphs.Back, null, tint = ux.ink); Text(shown.first, color = ux.ink, style = MaterialTheme.typography.titleLarge) }
            VerticalApps(shown.second, m, st, act)
        }
    } else LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(groups, key = { it.first }) { (title, l) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(frostCard()).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                    // Three large icons open apps; the fourth tile opens the category.
                    for (r in 0..1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        for (c in 0..1) { val n = r * 2 + c
                            if (n < 3 || l.size == 4) l.getOrNull(n)?.let { DrawerIcon(it, m, st, act, Modifier.size(58.dp), 54.dp, false) } ?: Box(Modifier.size(58.dp))
                            else if (l.size > 4) Box(Modifier.size(58.dp).pressable("Show all ${l.size} in $title") { open = title }.semantics { contentDescription = "More in $title" }, Alignment.Center) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { l.drop(3).take(4).chunked(2).forEach { x -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { x.forEach { a -> AppIcon(a, 24.dp) } } } }
                            } else Box(Modifier.size(58.dp))
                        }
                    }
                }
                Text(title, Modifier.padding(top = 6.dp), color = ux.ink, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Free-floating icons of different sizes. They part around the finger, shrink at the edges and trail behind a fling. */
@Composable
private fun BubbleCloud(apps: List<AppInfo>, m: HomeModel, st: HomeState, act: HomeActions) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val d = LocalDensity.current; val reduce = LocalReduceMotion.current
    val w = with(d) { (maxWidth - 28.dp).toPx() }; val view = with(d) { maxHeight.toPx() }; val pad = with(d) { 14.dp.toPx() }
    val order = remember(apps, m.usage) { apps.sortedWith(compareByDescending<AppInfo> { m.usage[it.key.toString()] ?: 0 }.thenBy { it.label.lowercase() }) }
    val unit = with(d) { (maxWidth / 9.6f).coerceIn(30.dp, 50.dp).toPx() } * m.settings.iconSize.coerceIn(0.8f, 1.2f)
    val pack = remember(order, w, unit) { BubblePacking.pack(order.mapIndexed { i, a -> BubblePacking.radius(i, order.size, a.key.toString().hashCode(), unit) }, w, unit * 0.13f) }
    val scroll = rememberScrollState(); val scope = rememberCoroutineScope()
    val touch = remember { mutableStateOf(Offset.Zero) }; val press = remember { Animatable(0f) }; val lag = remember { Animatable(0f) }
    val seen by remember(pack, view) { derivedStateOf { val s = (scroll.value / 200) * 200f; pack.indices.filter { pack[it].y + pack[it].r > s - 300 && pack[it].y - pack[it].r < s + view + 500 } } }
    androidx.compose.runtime.LaunchedEffect(scroll) {
        var last = scroll.value
        androidx.compose.runtime.snapshotFlow { scroll.value }.collect { v -> val dv = v - last; last = v; if (!reduce && dv != 0) scope.launch { lag.snapTo((lag.value + dv * 0.5f).coerceIn(-90f, 90f)); lag.animateTo(0f, Springs.bouncy()) } }
    }
    Box(Modifier.fillMaxSize().pointerInput(reduce) {
        if (reduce) return@pointerInput
        awaitEachGesture {
            val f = awaitFirstDown(false, PointerEventPass.Initial); touch.value = f.position
            scope.launch { press.animateTo(1f, Springs.follow()) }
            do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.firstOrNull()?.let { touch.value = it.position } } while (e.changes.any { it.pressed })
            scope.launch { press.animateTo(0f, Springs.bouncy()) }
        }
    }.verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().height(with(d) { (BubblePacking.height(pack) + pad * 3).toDp() })) {
            for (i in seen) key(order[i].key) {
                val b = pack[i]; val a = order[i]; val size = with(d) { (b.r * 2).toDp() }; val n = m.badge(a)
                Box(Modifier.offset { IntOffset((b.x - b.r + pad).roundToInt(), (b.y - b.r + pad).roundToInt()) }.size(size).graphicsLayer {
                    val cx = b.x + pad; val cy = b.y + pad - scroll.value
                    val dx = cx - touch.value.x; val dy = cy - touch.value.y; val dist = hypot(dx, dy).coerceAtLeast(1f)
                    // The bubble under the finger stays put; its neighbours move away and fade out of the effect with distance.
                    val reach = unit * 4.2f; val push = if (dist < b.r) 0f else press.value * (1 - dist / reach).coerceAtLeast(0f).let { it * it } * unit * 0.75f
                    translationX = dx / dist * push; translationY = dy / dist * push + lag.value * (1.3f - b.r / unit).coerceIn(0.1f, 0.8f)
                    val edge = minOf(cy + b.r, view - cy + b.r).coerceAtLeast(0f) / (unit * 2.2f); val s = 0.55f + 0.45f * edge.coerceIn(0f, 1f); scaleX = s; scaleY = s
                }.launcherItem(m.label(a) + if (a.isWork) ", work" else "", n, onTap = { act.launch(a, it) }, onLong = arm(a, m, st))) {
                    AppIcon(a, size, Modifier.shadow(5.dp, com.uxlancher.launcher.widgets.IconShapes.compose(m.settings.iconShape), clip = false)); Dot(n, size * 0.24f, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}
