package com.uxlancher.launcher.ai

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import com.uxlancher.launcher.ai.AssistantAction.*
import com.uxlancher.launcher.core.*
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiTest {
    // A Wednesday.
    private val now = LocalDateTime.of(2026, 12, 30, 10, 0)
    private fun p(s: String) = RuleParser.parse(s, now)
    private fun d(day: Int, h: Int, m: Int = 0, mo: Int = 12, y: Int = 2026) = LocalDateTime.of(y, mo, day, h, m)

    @Test fun rules() {
        val cases = mapOf<String, AssistantAction?>(
            "set a timer for 5 minutes" to Timer(300), "10 min timer" to Timer(600), "start a 1 hour 30 minute timer" to Timer(5400), "timer for half an hour" to Timer(1800), "set a timer for 3 minutes for eggs" to Timer(180, "eggs"),
            "wake me up at 6" to Alarm(LocalTime.of(6, 0)), "set an alarm for 7:30 am" to Alarm(LocalTime.of(7, 30)), "alarm at 9 pm" to Alarm(LocalTime.of(21, 0)),
            "remind me to call the bank tomorrow at 3pm" to Reminder("Call the bank", d(31, 15)), "remind me in 20 minutes to stretch" to Reminder("Stretch", d(30, 10, 20)), "add a task buy milk" to Reminder("Buy milk", null), "remind me to pay rent on january 1" to Reminder("Pay rent", d(1, 9, 0, 1, 2027)),
            "schedule lunch with Sam friday at 1pm" to CalendarEvent("Lunch with Sam", d(1, 13, 0, 1, 2027)), "create a meeting design review tomorrow at 10:30 for 45 minutes" to CalendarEvent("Design review", d(31, 10, 30), 45), "create an event dinner tonight at 8 at Luigi's" to CalendarEvent("Dinner", d(30, 20), 60, "Luigi's"),
            "call Mom" to Call("Mom"), "Please call +1 415 555 0100" to Call("+1 415 555 0100"), "email anna@example.com about the trip" to Email("anna@example.com", "the trip"), "directions to the airport" to Maps("the airport", true), "where is the louvre?" to Maps("the louvre"),
            "open the camera app" to OpenApp("camera"), "Launch Spotify" to OpenApp("Spotify"), "switch to bubble cloud" to ToggleLayout(DrawerLayout.BUBBLES), "use the a-z list" to ToggleLayout(DrawerLayout.A_Z), "google best ramen" to Search("best ramen", true), "find my notes" to Search("my notes"),
            "start work focus" to Focus("work"), "Start a 25 minute focus" to Focus("", 25), "focus for 1 hour" to Focus("", 60), "start study focus for 50 minutes" to Focus("study", 50), "turn on sleep focus" to Focus("sleep"), "focus" to Focus(""), "stop focus" to Focus("", stop = true), "end my work focus" to Focus("", stop = true),
            "note that the code is on the door" to Note("The code is on the door"), "ford focus" to null, "search for ford focus" to Search("ford focus"),
            "how are you" to null, "" to null, "set a timer for banana" to null)
        for ((q, a) in cases) assertEquals(q, a, p(q))
    }
    @Test fun times() {
        fun f(s: String) = TimeText.find(s, now)?.at
        assertEquals(d(30, 17), f("at 5")); assertEquals(d(30, 11), f("at 11")); assertEquals(d(31, 9), f("tomorrow")); assertEquals(d(31, 8), f("8 am")); assertEquals(d(6, 9, 0, 1, 2027), f("next wednesday")); assertEquals(d(31, 0), f("midnight")); assertEquals(d(30, 19), f("this evening")); assertEquals(d(30, 19, 30), f("7:30 this evening"))
        assertEquals(d(3, 14, 0, 2, 2027), f("2027-02-03 14:00")); assertEquals(d(4, 9, 0, 7, 2027), f("4th of July")); assertNull(f("no time here")); assertNull(f("99:99")); assertNull(f("february 31"))
    }

    @Test fun modelCallsAreValidated() {
        fun a(n: String, vararg x: Pair<String, Any?>) = Tools.toAction(ToolCall(n, mapOf(*x)), now)
        assertEquals(Timer(90), a("timer", "seconds" to 90.0)); assertEquals(Timer(90), a("timer", "seconds" to "90")); assertNull(a("timer", "seconds" to -5)); assertNull(a("timer", "seconds" to 1e12)); assertNull(a("timer"))
        assertEquals(Alarm(LocalTime.of(7, 5)), a("alarm", "time" to "7:05")); assertNull(a("alarm", "time" to "25:00")); assertNull(a("alarm", "time" to "soon"))
        assertEquals(Reminder("x", d(31, 9)), a("reminder", "title" to "x", "at" to "2026-12-31T09:00:00")); assertNull("the past is refused", a("reminder", "title" to "x", "at" to "2020-01-01T09:00")); assertEquals(Reminder("x", null), a("reminder", "title" to "x"))
        assertNull(a("uninstall_app", "name" to "x")); assertNull(a("call", "who" to "  ")); assertEquals(ToggleLayout(DrawerLayout.PAGED), a("toggle_layout", "layout" to "paged")); assertNull(a("toggle_layout", "layout" to "nope"))
    }
    @Test fun everyRiskyActionNeedsATap() {
        val free = setOf("OpenApp", "Search", "ToggleLayout", "Focus")
        listOf(OpenApp("a"), Search("a"), ToggleLayout(DrawerLayout.A_Z), Call("a"), Email("a"), Maps("a"), Timer(1), Alarm(LocalTime.NOON), CalendarEvent("a", now), Reminder("a", null), Focus("a"), Note("a")).forEach { assertEquals(it.toString(), it::class.simpleName !in free, it.needsTap) }
        // There is no tool that sends a message, deletes or uninstalls, so a model cannot even ask for it.
        assertEquals(setOf("open_app", "call", "email", "maps", "timer", "alarm", "calendar_event", "reminder", "toggle_layout", "focus", "note", "search"), Tools.all.map { it.name }.toSet())
    }
    @Test fun schemasAreValidJson() { Tools.all.forEach { assertEquals(it.params.size, Json.parseToJsonElement(Tools.openApi(it)).jsonObject["parameters"]!!.jsonObject["properties"]!!.jsonObject.size) } }
    @Test fun jsonCalls() {
        assertEquals(ToolCall("timer", mapOf("seconds" to "300")), Tools.parseJsonCall("```json\n{\"name\":\"timer\",\"args\":{\"seconds\":300}}\n```"))
        listOf("hello", "{", "{}", "{\"name\":{}}", "{bad}").forEach { assertNull(it, Tools.parseJsonCall(it)) }
    }

    private class Fake(override val name: String, var st: EngineState, val f: suspend () -> LlmReply) : LlmEngine { var asked = 0; override suspend fun state() = st; override suspend fun ask(prompt: String, now: LocalDateTime): LlmReply { asked++; return f() } }
    @Test fun fallsThroughTheChain() = runTest {
        val broken = Fake("N", EngineState.READY) { error("AICore quota") }; val slow = Fake("G", EngineState.READY) { awaitCancellation() }
        val a = Assistant(broken, slow, 1000) { now }
        a.ask("set a timer for 5 minutes", AiEnginePref.AUTO).let { assertEquals("Rules", it.engine); assertEquals(Timer(300), it.action) }; assertEquals(1, broken.asked); assertEquals(1, slow.asked)
        val good = Fake("G", EngineState.READY) { LlmReply(call = ToolCall("timer", mapOf("seconds" to 60))) }; val off = Fake("N", EngineState.UNAVAILABLE) { LlmReply("x") }
        assertEquals(AssistantReply("Start a 1 min timer?", Timer(60), "G"), Assistant(off, good) { now }.ask("one minute please", AiEnginePref.AUTO)); assertEquals(0, off.asked)
        good.asked = 0; Assistant(off, good) { now }.ask("hello", AiEnginePref.RULES); assertEquals(0, good.asked)
        assertEquals("Paris.", Assistant(Fake("N", EngineState.READY) { LlmReply("Paris.") }, off) { now }.ask("capital of France?", AiEnginePref.AUTO).text)
        // A bad call (time in the past) is not executed; the rules take over.
        assertEquals(Reminder("Stretch", d(30, 10, 20)), Assistant(Fake("N", EngineState.READY) { LlmReply(call = ToolCall("reminder", mapOf("title" to "x", "at" to "1999-01-01T00:00"))) }, off) { now }.ask("remind me in 20 minutes to stretch", AiEnginePref.AUTO).action)
        assertEquals(Search("zebra stripes"), Assistant(off, off) { now }.ask("zebra stripes", AiEnginePref.AUTO).action)
    }

    private fun e(s: String) = EntityDetector.find(s, now).map { it.type to it.text }
    @Test fun entities() {
        assertEquals(listOf(EntityType.PHONE to "+1 (415) 555-0100"), e("Ring me: +1 (415) 555-0100.")); assertEquals(listOf(EntityType.EMAIL to "a.b@mail.example.com"), e("write a.b@mail.example.com")); assertEquals(listOf(EntityType.LINK to "https://example.com/a?b=1"), e("see https://example.com/a?b=1."))
        assertEquals(listOf(EntityType.ADDRESS to "1600 Amphitheatre Parkway, Mountain View, CA 94043"), e("1600 Amphitheatre Parkway, Mountain View, CA 94043")); assertEquals(listOf(EntityType.ADDRESS to "Hauptstraße 12, 10115 Berlin"), e("Hauptstraße 12, 10115 Berlin"))
        EntityDetector.find("Dinner on Friday at 7pm", now).single().let { assertEquals(EntityType.DATE, it.type); assertEquals(d(1, 19, 0, 1, 2027), it.at) }
        for (s in listOf("hello world", "4111 1111 1111 1111", "3.14159265", "v1.2.3", "1234567", "2026-12", "I have 3 apples", "")) assertEquals(s, emptyList<Any>(), e(s))
        val mixed = e("Mail bob@x.org or call 020 7946 0958, www.x.org"); assertEquals(setOf(EntityType.EMAIL, EntityType.PHONE, EntityType.LINK), mixed.map { it.first }.toSet())
    }
    @Test(timeout = 4000) fun hugeInputStaysFast() { EntityDetector.find("1 A ".repeat(50_000), now); EntityDetector.find("a.".repeat(100_000), now); EntityDetector.find("1 ".repeat(50_000), now) }

    private val z = ZoneId.of("UTC"); private fun ms(t: LocalDateTime) = t.atZone(z).toInstant().toEpochMilli()
    private val wx = Weather(20.0, 20.0, 0, true, 22.0, 12.0, 0, "", 0)
    @Test fun aWholeDay() {
        val s = LauncherSettings(userName = "Ada"); val ev = listOf(Event(1, "Standup", ms(d(30, 11)), ms(d(30, 12)), false)); val day = now.toLocalDate()
        var t = listOf(TaskEntity(1, "A", createdAt = 0), TaskEntity(2, "B", dueAt = ms(d(30, 16)), createdAt = 0), TaskEntity(3, "Tomorrow", dueAt = ms(d(31, 16)), createdAt = 0)); var pr = FlowProgress("2026-12-29", 3, true)
        fun c(at: LocalDateTime) = DailyFlow.card(at, s, pr, t, wx, ev, z)
        assertNull("quiet", c(d(30, 5))); assertEquals(FlowCard.Greeting("Good morning, Ada", 2, 1), c(d(30, 7)))
        pr = DailyFlow.advance(pr, c(d(30, 7))!!, day); assertEquals(FlowCard.WeatherStep(wx), c(d(30, 7))); pr = DailyFlow.advance(pr, c(d(30, 7))!!, day); assertEquals(FlowCard.Agenda(ev), c(d(30, 7))); pr = DailyFlow.advance(pr, c(d(30, 7))!!, day)
        assertEquals(FlowCard.Task(t[1], 1, 2), c(d(30, 9))); t = t.map { if (it.id == 2L) it.copy(state = TaskState.DONE, finishedAt = ms(d(30, 9))) else it }
        assertEquals(FlowCard.Task(t[0], 2, 2), c(d(30, 9)))
        t = t.map { if (it.id == 1L) it.copy(snoozedUntil = DailyFlow.later(d(30, 9), s, z)) else it }; assertNull(c(d(30, 9, 1))); assertTrue(c(d(30, 11)) is FlowCard.Task)
        (c(d(30, 20)) as FlowCard.Evening).let { assertEquals(listOf(2L), it.done.map { x -> x.id }); assertEquals(listOf(1L), it.open.map { x -> x.id }) }
        pr = DailyFlow.advance(pr, c(d(30, 20))!!, day); assertNull(c(d(30, 21))); assertNull("quiet", c(d(30, 23)))
        assertEquals(ms(d(31, 6)), DailyFlow.later(d(30, 19), s, z)); assertNull(DailyFlow.card(d(30, 9), s.copy(dailyFlow = false), pr, t, wx, ev, z))
    }

    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    @Test fun clipboardRules() {
        val cm = ctx.getSystemService(ClipboardManager::class.java); cm.setPrimaryClip(ClipData.newPlainText("", "hello"))
        assertNull("not focused", ClipReader.read(ctx, false)); assertEquals("hello", ClipReader.read(ctx, true))
        cm.setPrimaryClip(ClipData.newPlainText("", "secret").apply { description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }); assertNull("sensitive", ClipReader.read(ctx, true))
    }
    @Test fun intentsOnlyPrepare() {
        assertEquals(Intent.ACTION_DIAL, ActionIntents.of(Call("555 0100"), { null })!!.action); assertEquals("tel:123", ActionIntents.of(Call("Mom")) { "123" }!!.dataString)
        ActionIntents.of(Email("Mom", "Hi & bye"), { "m@x.org" })!!.let { assertEquals(Intent.ACTION_SENDTO, it.action); assertEquals("mailto:m@x.org", it.dataString) }
        assertEquals(60, ActionIntents.of(Timer(60), { null })!!.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)); assertEquals(Intent.ACTION_INSERT, ActionIntents.of(CalendarEvent("x", now), { null })!!.action); assertNull(ActionIntents.of(Reminder("x", null), { null }))
    }
}
