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
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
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

/** The page left of the first one: the running focus on black, or everything that can be started. */
@Composable
fun FocusPage(g: Graph, act: MainActivity, active: Boolean, modifier: Modifier = Modifier) {
    val s = g.focus.state.collectAsStateWithLifecycle().value ?: return
    LetGoOfKeyboard(active)
    AnimatedContent(s.session != null || s.timer != null, modifier.fillMaxSize(), label = "focus page") { on -> if (on) OnBlack(g) { RunningFocus(g, act, s, active) } else FocusHub(g, act) }
}

/** Leaving the page, or Home for another app, also ends typing. Otherwise the keyboard would be there again on the way back. */
@Composable
private fun LetGoOfKeyboard(active: Boolean) { val focus = androidx.compose.ui.platform.LocalFocusManager.current; LaunchedEffect(active) { if (!active) focus.clearFocus() } }

/** Text and controls for a black page, whatever the theme is. */
@Composable
fun OnBlack(g: Graph, content: @Composable () -> Unit) { val set = g.settings.state.collectAsState().value ?: return; UxTheme(set.copy(theme = ThemeMode.DARK, dynamicColor = false)) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White, content = content) } }

@Composable
private fun FocusHub(g: Graph, act: MainActivity) {
    val s = g.focus.state.collectAsStateWithLifecycle().value ?: return; val set = g.settings.state.collectAsStateWithLifecycle().value ?: return
    val ctx = LocalContext.current; val ask = rememberAsk { g.scope.launch { g.focus.change() } } /* Shows the notification once it is allowed. */; val waiting by g.toStart.collectAsStateWithLifecycle()
    fun notify() { if (!Accesses.reminders.granted(ctx)) ask(Accesses.reminders) }
    val mode = waiting?.let { w -> s.modes.firstOrNull { it.id == w.first } }
    androidx.activity.compose.BackHandler(mode != null) { g.toStart.value = null }
    GlassCard(Modifier.fillMaxSize().imePadding().padding(12.dp), 36.dp, LocalUx.current.glassStrong) {
        AnimatedContent(mode, label = "start") { m ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(16.dp)) {
                if (m != null) StartPanel(m, s, waiting?.second, { ask(Accesses.silence) }, { g.toStart.value = null }) { minutes -> g.toStart.value = null; notify(); g.scope.launch { g.focus.start(m.id, minutes) } }
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Focus", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall); RoundButton(Glyphs.Settings, "Focus settings") { act.settings("focus") } }
                    ServiceHint()
                    Modes(s, { x -> g.toStart.value = x.id to null }, { x -> act.settings("mode:${x.id}") }) { act.settings("focus") }
                    TimerStart(s) { p -> notify(); g.scope.launch { g.focus.startTimer(p) } }
                    Note("Quick note", "Park a thought here and get back to it later.", s.note) { t -> g.scope.launch { g.focus.change { it.copy(note = t) } } }
                    NightNotes(s.nights) { n -> g.scope.launch { g.focus.night(n.at, "") } }
                    Controls(g, set, { ask(Accesses.usage) }) { act.settings("limits") }
                }
            }
        }
    }
}

/** Without the service, an app opened from the Play Store or a notification stays open. Say so where it matters. */
@Composable
private fun ServiceHint(small: Boolean = false) {
    val resumes = com.uxlancher.launcher.settings.rememberResumes(); val ask = rememberAsk(); val on = remember(resumes) { Flavor.enforcing() }; if (on || !Flavor.FULL) return
    val service = Flavor.access.first { it.id == "service" }
    val dark = LocalUx.current.dark
    if (small) { Row(Modifier.fillMaxWidth().pressable("Turn on ${service.title}") { ask(service) }.clip(RoundedCornerShape(24.dp)).background(Color(0xFF3A2A08)).padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Glyphs.Lock, null, size = 18.dp, tint = Color(0xFFFFC94D)); Text("Apps opened from outside stay open. Tap to fix.", color = Color(0xFFFFE9B8), style = MaterialTheme.typography.bodyMedium) }; return }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(if (dark) Color(0xFF3A2A08) else Color(0xFFFFEFC7)).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        val ink = if (dark) Color(0xFFFFE9B8) else Color(0xFF3B2800)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(Glyphs.Shield, null, size = 22.dp, tint = if (dark) Color(0xFFFFC94D) else Color(0xFF8A5A00)); Text("Apps can still be opened from outside", color = ink, fontWeight = FontWeight.SemiBold) }
        Text("Turn on “${service.title}” so that a focus can also close what is opened from the Play Store, a notification or recent apps.", color = ink, style = MaterialTheme.typography.bodyMedium)
        PillButton("Turn on", icon = Glyphs.Lock) { ask(service) }
    }
}

