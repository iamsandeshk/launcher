package com.uxlancher.launcher.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Light that gathers under the finger, as if the glass were pressed. It only watches; taps work as before. */
@Composable
fun Modifier.touchGlow(): Modifier {
    if (LocalReduceMotion.current) return this
    val glow = remember { Animatable(0f) }; var at by remember { mutableStateOf(Offset.Zero) }; val scope = rememberCoroutineScope(); val dark = LocalUx.current.dark
    return this.pointerInput(Unit) {
        awaitEachGesture {
            at = awaitFirstDown(false, PointerEventPass.Initial).position; scope.launch { glow.animateTo(1f, Springs.follow()) }
            do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.firstOrNull()?.let { at = it.position } } while (e.changes.any { it.pressed })
            scope.launch { glow.animateTo(0f, Springs.gentle()) }
        }
    }.drawWithContent {
        drawContent(); val g = glow.value.coerceIn(0f, 1f)
        if (g > 0.01f) { val r = size.maxDimension * (0.35f + 0.45f * g); drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = (if (dark) 0.22f else 0.55f) * g), Color.Transparent), at, r), r, at) }
    }
}

/** Two colours for each focus mode: a glow for the ring and a tone for selected tiles that white text can sit on. */
val ModeColours = listOf(Color(0xFF1677D2) to Color(0xFF39C2E0), Color(0xFFB4530F) to Color(0xFFF2A35C), Color(0xFFB3258A) to Color(0xFFF08AC8), Color(0xFF39745A) to Color(0xFF7ED0A4), Color(0xFF5546C8) to Color(0xFF9C8CF8), Color(0xFFB3261E) to Color(0xFFFF8A7A))
fun modeColour(i: Int) = ModeColours[Math.floorMod(i, ModeColours.size)]

/** A square of glass that is on or off. */
@Composable
fun GlassTile(icon: ImageVector, text: String, sub: String?, on: Boolean, modifier: Modifier = Modifier, colour: Color = LocalUx.current.accent, disc: Color? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val ux = LocalUx.current; val shape = RoundedCornerShape(26.dp)
    val back by animateColorAsState(if (on) colour else LocalGlass.current.tint(ux.glassTint), Springs.pick(Springs.settle()), label = "tile"); val fg = if (on) Color.White else ux.ink
    Column(modifier.pressable(role = androidx.compose.ui.semantics.Role.Switch, onClick = onClick, onLongClick = onLong).semantics { stateDescription = if (on) "On" else "Off" }.clip(shape).background(back).border(1.dp, Brush.linearGradient(listOf(ux.glassEdge, ux.glassEdge.copy(alpha = 0.08f), ux.glassEdge.copy(alpha = ux.glassEdge.alpha * 0.4f))), shape).touchGlow().heightIn(min = 88.dp).padding(14.dp), Arrangement.SpaceBetween) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(if (on) Color.White.copy(alpha = 0.22f) else disc ?: ux.ink.copy(alpha = 0.08f)), Alignment.Center) { Glyph(icon, null, size = 19.dp, tint = if (on || disc != null) Color.White else ux.ink) }
        Column(Modifier.padding(top = 10.dp)) { Text(text, color = fg, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (sub != null) Text(sub, color = if (on) Color.White else ux.inkSoft, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Progress as a ring of light on glass. [progress] is read while drawing. */
@Composable
fun GlassRing(progress: () -> Float, colours: Pair<Color, Color>, modifier: Modifier = Modifier, width: Dp = 14.dp, content: @Composable BoxScope.() -> Unit = {}) {
    val ux = LocalUx.current
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = width.toPx(); val r = (size.minDimension - w) / 2; val p = progress().coerceIn(0f, 1f); val tl = Offset(center.x - r, center.y - r); val s = Size(r * 2, r * 2)
            drawCircle(ux.ink.copy(alpha = 0.10f), r, style = Stroke(w)); drawCircle(Brush.linearGradient(listOf(ux.glassEdge, Color.Transparent, ux.glassEdge.copy(alpha = ux.glassEdge.alpha * 0.4f))), r + w / 2, style = Stroke(1.dp.toPx()))
            if (p > 0f) {
                val brush = Brush.linearGradient(listOf(colours.second, colours.first), tl, tl + Offset(r * 2, r * 2))
                drawArc(brush, -90f, 360f * p, false, tl, s, alpha = 0.25f, style = Stroke(w * 1.9f, cap = StrokeCap.Round)); drawArc(brush, -90f, 360f * p, false, tl, s, style = Stroke(w, cap = StrokeCap.Round))
                drawArc(Color.White.copy(alpha = 0.45f), -90f, 360f * p, false, tl + Offset(w * 0.22f, w * 0.22f), Size(r * 2 - w * 0.44f, r * 2 - w * 0.44f), style = Stroke(w * 0.12f, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

/** A thick glass slider: drag anywhere on it. */
@Composable
fun GlassSlider(value: Float, icon: ImageVector, label: String, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val ux = LocalUx.current; var v by remember { mutableFloatStateOf(value) }; var held by remember { mutableStateOf(false) }; if (!held && v != value) v = value
    val change by rememberUpdatedState(onChange); val shown by animateFloatAsState(v, Springs.pick(Springs.follow()), label = "slider")
    Box(modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = label; stateDescription = "${(v * 100).roundToInt()}%"; progressBarRangeInfo = ProgressBarRangeInfo(v, 0f..1f); setProgress { t -> v = t.coerceIn(0f, 1f); change(v); true } }
        .clip(CircleShape).background(LocalGlass.current.tint(ux.glassTint)).border(1.dp, ux.glassEdge.copy(alpha = ux.glassEdge.alpha * 0.5f), CircleShape).touchGlow()
        .pointerInput(Unit) { detectHorizontalDragGestures({ held = true }, { held = false }, { held = false }) { c, d -> c.consume(); v = (v + d / size.width).coerceIn(0f, 1f); change(v) } }
        .drawWithContent { drawRect(if (ux.dark) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.85f), size = Size(size.width * shown.coerceIn(0f, 1f), size.height)); drawContent() }, Alignment.CenterStart) {
        CompositionLocalProvider(LocalContentColor provides ux.ink) { Glyph(icon, null, Modifier.padding(start = 18.dp)) }
    }
}

/** One bar for each day, today in colour. Values are written above the bars, so nothing depends on colour alone. */
@Composable
fun DayBars(days: List<Pair<String, Int>>, colour: Color, modifier: Modifier = Modifier, describe: (Int) -> String) {
    val ux = LocalUx.current; val top = (days.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = days.joinToString { (d, m) -> "$d ${describe(m)}" } }, Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        days.forEachIndexed { i, (d, m) -> val today = i == days.lastIndex
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (m == 0) "" else if (m < 60) "$m" else "${m / 60}h${(m % 60).let { if (it == 0) "" else it.toString().padStart(2, '0') }}", color = ux.inkSoft, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                val h by animateFloatAsState(m / top.toFloat(), Springs.pick(Springs.gentle()), label = "bar")
                Box(Modifier.padding(vertical = 4.dp).height(64.dp).fillMaxWidth(), Alignment.BottomCenter) { Box(Modifier.width(18.dp).height((64 * h.coerceIn(0f, 1f)).dp.coerceAtLeast(4.dp)).clip(CircleShape).background(if (today) colour else ux.ink.copy(alpha = 0.25f))) }
                Text(d, color = if (today) ux.ink else ux.inkSoft, fontWeight = if (today) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            } }
    }
}
