package com.uxlancher.launcher.settings

import android.app.Activity
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.widgets.AppIcon
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private fun time(m: Int) = LocalTime.of(m / 60, m % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
private fun day(d: Int, s: TextStyle = TextStyle.SHORT) = DayOfWeek.of(d).getDisplayName(s, Locale.getDefault())
private fun FocusSchedule.words() = if (!on || days.isEmpty()) "Off" else (when (days) { (1..7).toSet() -> "Every day"; (1..5).toSet() -> "Weekdays"; setOf(6, 7) -> "Weekends"; else -> days.sorted().joinToString { day(it) } }) + ", ${time(start)} to ${time(end)}"
private fun SettingsDeps.edit(id: String, f: (FocusMode) -> FocusMode) { scope.launch { focus.mode(id, f) } }

@Composable private fun Locked(s: FocusState) { if (s.guarded) Note("${s.mode?.name} is locked and running. You can change focus modes and limits when it is over.") }

@Composable
internal fun FocusPage(d: SettingsDeps, go: (String) -> Unit, back: () -> Unit) = Page("Focus", back) {
    val s = d.focus.state.collectAsState().value ?: return@Page; val n = rememberResumes(); var k by remember { mutableIntStateOf(0) }; val ctx = LocalContext.current; val ask = rememberAsk { k++ }
    Note("Each focus can have its own wallpaper, apps, pages, lock and timer. Start one on the Focus page, left of your first page. A gesture, quick settings and the assistant take you there too.")
    Locked(s)
    Group("Focus modes") {
        s.modes.forEach { m -> NavRow(m.name, listOf(if (m.sleep) "Only the phone" else m.filter.title, if (m.schedule.on) m.schedule.words() else null).filterNotNull().joinToString(" · "), Glyphs.mode(m.icon), trailing = { Box(Modifier.size(14.dp).clip(CircleShape).background(modeColour(m.colour).first)) }) { go("mode:${m.id}") } }
        NavRow("New focus", "Start with an empty one", Glyphs.Plus, enabled = !s.guarded) { val id = "f" + System.currentTimeMillis().toString(36); d.scope.launch { d.focus.change { it.copy(modes = it.modes + FocusMode(id, "My focus", colour = it.modes.size)) }; go("mode:$id") } }
    }
    Group("Look of the running time") { ChoiceRow("Timer", TimerFace.entries, s.face, { it.title }) { v -> d.scope.launch { d.focus.change { it.copy(face = v) } } } }
    Group("Focus timer") {
        val p = s.plan; fun set(x: TimerPlan) { d.scope.launch { d.focus.change { it.copy(plan = x) } } }
        SliderRow("Focus", p.work.toFloat(), 5f..120f, 22, { "${it.roundToInt()} min" }) { set(p.copy(work = it.roundToInt())) }; SliderRow("Break", p.rest.toFloat(), 1f..30f, 28, { "${it.roundToInt()} min" }) { set(p.copy(rest = it.roundToInt())) }; SliderRow("Rounds", p.rounds.toFloat(), 1f..8f, 6, { "${it.roundToInt()}" }) { set(p.copy(rounds = it.roundToInt())) }
    }
    Group("Restrictions") { NavRow("App limits and locks", "Daily time, a pause before opening, screen lock", Glyphs.Hourglass) { go("limits") } }
    Group("Your focus time") {
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        val week = remember(s.history) { FocusStats.week(s.history, LocalDate.now()) }
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(10.dp)) { Text(if (week.all { it.second == 0 }) "Nothing yet this week." else "${FocusStats.duration(week.sumOf { it.second })} in the last seven days"); CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { DayBars(week.map { (x, m) -> x.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) to m }, MaterialTheme.colorScheme.primary, describe = FocusStats::duration) } }
        if (s.history.isNotEmpty()) NavRow("Clear history", null, Glyphs.Trash, trailing = {}) { d.scope.launch { d.focus.change { it.copy(history = emptyList()) } } }
    }
    Group("Permissions") { for (a in Accesses.focus + d.extraAccess.filter { it.id == "service" }) { val ok = remember(n, k) { a.granted(ctx) }; NavRow(a.title, if (ok) "On" else a.why, a.icon) { ask(a) } } }
}

