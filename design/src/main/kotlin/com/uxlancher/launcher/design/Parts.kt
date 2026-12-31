package com.uxlancher.launcher.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun GlassCard(modifier: Modifier = Modifier, radius: Dp = 28.dp, tint: Color = LocalUx.current.glassTint, content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides LocalUx.current.ink) { Box(modifier.liquidGlass(radius, tint), content = content) }
}

/** Springy press feedback shared by every custom button. */
@Composable
fun Modifier.pressable(label: String? = null, role: Role = Role.Button, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.94f else 1f, Springs.pick(Springs.bouncy()), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }.combinedClickable(source, null, enabled, label, role, onLongClick = onLongClick, onClick = onClick)
}

/** The black "Book a ride" style button. */
@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val ux = LocalUx.current
    val fg = if (primary) ux.onPill else ux.ink
    // The touch target is 48dp tall while the pill itself stays slim.
    Box(modifier.defaultMinSize(minHeight = 48.dp).pressable(enabled = enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.4f }, contentAlignment = Alignment.Center) {
        Row(Modifier.defaultMinSize(minHeight = 38.dp).clip(CircleShape).background(if (primary) ux.pill else ux.glassStrong).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (icon != null) Glyph(icon, null, size = 16.dp, tint = fg)
            Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = LocalUx.current.ink, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.size(size).pressable(label, enabled = enabled, onClick = onClick), Alignment.Center) { Glyph(icon, label, size = size * 0.46f, tint = tint) }

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, selected: Boolean = false, onClick: () -> Unit) {
    val ux = LocalUx.current
    val fg = if (selected) ux.onPill else ux.ink
    Box(modifier.defaultMinSize(minHeight = 48.dp).pressable(onClick = onClick), Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(if (selected) ux.pill else ux.glassStrong).padding(PaddingValues(horizontal = 14.dp, vertical = 9.dp)), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (icon != null) Glyph(icon, null, size = 16.dp, tint = fg)
            Text(text, color = fg, style = LocalTextStyle.current.merge(MaterialTheme.typography.labelLarge), maxLines = 1)
        }
    }
}
