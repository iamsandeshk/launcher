package com.uxlancher.launcher.layouts

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uxlancher.launcher.ai.DeviceContext
import com.uxlancher.launcher.ai.Event
import com.uxlancher.launcher.ai.FlowCard
import com.uxlancher.launcher.core.FocusState
import com.uxlancher.launcher.core.LauncherSettings
import com.uxlancher.launcher.core.Sky
import com.uxlancher.launcher.core.TaskEntity
import com.uxlancher.launcher.core.Weather
import com.uxlancher.launcher.design.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.cos
import kotlin.math.sin

data class SmartModel(
    val now: LocalDateTime, val use24h: Boolean, val weather: Weather?, val events: List<Event>, val calendarAllowed: Boolean, val flow: FlowCard?,
    val device: DeviceContext, val openTasks: Int, val settings: LauncherSettings, val hasLocation: Boolean, val listening: Boolean = false, val focus: FocusState? = null, val nextAlarm: Long? = null,
)

interface SmartActions {
    fun clock(); fun weather(); fun event(e: Event); fun directions(place: String); fun connectCalendar()
    fun openCalendar(); fun openTasks(); fun addNew(); fun assistant(); fun voice()
    fun flowNext(c: FlowCard); fun taskDone(t: TaskEntity); fun taskLater(t: TaskEntity); fun taskSkip(t: TaskEntity)
    fun focus(); fun focusPause(on: Boolean)
}

/** What the swipeable card area shows, most useful first. Pure, so the order can be tested. */
sealed interface SmartCard {
    val header: String
    data class Flow(val card: FlowCard) : SmartCard { override val header get() = when (card) { is FlowCard.Greeting -> "Today"; is FlowCard.WeatherStep -> "Weather"; is FlowCard.Agenda -> "Your day"; is FlowCard.Task -> "Next task"; is FlowCard.Evening -> "Evening review" } }
    data object Focus : SmartCard { override val header get() = "In focus" }
    data class Upcoming(val event: Event) : SmartCard { override val header get() = if (Trips.isTrip(event)) "Incoming trip" else "Upcoming" }
    data class Headphones(val name: String) : SmartCard { override val header get() = "Connected" }
    data class Charging(val percent: Int) : SmartCard { override val header get() = "Charging" }
    data object Connect : SmartCard { override val header get() = "Your day" }
    data class Free(val day: LocalDate) : SmartCard { override val header get() = "Your day" }
}

/** Recognises journeys from the words in a calendar entry. Nothing leaves the phone. */
object Trips {
    private val words = Regex("\\b(flight|fly|flying|boarding|airport|train to|trip to|travel to)\\b", RegexOption.IGNORE_CASE)
    private val places = Regex("\\bgate [a-z]?\\d+|\\bterminal\\b", RegexOption.IGNORE_CASE)
    fun isTrip(e: Event) = words.containsMatchIn(e.title) || places.containsMatchIn(e.location)
}

object SmartCards {
    fun build(m: SmartModel, zone: ZoneId = ZoneId.systemDefault()): List<SmartCard> = buildList {
        val quiet = m.settings.isQuiet(m.now.hour)
        m.flow?.let { add(SmartCard.Flow(it)) }
        val ms = m.now.atZone(zone).toInstant().toEpochMilli()
        // Something that starts within two hours goes before everything else.
        val next = m.events.filter { it.end > ms }
        next.filter { !it.allDay }.take(3).ifEmpty { next.take(1) }.forEach { add(if (it.start - ms < 2 * 3600_000) 0 else size, SmartCard.Upcoming(it)) }
        if (m.settings.contextCards && !quiet) { m.device.headphones?.let { add(SmartCard.Headphones(it)) }; if (m.device.charging) add(SmartCard.Charging(m.device.battery)) }
        if (none { it is SmartCard.Upcoming || it is SmartCard.Flow }) add(0, if (m.calendarAllowed) SmartCard.Free(m.now.toLocalDate()) else SmartCard.Connect)
        if (m.focus?.let { it.mode != null || it.timer != null } == true) add(0, SmartCard.Focus)
    }.distinct()