@Composable
internal fun ModePage(d: SettingsDeps, id: String, go: (String) -> Unit, back: () -> Unit) = Page("Edit focus", back) {
    val s = d.focus.state.collectAsState().value ?: return@Page; val m = s.modes.firstOrNull { it.id == id } ?: return@Page; val ctx = LocalContext.current; val ask = rememberAsk(); var sure by remember { mutableStateOf(false) }
    if (s.guarded) { Locked(s); return@Page }
    var name by remember(id) { mutableStateOf(m.name) }; val apps by d.apps.apps.collectAsState()
    OutlinedTextField(name, { name = it.take(24); if (name.isNotBlank()) d.edit(id) { x -> x.copy(name = name) } }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(20.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Glyphs.forModes.forEach { g -> val on = g.name == m.icon
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (on) modeColour(m.colour).first else MaterialTheme.colorScheme.surfaceContainer).selectable(on, role = Role.RadioButton) { d.edit(id) { it.copy(icon = g.name) } }.semantics { contentDescription = "Picture: ${g.name}" }, Alignment.Center) { Glyph(g, null, tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface) } } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { ModeColours.forEachIndexed { i, c -> val on = Math.floorMod(m.colour, ModeColours.size) == i
        Box(Modifier.size(48.dp).selectable(on, role = Role.RadioButton) { d.edit(id) { it.copy(colour = i) } }.semantics { contentDescription = "Colour ${i + 1}" }.border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape).padding(7.dp).clip(CircleShape).background(c.first)) } }
    if (!m.sleep) Group("Wallpaper") { ModeWallpaper(d, m) }
    if (m.sleep) Note("While Sleep is on there is only a black screen with the time, a note and the phone. No other app can be opened, and Home stays closed. Alarms still ring. What you write is kept in the launcher only and is on the Focus page afterwards.") else {
    Group("Apps") {
        ChoiceRow("Show", listOf(AppFilter.ALL, AppFilter.ONLY), m.filter, { it.title }) { v -> d.edit(id) { it.copy(filter = v) } }
        if (m.filter != AppFilter.ALL) { val n = apps.orEmpty().count { !d.canRestrict(it.key.pkg) || m.allows(it.key.toString(), it.category) }; NavRow("Choose apps", "$n of ${apps.orEmpty().size} are shown. Phone, clock and settings always are.", Glyphs.Apps) { go("modeapps:$id") } }
        SwitchRow("Strict", "Apps you have not added stay hidden, and close at once however they are opened, until the time is up. Ending it early takes one of three exit tokens a month.", m.strict) { v -> d.edit(id) { it.copy(strict = v) } }
        if (!m.strict) SwitchRow("Allow everything during breaks", "Hidden apps come back between the rounds of the timer.", m.openOnBreak, m.filter != AppFilter.ALL) { v -> d.edit(id) { it.copy(openOnBreak = v) } }
    }
    if (m.filter != AppFilter.ALL) Note(if (d.full) "Apps that are not shown also do not open from search or the assistant. With the gestures and limits service on, they are closed when opened from elsewhere too, for example from the Play Store." else "Apps that are not shown also do not open from search or the assistant. Android lets this version hold back only what is opened from Home, not from a notification or another app.")
    Group("Home Screen") {
        SwitchRow("Own pages and dock", if (m.ownHome) "Arrange them while this focus is on. Your usual pages stay as they are." else "Your usual pages, without the hidden apps.", m.ownHome) { v -> d.edit(id) { it.copy(ownHome = v) } }
        SwitchRow("Lock layout", if (!m.ownHome && m.filter != AppFilter.ALL) "Always on while hidden apps leave gaps on your usual pages." else "Icons cannot be moved while it is on.", m.lockLayout || !m.ownHome && m.filter != AppFilter.ALL, m.ownHome || m.filter == AppFilter.ALL) { v -> d.edit(id) { it.copy(lockLayout = v) } }
        SwitchRow("Hide notification dots", null, m.hideDots) { v -> d.edit(id) { it.copy(hideDots = v) } }
    }
    }
    Group("Length") {
        if (!m.sleep) SwitchRow("Work in rounds", m.timer?.let { "${it.rounds} × ${it.work} min with ${it.rest} min breaks. It ends after the last one." } ?: "Starts a focus timer with it.", m.timer != null) { v -> d.edit(id) { it.copy(timer = if (v) s.plan else null) } }
        val t = m.timer
        if (t != null) { SliderRow("Focus", t.work.toFloat(), 5f..120f, 22, { "${it.roundToInt()} min" }) { v -> d.edit(id) { it.copy(timer = t.copy(work = v.roundToInt())) } }; SliderRow("Break", t.rest.toFloat(), 1f..30f, 28, { "${it.roundToInt()} min" }) { v -> d.edit(id) { it.copy(timer = t.copy(rest = v.roundToInt())) } }; SliderRow("Rounds", t.rounds.toFloat(), 1f..8f, 6, { "${it.roundToInt()}" }) { v -> d.edit(id) { it.copy(timer = t.copy(rounds = v.roundToInt())) } } }
        else ChoiceRow("Ends after", if (m.sleep) (1..8).map { it * 60 } else listOf(0, 15, 30, 45, 60, 90, 120, 180, 240, 360, 480), m.minutes, { if (it != 0) FocusStats.duration(it) else if (m.strict) "Ask each time" else "Until I end it" }) { v -> d.edit(id) { it.copy(minutes = v) } }
        if (!m.sleep) SwitchRow("Count as focus time", null, m.counts) { v -> d.edit(id) { it.copy(counts = v) } }
    }
    Group("Lock and silence") {
        if (!m.strict) ChoiceRow("To end it early", ExitLock.entries, m.exit, { it.title }, m.exit.text) { v -> if (v == ExitLock.SCREEN_LOCK) d.confirm(ctx as Activity) { d.edit(id) { it.copy(exit = v) } } else d.edit(id) { it.copy(exit = v) } }
        ChoiceRow("Do Not Disturb", Silence.entries, m.silence, { it.title }, if (m.silence != Silence.OFF && !Accesses.silence.granted(ctx)) "Needs permission. Tap Permissions below." else null) { v -> d.edit(id) { it.copy(silence = v) }; if (v != Silence.OFF && !Accesses.silence.granted(ctx)) ask(Accesses.silence) }
    }
    Group("Schedule") {
        val x = m.schedule; fun plan(v: FocusSchedule) { d.scope.launch { d.focus.plan(id, v) } }; fun pick(at: Int, f: (Int) -> FocusSchedule) = TimePickerDialog(ctx, { _, h, min -> plan(f(h * 60 + min)) }, at / 60, at % 60, DateFormat.is24HourFormat(ctx)).show()
        SwitchRow("Start by itself", x.words() + ". At most 8 hours.", x.on) { v -> plan(x.copy(on = v)) }
        if (x.on) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.SpaceBetween) { (1..7).forEach { n -> val on = n in x.days
                Box(Modifier.size(42.dp).toggleable(on, role = Role.Checkbox) { v -> plan(x.copy(days = if (v) x.days + n else x.days - n)) }.semantics { contentDescription = day(n, TextStyle.FULL) }.clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) { Text(day(n, TextStyle.NARROW), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) } } }
            NavRow("From", time(x.start), Glyphs.Clock) { pick(x.start) { x.copy(start = it) } }; NavRow("To", time(x.end) + if (x.end <= x.start) ", the next day" else "", Glyphs.Clock) { pick(x.end) { x.copy(end = it) } }
        }
    }
    NavRow("Permissions", null, Glyphs.Lock) { go("permissions") }
    if (!m.sleep) Actions { PillButton("Delete this focus", icon = Glyphs.Trash, primary = false) { sure = true } }
    if (sure) AlertDialog({ sure = false }, { TextButton({ sure = false; d.deleteMode(id); back() }) { Text("Delete") } }, dismissButton = { TextButton({ sure = false }) { Text("Cancel") } }, title = { Text("Delete ${m.name}?") }, text = { Text("Its own pages and wallpaper photo go with it. Your apps and your usual Home Screen stay.") })
}

