package com.uxlancher.launcher

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.layouts.FocusLook
import com.uxlancher.launcher.layouts.HomeSheet
import com.uxlancher.launcher.layouts.rememberSeconds
import com.uxlancher.launcher.settings.Accesses
import com.uxlancher.launcher.settings.rememberAsk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date

/** The camera light, without the camera permission. Follows changes made elsewhere. */
@Composable
private fun rememberTorch(): Pair<Boolean, () -> Unit>? {
    val ctx = LocalContext.current; val cm = remember { ctx.getSystemService(CameraManager::class.java) }; var on by remember { mutableStateOf(false) }
    val id = remember { runCatching { cm?.cameraIdList?.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull() } ?: return null
    DisposableEffect(id) { val cb = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(c: String, e: Boolean) { if (c == id) on = e } }; cm.registerTorchCallback(cb, null); onDispose { cm.unregisterTorchCallback(cb) } }
    return on to { runCatching { cm.setTorchMode(id, !on) }.onFailure { ctx.toast("The camera is in use.") } }
}

/** Focus modes, timer and quick controls on one sheet of glass. */
@Composable
fun FocusHub(g: Graph, act: MainActivity, onClose: () -> Unit) {
    val s = g.focus.state.collectAsStateWithLifecycle().value ?: return; val set = g.settings.state.collectAsStateWithLifecycle().value ?: return
    val ctx = LocalContext.current; val ask = rememberAsk { g.scope.launch { g.focus.change() } } /* Shows the notification once it is allowed. */; val tasks by g.tasks.all.collectAsStateWithLifecycle(emptyList())
    // What to do once the lock of the running focus is passed.
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun leave(then: () -> Unit) { if (FocusEngine.exitLock(s) == ExitLock.NONE) then() else leaving = then }
    fun notify() { if (!Accesses.reminders.granted(ctx)) ask(Accesses.reminders) }
    HomeSheet("Focus and controls", onClose) {
        Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.80f).dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.mode?.name ?: "Focus", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                RoundButton(Glyphs.Settings, "Focus settings") { onClose(); act.settings("focus") }; RoundButton(Glyphs.Close, "Close", onClick = onClose)
            }
            AnimatedContent(leaving != null, label = "leave") { asking -> if (asking) ExitChallenge(FocusEngine.exitLock(s), s, { ok -> confirmScreenLock(act, "End ${s.mode?.name ?: "focus"}", ok) }, { leaving?.invoke(); leaving = null }, { leaving = null })
            else TimerBlock(s, { p -> notify(); g.scope.launch { g.focus.startTimer(p) } }, { on -> g.scope.launch { g.focus.pause(on) } }, { g.scope.launch { g.focus.skip() } }) { leave { g.scope.launch { if (s.session != null && (s.session!!.withTimer || s.timer == null)) g.focus.stop() else g.focus.stopTimer() } } } }
            if (leaving == null) {
                GoalRow(s, tasks.filter { it.state == TaskState.OPEN }, { t, id -> g.scope.launch { g.focus.change { x -> x.copy(session = x.session?.copy(goal = t, task = id)) } } }) { id -> g.scope.launch { g.tasks.done(id); g.focus.change { x -> x.copy(session = x.session?.copy(goal = "", task = 0)) } } }
                Modes(s, { m -> if (s.session?.mode == m.id) leave { g.scope.launch { g.focus.stop() } } else leave { notify(); g.scope.launch { g.focus.start(m.id, unlocked = true) } } }, { m -> onClose(); act.settings("mode:${m.id}") }) { onClose(); act.settings("focus") }
                Controls(g, set, { ask(Accesses.usage) }) { onClose(); act.settings("limits") }
                Note(s.note) { t -> g.scope.launch { g.focus.change { it.copy(note = t) } } }
            }
        }
    }
}