private fun clockTime(c: Context, at: Long) = DateFormat.getTimeFormat(c).format(Date(at))

/** Length and rules of a focus, confirmed before it starts because a strict one cannot simply be undone. */
@Composable
private fun ColumnScope.StartPanel(m: FocusMode, s: FocusState, asked: Int?, onSilence: () -> Unit, onBack: () -> Unit, onStart: (Int?) -> Unit) {
    val ux = LocalUx.current; val ctx = LocalContext.current; val low = if (m.sleep) MIN_SLEEP else 5; val step = if (m.sleep) 30 else 5
    // Null stands for the rounds of this focus, 0 for no end.
    var min by remember(m.id, asked) { mutableStateOf(asked?.coerceIn(low, MAX_FOCUS) ?: if (m.timer != null) null else if (m.needsLength) 60 else m.minutes) }
    val total = min ?: m.timer?.totalMinutes ?: 0; val now by rememberSeconds(false)
    Row(verticalAlignment = Alignment.CenterVertically) { RoundButton(Glyphs.Back, "Back", onClick = onBack); Text(m.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall); Glyph(Glyphs.mode(m.icon), null, size = 28.dp, tint = modeColour(m.colour).first) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        PillButton("− $step", primary = false, enabled = total > low) { min = (total - step).coerceIn(low, MAX_FOCUS) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(if (total == 0) "No end" else FocusStats.duration(total), style = MaterialTheme.typography.headlineMedium); Text(if (total == 0) "Until you end it" else (if (min == null) "${m.timer!!.rounds} rounds, until " else "Until ") + clockTime(ctx, now + total * 60_000L), color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium) }
        PillButton("+ $step", primary = false, enabled = total < MAX_FOCUS) { min = (total + step).coerceIn(low, MAX_FOCUS) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        m.timer?.let { t -> Chip("${t.work} min × ${t.rounds}", selected = min == null) { min = null } }
        for (n in if (m.sleep) (1..8).map { it * 60 } else listOf(15, 25, 45, 60, 90, 120, 180, 240, 360, 480)) Chip(FocusStats.duration(n), selected = min == n) { min = n }
        if (!m.strict) Chip("No end", selected = min == 0) { min = 0 }
    }
    val left = FocusEngine.tokensLeft(s, now)
    Text(when { m.sleep -> "A black screen with the time, a note and your phone. No other app opens until then."; m.filter == AppFilter.ALL -> "All apps stay available."; m.strict -> "Only the apps you added stay. All others are hidden, and close at once however they are opened."; else -> "Apps that are not part of it are hidden." } +
        if (m.strict) if (left == 0) " You have no exit tokens left this month, so it cannot be ended early." else " Ending it early takes one of your $left exit tokens." else "", color = ux.inkSoft)
    ServiceHint()
    if (m.silence != Silence.OFF && !Accesses.silence.granted(ctx)) PillButton("Allow Do Not Disturb", icon = Glyphs.Moon, primary = false, onClick = onSilence)
    PillButton("Start ${m.name}", Modifier.fillMaxWidth(), Glyphs.Play) { onStart(min) }
}

@Composable
private fun TimerStart(s: FocusState, onStart: (TimerPlan) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    var plan by remember { mutableStateOf(s.plan) }; val plans = listOf(TimerPlan(25, 5, 4), TimerPlan(50, 10, 2), TimerPlan(15, 5, 1)).let { if (s.plan in it) it else listOf(s.plan) + it }
    Text("Timer only", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (p in plans) Chip(if (p.rounds == 1) "${p.work} min" else "${p.work} × ${p.rounds}", selected = p == plan) { plan = p } }; PillButton("Start timer", icon = Glyphs.Play) { onStart(plan) } }
}

private val lines = listOf("One thing at a time is still the fastest way.", "The next hour belongs to you.", "Small steps, taken without stopping, go far.", "It can wait. This cannot.", "You decided this when you were thinking clearly.", "Quiet is where the good work happens.", "Begin again as often as you need to.", "Attention is the rarest gift you can give your work.")
private val nightLines = listOf("The day is done. Let it be.", "Nothing on this phone is better than sleep.", "Put it down, close your eyes, breathe out.", "Tomorrow starts with tonight.")
private val card = Color(0xFF17181C); private val grey = Color(0xFFA9ADB8)