@Composable
private fun ModeWallpaper(d: SettingsDeps, m: FocusMode) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var version by remember { mutableIntStateOf(0) }; var failed by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) scope.launch { failed = !WallpaperFiles.import(ctx, u, m.photo); if (!failed) { version++; d.wallpaperChanged(); d.edit(m.id) { it.copy(wallpaper = m.photo) } } } }
    val photo = remember(version) { WallpaperFiles.exists(ctx, m.photo) }
    val options = listOf<Pair<String?, String>>(null to "As usual") + (if (photo) listOf(m.photo to "Your photo") else emptyList()) + Preset.entries.map { it.id to it.title } + ("system" to "Android")
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(14.dp), Arrangement.spacedBy(10.dp)) { options.forEach { (w, title) -> val on = m.wallpaper == w
        Column(Modifier.width(74.dp).selectable(on, role = Role.RadioButton) { d.edit(m.id) { it.copy(wallpaper = w) } }.semantics { contentDescription = title }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(74.dp, 116.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(18.dp)), Alignment.Center) { if (w == null || w == "system") Glyph(if (w == null) Glyphs.Pages else Glyphs.Image, null) else WallpaperView(w, version = version, depth = false) }
            Text(title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        } } }
    Actions { PillButton("Choose photo", icon = Glyphs.Image, primary = false) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
    if (failed) Note("This photo could not be opened.")
}

