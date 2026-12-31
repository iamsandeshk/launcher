package com.uxlancher.launcher

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.ai.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.layouts.Orb
import com.uxlancher.launcher.settings.Accesses
import com.uxlancher.launcher.settings.rememberAsk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDateTime

data class Turn(val id: Int, val mine: Boolean, val text: String, val action: AssistantAction? = null, val engine: String = "", val done: Boolean = false)

/** One conversation. It lives in memory only and is gone when the sheet closes. */
@Stable
class AssistantSession(private val g: Graph, private val scope: CoroutineScope, val runner: ActionRunner, val shared: String? = null) {
    val turns = mutableStateListOf<Turn>()
    var busy by mutableStateOf(false); private set
    var speech by mutableStateOf(SpeechState()); private set
    private var voice: Job? = null; private var job: Job? = null; private var next = 0

    fun ask(text: String) {
        if (text.isBlank() || busy) return
        turns += Turn(next++, true, text.trim()); busy = true
        job = scope.launch {
            try {
                val r = g.assistant.ask(text, g.settings.current().aiEngine, shared)
                val a = r.action
                // Shared text is somebody else's; nothing it leads to runs without a tap.
                if (a != null && !a.needsTap && shared == null) turns += Turn(next++, false, runner.run(a), engine = r.engine) else turns += Turn(next++, false, r.text, a, r.engine)
            } finally { busy = false }
        }
    }
    fun confirm(t: Turn) { val a = t.action ?: return; val i = turns.indexOfFirst { it.id == t.id }; if (i < 0 || turns[i].done) return; turns[i] = t.copy(done = true); turns += Turn(next++, false, runner.run(a)) }
    fun dismiss(t: Turn) { val i = turns.indexOfFirst { it.id == t.id }; if (i >= 0) turns[i] = t.copy(done = true) }
    fun listen(c: Context) {
        if (speech.listening) { stop(); return }
        if (!Voice.available(c)) { speech = SpeechState(error = "This phone has no speech recognition."); return }
        voice = scope.launch { Voice.listen(c).collect { s -> speech = s; if (s.final && s.text.isNotBlank()) { speech = SpeechState(); ask(s.text) } } }
    }
    fun stop() { voice?.cancel(); voice = null; speech = SpeechState() }
    fun close() { stop(); job?.cancel() }
}

@Composable
fun AssistantSheet(s: AssistantSession, clipboard: Boolean, startVoice: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current; val ux = LocalUx.current; val focused = LocalWindowInfo.current.isWindowFocused
    val ask = rememberAsk { if (Accesses.microphone.granted(ctx)) s.listen(ctx) }
    fun mic() { if (Accesses.microphone.granted(ctx)) s.listen(ctx) else ask(Accesses.microphone) }
    LaunchedEffect(Unit) { if (startVoice) mic() }
    DisposableEffect(s) { onDispose { s.close() } }
    // Read only while this window has focus, held only in this composition, dropped with it.
    var clip by remember { mutableStateOf<List<Entity>>(emptyList()) }; var stamp by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(focused, clipboard) {
        if (!focused || !clipboard) return@LaunchedEffect
        val now = ClipReader.stamp(ctx)
        if (now != null && now != stamp && System.currentTimeMillis() - now < 10 * 60_000) { stamp = now; clip = ClipReader.read(ctx, focused)?.let { EntityDetector.find(it, LocalDateTime.now()) }.orEmpty() }
    }
    val sharedChips = remember(s.shared) { s.shared?.let { EntityDetector.find(it, LocalDateTime.now()) }.orEmpty() }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.18f)).pointerInput(Unit) { detectTapGestures { onClose() } }.semantics { paneTitle = "Assistant" }, Alignment.BottomCenter) {
        GlassCard(Modifier.statusBarsPadding().navigationBarsPadding().imePadding().padding(10.dp).widthIn(max = 600.dp).fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }, 34.dp, ux.glassStrong) {
            Column(Modifier.padding(14.dp), Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Orb(Modifier.size(38.dp), s.busy || s.speech.listening, s.speech.level); Text(when { s.speech.listening -> s.speech.text.ifBlank { "Listening…" }; s.busy -> "Thinking…"; else -> s.speech.error ?: "How can I help?" }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium); RoundButton(Glyphs.Close, "Close assistant", onClick = onClose) }
                if (s.shared != null) Text("“${s.shared.take(240)}”", color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium, maxLines = 4)
                if (s.turns.isEmpty()) {
                    if (sharedChips.isNotEmpty()) EntityChips(sharedChips, s.runner) else if (s.shared != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chip("Summarise") { s.ask("Summarise this text") }; Chip("Add as task", icon = Glyphs.Check) { ctx.toast(s.runner.run(AssistantAction.Reminder(s.shared.take(120), null))); onClose() } }
                    if (clip.isNotEmpty()) { Text("From your clipboard", color = ux.inkSoft, style = MaterialTheme.typography.labelLarge); EntityChips(clip, s.runner) }
                    if (s.shared == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Timer for 10 minutes", "Wake me at 7", "Remind me to water the plants tomorrow at 9").forEach { t -> Chip(t) { s.ask(t) } } }
                }
                val list = rememberLazyListState(); LaunchedEffect(s.turns.size) { if (s.turns.isNotEmpty()) list.animateScrollToItem(s.turns.lastIndex) }
                if (s.turns.isNotEmpty()) LazyColumn(Modifier.heightIn(max = 380.dp).fillMaxWidth(), list, verticalArrangement = Arrangement.spacedBy(8.dp)) { items(s.turns, key = { it.id }) { TurnView(it, s) } }
                InputRow("Ask or tell me something", s.speech.listening, ::mic, autoFocus = !startVoice && s.shared == null && s.turns.isEmpty(), onSend = s::ask)
            }
        }
    }
}

