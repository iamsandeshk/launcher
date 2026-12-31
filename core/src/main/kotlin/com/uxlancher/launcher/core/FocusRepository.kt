package com.uxlancher.launcher.core

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream

internal object FocusSerializer : Serializer<FocusState> {
    override val defaultValue = FocusState()
    override suspend fun readFrom(input: InputStream): FocusState = try { LauncherJson.decodeFromString<FocusState>(input.readBytes().decodeToString()).sanitized() } catch (e: IllegalArgumentException) { throw CorruptionException("Focus unreadable", e) }
    override suspend fun writeTo(t: FocusState, output: OutputStream) = output.write(LauncherJson.encodeToString(FocusState.serializer(), t).encodeToByteArray())
}

/** Keeps focus modes, the running focus and timer, app rules and the note, and makes Android follow them. */
class FocusRepository(private val c: Context, private val store: DataStore<FocusState>, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    constructor(c: Context, io: CoroutineScope) : this(c, DataStoreFactory.create(FocusSerializer, ReplaceFileCorruptionHandler { FocusState() }, scope = io) { c.dataStoreFile("focus.json") }, io)

    /** Null until the first read. */
    val state: StateFlow<FocusState?> = store.data.stateIn(scope, SharingStarted.Eagerly, null)
    suspend fun current() = store.data.first()

    /** Applies [f], catches up with the clock, saves, and then updates alarms, notifications and Do Not Disturb. */
    suspend fun change(f: (FocusState) -> FocusState = { it }): FocusState {
        var events = emptyList<FocusEvent>()
        val s = store.updateData { old -> val (next, e) = FocusEngine.tick(f(old).sanitized(), now()); events = e; silence(next) }
        events.forEach(::announce); showOngoing(s); schedule(s)
        return s
    }

    suspend fun start(id: String, minutes: Int? = null, plan: TimerPlan? = null, goal: String = "", task: Long = 0, /** The user has passed the lock of the running focus. */ unlocked: Boolean = false) = change { if (it.guarded && !unlocked) it else FocusEngine.start(it, id, now(), minutes, plan, goal, task) }
    suspend fun stop() = change { FocusEngine.stop(it, now()) }
    suspend fun startTimer(p: TimerPlan) = change { if (it.guarded && it.timer != null) it else FocusEngine.startTimer(it, p, now()) }
    suspend fun stopTimer() = change { s -> if (s.session?.withTimer == true) s else FocusEngine.stopTimer(s, now()) }
    suspend fun pause(on: Boolean) = change { s -> s.copy(timer = s.timer?.let { if (on) it.pause(now()) else it.resume(now()) }) }
    suspend fun skip() = change { s -> if (FocusEngine.canSkip(s, now())) s.copy(timer = s.timer?.skip(now())) else s }
    suspend fun useToken() = change { FocusEngine.useToken(it, now()) }
    suspend fun night(at: Long, text: String) = change { FocusEngine.night(it, at, text) }
    suspend fun allow(pkg: String, minutes: Int) = change { it.copy(passes = it.passes + (pkg to now() + minutes * 60_000L)) }
    suspend fun rule(pkg: String, r: AppRule) = change { it.copy(rules = it.rules + (pkg to r)) }
    /** A schedule that is being set starts with its next window, or a strict focus would begin while its days are still being chosen. */
    suspend fun plan(id: String, x: FocusSchedule) = change { s -> val t = s.copy(modes = s.modes.map { if (it.id == id) it.copy(schedule = x).sanitized() else it }); val w = t.modes.firstOrNull { it.id == id }?.schedule?.current(now(), java.time.ZoneId.systemDefault()); t.copy(skipUntil = if (w != null) t.skipUntil + (id to w.last) else t.skipUntil - id) }
    suspend fun mode(id: String, f: (FocusMode) -> FocusMode) = change { s -> s.copy(modes = s.modes.map { if (it.id == id) f(it).copy(id = id) else it }) }

    // ---- Android

    private val alarms get() = c.getSystemService(AlarmManager::class.java)
    private val nm get() = c.getSystemService(NotificationManager::class.java)
    private val onTime = AlarmManager.OnAlarmListener { scope.launch { change() } }

    /** On time while the launcher is running, which needs no permission. The second, inexact alarm wakes it if it is not. */
    private fun schedule(s: FocusState) {
        alarms.cancel(onTime); val wake = pending("TICK", 1); val at = FocusEngine.nextWake(s, now())
        if (at == null) { alarms.cancel(wake); return }
        try { alarms.setExact(AlarmManager.RTC_WAKEUP, at, "ux:focus", onTime, Handler(Looper.getMainLooper())) } catch (e: SecurityException) { Log.w("Focus", "No exact alarm", e) }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at + 1000, wake)
    }

    private fun pending(action: String, code: Int) = PendingIntent.getBroadcast(c, FOCUS_CODES + code, Intent(c, FocusReceiver::class.java).setAction(PREFIX + action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * Android 15 turns these calls into a mode of this app's own, so "all" only ends that one. Before it the level is global:
     * the earlier one comes back, unless the user has changed it meanwhile.
     */
    private fun silence(s: FocusState): FocusState {
        val want = when (s.mode?.silence ?: Silence.OFF) { Silence.OFF -> 0; Silence.PRIORITY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY; Silence.ALARMS -> NotificationManager.INTERRUPTION_FILTER_ALARMS }
        if (want == s.silenced || !nm.isNotificationPolicyAccessGranted) return if (want == 0 && s.silenced != 0) s.copy(silenced = 0, silencedBefore = 0) else s
        return try {
            val at = nm.currentInterruptionFilter; val global = Build.VERSION.SDK_INT < 35
            if (want != 0) { nm.setInterruptionFilter(want); s.copy(silenced = want, silencedBefore = if (s.silenced == 0) at else s.silencedBefore) }
            else { if (!global) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) else if (at == s.silenced) nm.setInterruptionFilter(s.silencedBefore.takeIf { it in 1..4 } ?: NotificationManager.INTERRUPTION_FILTER_ALL); s.copy(silenced = 0, silencedBefore = 0) }
        } catch (e: SecurityException) { Log.w("Focus", "Do Not Disturb not changed", e); s }
    }

    private fun mayNotify() = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun home() = PendingIntent.getActivity(c, FOCUS_CODES, Intent(ACTION_OPEN).setPackage(c.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** One quiet line in the shade. Android draws the running clock, so the launcher does not have to wake up for it. */
    private fun showOngoing(s: FocusState) {
        val m = s.mode; val t = s.timer; val at = t?.at(now())
        if (m == null && at == null) { nm.cancel(ONGOING); return }
        if (!mayNotify()) return
        nm.createNotificationChannel(NotificationChannel("focus", "Running focus and timer", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val title = listOfNotNull(m?.name, at?.let { if (it.work) "Focus" else "Break" }).distinct().joinToString(" · ")
        val text = listOfNotNull(at?.let { "Round ${it.round} of ${t.plan.rounds}" + if (t.pausedAt != null) ", paused" else "" }, s.session?.goal?.ifBlank { null }).joinToString(" · ").ifEmpty { "On" }
        val until = if (at != null) (if (t.pausedAt == null) now() + at.leftMs else null) else s.session?.endsAt
        val b = Notification.Builder(c, "focus").setSmallIcon(R.drawable.ic_focus).setContentTitle(title).setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_STATUS).setContentIntent(home()).setShowWhen(until != null)
        if (until != null) b.setWhen(until).setUsesChronometer(true).setChronometerCountDown(true)
        fun act(label: String, a: String, n: Int) = b.addAction(Notification.Action.Builder(null, label, pending(a, n)).build())
        if (t != null) { if (t.pausedAt == null) act("Pause", "PAUSE", 2) else act("Resume", "RESUME", 3); act(if (at!!.work) "Skip to break" else "Skip break", "SKIP", 4) }
        nm.notify(ONGOING, b.build())
    }

    private fun announce(e: FocusEvent) {
        if (!mayNotify()) return
        val (title, text) = when (e) {
            is FocusEvent.Started -> "${e.mode.name} is on" to "It started on schedule."
            is FocusEvent.Ended -> "${e.mode.name} is over" to "Your usual Home Screen is back."
            is FocusEvent.Part -> if (e.work) "Back to focus" to "Round ${e.round} of ${e.of}" else "Time for a break" to "Round ${e.round} of ${e.of} is done."
            FocusEvent.TimerDone -> "All rounds done" to "Well done."
        }
        // Alarm sound, because the focus itself may have silenced everything else.
        nm.createNotificationChannel(NotificationChannel("focus_turns", "Focus starts, breaks and ends", NotificationManager.IMPORTANCE_HIGH).apply { setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); enableVibration(true) })
        nm.notify(TURN, Notification.Builder(c, "focus_turns").setSmallIcon(R.drawable.ic_focus).setContentTitle(title).setContentText(text).setCategory(Notification.CATEGORY_ALARM).setAutoCancel(true).setTimeoutAfter(10 * 60_000).setContentIntent(home()).build())
    }

    /** Told once, when a limit runs out while the app is open and cannot be closed from here. */
    fun tellTimeIsUp(label: String) {
        if (!mayNotify()) return
        nm.createNotificationChannel(NotificationChannel("limits", "App limits", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(label.hashCode(), Notification.Builder(c, "limits").setSmallIcon(R.drawable.ic_focus).setContentTitle("Time is up for $label").setContentText("You have reached the limit you set.").setAutoCancel(true).setContentIntent(home()).build())
    }

    internal suspend fun handle(a: String?) { when (a) { PREFIX + "PAUSE" -> pause(true); PREFIX + "RESUME" -> pause(false); PREFIX + "SKIP" -> skip(); else -> change() } }

    companion object { const val PREFIX = "com.uxlancher.launcher.focus."; const val ACTION_OPEN = "com.uxlancher.launcher.FOCUS"; private const val ONGOING = -71; private const val TURN = -72; private const val FOCUS_CODES = -7100 }
}

/** Alarms, notification buttons, and everything that moves the clock. */
class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repo = (context.applicationContext as? LauncherAppContext)?.focus ?: return; val p = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { repo.handle(intent.action) } finally { p.finish() } }
    }
}
