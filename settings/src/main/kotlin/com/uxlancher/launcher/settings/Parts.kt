package com.uxlancher.launcher.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.design.Glyph
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.design.RoundButton

@Composable
fun Page(title: String, onBack: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Glyphs.Back, "Back", onClick = onBack); Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            }
            Column(Modifier.fillMaxSize().then(if (scroll) Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding() else Modifier).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) { content(); if (scroll) Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column {
    if (title != null) Text(title, Modifier.padding(start = 6.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer), content = content)
}

@Composable private fun Words(title: String, text: String?, modifier: Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.bodyLarge); if (!text.isNullOrBlank()) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun NavRow(title: String, text: String? = null, icon: ImageVector? = null, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, tile: Color? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(enabled, onClickLabel = title, role = Role.Button, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.45f }.heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        if (icon != null) { if (tile == null) Glyph(icon, null, size = 24.dp) else Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(tile), Alignment.Center) { Glyph(icon, null, size = 21.dp, tint = Color.White) } }; Words(title, text, Modifier.weight(1f)); trailing?.invoke() ?: Glyph(Glyphs.Forward, null, size = 16.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
fun SwitchRow(title: String, text: String? = null, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Words(title, text, Modifier.weight(1f)); Switch(on, null, enabled = enabled) }

/** Saves only when the finger lifts; the number follows the finger. */
@Composable
fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, show: (Float) -> String, onChange: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row { Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(show(v), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Slider(v, { v = it }, Modifier.semantics { contentDescription = title; stateDescription = show(v) }, valueRange = range, steps = steps, onValueChangeFinished = { onChange(v) })
    }
}

@Composable
fun <T> ChoiceRow(title: String, options: List<T>, value: T, name: (T) -> String, text: String? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    NavRow(title, listOfNotNull(name(value), text).joinToString("\n")) { open = true }
    if (open) AlertDialog({ open = false }, { TextButton({ open = false }) { Text("Close") } }, title = { Text(title) }, text = {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) { options.forEach { o -> Row(Modifier.fillMaxWidth().selectable(o == value, role = Role.RadioButton) { onPick(o); open = false }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RadioButton(o == value, null); Text(name(o)) } } }
    })
}

@Composable fun Note(text: String) = Text(text, Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable fun Actions(content: @Composable FlowRowScope.() -> Unit) = FlowRow(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), content = content)