@Composable
private fun TurnView(t: Turn, s: AssistantSession) = Column(Modifier.fillMaxWidth(), horizontalAlignment = if (t.mine) Alignment.End else Alignment.Start) {
    val ux = LocalUx.current
    Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(22.dp)).background(if (t.mine) ux.pill else ux.glassTint).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(t.text, color = if (t.mine) ux.onPill else ux.ink)
        val a = t.action
        if (a != null && !t.done) { (a as? AssistantAction.Email)?.takeIf { it.body.isNotBlank() }?.let { Text(it.body, color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium) }; Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) { PillButton(s.runner.button(a)) { s.confirm(t) }; PillButton("No", primary = false) { s.dismiss(t) } } }
    }
    if (t.engine.isNotEmpty()) Text(t.engine, Modifier.padding(start = 12.dp, top = 2.dp), color = ux.inkSoft, style = MaterialTheme.typography.labelSmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntityChips(l: List<Entity>, r: ActionRunner) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val ctx = LocalContext.current
    l.forEach { e -> val t = e.text.take(28)
        when (e.type) {
            EntityType.PHONE -> { Chip("Call $t", icon = Glyphs.Phone) { ctx.open(ActionIntents.dial(e.text)) }; Chip("Message", icon = Glyphs.Message) { ctx.open(Intent(Intent.ACTION_SENDTO, android.net.Uri.fromParts("smsto", e.text, null))) } }
            EntityType.EMAIL -> Chip("Email $t", icon = Glyphs.Mail) { ctx.open(ActionIntents.email(e.text, "", "")) }
            EntityType.LINK -> Chip("Open $t", icon = Glyphs.Link) { ctx.open(ActionIntents.link(e.text)) }
            EntityType.ADDRESS -> Chip("Map $t", icon = Glyphs.Pin) { ctx.open(ActionIntents.maps(e.text, false)) }
            EntityType.DATE -> Chip("Add event", icon = Glyphs.Calendar) { e.at?.let { ctx.open(ActionIntents.event(e.text, it, 60, "")) } }
        }
    }
}

@Composable
fun InputRow(hint: String, listening: Boolean, onMic: (() -> Unit)?, autoFocus: Boolean = false, onSend: (String) -> Unit) {
    val ux = LocalUx.current; var text by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { if (autoFocus) runCatching { focus.requestFocus() } }
    fun send() { if (text.isNotBlank()) { onSend(text); text = "" } }
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(ux.drawerField.copy(alpha = 0.85f)).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(text, { text = it }, Modifier.weight(1f).focusRequester(focus).heightIn(min = 48.dp).wrapContentHeight().semantics { contentDescription = hint }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = SolidColor(ux.accent), singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), decorationBox = { f -> Box(contentAlignment = Alignment.CenterStart) { if (text.isEmpty()) Text(hint, color = ux.inkSoft); f() } })
        if (text.isBlank() && onMic != null) RoundButton(Glyphs.Mic, if (listening) "Stop listening" else "Speak", tint = if (listening) ux.accent else ux.ink, onClick = onMic) else RoundButton(Glyphs.Send, "Send", enabled = text.isNotBlank(), onClick = ::send)
    }
}
