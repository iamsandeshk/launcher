package com.uxlancher.launcher.layouts

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import kotlinx.coroutines.delay

/** What the timer and the running focus look like at one moment. */
data class FocusLook(val title: String, val detail: String, val time: String, val progress: Float, val colours: Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>, val icon: androidx.compose.ui.graphics.vector.ImageVector, val paused: Boolean, val timer: Boolean) {
    companion object {
        fun of(s: FocusState, now: Long): FocusLook? {
            val m = s.mode; val t = s.timer; val x = s.session; if (m == null && t == null) return null
            val at = t?.at(now); val end = x?.endsAt; val colours = modeColour(m?.colour ?: 0)
            val goal = x?.goal.orEmpty()
            return FocusLook(m?.name ?: if (at?.work == false) "Break" else "Focus timer", listOfNotNull(at?.let { (if (!it.work) "Break" else "Round ${it.round} of ${t.plan.rounds}") + if (t.pausedAt != null) ", paused" else "" }, goal.ifEmpty { null }).joinToString(" · "),
                when { at != null -> FocusStats.clock(at.leftMs); end != null -> FocusStats.clock((end - now).coerceAtLeast(0)); x != null -> FocusStats.clock(((now - x.startedAt).coerceAtLeast(0) / 1000) * 1000); else -> "" },
                when { at != null -> 1f - at.leftMs / at.lengthMs.toFloat(); end != null -> ((now - x.startedAt) / (end - x.startedAt).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f); else -> 1f },
                if (at?.work == false) modeColour(3) else colours, m?.let { Glyphs.mode(it.icon) } ?: Glyphs.Timer, t?.pausedAt != null, t != null)
        }
    }
}

/** The time, once a second while [on] and visible, and otherwise only when home comes back. */
@Composable
fun rememberSeconds(on: Boolean): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }; val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, on) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { do { now.longValue = System.currentTimeMillis(); delay(1000 - System.currentTimeMillis() % 1000 + 5) } while (on) } }
    return now
}

private val digits = TextStyle(fontFeatureSettings = "tnum")

/** A small drop of glass above the dock, on every page, while a focus or a timer runs. */
@Composable
fun FocusPill(s: FocusState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val now by rememberSeconds(s.timer?.pausedAt == null); val l = FocusLook.of(s, now) ?: return
    GlassCard(modifier.height(44.dp).pressable("Open focus", onClick = onClick).clearAndSetSemantics { contentDescription = listOf(l.title, l.detail, l.time).filter { it.isNotEmpty() }.joinToString(", "); role = Role.Button; onClick("Open focus") { onClick(); true } }, 22.dp, LocalUx.current.glassStrong) {
        Row(Modifier.touchGlow().fillMaxHeight().padding(start = 7.dp, end = 16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            GlassRing({ l.progress }, l.colours, Modifier.size(30.dp), 3.dp) { Glyph(if (l.paused) Glyphs.Pause else l.icon, null, size = 14.dp) }
            Text(l.title, Modifier.widthIn(max = 130.dp), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(l.time, style = MaterialTheme.typography.labelLarge.merge(digits))
        }
    }
}

/** The big card on the Smart page. */
@Composable
fun FocusCard(s: FocusState, onOpen: () -> Unit, onPause: (Boolean) -> Unit) {
    val now by rememberSeconds(s.timer?.pausedAt == null); val l = FocusLook.of(s, now) ?: return; val ux = LocalUx.current
    GlassCard(Modifier.fillMaxWidth().pressable("Open focus", onClick = onOpen), 34.dp) {
        Row(Modifier.touchGlow().padding(16.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            GlassRing({ l.progress }, l.colours, Modifier.size(112.dp), 9.dp) { Text(l.time, fontSize = if (l.time.length > 5) 19.sp else 25.sp, fontWeight = FontWeight.Medium, style = digits, maxLines = 1) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(l.icon, null, size = 20.dp); Text(l.title, fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(l.detail.ifEmpty { s.session?.endsAt?.let { "Until it is over, stay with it." } ?: "On since you started it." }, color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (l.timer) PillButton(if (l.paused) "Resume" else "Pause", icon = if (l.paused) Glyphs.Play else Glyphs.Pause, primary = false) { onPause(!l.paused) }
            }
        }
    }
}