@Composable
internal fun ModeAppsPage(d: SettingsDeps, id: String, back: () -> Unit) = Page("Choose apps", back, false) {
    val s = d.focus.state.collectAsState().value ?: return@Page; val m = s.modes.firstOrNull { it.id == id } ?: return@Page; if (s.guarded) { Locked(s); return@Page }
    val prefs by d.appDao.prefs().collectAsState(emptyList()); val cats = remember(prefs) { prefs.associate { p -> p.app to AppCategory.entries.firstOrNull { it.name == p.category } } }; val all by d.apps.apps.collectAsState()
    fun cat(a: AppInfo) = cats[a.key.toString()] ?: a.category
    Note("Switched on apps are part of this focus. Everything else is hidden. A category also covers apps you install later.")
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { AppCategory.entries.forEach { c -> FilterChip(c in m.categories, { val inside = all.orEmpty().filter { cat(it) == c }.map { it.key.toString() }.toSet(); d.edit(id) { it.copy(categories = if (c in it.categories) it.categories - c else it.categories + c, apps = it.apps - inside) } }, { Text(c.title) }) } }
    AppRows(d) { a, p -> val k = a.key.toString(); Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(a, 40.dp); Box(Modifier.weight(1f)) { val free = !d.canRestrict(a.key.pkg); SwitchRow(p?.label ?: a.label, if (free) "Always available" else cat(a).title, if (free) true else m.chosen(k, cat(a)), !free) { d.edit(id) { it.copy(apps = if (k in it.apps) it.apps - k else it.apps + k) } } } } }
}

