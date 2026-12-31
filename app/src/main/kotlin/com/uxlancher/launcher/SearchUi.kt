package com.uxlancher.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.ai.Assistant
import com.uxlancher.launcher.ai.AssistantAction
import com.uxlancher.launcher.ai.RuleParser
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.layouts.HomeModel
import com.uxlancher.launcher.layouts.SearchField
import com.uxlancher.launcher.layouts.launcherItem
import com.uxlancher.launcher.search.SearchResult
import com.uxlancher.launcher.search.SearchSection
import com.uxlancher.launcher.search.SectionKind
import com.uxlancher.launcher.search.Target
import com.uxlancher.launcher.widgets.AppIcon
import kotlinx.coroutines.delay
import java.time.LocalDateTime

@Composable
fun SearchScreen(m: HomeModel, start: String, find: (String) -> kotlinx.coroutines.flow.Flow<List<SearchSection>>, onOpen: (SearchResult, Rect) -> Unit, onApp: (AppInfo, Rect) -> Unit, onCall: (String) -> Unit, onAction: (AssistantAction) -> Unit, onAsk: (String) -> Unit, onClose: () -> Unit) {
    var q by remember { mutableStateOf(start) }; val ux = LocalUx.current; val focus = remember { FocusRequester() }
    val sections by produceState(emptyList<SearchSection>(), q) { if (q.isBlank()) value = emptyList() else { delay(40); find(q.trim()).collect { l -> value = l.sortedBy { it.kind.ordinal } } } }
    val action = remember(q) { if (q.length < 4) null else runCatching { RuleParser.parse(q, LocalDateTime.now()) }.getOrNull()?.takeIf { it.needsTap } }
    androidx.activity.compose.BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun best() { action?.let { onAction(it); return }; sections.firstOrNull { it.kind == SectionKind.APPS }?.results?.firstOrNull()?.let { onOpen(it, Rect.Zero); return }; sections.firstOrNull { it.kind != SectionKind.ANSWER }?.results?.firstOrNull()?.let { onOpen(it, Rect.Zero) } }
    Column(Modifier.fillMaxSize().background(ux.drawer).statusBarsPadding().imePadding().semantics { paneTitle = "Search" }) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Glyphs.Back, "Close search", onClick = onClose); SearchField(q, "Search or ask", focus = focus, onDone = ::best) { q = it } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (q.isBlank()) {
                val used = m.visible.filter { (m.usage[it.key.toString()] ?: 0) > 0 }.sortedByDescending { m.usage[it.key.toString()] }.take(8)
                if (used.isNotEmpty()) item("s") { Section("Suggestions") { AppsRow(used, m, onApp) } }
                item("h") { Text("Try “photos from last week”, “20 usd in eur”, “5 miles in km” or “timer 5 minutes”.", Modifier.padding(8.dp), color = ux.inkSoft) }
            } else {
                if (action != null) item("act") { Card { Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).pressable { onAction(action) }.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Glyph(Glyphs.Spark, null, tint = ux.accent); Text(Assistant.describe(action), Modifier.weight(1f), color = ux.ink); Glyph(Glyphs.Forward, null, size = 16.dp, tint = ux.inkSoft) } } }
                for (s in sections) item(s.kind.name) { if (s.kind == SectionKind.APPS) Section(s.kind.title) { AppsRow(s.results.mapNotNull { it.app }, m, onApp) } else Section(s.kind.title) { s.results.forEach { r -> key(r.id) { ResultRow(r, onOpen, onCall) } } } }
                item("ask") { Card { Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).pressable { onAsk(q) }.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Glyph(Glyphs.Spark, null, tint = ux.accent); Text("Ask the assistant", color = ux.ink) } } }
            }
        }
    }
}

@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(LocalUx.current.drawerField), content = content)
@Composable private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column { Text(title, Modifier.padding(start = 10.dp, bottom = 4.dp).semantics { heading() }, color = LocalUx.current.inkSoft, style = MaterialTheme.typography.labelLarge); Card(content) }

@Composable
private fun AppsRow(l: List<AppInfo>, m: HomeModel, onApp: (AppInfo, Rect) -> Unit) = Column(Modifier.padding(8.dp)) {
    l.take(8).chunked(4).forEach { r -> Row(Modifier.fillMaxWidth()) { r.forEach { a -> key(a.key) {
        Column(Modifier.weight(1f).launcherItem(m.label(a) + if (a.isWork) ", work" else "", onTap = { onApp(a, it) }, onLong = { _, _ -> }).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { AppIcon(a, 50.dp); Text(m.label(a), Modifier.padding(top = 4.dp), color = LocalUx.current.ink, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    } }; repeat(4 - r.size) { Spacer(Modifier.weight(1f)) } } }
}

@Composable
private fun ResultRow(r: SearchResult, onOpen: (SearchResult, Rect) -> Unit, onCall: (String) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).pressable(if (r.target is Target.Copy) "Copy" else "Open") { onOpen(r, Rect.Zero) }.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val ux = LocalUx.current
    val a = r.app
    if (a != null) AppIcon(a, 34.dp) else Glyph(when (r.kind) { SectionKind.ANSWER -> if (r.id == "money") Glyphs.Exchange else Glyphs.Calculator; SectionKind.CONTACTS -> Glyphs.Contact; SectionKind.SETTINGS -> Glyphs.Settings; SectionKind.MESSAGES -> Glyphs.Message; SectionKind.FILES -> Glyphs.File; else -> Glyphs.Globe }, null, tint = ux.ink)
    Column(Modifier.weight(1f)) { Text(r.title, color = ux.ink, style = if (r.kind == SectionKind.ANSWER) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (r.subtitle.isNotBlank()) Text(r.subtitle, color = ux.inkSoft, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
    val phone = r.phone
    if (phone != null) RoundButton(Glyphs.Phone, "Call ${r.title}") { onCall(phone) } else if (r.target is Target.Copy) Glyph(Glyphs.Copy, null, size = 18.dp, tint = ux.inkSoft)
}