    fun inMinutes(start: Long, now: Long): String { val m = ((start - now + 59_999) / 60_000).toInt(); return when { m <= 0 -> "now"; m < 60 -> "in $m min"; m < 24 * 60 -> "in ${m / 60} h" + (m % 60).let { if (it == 0 || m >= 600) "" else " $it min" }; else -> "in ${(m + 720) / 1440} d" } }
}

fun formatTime(t: LocalTime, h24: Boolean): String = t.format(DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm a"))
private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()

@Composable
fun SmartHome(m: SmartModel, a: SmartActions, light: Boolean, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxSize()) {
    val ux = LocalUx.current; val ink = if (light) Color.White else ux.ink; val soft = if (light) Color(0xFFE3E6EE) else ux.inkSoft
    val tight = maxHeight < 560.dp
    val scroll = rememberScrollState()
    val cards = remember(m) { SmartCards.build(m) }
    val full = maxHeight
    Column(Modifier.fillMaxSize().then(if (scroll.maxValue > 0) Modifier.verticalScroll(scroll) else Modifier.verticalScroll(scroll, enabled = false)).heightIn(min = full).padding(horizontal = 24.dp), Arrangement.SpaceBetween) {
        Column {
            Spacer(Modifier.height(if (tight) 6.dp else 16.dp))
            HeroCard(m, tight, a::clock, a::weather)
            if (m.settings.isQuiet(m.now.hour)) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Glyph(Glyphs.Moon, null, size = 15.dp, tint = soft); Text("Quiet hours until ${formatTime(LocalTime.of(m.settings.quietEnd, 0), m.use24h)}", color = soft, style = MaterialTheme.typography.labelLarge) }
        }
        Column(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
            val pager = rememberPagerState { cards.size }; val started = m.focus?.let { it.session?.startedAt ?: it.timer?.startedAt }
            // A focus that just started is what matters now.
            LaunchedEffect(started) { if (started != null) pager.scrollToPage(0) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(cards.getOrNull(pager.currentPage)?.header.orEmpty(), Modifier.semantics { heading() }, color = soft, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                PageDots(pager, cards.size, light)
            }
            HorizontalPager(pager, pageSpacing = 14.dp, verticalAlignment = Alignment.CenterVertically, beyondViewportPageCount = 1, key = { cards[it].let { c -> (c as? SmartCard.Upcoming)?.event?.let { e -> "e${e.id}/${e.start}" } ?: c::class.java.name } }) { SmartCardView(cards[it], m, a) }
            RouteCapsule(m, a)
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                RingChip(if (m.openTasks > 0) "Tasks  ${m.openTasks}" else "Tasks", ux.tagPurple, ink, a::openTasks); RingChip("Calendar", ux.tagBlue, ink, a::openCalendar)
                Spacer(Modifier.weight(1f))
                Box(Modifier.heightIn(min = 48.dp).pressable("Add task", onClick = a::addNew), Alignment.Center) { Box(Modifier.width(50.dp).height(38.dp).border(1.5.dp, ink.copy(alpha = 0.5f), CircleShape), Alignment.Center) { Glyph(Glyphs.Plus, "Add task", size = 18.dp, tint = ink) } }
            }
            AssistantPill(m.listening, a, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** Time, date and weather on one piece of glass, with the way of the sun through the day and what is worth knowing next. */
@Composable
fun HeroCard(m: SmartModel, small: Boolean, onClock: () -> Unit, onWeather: () -> Unit) = GlassCard(Modifier.fillMaxWidth(), 36.dp) {
    val ux = LocalUx.current; val now = m.now; val w = m.weather; val f = m.settings.fahrenheit
    val h = if (m.use24h) "%02d".format(now.hour) else ((now.hour + 11) % 12 + 1).toString(); val min = "%02d".format(now.minute)
    Column(Modifier.touchGlow().padding(horizontal = 20.dp, vertical = if (small) 12.dp else 18.dp), Arrangement.spacedBy(if (small) 8.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).pressable("Open clock", onClick = onClock).clearAndSetSemantics { contentDescription = "${formatTime(now.toLocalTime(), m.use24h)}, ${now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))}"; role = androidx.compose.ui.semantics.Role.Button; onClick("Open clock") { onClock(); true } }) {
                val size = if (small) 48.sp else 64.sp
                Text(buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(h) }; withStyle(SpanStyle(fontWeight = FontWeight.Light, color = ux.accent)) { append(":") }; withStyle(SpanStyle(fontWeight = FontWeight.Light)) { append(min) } }, fontSize = size, lineHeight = size, letterSpacing = (-2).sp, maxLines = 1, softWrap = false)
                Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val desc = if (w == null) (if (m.hasLocation) "Weather, waiting" else "Add your city for the weather") else "${w.sky.label}, ${w.temp(f)} degrees, feels like ${w.temp(f, w.feelsC)}, high ${w.temp(f, w.highC)}, low ${w.temp(f, w.lowC)}" + if (w.place.isBlank()) "" else ", ${w.place}"
            Column(Modifier.widthIn(min = 104.dp, max = 128.dp).pressable("Weather details", onClick = onWeather).clearAndSetSemantics { contentDescription = desc; role = androidx.compose.ui.semantics.Role.Button; onClick("Weather details") { onWeather(); true } }, horizontalAlignment = Alignment.CenterHorizontally) {
                SkyArt(w?.sky ?: Sky.CLOUDY, w?.isDay ?: (now.hour in 6..19), Modifier.size(if (small) 72.dp else 92.dp, if (small) 52.dp else 66.dp))
                if (w != null) { Text("${w.temp(f)}°", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp); Text(w.place.ifBlank { w.sky.label }, color = ux.inkSoft, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                else if (m.hasLocation) Text("Waiting for weather", color = ux.inkSoft, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                else Row(Modifier.padding(top = 4.dp).clip(CircleShape).background(ux.pill).padding(horizontal = 11.dp, vertical = 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Glyph(Glyphs.Pin, null, size = 12.dp, tint = ux.onPill); Text("Add city", color = ux.onPill, style = MaterialTheme.typography.labelMedium) }
            }
        }
        DayLine(now, Modifier.fillMaxWidth().height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (w != null) { Fact(Glyphs.Sun, "${w.temp(f, w.highC)}° / ${w.temp(f, w.lowC)}°", "High and low"); if (w.rainChance > 0) Fact(Glyphs.Cloud, "${w.rainChance}%", "Chance of rain") }
            m.nextAlarm?.let { Fact(Glyphs.Alarm, formatTime(it.local().toLocalTime(), m.use24h), "Next alarm") }
            Fact(Glyphs.Bolt, "${m.device.battery}%" + if (m.device.charging) " charging" else "", "Battery")
            if (m.weather == null || m.nextAlarm == null) Fact(Glyphs.Calendar, "Week ${now.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())}", "Calendar week")
        }
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, label: String) = Row(Modifier.clearAndSetSemantics { contentDescription = "$label: $text" }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Glyph(icon, null, size = 14.dp, tint = LocalUx.current.inkSoft); Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}

/** Midnight to midnight, with night at both ends and a sun or moon where the day is now. */
@Composable
private fun DayLine(now: LocalDateTime, modifier: Modifier) {
    val at by animateFloatAsState((now.hour * 60 + now.minute) / 1440f, Springs.pick(Springs.gentle()), label = "day"); val day = now.hour in 6..19; val ux = LocalUx.current
    Canvas(modifier.clearAndSetSemantics { }) {
        val y = size.height / 2; val r = size.height / 2; val from = r; val to = size.width - r; val x = from + (to - from) * at; val t = 4.dp.toPx()
        val sky = Brush.horizontalGradient(0f to Color(0xFF5B6BD6), 0.25f to Color(0xFFFF9E7A), 0.5f to Color(0xFFFFC94D), 0.78f to Color(0xFFFF8FA8), 1f to Color(0xFF5B6BD6), startX = from, endX = to)
        drawLine(ux.ink.copy(alpha = 0.12f), Offset(from, y), Offset(to, y), t, StrokeCap.Round); drawLine(sky, Offset(from, y), Offset(x, y), t, StrokeCap.Round)
        val c = Offset(x, y); drawCircle(Color.White, r, c); drawCircle(if (day) Color(0xFFFFB52E) else Color(0xFF5B6BD6), r * 0.68f, c)
        if (!day) drawCircle(Color.White, r * 0.55f, c + Offset(r * 0.34f, -r * 0.2f))
    }
}

/** Original vector weather art: soft shaded puffs with whatever is falling out of them. */
@Composable
fun SkyArt(sky: Sky, day: Boolean, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    fun disc(c: Offset, r: Float, top: Color, bottom: Color) = drawCircle(Brush.verticalGradient(listOf(top, bottom), c.y - r, c.y + r), r, c)
    val clear = sky == Sky.CLEAR
    if (clear || sky == Sky.CLOUDY || sky == Sky.RAIN) {
        val c = if (clear) Offset(w * 0.5f, h * 0.46f) else Offset(w * 0.66f, h * 0.30f); val r = h * if (clear) 0.38f else 0.26f
        if (day) { drawCircle(Brush.radialGradient(listOf(Color(0x66FFD36B), Color.Transparent), c, r * 1.8f), r * 1.8f, c); disc(c, r, Color(0xFFFFE08A), Color(0xFFFFB54A)) }
        else { disc(c, r, Color(0xFFF2F4FC), Color(0xFFB9C3DC)); drawCircle(Color(0x338091B5), r * 0.2f, c + Offset(-r * 0.3f, -r * 0.2f)); drawCircle(Color(0x338091B5), r * 0.13f, c + Offset(r * 0.3f, r * 0.3f)) }
    }
    if (clear) return@Canvas
    val dark = sky == Sky.STORM || sky == Sky.RAIN
    val hi = if (dark) Color(0xFF9FB0CC) else Color(0xFFC4D2E8); val lo = if (dark) Color(0xFF536684) else Color(0xFF7288AC)
    drawOval(Brush.radialGradient(listOf(Color(0x40314060), Color.Transparent), Offset(w * 0.5f, h * 0.80f), w * 0.46f), Offset(w * 0.04f, h * 0.66f), Size(w * 0.92f, h * 0.28f))
    disc(Offset(w * 0.66f, h * 0.52f), h * 0.23f, hi, lo); disc(Offset(w * 0.24f, h * 0.58f), h * 0.19f, hi, lo); disc(Offset(w * 0.44f, h * 0.44f), h * 0.29f, Color(0xFFDCE6F5).copy(alpha = if (dark) 0.75f else 1f), lo); disc(Offset(w * 0.82f, h * 0.62f), h * 0.15f, hi, lo)
    drawRoundRect(Brush.verticalGradient(listOf(lo.copy(alpha = 0f), lo), h * 0.55f, h * 0.76f), Offset(w * 0.10f, h * 0.58f), Size(w * 0.84f, h * 0.19f), androidx.compose.ui.geometry.CornerRadius(h * 0.1f))
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(w * 0.38f, h * 0.30f), h * 0.2f), h * 0.2f, Offset(w * 0.38f, h * 0.30f))
    fall(sky)
}

private fun DrawScope.fall(sky: Sky) {
    val w = size.width; val h = size.height
    when (sky) {
        Sky.RAIN -> for (i in 0..3) { val x = w * (0.26f + i * 0.16f); drawLine(Color(0xFF4E8FE0), Offset(x, h * 0.80f), Offset(x - w * 0.03f, h * 0.95f), w * 0.022f, StrokeCap.Round) }
        Sky.SNOW -> for (i in 0..3) drawCircle(Color.White, w * 0.022f, Offset(w * (0.26f + i * 0.16f), h * (0.84f + (i % 2) * 0.08f)))
        Sky.FOG -> for (i in 0..1) drawLine(Color(0xAAE6ECF7), Offset(w * 0.16f, h * (0.80f + i * 0.09f)), Offset(w * (0.84f - i * 0.1f), h * (0.80f + i * 0.09f)), h * 0.045f, StrokeCap.Round)
        Sky.STORM -> drawPath(Path().apply { moveTo(w * 0.52f, h * 0.62f); lineTo(w * 0.40f, h * 0.84f); lineTo(w * 0.50f, h * 0.84f); lineTo(w * 0.45f, h); lineTo(w * 0.62f, h * 0.77f); lineTo(w * 0.52f, h * 0.77f); close() }, Color(0xFFFFC94D))
        else -> Unit
    }
}

@Composable
private fun SmartCardView(c: SmartCard, m: SmartModel, a: SmartActions) = when (c) {
    SmartCard.Focus -> FocusCard(m.focus ?: FocusState(), a::focus, a::focusPause)
    is SmartCard.Upcoming -> EventCard(c.event, m, a)
    is SmartCard.Headphones -> InfoCard(Glyphs.Headphones, c.name, "Your headphones are connected.") {}
    is SmartCard.Charging -> InfoCard(Glyphs.Bolt, "${c.percent}%", if (c.percent >= 100) "Fully charged." else "Your phone is charging.") {}
    SmartCard.Connect -> InfoCard(Glyphs.Calendar, "See what is next", "Show your calendar events here. They stay on this phone.") { PillButton("Connect calendar", onClick = a::connectCalendar) }
    is SmartCard.Free -> InfoCard(Glyphs.Sun, "Nothing planned", c.day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))) { PillButton("Add a task", primary = false, icon = Glyphs.Plus, onClick = a::addNew) }
    is SmartCard.Flow -> FlowView(c.card, m, a)
}

/** The large two-part card: a glass top with the title and a lighter strip with times below. */
@Composable
private fun TwoPart(onClick: (() -> Unit)?, label: String, top: @Composable ColumnScope.() -> Unit, bottom: (@Composable ColumnScope.() -> Unit)?) = GlassCard(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.pressable(label, onClick = onClick) else Modifier), 34.dp) {
    Column {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp), content = top)
        if (bottom != null) Column(Modifier.fillMaxWidth().padding(4.dp).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 30.dp, bottomEnd = 30.dp)).background(LocalUx.current.glassStrong).padding(horizontal = 18.dp, vertical = 13.dp), content = bottom)
    }
}