/** The running focus: its time, what to do, the apps that belong to it, and the ways out. Sleep has only the time, a note and the phone. */
@Composable
fun RunningFocus(g: Graph, act: MainActivity, s: FocusState, active: Boolean) {
    LetGoOfKeyboard(active)
    val m = s.mode; val sleep = s.sleeping; val ctx = LocalContext.current; val colour = modeColour(m?.colour ?: 0).second; val now by rememberSeconds(active && s.timer?.pausedAt == null)
    val l = FocusLook.of(s, now) ?: return; val end = FocusEngine.endsAt(s, now) ?: s.timer?.let { t -> val a = t.at(now); now + a.leftMs }; val tasks by g.tasks.all.collectAsStateWithLifecycle(emptyList()); var leaving by remember { mutableStateOf(false) }
    val lock = if (s.session == null) ExitLock.NONE else FocusEngine.exitLock(s); val left = FocusEngine.tokensLeft(s, now)
    fun stop() { leaving = false; g.scope.launch { if (s.session != null) g.focus.stop() else g.focus.stopTimer() } }
    androidx.activity.compose.BackHandler(leaving) { leaving = false }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val locale = LocalConfiguration.current.locales[0]; Text(DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), now).toString(), Modifier.padding(vertical = 8.dp), color = grey, style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(l.icon, null, size = 22.dp, tint = colour); Text(if (m == null) l.title else "${m.name} session", color = colour, fontSize = 21.sp, fontWeight = FontWeight.Medium) }
            FaceView(s.face, 1f - l.progress, l.time, listOfNotNull(if (l.paused) "Paused" else end?.let { (if (s.session == null) "This part ends at " else "Ends at ") + clockTime(ctx, it) } ?: "Until you end it", if (s.timer != null) l.detail.substringBefore(", paused").substringBefore(" · ") else null), colour) { g.scope.launch { g.focus.change { it.copy(face = TimerFace.entries[(it.face.ordinal + 1) % TimerFace.entries.size]) } } }
            val say = if (sleep) nightLines else lines; Text(say[Math.floorMod((s.session?.startedAt ?: s.timer!!.startedAt) / 60_000, say.size.toLong()).toInt()], color = grey, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            if (leaving) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(card).padding(20.dp)) {
                if (lock == ExitLock.UNTIL_END) TokenCard(s, left, now, { leaving = false }) { leaving = false; g.scope.launch { g.focus.useToken() } }
                else ExitChallenge(lock, s, { ok -> confirmScreenLock(act, "End ${m?.name ?: "focus"}", ok) }, ::stop) { leaving = false }
            } else {
                s.timer?.let { t -> val paused = t.pausedAt != null; Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { DarkPill(if (paused) "Resume" else "Pause", if (paused) Glyphs.Play else Glyphs.Pause, card, Color.White) { g.scope.launch { g.focus.pause(!paused) } }
                    if (FocusEngine.canSkip(s, now)) DarkPill(if (t.at(now).work) "Skip to break" else "Skip break", Glyphs.Skip, card, Color.White) { g.scope.launch { g.focus.skip() } } } }
                if (sleep) { val at = s.session!!.startedAt; Note("Night note", "Write it down and let it go. It stays on this phone.", s.nights.firstOrNull { it.at == at }?.text.orEmpty()) { t -> g.scope.launch { g.focus.night(at, t) } } }
                else { ServiceHint(true); Tasks(g, s, tasks.filter { it.state == TaskState.OPEN }); FocusApps(g, act, s) }
            }
        }
        DarkPill("Phone", Glyphs.Phone, colour, Color.Black, Modifier.padding(top = 10.dp).widthIn(min = 190.dp).height(58.dp)) { ctx.open(android.content.Intent(android.content.Intent.ACTION_DIAL), "No phone app found.") }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            Quiet(if (s.session == null) "Stop timer" else if (lock == ExitLock.UNTIL_END) "Exit token ($left)" else "End ${m?.name}", if (lock == ExitLock.UNTIL_END) Glyphs.Ticket else Glyphs.Stop) { if (lock == ExitLock.NONE) stop() else leaving = true }
            // Only fills in the number; the call is started in the phone app.
            Quiet("Emergency", Glyphs.Shield) { ctx.open(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:112")), "No phone app found.") }
        }
    }
}