@Composable
internal fun LimitsPage(d: SettingsDeps, go: (String) -> Unit, back: () -> Unit) = Page("App limits and locks", back, false) {
    val s = d.focus.state.collectAsState().value ?: return@Page; val n = rememberResumes(); var k by remember { mutableIntStateOf(0) }; val ask = rememberAsk { k++ }
    val today by produceState<ScreenToday?>(null, n, k) { value = d.screenTime.today() }
    Locked(s)
    if (today == null) Group { NavRow(Accesses.usage.title, Accesses.usage.why, Accesses.usage.icon) { ask(Accesses.usage) } } else Note("${FocusStats.duration((today!!.totalMs / 60_000).toInt())} on screen today.")
    AppRows(d, first = { a -> -(today?.byApp?.get(a.key.pkg) ?: 0) - if (a.key.pkg in s.rules) 1L shl 40 else 0 }) { a, p -> if (d.canRestrict(a.key.pkg)) { val r = s.rules[a.key.pkg]; val used = ((today?.byApp?.get(a.key.pkg) ?: 0) / 60_000).toInt()
        Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(a, 40.dp); Box(Modifier.weight(1f)) { NavRow(p?.label ?: a.label, listOfNotNull(if (used > 0) "$used min today" else null, r?.minutes?.takeIf { it > 0 }?.let { "limit ${FocusStats.duration(it)}" }, if (r?.pause == true) "pause first" else null, if (r?.lock == true) "locked" else null).joinToString(" · ").ifEmpty { null }) { go("limit:${a.key.pkg}") } } } } }
}

@Composable
internal fun LimitPage(d: SettingsDeps, pkg: String, back: () -> Unit) = Page(d.apps.apps.collectAsState().value?.firstOrNull { it.key.pkg == pkg }?.label ?: "App", back) {
    val s = d.focus.state.collectAsState().value ?: return@Page; val r = s.rules[pkg] ?: AppRule(); val ctx = LocalContext.current; val n = rememberResumes(); var k by remember { mutableIntStateOf(0) }; val ask = rememberAsk { k++ }
    val today by produceState<ScreenToday?>(null, n, k) { value = d.screenTime.today() }; fun set(x: AppRule) { d.scope.launch { d.focus.rule(pkg, x) } }
    if (s.guarded) { Locked(s); return@Page }
    if (!d.canRestrict(pkg)) { Note("This app is needed for calls, alarms, typing or settings, so it can always be opened."); return@Page }
    val used = ((today?.byApp?.get(pkg) ?: 0) / 60_000).toInt(); val over = r.strict && r.minutes in 1..used
    Group("Daily limit") {
        val steps = listOf(0, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240)
        if (over) NavRow("Limit", "${FocusStats.duration(r.minutes)}, reached today. Strict limits can be changed tomorrow.", enabled = false) {} else {
            ChoiceRow("Limit", steps, r.minutes, { if (it == 0) "No limit" else FocusStats.duration(it) }, if (today != null) "$used min used today" else null) { v -> set(r.copy(minutes = v)); if (v > 0 && !d.screenTime.allowed()) ask(Accesses.usage) }
            SwitchRow("Strict", "No extra time once it is reached.", r.strict, r.minutes > 0) { set(r.copy(strict = it)) } }
    }
    if (r.minutes > 0 && today == null) Group { NavRow(Accesses.usage.title, "Without it Android does not say how long an app was used, and the limit cannot work.", Accesses.usage.icon) { ask(Accesses.usage) } }
    Group("Before it opens") {
        SwitchRow("Pause first", "Eight quiet seconds to decide whether you really want it.", r.pause) { set(r.copy(pause = it)) }
        SwitchRow("Ask for screen lock", "Fingerprint, face or PIN.", r.lock) { v -> d.confirm(ctx as Activity) { set(r.copy(lock = v)) } }
    }
    Note(if (d.full) "These rules hold for every way of opening the app from Home. Turn on the gestures and limits service, under Permissions, to also cover notifications, other apps and Recents. This is a help for you, not protection against someone who knows your phone." else "These rules hold for every way of opening the app from Home. Android does not let this version close an app that was opened from a notification or another app; you get a notification when its time is up. This is a help for you, not protection against someone who knows your phone.")
}
