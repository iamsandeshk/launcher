package com.uxlancher.launcher

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import com.uxlancher.launcher.ai.ActionIntents
import com.uxlancher.launcher.ai.AssistantAction
import com.uxlancher.launcher.core.TimerPlan
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.layouts.HomeModel
import com.uxlancher.launcher.search.SearchEngine
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Draws behind the system bars, without the strip Android puts behind three-button navigation. */
fun ComponentActivity.fullBleed() {
    enableEdgeToEdge()
    if (android.os.Build.VERSION.SDK_INT < 29) return
    window.isNavigationBarContrastEnforced = false
    // enableEdgeToEdge turns the strip behind the navigation buttons on again when dark mode changes.
    addOnConfigurationChangedListener { window.decorView.post { window.isNavigationBarContrastEnforced = false } }
}

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

/** Starts another app's screen and says so when nothing can handle it. */
fun Context.open(i: Intent, missing: String = "No app can open this."): Boolean = try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
catch (e: ActivityNotFoundException) { toast(missing); false } catch (e: SecurityException) { Log.w("Actions", "Refused", e); toast("Android did not allow this."); false } catch (e: IllegalStateException) { Log.w("Actions", "Refused", e); false }

fun Context.openFocus() = startActivity(Intent(this, MainActivity::class.java).setAction(com.uxlancher.launcher.core.FocusRepository.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** Carries out an assistant action. Callers must only pass actions with needsTap after the user has tapped. */
class ActionRunner(private val c: Context, private val g: Graph, private val onLaunch: (AppInfo) -> Unit, private val onSearch: (String) -> Unit) {
    fun findApp(name: String, m: HomeModel): AppInfo? = SearchEngine.rankApps(name, m.visible.map { it.copy(label = m.label(it)) }, m.usage, 1).firstOrNull { it.second >= 0.6f }?.first

    /** Returns a short line for the conversation. */
    fun run(a: AssistantAction): String = when (a) {
        is AssistantAction.OpenApp -> { val app = g.home.value?.let { findApp(a.name, it) }; if (app == null) "I could not find an app called “${a.name}”." else { onLaunch(app); "Opened ${app.label}." } }
        is AssistantAction.Search -> if (a.web) { val s = g.settings.state.value; val r = SearchEngine.web(a.query, s?.webSearchUrl ?: "https://www.google.com/search?q=%s"); (r.target as? com.uxlancher.launcher.search.Target.Open)?.let { c.open(it.intent) }; "Opened your browser." } else { onSearch(a.query); "Here is what I found." }
        is AssistantAction.ToggleLayout -> { g.scope.launch { g.settings.update { it.copy(drawer = a.layout) } }; "Your app drawer now uses ${a.layout.title}." }
        is AssistantAction.Reminder -> { val at = a.at?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli(); g.scope.launch { g.tasks.add(a.title, at, at != null) }; if (at == null) "Added to your tasks." else "I will remind you." }
        is AssistantAction.Focus -> focus(a)
        is AssistantAction.Note -> { g.scope.launch { g.focus.change { s -> s.copy(note = (s.note.trimEnd() + "\n" + a.text).trim()) } }; "Added to your note." }
        else -> { val i = ActionIntents.of(a) { ActionIntents.lookup(c, it, a is AssistantAction.Email) }
            if (i == null) "I cannot do that here." else if (c.open(i, "No app on this phone can do this.")) when (a) { is AssistantAction.Call -> "The dialler is open. Tap call when you are ready."; is AssistantAction.Email -> "Your draft is open. It is not sent yet."; is AssistantAction.CalendarEvent -> "Check the event and save it."; is AssistantAction.Timer -> "Timer started."; is AssistantAction.Alarm -> "Alarm set."; else -> "Done." } else "No app on this phone can do this." }
    }
    private fun focus(a: AssistantAction.Focus): String {
        val s = g.focus.state.value ?: return "One moment, please try again."
        if (a.stop) { c.openFocus(); return if (s.session == null && s.timer == null) "No focus is running." else "See the Focus page." }
        val m = if (a.mode.isBlank()) null else s.modes.firstOrNull { it.name.equals(a.mode.trim(), true) || it.id.equals(a.mode.trim(), true) } ?: s.modes.firstOrNull { it.name.startsWith(a.mode.trim(), true) } ?: return "You have no focus called “${a.mode}”. Yours are ${s.modes.joinToString { it.name }}."
        if (s.guarded && (m != null || s.timer != null)) { c.openFocus(); return "${s.mode?.name} is locked. It has to end first." }
        // A strict focus cannot be undone, so it is confirmed on its page.
        if (m?.strict == true) { g.toStart.value = m.id to a.minutes; c.openFocus(); return "Confirm ${m.name} on the Focus page." }
        g.scope.launch { if (m != null) g.focus.start(m.id, a.minutes) else g.focus.startTimer(a.minutes?.let { TimerPlan(it.coerceAtMost(180), 5, 1) } ?: s.plan) }
        return if (m != null) "${m.name} is on." else "Your focus timer is running."
    }
    fun button(a: AssistantAction) = when (a) { is AssistantAction.Focus -> if (a.stop) "Open focus" else "Start"; is AssistantAction.Note -> "Add to note"; is AssistantAction.Call -> "Open dialler"; is AssistantAction.Email -> "Write email"; is AssistantAction.Maps -> "Open Maps"; is AssistantAction.Timer -> "Start timer"; is AssistantAction.Alarm -> "Set alarm"; is AssistantAction.CalendarEvent -> "Add event"; is AssistantAction.Reminder -> if (a.at == null) "Add task" else "Remind me"; is AssistantAction.OpenApp -> "Open"; is AssistantAction.Search -> "Search"; is AssistantAction.ToggleLayout -> "Change" }
}