@Composable
private fun DarkPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, back: Color, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(modifier.heightIn(min = 48.dp).pressable(text, onClick = onClick).clip(CircleShape).background(back).padding(horizontal = 20.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Glyph(icon, null, size = 20.dp, tint = ink); Text(text, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1) }
@Composable
private fun Quiet(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) = Row(Modifier.heightIn(min = 48.dp).pressable(text, onClick = onClick).padding(horizontal = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Glyph(icon, null, size = 19.dp, tint = grey); Text(text, color = grey, fontWeight = FontWeight.Medium) }

/** The time left in one of four looks. A tap shows the next one. */
@Composable
private fun FaceView(face: TimerFace, left: Float, time: String, under: List<String>, colour: Color, onNext: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().height(286.dp).pressable("Change the look of the timer", onClick = onNext).clearAndSetSemantics { contentDescription = (listOf(time) + under).joinToString(", "); onClick("Change the look of the timer") { onNext(); true } }, Alignment.Center) {
    val big = face == TimerFace.DIGITS; val w = maxWidth
    if (!big) Canvas(Modifier.size(280.dp)) {
        val r = size.minDimension / 2; val part = left.coerceIn(0f, 1f)
        fun at(deg: Float, k: Float) = Math.toRadians(deg - 90.0).let { center + Offset((kotlin.math.cos(it) * r * k).toFloat(), (kotlin.math.sin(it) * r * k).toFloat()) }
        when (face) {
            TimerFace.RING -> { val t = 15.dp.toPx(); val o = Offset(center.x - r + t / 2, center.y - r + t / 2); val z = Size(2 * r - t, 2 * r - t); drawArc(colour.copy(alpha = 0.18f), 0f, 360f, false, o, z, style = Stroke(t)); if (part >= 0.999f) drawCircle(colour, r - t / 2, style = Stroke(t)) else if (part > 0f) drawArc(colour, -90f, -360f * part, false, o, z, style = Stroke(t, cap = StrokeCap.Round)) }
            TimerFace.DOTS -> { val n = 48; for (i in 0 until n) { val f = part * n - i; drawCircle(colour.copy(alpha = 0.16f + 0.84f * f.coerceIn(0f, 1f)), 7.dp.toPx(), at(-360f * i / n, 0.95f)) } }
            else -> { drawCircle(colour.copy(alpha = 0.10f), r * 0.86f); drawArc(colour.copy(alpha = 0.34f), -90f, -360f * part, true, center - Offset(r * 0.86f, r * 0.86f), Size(r * 1.72f, r * 1.72f)); for (i in 0 until 60) { val five = i % 5 == 0; drawLine(Color.White.copy(alpha = if (five) 0.8f else 0.3f), at(i * 6f, if (five) 0.91f else 0.945f), at(i * 6f, 1f), (if (five) 2 else 1).dp.toPx(), StrokeCap.Round) }
                drawLine(colour, at(-360f * part, 0.60f), at(-360f * part, 0.86f), 3.dp.toPx(), StrokeCap.Round) }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val size = if (big) (w.value / (time.length * 0.56f)).coerceAtMost(150f) else if (time.length > 5) 50f else 62f; val px = with(LocalDensity.current) { size.dp.toSp() }
        Text(time, fontSize = px, lineHeight = px, letterSpacing = 0.sp, maxLines = 1, softWrap = false, fontWeight = if (big) FontWeight.Medium else FontWeight.Normal, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")); under.forEach { Text(it, Modifier.padding(top = 4.dp), color = grey, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun TokenCard(s: FocusState, left: Int, now: Long, onStay: () -> Unit, onUse: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    val next = java.time.YearMonth.now().plusMonths(1).atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", LocalConfiguration.current.locales[0])); val ctx = LocalContext.current
    Text(if (left > 0) "Use an exit token?" else "No exit tokens left", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text((if (left > 0) "It ends ${s.mode?.name} now. You have $left of ${FocusEngine.TOKENS} for this month, and get new ones on $next." else "${s.mode?.name} stays on" + FocusEngine.endsAt(s, now)?.let { " until ${clockTime(ctx, it)}" }.orEmpty() + ". New tokens come on $next. Calls and alarms always work."), color = grey, textAlign = TextAlign.Center)
    PillButton("Stay focused", Modifier.fillMaxWidth(), primary = false, onClick = onStay); if (left > 0) DarkPill("Use token and end", Glyphs.Ticket, Color(0xFFB3261E), Color.White, onClick = onUse)
}

/** Open tasks, folded away until they are wanted. A tapped one becomes the goal of this focus. */
@Composable
private fun Tasks(g: Graph, s: FocusState, tasks: List<TaskEntity>) {
    var open by remember { mutableStateOf(false) }; val goal = s.session?.goal.orEmpty(); val turn by animateFloatAsState(if (open) 270f else 90f, label = "fold")
    fun goal(t: String, id: Long) { g.scope.launch { g.focus.change { x -> x.copy(session = x.session?.copy(goal = t, task = id)) } } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(card).animateContentSize()) {
        Row(Modifier.fillMaxWidth().pressable(if (open) "Hide tasks" else "Show tasks") { open = !open }.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Glyph(Glyphs.Check, null, size = 22.dp); Column(Modifier.weight(1f)) { Text("Tasks", fontSize = 17.sp); Text(goal.ifEmpty { if (tasks.isEmpty()) "Add what you want to get done" else "${tasks.size} to do" }, color = grey, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Glyph(Glyphs.Forward, null, Modifier.graphicsLayer { rotationZ = turn }, size = 18.dp, tint = grey)
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), Arrangement.spacedBy(4.dp)) {
            tasks.take(8).forEach { t -> val on = s.session?.task == t.id && goal.isNotEmpty()
                Row(verticalAlignment = Alignment.CenterVertically) { RoundButton(Glyphs.Check, "Mark ${t.title} as done", tint = grey) { g.scope.launch { g.tasks.done(t.id) }; if (on) goal("", 0) }; Text(t.title, Modifier.weight(1f).pressable(if (on) "Clear goal" else "Work on this") { if (on) goal("", 0) else goal(t.title, t.id) }.padding(vertical = 12.dp), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) } }
            InputRow("Add a task", false, null) { t -> g.scope.launch { g.tasks.add(t.trim().take(120), null, false) } }
        }
    }
}

/** The apps that can be opened now, the most used first, with the time that is left where an app has a daily limit. */
@Composable
private fun FocusApps(g: Graph, act: MainActivity, s: FocusState) {
    val m = g.home.collectAsStateWithLifecycle().value ?: return; val resumes = com.uxlancher.launcher.settings.rememberResumes(); val used by produceState<ScreenToday?>(null, resumes, s.rules) { value = if (s.rules.any { it.value.minutes > 0 }) g.screenTime.today() else null }
    val apps = remember(m) { m.visible.filter { it.key.pkg !in g.enforcer.alwaysShown && it.key.pkg != act.packageName }.sortedByDescending { m.usage[it.key.toString()] ?: 0 }.take(3) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (s.mode == null) "Apps" else "Focus apps", Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.SemiBold); RoundButton(Glyphs.Settings, "Focus settings", tint = grey) { act.settings("focus") } }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        apps.forEach { a -> var at by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }; val limit = s.rules[a.key.pkg]?.minutes ?: 0
            Column(Modifier.width(78.dp).pressable("Open ${m.label(a)}") { act.launch(a, at) }, horizontalAlignment = Alignment.CenterHorizontally) { com.uxlancher.launcher.widgets.AppIcon(a, 60.dp, Modifier.onGloballyPositioned { at = it.boundsInRoot() }); Text(if (limit > 0 && used != null) "${(limit - (used!!.byApp[a.key.pkg] ?: 0) / 60_000).coerceAtLeast(0)} min left" else m.label(a), Modifier.padding(top = 6.dp), color = grey, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        Column(Modifier.width(78.dp).pressable("All focus apps", onClick = act::openDrawer), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(60.dp).clip(RoundedCornerShape(19.dp)).background(Color(0xFF34363D)), Alignment.Center) { Glyph(Glyphs.Apps, null, size = 28.dp) }; Text("All", Modifier.padding(top = 6.dp), color = grey, style = MaterialTheme.typography.labelMedium) }
    }
}

/** What was written during sleep, newest first. Removing one takes a second tap. */
@Composable
private fun NightNotes(all: List<NightNote>, onDelete: (NightNote) -> Unit) {
    if (all.isEmpty()) return; val ux = LocalUx.current; val ctx = LocalContext.current; var more by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf<Long?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Night notes", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        all.reversed().take(if (more) all.size else 3).forEach { n -> key(n.at) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ux.drawerField.copy(alpha = 0.85f)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 12.dp)) { Text("${DateFormat.getMediumDateFormat(ctx).format(Date(n.at))}, ${clockTime(ctx, n.at)}", color = ux.inkSoft, style = MaterialTheme.typography.labelMedium); Text(n.text) }
                if (sure == n.at) PillButton("Delete") { sure = null; onDelete(n) } else RoundButton(Glyphs.Trash, "Delete this note") { sure = n.at }
            } } }
        if (all.size > 3) Chip(if (more) "Show fewer" else "Show all ${all.size}") { more = !more }
    }
}