@Composable
private fun EventCard(e: Event, m: SmartModel, a: SmartActions) {
    val s = e.start.local(); val end = e.end.local(); val soft = LocalUx.current.inkSoft; val today = m.now.toLocalDate()
    fun day(d: LocalDate) = when (d) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DateTimeFormatter.ofPattern("EEE d MMM")) }
    TwoPart({ a.event(e) }, "Open event", {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (Trips.isTrip(e)) Glyphs.Plane else Glyphs.Calendar, null, size = 26.dp, tint = soft)
            Text(e.title, Modifier.weight(1f), fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (e.color != 0) Box(Modifier.size(12.dp).clip(CircleShape).background(Color(e.color).copy(alpha = 1f)))
        }
    }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1.4f)) {
                Text(if (e.allDay) "All day" else "${formatTime(s.toLocalTime(), m.use24h)}  •  ${formatTime(end.toLocalTime(), m.use24h)}", fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                Text(day(s.toLocalDate()) + if (!e.allDay && end.toLocalDate() != s.toLocalDate()) " – ${day(end.toLocalDate())}" else "", color = soft, style = MaterialTheme.typography.bodyMedium)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (e.location.isNotBlank()) Text(e.location.substringBefore('\n').substringBefore(','), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.calendar, color = soft, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun InfoCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, action: @Composable RowScope.() -> Unit) = TwoPart(null, "", {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, null, size = 26.dp); Text(title, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}) { Text(text, color = LocalUx.current.inkSoft, style = MaterialTheme.typography.bodyMedium); Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = action) }

@Composable
private fun FlowView(c: FlowCard, m: SmartModel, a: SmartActions) = when (c) {
    is FlowCard.Greeting -> InfoCard(Glyphs.Sun, c.text, listOf(count(c.events, "event"), count(c.tasks, "task")).joinToString(" and ").replaceFirstChar(Char::uppercase) + " today.") { PillButton("Start my day") { a.flowNext(c) } }
    is FlowCard.WeatherStep -> c.weather.let { w -> val f = m.settings.fahrenheit
        InfoCard(if (w.sky == Sky.CLEAR) Glyphs.Sun else Glyphs.Info, "${w.sky.label}, ${w.temp(f)}°", "High ${w.temp(f, w.highC)}°, low ${w.temp(f, w.lowC)}°. " + if (w.rainChance >= 40) "Take an umbrella: ${w.rainChance}% chance of rain." else "${w.rainChance}% chance of rain.") { PillButton("Next") { a.flowNext(c) } } }
    is FlowCard.Agenda -> TwoPart(null, "", { Text(count(c.events.size, "event") + " today", fontSize = 23.sp, fontWeight = FontWeight.Medium) }) {
        c.events.take(3).forEach { e -> Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).pressable("Open event") { a.event(e) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Text(if (e.allDay) "All day" else formatTime(e.start.local().toLocalTime(), m.use24h), Modifier.width(72.dp), color = LocalUx.current.inkSoft, style = MaterialTheme.typography.bodyMedium); Text(e.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (c.events.size > 3) Text("and ${c.events.size - 3} more", color = LocalUx.current.inkSoft, style = MaterialTheme.typography.bodySmall)
        PillButton("Next") { a.flowNext(c) }
    }
    is FlowCard.Task -> TwoPart(null, "", {
        Text("${c.position} of ${c.total}", color = LocalUx.current.inkSoft, style = MaterialTheme.typography.labelLarge)
        Text(c.task.title, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        c.task.dueAt?.let { Text("Due ${it.local().let { d -> if (d.toLocalDate() == m.now.toLocalDate()) formatTime(d.toLocalTime(), m.use24h) else d.format(DateTimeFormatter.ofPattern("d MMM")) }}", color = LocalUx.current.inkSoft, style = MaterialTheme.typography.bodyMedium) }
    }) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PillButton("Done", icon = Glyphs.Check) { a.taskDone(c.task) }; PillButton("Later", primary = false) { a.taskLater(c.task) }; PillButton("Skip", primary = false) { a.taskSkip(c.task) } } }
    is FlowCard.Evening -> InfoCard(Glyphs.Moon, if (c.done.isEmpty()) "Time to wind down" else count(c.done.size, "task") + " done", if (c.open.isEmpty()) "Nothing is left for today." else "Still open: " + c.open.take(3).joinToString { it.title } + if (c.open.size > 3) " and ${c.open.size - 3} more." else ".") {
        PillButton("Finish day") { a.flowNext(c) }; if (c.open.isNotEmpty()) PillButton("Tasks", primary = false, onClick = a::openTasks) }
}
private fun count(n: Int, w: String) = if (n == 0) "no ${w}s" else if (n == 1) "1 $w" else "$n ${w}s"

/** The slim map capsule. The lines are decoration; no map is loaded and the place is only sent to Maps on a tap. */
@Composable
private fun RouteCapsule(m: SmartModel, a: SmartActions) {
    val now = m.now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val e = m.events.firstOrNull { it.location.isNotBlank() && !it.allDay && it.end > now } ?: return
    val ux = LocalUx.current
    GlassCard(Modifier.fillMaxWidth().height(62.dp), 31.dp) {
        Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
            val c = ux.inkSoft.copy(alpha = 0.16f); val w = size.width; val h = size.height
            for (i in 0..6) drawLine(c, Offset(w * (i * 0.17f - 0.1f), 0f), Offset(w * (i * 0.17f + 0.08f), h), 2.dp.toPx())
            drawLine(c, Offset(0f, h * 0.30f), Offset(w, h * 0.52f), 3.dp.toPx()); drawLine(c, Offset(0f, h * 0.82f), Offset(w, h * 0.70f), 2.dp.toPx())
            drawLine(ux.accent.copy(alpha = 0.55f), Offset(h * 0.55f, h * 0.5f), Offset(w * 0.40f, h * 0.44f), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(ux.accent.copy(alpha = 0.22f), 11.dp.toPx(), Offset(h * 0.55f, h * 0.5f)); drawCircle(Color.White, 6.5.dp.toPx(), Offset(h * 0.55f, h * 0.5f)); drawCircle(ux.accent, 4.5.dp.toPx(), Offset(h * 0.55f, h * 0.5f))
        }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            PillButton("Directions") { a.directions(e.location) }
            Text("▸ " + SmartCards.inMinutes(e.start, now), color = ux.accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RingChip(text: String, ring: Color, ink: Color, onClick: () -> Unit) = Box(Modifier.heightIn(min = 48.dp).pressable(onClick = onClick), Alignment.Center) {
    Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(13.dp).border(2.5.dp, ring, CircleShape)); Text(text, color = ink, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
}

@Composable
private fun AssistantPill(listening: Boolean, a: SmartActions, modifier: Modifier) = GlassCard(modifier.height(56.dp), 28.dp, LocalUx.current.glassStrong) {
    Row(Modifier.fillMaxHeight().pressable("Open assistant", onClick = a::assistant).touchGlow().padding(start = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Orb(Modifier.size(34.dp), listening); Text("How can I help?", fontSize = 17.sp, fontWeight = FontWeight.Medium); RoundButton(Glyphs.Mic, "Speak", onClick = a::voice)
    }
}

/** Original assistant mark: a small glass marble with a slow swirl. It is still when nothing happens, to save power. */
@Composable
fun Orb(modifier: Modifier = Modifier, active: Boolean = false, level: Float = 0f) {
    val spin = if (active && !LocalReduceMotion.current) androidx.compose.animation.core.rememberInfiniteTransition(label = "orb").let { t -> val v by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)), label = "spin"); v } else 0f
    val grow by animateFloatAsState(1f + level * 0.18f, Springs.pick(Springs.bouncy()), label = "level")
    Canvas(modifier.graphicsLayer { scaleX = grow; scaleY = grow }) {
        val r = size.minDimension / 2
        drawCircle(Brush.linearGradient(listOf(Color(0xFF9AD8FF), Color(0xFF6C7BFF), Color(0xFFC77BE8))), r)
        rotate(spin) { drawCircle(Brush.radialGradient(listOf(Color(0xCCFFC6E4), Color.Transparent), Offset(center.x - r * 0.35f, center.y + r * 0.35f), r), r); drawCircle(Brush.radialGradient(listOf(Color(0xAA8CF3FF), Color.Transparent), Offset(center.x + r * 0.45f, center.y - r * 0.1f), r * 0.8f), r) }
        drawCircle(Brush.radialGradient(listOf(Color(0xE6FFFFFF), Color.Transparent), Offset(center.x - r * 0.3f, center.y - r * 0.45f), r * 0.55f), r); drawCircle(Color.White.copy(alpha = 0.6f), r - 0.7.dp.toPx(), style = Stroke(1.dp.toPx()))
    }
}
