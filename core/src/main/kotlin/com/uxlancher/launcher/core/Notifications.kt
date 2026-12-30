package com.uxlancher.launcher.core

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Only package names and counts are kept, in memory. Notification text is never read. */
object NotificationDots {
    private val _counts = MutableStateFlow<Map<Pair<String, Long>, Int>>(emptyMap())
    val counts = _counts.asStateFlow()
    internal fun set(m: Map<Pair<String, Long>, Int>) { _counts.value = m }
    fun hasAccess(c: Context) = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)
    fun component(c: Context) = ComponentName(c, DotsListener::class.java)
}

class DotsListener : NotificationListenerService() {
    override fun onListenerConnected() = publish()
    override fun onListenerDisconnected() = NotificationDots.set(emptyMap())
    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    private fun publish() {
        val users = getSystemService(android.os.UserManager::class.java)
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val ranking = Ranking()
        NotificationDots.set(active.filter { n ->
            n.isClearable && n.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
                (!currentRanking.getRanking(n.key, ranking) || ranking.canShowBadge())
        }.groupingBy { it.packageName to users.getSerialNumberForUser(it.user) }.eachCount())
    }
}
