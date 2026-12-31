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
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

interface LauncherAppContext { val tasks: TaskRepository; val focus: FocusRepository }

class TaskRepository(private val context: Context, private val dao: TaskDao, private val now: () -> Long = System::currentTimeMillis) {
    val all = dao.all()
    suspend fun allNow() = dao.allNow()
    suspend fun get(id: Long) = dao.get(id)

    suspend fun add(title: String, dueAt: Long?, remind: Boolean): Long {
        val t = TaskEntity(title = title.trim().ifEmpty { "Reminder" }, dueAt = dueAt, remind = remind && dueAt != null, createdAt = now())
        val id = dao.insert(t)
        schedule(t.copy(id = id))
        return id
    }
    suspend fun done(id: Long) = change(id) { it.copy(state = TaskState.DONE, finishedAt = now()) }
    suspend fun skip(id: Long) = change(id) { it.copy(state = TaskState.SKIPPED, finishedAt = now()) }
    suspend fun later(id: Long, until: Long) = change(id) { it.copy(snoozedUntil = until) }
    suspend fun reopen(id: Long) = change(id) { it.copy(state = TaskState.OPEN, finishedAt = null, snoozedUntil = 0) }
    suspend fun delete(id: Long) { cancel(id); dao.delete(id) }
    suspend fun replaceAll(t: List<TaskEntity>) { dao.allNow().forEach { cancel(it.id) }; dao.clear(); dao.insertAll(t); rescheduleAll() }
    suspend fun rescheduleAll() = dao.allNow().filter { it.state == TaskState.OPEN && (it.dueAt ?: 0) > now() }.forEach(::schedule)

    private suspend fun change(id: Long, f: (TaskEntity) -> TaskEntity) {
        val t = f(dao.get(id) ?: return)
        dao.update(t)
        if (t.state != TaskState.OPEN) cancel(id)
    }

    private fun pending(id: Long) = PendingIntent.getBroadcast(context, id.toInt(),
        Intent(context, ReminderReceiver::class.java).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Inexact on purpose: exact alarms need a restricted permission. Doze may delay delivery by some minutes. */
    private fun schedule(t: TaskEntity) {
        val at = t.dueAt ?: return
        if (!t.remind || at <= now()) return
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(t.id))
    }
    private fun cancel(id: Long) = context.getSystemService(AlarmManager::class.java).cancel(pending(id))
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repo = (context.applicationContext as? LauncherAppContext)?.tasks ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    // Alarms are lost on reboot and shift with the clock.
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> repo.rescheduleAll()
                    ACTION_DONE -> intent.getLongExtra("id", 0).let { repo.done(it); context.getSystemService(NotificationManager::class.java).cancel(it.toInt()) }
                    else -> repo.get(intent.getLongExtra("id", 0))?.takeIf { it.state == TaskState.OPEN }?.let { show(context, it) }
                }
            } finally { pending.finish() }
        }
    }

    private fun show(c: Context, t: TaskEntity) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val done = PendingIntent.getBroadcast(c, -t.id.toInt(), Intent(c, ReminderReceiver::class.java).setAction(ACTION_DONE).putExtra("id", t.id), flags)
        val open = c.packageManager.getLaunchIntentForPackage(c.packageName)?.let { PendingIntent.getActivity(c, 0, it, flags) }
        nm.notify(t.id.toInt(), Notification.Builder(c, "reminders").setSmallIcon(R.drawable.ic_reminder).setContentTitle(t.title).setContentText("Reminder")
            .setAutoCancel(true).setContentIntent(open).addAction(Notification.Action.Builder(null, "Done", done).build()).build())
    }

    companion object { const val ACTION_DONE = "com.uxlancher.launcher.REMINDER_DONE" }
}