@Composable
private fun TimerBlock(s: FocusState, onStart: (TimerPlan) -> Unit, onPause: (Boolean) -> Unit, onSkip: () -> Unit, onStop: () -> Unit) {
    val ux = LocalUx.current; val now by rememberSeconds((s.timer != null || s.session != null) && s.timer?.pausedAt == null); val l = FocusLook.of(s, now); var plan by remember { mutableStateOf(s.plan) }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassRing({ l?.progress ?: 0f }, l?.colours ?: modeColour(0), Modifier.size(132.dp), 11.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { val t = l?.time ?: FocusStats.clock(plan.work * 60_000L)
                Text(t, fontSize = if (t.length > 5) 22.sp else 30.sp, fontWeight = FontWeight.Medium, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")); Text(if (l == null) "ready" else if (l.paused) "paused" else if (s.timer == null && s.session?.endsAt == null) "elapsed" else "left", color = ux.inkSoft, style = MaterialTheme.typography.labelMedium) }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            if (l != null) Text(l.detail.takeIf { s.timer != null } ?: run { s.session?.endsAt?.let { "Until ${DateFormat.getTimeFormat(LocalContext.current).format(Date(it))}" } ?: "Until you end it" }, color = ux.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (s.timer == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((name, p) in listOf("25 × 4" to TimerPlan(25, 5, 4), "50 × 2" to TimerPlan(50, 10, 2), "15 min" to TimerPlan(15, 5, 1))) Chip(name, selected = p == plan) { plan = p } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (s.timer != null) { val paused = s.timer!!.pausedAt != null; PillButton(if (paused) "Resume" else "Pause", icon = if (paused) Glyphs.Play else Glyphs.Pause) { onPause(!paused) }; RoundButton(Glyphs.Skip, "Skip this part", onClick = onSkip) }
                else PillButton("Start timer", icon = Glyphs.Play) { onStart(plan) }
                if (l != null) RoundButton(Glyphs.Stop, if (s.session != null && (s.session!!.withTimer || s.timer == null)) "End ${s.mode?.name}" else "Stop timer", onClick = onStop)
            }
        }
    }
}

/** The one thing to work on. An open task can be picked, and ticked off here. */
@Composable
private fun GoalRow(s: FocusState, tasks: List<TaskEntity>, onGoal: (String, Long) -> Unit, onDone: (Long) -> Unit) {
    val x = s.session ?: return; val ux = LocalUx.current
    if (x.goal.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LocalGlass.current.tint(ux.glassTint)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(x.goal, Modifier.weight(1f).padding(vertical = 12.dp), fontWeight = FontWeight.SemiBold); if (x.task != 0L) RoundButton(Glyphs.Check, "Mark ${x.goal} as done") { onDone(x.task) }; RoundButton(Glyphs.Close, "Clear goal") { onGoal("", 0) }
    } else {
        InputRow("What will you work on?", false, null) { onGoal(it.trim().take(120), 0) }
        if (tasks.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { tasks.take(3).forEach { t -> Chip(t.title.take(28), icon = Glyphs.Clock) { onGoal(t.title, t.id) } } }
    }
}

@Composable
private fun Modes(s: FocusState, onPick: (FocusMode) -> Unit, onEdit: (FocusMode) -> Unit, onAdd: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val ctx = LocalContext.current; val all: List<FocusMode?> = s.modes + null
    all.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { m -> val w = Modifier.weight(1f); if (m == null) GlassTile(Glyphs.Plus, "New", "Focus", false, w, onClick = onAdd) else { val on = s.session?.mode == m.id
            GlassTile(Glyphs.mode(m.icon), m.name, if (on) s.session?.endsAt?.let { "Until ${DateFormat.getTimeFormat(ctx).format(Date(it))}" } ?: "On" else m.timer?.let { "${it.work} × ${it.rounds}" } ?: if (m.minutes > 0) FocusStats.duration(m.minutes) else if (m.schedule.on) "Scheduled" else "Off", on, w, modeColour(m.colour).first, { onEdit(m) }) { onPick(m) } } }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    } }
}

@Composable
private fun Controls(g: Graph, set: LauncherSettings, onAsk: () -> Unit, onLimits: () -> Unit) {
    val ctx = LocalContext.current; val ux = LocalUx.current; val torch = rememberTorch(); val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    val resumes = com.uxlancher.launcher.settings.rememberResumes(); val screen by produceState<ScreenToday?>(null, resumes) { value = g.screenTime.today() }; val focus by g.focus.state.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (torch != null) GlassTile(Glyphs.Torch, "Torch", if (torch.first) "On" else "Off", torch.first, Modifier.weight(1f)) { torch.second() }
        GlassTile(Glyphs.Moon, "Dark", if (ux.dark) "On" else "Off", ux.dark, Modifier.weight(1f)) { g.scope.launch { g.settings.update { it.copy(theme = if (ux.dark) ThemeMode.LIGHT else ThemeMode.DARK) } } }
        GlassTile(Glyphs.Hourglass, screen?.let { FocusStats.duration((it.totalMs / 60_000).toInt()) } ?: "Screen time", if (screen != null) "Screen time" else "Turn on", false, Modifier.weight(1f)) { if (screen == null && !g.screenTime.allowed()) onAsk() else onLimits() }
    }
    GlassSlider(volume, Glyphs.Volume, "Media volume") { v -> volume = v; runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(v * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0) } }
    val h = focus?.history.orEmpty(); val today = LocalDate.now(); val week = remember(h, today) { FocusStats.week(h, today) }
    val locale = LocalConfiguration.current.locales[0]
    if (week.any { it.second > 0 }) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val streak = remember(h, today) { FocusStats.streak(h, today) }
        Text("${FocusStats.duration(week.sumOf { it.second })} of focus this week" + if (streak > 1) ", $streak days in a row" else "", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        DayBars(week.map { (d, m) -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) to m }, ux.accent, describe = FocusStats::duration)
    }
}

