package com.uxlancher.launcher

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.view.accessibility.AccessibilityEvent
import com.uxlancher.launcher.core.LauncherAction
import com.uxlancher.launcher.design.Glyphs
import com.uxlancher.launcher.search.FileQuery
import com.uxlancher.launcher.search.FileSource
import com.uxlancher.launcher.search.FoundFile
import com.uxlancher.launcher.search.FoundMessage
import com.uxlancher.launcher.search.MessageSource
import com.uxlancher.launcher.settings.Access
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object Flavor {
    const val FULL = true
    fun files(c: Context): FileSource? = AllFiles(c)
    fun messages(c: Context): MessageSource? = Messages(c)
    /** Returns false when the service is off. */
    fun perform(a: LauncherAction): Boolean = GestureService.current?.run(a) ?: false
    /** Whether restricted apps can also be closed when they were opened outside the launcher. */
    fun enforcing() = GestureService.current != null
    fun watch(on: Boolean) = GestureService.watch(on)
    fun context(): Context? = GestureService.current
    fun goHome() { GestureService.current?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
    fun endInBackground(c: Context, pkg: String) { runCatching { c.getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses(pkg) } }
    val access = listOf(
        Access("files", "All files", "Finds any file on shared storage in search. File names are looked up on this phone only.", "Search covers the folders you add.", Glyphs.File, if (Build.VERSION.SDK_INT < 30) Manifest.permission.READ_EXTERNAL_STORAGE else null,
            if (Build.VERSION.SDK_INT >= 30) ({ c -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", c.packageName, null)) }) else null, AllFiles::allowed),
        Access("sms", "Text messages", "Finds text messages in search. Messages are read on this phone, only while you search, and never sent or kept.", "Messages are not searched.", Glyphs.Message, Manifest.permission.READ_SMS),
        Access("service", "Gestures and limits service", "Android needs an accessibility service before a gesture can open notifications or lock the screen, and before the launcher can close a restricted app that was opened somewhere else. For that it sees which app is in front, only while you use focus modes, limits or locks. It cannot read what is on your screen.", "Those gestures do nothing, and restrictions work only for apps opened from Home.", Glyphs.Hand, screen = { Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) }, granted = { GestureService.current != null }),
    )
}

class GestureService : AccessibilityService() {
    override fun onServiceConnected() { current = this; listen(); graph.enforcer.connected() }
    /** Asks for window changes only while a rule needs them. */
    private fun listen() { serviceInfo = serviceInfo?.apply { eventTypes = if (wanted) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0 } ?: return }
    override fun onUnbind(intent: Intent?): Boolean { current = null; return super.onUnbind(intent) }
    override fun onDestroy() { current = null; super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) { if (e?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) graph.enforcer.front(e.packageName?.toString() ?: return, e.className == BlockActivity::class.java.name) }
    override fun onInterrupt() = Unit

    fun run(a: LauncherAction): Boolean = when (a) {
        LauncherAction.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        LauncherAction.QUICK_SETTINGS -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        LauncherAction.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        LauncherAction.LOCK_SCREEN -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        else -> false
    }
    companion object { @Volatile var current: GestureService? = null; private set
        private var wanted = false
        fun watch(on: Boolean) { wanted = on; current?.listen() } }
}

class AllFiles(private val c: Context) : FileSource {
    override fun available() = allowed(c)
    override suspend fun find(q: FileQuery): List<FoundFile> = withContext(Dispatchers.IO) {
        val uri = MediaStore.Files.getContentUri("external"); val args = ArrayList<String>(); val where = ArrayList<String>()
        // The database narrows by the first word, then the shared matcher decides.
        q.text.split(' ').firstOrNull { it.isNotBlank() }?.let { where += "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"; args += "%${like(it)}%" }
        q.from?.let { where += "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"; args += it.atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond().toString() }
        q.to?.let { where += "${MediaStore.Files.FileColumns.DATE_MODIFIED} < ?"; args += it.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond().toString() }
        where += "${MediaStore.Files.FileColumns.MIME_TYPE} IS NOT NULL"
        @Suppress("DEPRECATION") val cols = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.DATE_MODIFIED, MediaStore.Files.FileColumns.DATA)
        val out = ArrayList<FoundFile>(); val root = Environment.getExternalStorageDirectory().path + "/"
        c.contentResolver.query(uri, cols, where.joinToString(" AND "), args.toTypedArray(), "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { r ->
            var seen = 0
            while (r.moveToNext() && out.size < q.limit && seen++ < 3000) {
                val name = r.getString(1) ?: continue; val modified = r.getLong(3) * 1000
                if (q.matches(name, r.getString(2), modified)) out += FoundFile(name, ContentUris.withAppendedId(uri, r.getLong(0)), r.getString(2), modified, r.getString(4).orEmpty().removePrefix(root).substringBeforeLast('/', ""))
            }
        }
        out
    }
    companion object { fun allowed(c: Context) = if (Build.VERSION.SDK_INT >= 30) runCatching { Environment.isExternalStorageManager() }.getOrDefault(false) else c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED }
}

class Messages(private val c: Context) : MessageSource {
    override fun available() = c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    override suspend fun find(text: String, limit: Int): List<FoundMessage> = withContext(Dispatchers.IO) {
        val p = "%${like(text)}%"; val out = ArrayList<FoundMessage>()
        c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE), "${Telephony.Sms.BODY} LIKE ? ESCAPE '\\' OR ${Telephony.Sms.ADDRESS} LIKE ? ESCAPE '\\'", arrayOf(p, p), "${Telephony.Sms.DATE} DESC")
            ?.use { r -> while (r.moveToNext() && out.size < limit) out += FoundMessage(r.getLong(0), r.getString(1).orEmpty(), r.getString(2).orEmpty(), r.getLong(3)) }
        out
    }
}

internal fun like(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
