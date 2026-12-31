package com.uxlancher.launcher.settings

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.uxlancher.launcher.core.NotificationDots
import com.uxlancher.launcher.design.Glyphs

/** One optional permission, with the reason in plain words. Either a runtime [permission] or a settings [screen]. */
class Access(val id: String, val title: String, val why: String, val without: String, val icon: ImageVector, val permission: String? = null, val screen: ((Context) -> Intent)? = null, val granted: (Context) -> Boolean = { c -> permission == null || c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED })

object Accesses {
    val calendar = Access("calendar", "Calendar", "Shows your next event on the Smart page and in the morning overview. Events are read on this phone and never sent anywhere.", "The Smart page works without events.", Glyphs.Calendar, Manifest.permission.READ_CALENDAR)
    val location = Access("location", "Approximate location", "Gets the weather where you are. Only a rounded position, about 1 km, is sent to Open-Meteo, the weather service.", "You can choose a city instead.", Glyphs.Pin, Manifest.permission.ACCESS_COARSE_LOCATION)
    val dots = Access("dots", "Notification dots", "Lets the launcher see which apps have notifications. Only the app name and the number are used; the text is never read.", "Icons show no dots.", Glyphs.Bell, screen = { c ->
        if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotificationDots.component(c).flattenToString()) else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }, granted = NotificationDots::hasAccess)
    val contacts = Access("contacts", "Contacts", "Finds people in search and lets the assistant prepare a call or an email by name.", "You can still type numbers and addresses.", Glyphs.Contact, Manifest.permission.READ_CONTACTS)
    val microphone = Access("mic", "Microphone", "Used only while you hold a conversation by voice. It stops when you finish speaking.", "You can type instead.", Glyphs.Mic, Manifest.permission.RECORD_AUDIO)
    val reminders = Access("notify", "Notifications", "Shows a reminder when a task is due.", "Tasks still appear on the Smart page.", Glyphs.Alarm, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null)
    val usage = Access("usage", "Usage access", "Shows today's screen time and makes daily app limits work. Only app names and times are read, on this phone, and never sent.", "Limits cannot count, but focus, pauses and locks work.", Glyphs.Hourglass, screen = { c -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).let { i -> if (Build.VERSION.SDK_INT >= 29) i.setData(Uri.fromParts("package", c.packageName, null)) else i }.let { i -> if (i.resolveActivity(c.packageManager) != null) i else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS) } }, granted = com.uxlancher.launcher.core.ScreenTime::allowed)
    val silence = Access("silence", "Do Not Disturb", "Lets a focus silence notifications while it is on, and puts your setting back when it ends.", "A focus runs without silencing your phone.", Glyphs.Moon, screen = { Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }, granted = { c -> c.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted })
    /** Asked for only when a focus or a limit needs them. */
    val focus = listOf(usage, silence)
    val basic = listOf(calendar, location, dots, contacts, microphone, reminders)
}

/** Asks for one thing at a time. If Android will not show its prompt any more, the app's settings page opens instead. */
@Composable
fun rememberAsk(onResult: () -> Unit = {}): (Access) -> Unit {
    val ctx = LocalContext.current; val done by rememberUpdatedState(onResult)
    var asked by remember { mutableLongStateOf(0L) }
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { done() }
    fun open(i: Intent, orElse: Intent) { try { screen.launch(i) } catch (e: ActivityNotFoundException) { runCatching { screen.launch(orElse) } } catch (e: SecurityException) { runCatching { screen.launch(orElse) } } }
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // An instant "no" means that Android refused without asking.
        if (!ok && android.os.SystemClock.elapsedRealtime() - asked < 350) open(details, details) else done()
    }
    return { a -> val p = a.permission; val s = a.screen; if (p != null) { asked = android.os.SystemClock.elapsedRealtime(); perm.launch(p) } else if (s != null) open(s(ctx), details) }
}

/** Counts up whenever the screen comes back, so that granted states are read again. */
@Composable
fun rememberResumes(): Int { var n by remember { mutableIntStateOf(0) }; LifecycleResumeEffect(Unit) { n++; onPauseOrDispose { } }; return n }

@Composable
fun rememberDefaultLauncherAsk(onResult: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val l = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onResult() }
    return {
        val role = if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_HOME) && !it.isRoleHeld(RoleManager.ROLE_HOME) }?.createRequestRoleIntent(RoleManager.ROLE_HOME) else null
        runCatching { l.launch(role ?: Intent(Settings.ACTION_HOME_SETTINGS)) }.onFailure { runCatching { l.launch(Intent(Settings.ACTION_SETTINGS)) } }
    }
}
