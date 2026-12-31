package com.uxlancher.launcher.core

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.view.View
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PackageGone(val pkg: String, val user: Long)

/** Installed apps in every profile the launcher may see, kept current through [LauncherApps.Callback]. */
class AppRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val _apps = MutableStateFlow<List<AppInfo>?>(null)
    /** Null until the first load has finished. */
    val apps: StateFlow<List<AppInfo>?> = _apps.asStateFlow()
    private val _removed = MutableSharedFlow<PackageGone>(extraBufferCapacity = 32)
    val removed: SharedFlow<PackageGone> = _removed.asSharedFlow()
    private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 32)
    /** Packages which were installed, updated or removed. */
    val changed: SharedFlow<String> = _changed.asSharedFlow()
    private val reload = Channel<Unit>(Channel.CONFLATED)

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(pkg: String, user: UserHandle) {
            _removed.tryEmit(PackageGone(pkg, serial(user))); touched(pkg)
        }
        override fun onPackageAdded(pkg: String, user: UserHandle) = touched(pkg)
        override fun onPackageChanged(pkg: String, user: UserHandle) = touched(pkg)
        override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        private fun touched(pkg: String) { _changed.tryEmit(pkg); refresh() }
        // "Unavailable" is temporary (SD card, update in progress): keep the icons on the home screen.
        override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        override fun onPackagesSuspended(p: Array<out String>, user: UserHandle) = refresh()
        override fun onPackagesUnsuspended(p: Array<out String>, user: UserHandle) = refresh()
    }

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        scope.launch(io) { for (x in reload) _apps.value = load() }
        refresh()
    }

    fun refresh() { reload.trySend(Unit) }

    fun serial(user: UserHandle) = users.getSerialNumberForUser(user)
    fun user(serial: Long): UserHandle? = users.getUserForSerialNumber(serial)
    fun keyOf(c: ComponentName, user: UserHandle) = AppKey(c.packageName, c.className, serial(user))
    fun app(key: AppKey?) = key?.let { k -> _apps.value?.firstOrNull { it.key == k } }

    private fun load(): List<AppInfo> = launcherApps.profiles.flatMap { user ->
        val sn = serial(user)
        runCatching { launcherApps.getActivityList(null, user) }.onFailure { Log.w(TAG, "Profile $sn unreadable", it) }.getOrDefault(emptyList())
            .map { it.toInfo(user, sn) }
    }.filter { it.key.pkg != context.packageName }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

    private fun LauncherActivityInfo.toInfo(user: UserHandle, sn: Long): AppInfo {
        val ai = applicationInfo
        return AppInfo(
            key = AppKey(componentName.packageName, componentName.className, sn), label = label?.toString().orEmpty().ifBlank { componentName.packageName },
            userHandle = user, category = AppCategorizer.categorize(componentName.packageName, ai.category, ai.flags),
            isWork = user != Process.myUserHandle(), isSuspended = ai.flags and ApplicationInfo.FLAG_SUSPENDED != 0,
            isSystem = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0 && ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0,
            installedAt = firstInstallTime,
            updatedAt = runCatching { context.packageManager.getPackageInfo(componentName.packageName, 0).lastUpdateTime }.getOrDefault(firstInstallTime),
        )
    }

    fun activityInfo(key: AppKey): LauncherActivityInfo? {
        val u = user(key.user) ?: return null
        return runCatching { launcherApps.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(key.component), u) }.getOrNull()
    }

    /** Launch from [bounds] so the window grows out of the icon. */
    fun launch(key: AppKey, view: View?, bounds: Rect?): Boolean {
        val u = user(key.user) ?: return false
        return guarded { launcherApps.startMainActivity(key.component, u, bounds, options(view, bounds)) }
    }

    private fun options(view: View?, b: Rect?): Bundle? {
        if (view == null || b == null || b.isEmpty) return null
        val at = IntArray(2).also(view::getLocationOnScreen)
        return ActivityOptions.makeClipRevealAnimation(view, b.left - at[0], b.top - at[1], b.width(), b.height()).toBundle()
    }

    private inline fun guarded(block: () -> Unit) = try { block(); true }
    catch (e: ActivityNotFoundException) { Log.w(TAG, "Launch failed", e); false }
    catch (e: SecurityException) { Log.w(TAG, "Launch refused", e); false }
    catch (e: IllegalStateException) { Log.w(TAG, "Profile locked", e); false }

    val canReadShortcuts get() = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    /** Shortcuts are only readable while this app is the default launcher; otherwise the list is empty. */
    suspend fun shortcuts(pkg: String, user: UserHandle, pinnedOnly: Boolean = false): List<ShortcutInfo> = withContext(io) {
        if (!canReadShortcuts) return@withContext emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(
            if (pinnedOnly) LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            else LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        runCatching { launcherApps.getShortcuts(q, user) }.getOrNull().orEmpty().filter { it.isEnabled }.sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
    }

    suspend fun allShortcuts(): List<ShortcutInfo> = withContext(io) {
        if (!canReadShortcuts) return@withContext emptyList()
        val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        launcherApps.profiles.flatMap { u -> runCatching { launcherApps.getShortcuts(q, u) }.getOrNull().orEmpty() }.filter { it.isEnabled }
    }

    fun shortcutIcon(s: ShortcutInfo) = runCatching { launcherApps.getShortcutIconDrawable(s, context.resources.displayMetrics.densityDpi) }.getOrNull()

    fun launchShortcut(pkg: String, id: String, user: UserHandle, view: View?, bounds: Rect?) =
        guarded { launcherApps.startShortcut(pkg, id, bounds, options(view, bounds), user) }

    /** The system replaces the whole pinned set of a package, so existing pins are read first. */
    suspend fun pinShortcut(s: ShortcutInfo) = withContext(io) {
        val now = shortcuts(s.`package`, s.userHandle, pinnedOnly = true).map { it.id }
        guarded { launcherApps.pinShortcuts(s.`package`, (now + s.id).distinct(), s.userHandle) }
    }

    fun openAppInfo(key: AppKey, bounds: Rect?) {
        val u = user(key.user) ?: return
        guarded { launcherApps.startAppDetailsActivity(key.component, u, bounds, null) }
    }

    /** Opens the system's uninstall prompt. Only the user's tap there removes anything. */
    fun requestUninstall(key: AppKey): Boolean {
        val u = user(key.user) ?: return false
        return guarded {
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", key.pkg, null)).putExtra(Intent.EXTRA_USER, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun workProfile(): UserHandle? = launcherApps.profiles.firstOrNull { it != Process.myUserHandle() }
    fun isWorkPaused() = workProfile()?.let(users::isQuietModeEnabled) ?: false
    fun setWorkPaused(paused: Boolean): Boolean {
        val u = workProfile() ?: return false
        if (Build.VERSION.SDK_INT < 28) return false
        return guarded { users.requestQuietModeEnabled(paused, u) }
    }

    fun isDefaultLauncher(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName
    }

    private companion object { const val TAG = "AppRepository" }
}
