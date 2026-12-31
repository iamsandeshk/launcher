package com.uxlancher.launcher.core

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

data class UsageMark(val pkg: String?, val cls: String?, val at: Long, val kind: Kind) { enum class Kind { SHOWN, GONE, SCREEN_OFF } }
data class ScreenToday(val byApp: Map<String, Long> = emptyMap(), val front: String? = null) { val totalMs get() = byApp.values.sum() }

object UsageMath {
    /** Adds up how long each app was in front since [from]. One app counts at a time, and only while the screen is on. */
    fun sum(marks: List<UsageMark>, from: Long, now: Long): ScreenToday {
        val out = HashMap<String, Long>(); var pkg: String? = null; var cls: String? = null; var since = 0L
        fun close(at: Long) { pkg?.let { p -> val ms = at - maxOf(since, from); if (ms > 0) out[p] = (out[p] ?: 0) + ms }; pkg = null }
        for (m in marks) when (m.kind) {
            UsageMark.Kind.SHOWN -> { close(m.at); pkg = m.pkg; cls = m.cls; since = m.at }
            // The next screen of the same app is often shown before the last one goes.
            UsageMark.Kind.GONE -> if (m.pkg == pkg && m.cls == cls) close(m.at)
            UsageMark.Kind.SCREEN_OFF -> close(m.at)
        }
        val front = pkg; close(now); return ScreenToday(out, front)
    }
}

/** Today's screen time, from Android's own usage log. Needs "usage access", which only the user can turn on. */
class ScreenTime(private val c: Context, private val now: () -> Long = System::currentTimeMillis) {
    private var cached: Pair<Long, ScreenToday>? = null
    fun allowed() = allowed(c)

    suspend fun today(maxAgeMs: Long = 20_000): ScreenToday? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        val t = now(); cached?.let { (at, v) -> if (t - at in 0..maxAgeMs) return@withContext v }
        val from = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Starts a little earlier, to see an app that was already open at midnight.
        read(from - 3 * 3600_000, t)?.let { UsageMath.sum(it, from, t) }?.also { cached = t to it }
    }

    private fun read(from: Long, to: Long): List<UsageMark>? = runCatching {
        val m = c.getSystemService(UsageStatsManager::class.java)
        val e: UsageEvents = (if (Build.VERSION.SDK_INT >= 35) m.queryEvents(UsageEventsQuery.Builder(from, to).setEventTypes(*TYPES).build()) else m.queryEvents(from, to)) ?: return null
        val out = ArrayList<UsageMark>(); val x = UsageEvents.Event()
        while (e.getNextEvent(x)) kind(x.eventType)?.let { out += UsageMark(x.packageName, x.className, x.timeStamp, it) }
        out
    }.getOrNull()

    companion object {
        // The first two have the same values as MOVE_TO_FOREGROUND and MOVE_TO_BACKGROUND before Android 10.
        private val TYPES = intArrayOf(1, 2, 16, 17, 26)
        private fun kind(t: Int) = when (t) { 1 -> UsageMark.Kind.SHOWN; 2 -> UsageMark.Kind.GONE; /* screen off, keyguard, shutdown */ 16, 17, 26 -> UsageMark.Kind.SCREEN_OFF; else -> null }
        fun allowed(c: Context): Boolean {
            val o = c.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION") val mode = if (Build.VERSION.SDK_INT >= 29) o.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) else o.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT && c.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
}