@Composable
private fun Modes(s: FocusState, onPick: (FocusMode) -> Unit, onEdit: (FocusMode) -> Unit, onAdd: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val ctx = LocalContext.current; val all: List<FocusMode?> = s.modes + null
    all.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { m -> val w = Modifier.weight(1f); if (m == null) GlassTile(Glyphs.Plus, "New", "Focus", false, w, onClick = onAdd) else { val on = s.session?.mode == m.id
            GlassTile(Glyphs.mode(m.icon), m.name, if (on) s.session?.endsAt?.let { "Until ${DateFormat.getTimeFormat(ctx).format(Date(it))}" } ?: "On" else m.timer?.let { "${it.work} × ${it.rounds}" } ?: if (m.minutes > 0) FocusStats.duration(m.minutes) else if (m.schedule.on) "Scheduled" else if (m.strict) "Set a time" else "No end", on, w, modeColour(m.colour).first, modeColour(m.colour).first, { onEdit(m) }) { onPick(m) } } }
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

/** Saved on this phone shortly after the last key. */
@Composable
private fun Note(title: String, hint: String, saved: String, onSave: (String) -> Unit) {
    val ux = LocalUx.current; var text by remember { mutableStateOf(saved) }; var written by remember { mutableStateOf(saved) }; val save by rememberUpdatedState(onSave)
    // The assistant may add a line while this is open.
    LaunchedEffect(saved) { if (text == written) text = saved; written = saved }
    LaunchedEffect(text) { if (text != written) { delay(600); written = text; save(text) } }
    DisposableEffect(Unit) { onDispose { if (text != written) save(text) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        BasicTextField(text, { text = it.take(20_000) }, Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ux.drawerField.copy(alpha = 0.85f)).heightIn(min = 88.dp, max = 220.dp).padding(16.dp).semantics { contentDescription = title }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = SolidColor(ux.accent),
            decorationBox = { f -> Box { if (text.isEmpty()) Text(hint, color = ux.inkSoft); f() } })
    }
}

const val EXIT_PHRASE = "I choose to stop now"

/** What stands between a locked focus and its end. */
@Composable
fun ExitChallenge(lock: ExitLock, s: FocusState, onScreenLock: (() -> Unit) -> Unit, onPass: () -> Unit, onStay: () -> Unit) {
    val ux = LocalUx.current; var left by remember { mutableIntStateOf(30) }; var typed by remember { mutableStateOf("") }
    if (lock == ExitLock.WAIT) LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text("End ${s.mode?.name ?: "this focus"} early?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        when (lock) {
            ExitLock.WAIT, ExitLock.NONE -> if (left > 0 && lock == ExitLock.WAIT) GlassRing({ 1f - left / 30f }, modeColour(s.mode?.colour ?: 0), Modifier.size(96.dp), 9.dp) { Text("$left", style = MaterialTheme.typography.headlineSmall) }
            ExitLock.PHRASE -> { Text("Type “$EXIT_PHRASE”.", color = ux.inkSoft)
                BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ux.drawerField.copy(alpha = 0.85f)).padding(16.dp).semantics { contentDescription = "Sentence" }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ux.ink), cursorBrush = SolidColor(ux.accent)) }
            ExitLock.SCREEN_LOCK -> Text("Confirm with your fingerprint, face or PIN.", color = ux.inkSoft)
            ExitLock.UNTIL_END -> Unit // Ends with a token only.
        }
        PillButton("Stay focused", Modifier.fillMaxWidth(), onClick = onStay)
        if (lock != ExitLock.UNTIL_END) PillButton("End focus", Modifier.fillMaxWidth(), primary = false, enabled = when (lock) { ExitLock.WAIT -> left == 0; ExitLock.PHRASE -> typed.trim().equals(EXIT_PHRASE, true); else -> true }) { if (lock == ExitLock.SCREEN_LOCK) onScreenLock(onPass) else onPass() }
    }
}