/** One note that is always at hand. Saved shortly after the last key. */
@Composable
private fun Note(saved: String, onSave: (String) -> Unit) {
    val ux = LocalUx.current; var text by remember { mutableStateOf(saved) }; var written by remember { mutableStateOf(saved) }; val save by rememberUpdatedState(onSave)
    // The assistant may add a line while this is open.
    LaunchedEffect(saved) { if (text == written) text = saved; written = saved }
    LaunchedEffect(text) { if (text != written) { delay(600); written = text; save(text) } }
    DisposableEffect(Unit) { onDispose { if (text != written) save(text) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Quick note", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        BasicTextField(text, { text = it.take(20_000) }, Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ux.drawerField.copy(alpha = 0.85f)).heightIn(min = 88.dp, max = 220.dp).padding(16.dp).semantics { contentDescription = "Quick note" }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = SolidColor(ux.accent),
            decorationBox = { f -> Box { if (text.isEmpty()) Text("Park a thought here and get back to it later.", color = ux.inkSoft); f() } })
    }
}

const val EXIT_PHRASE = "I choose to stop now"

/** What stands between a locked focus and its end. */
@Composable
fun ExitChallenge(lock: ExitLock, s: FocusState, onScreenLock: (() -> Unit) -> Unit, onPass: () -> Unit, onStay: () -> Unit) {
    val ux = LocalUx.current; var left by remember { mutableIntStateOf(30) }; var typed by remember { mutableStateOf("") }; val ctx = LocalContext.current
    if (lock == ExitLock.WAIT) LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        val end = s.session?.endsAt ?: s.timer?.let { t -> val now = System.currentTimeMillis(); val a = t.at(now); now + t.plan.totalMinutes * 60_000L - ((0 until a.part).sumOf { (if (it % 2 == 0) t.plan.work else t.plan.rest) * 60_000L } + a.lengthMs - a.leftMs) }
        Text(when (lock) { ExitLock.UNTIL_END -> "${s.mode?.name} stays on" + (end?.let { " until ${DateFormat.getTimeFormat(ctx).format(Date(it))}" } ?: ""); else -> "End ${s.mode?.name ?: "this focus"} early?" }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        when (lock) {
            ExitLock.WAIT, ExitLock.NONE -> if (left > 0 && lock == ExitLock.WAIT) GlassRing({ 1f - left / 30f }, modeColour(s.mode?.colour ?: 0), Modifier.size(96.dp), 9.dp) { Text("$left", style = MaterialTheme.typography.headlineSmall) }
            ExitLock.PHRASE -> { Text("Type “$EXIT_PHRASE”.", color = ux.inkSoft)
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ux.drawerField.copy(alpha = 0.85f)).padding(16.dp).semantics { contentDescription = "Sentence" }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = SolidColor(ux.accent)) }
            ExitLock.SCREEN_LOCK -> Text("Confirm with your fingerprint, face or PIN.", color = ux.inkSoft)
            ExitLock.UNTIL_END -> Text("You chose this so that you would not have to decide again. Calls, alarms and Android's settings always work.", color = ux.inkSoft, textAlign = TextAlign.Center)
        }
        PillButton("Stay focused", Modifier.fillMaxWidth(), onClick = onStay)
        if (lock != ExitLock.UNTIL_END) PillButton("End focus", Modifier.fillMaxWidth(), primary = false, enabled = when (lock) { ExitLock.WAIT -> left == 0; ExitLock.PHRASE -> typed.trim().equals(EXIT_PHRASE, true); else -> true }) { if (lock == ExitLock.SCREEN_LOCK) onScreenLock(onPass) else onPass() }
    }
}
