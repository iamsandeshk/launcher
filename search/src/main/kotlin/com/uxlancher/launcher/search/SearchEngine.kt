package com.uxlancher.launcher.search

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent as AIntent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Log
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.AppRepository
import com.uxlancher.launcher.core.LauncherSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import kotlin.coroutines.coroutineContext

enum class SectionKind(val title: String) {
    ANSWER("Answer"), APPS("Apps"), SHORTCUTS("Shortcuts"), CONTACTS("Contacts"), SETTINGS("Settings"), MESSAGES("Messages"), FILES("Files"), WEB("Web"),
}

sealed interface Target {
    data class App(val app: AppInfo) : Target
    data class Shortcut(val pkg: String, val id: String, val app: AppInfo) : Target
    data class Open(val intent: AIntent) : Target
    data class Copy(val text: String) : Target
    data class Launcher(val route: String) : Target
}

data class SearchResult(val id: String, val kind: SectionKind, val title: String, val subtitle: String = "", val score: Float = 0f, val target: Target, val app: AppInfo? = null, val phone: String? = null)
data class SearchSection(val kind: SectionKind, val results: List<SearchResult>)

data class FoundFile(val name: String, val uri: Uri, val mime: String?, val modified: Long, val where: String)
data class FileQuery(val text: String, val kind: FileKind?, val from: LocalDate?, val to: LocalDate?, val limit: Int = 12) {
    fun matches(name: String, mime: String?, modified: Long): Boolean {
        if (kind != null && !(mime?.startsWith(kind.mime) == true && (kind != FileKind.DOCUMENT || name.substringAfterLast('.', "").lowercase() in kind.ext)) && name.substringAfterLast('.', "").lowercase() !in kind.ext) return false
        val d = java.time.Instant.ofEpochMilli(modified).atZone(ZoneId.systemDefault()).toLocalDate()
        if (from != null && d < from || to != null && d > to) return false
        return text.isBlank() || Fuzzy.score(text, name) >= 0.5f
    }
}
/** Implemented per flavor: "play" only sees folders the user picked, "full" can see all shared storage. */
interface FileSource { fun available(): Boolean; suspend fun find(q: FileQuery): List<FoundFile> }
data class FoundMessage(val id: Long, val from: String, val body: String, val date: Long)
/** Present in the "full" flavor only. */
interface MessageSource { fun available(): Boolean; suspend fun find(text: String, limit: Int): List<FoundMessage> }

/** Folders which the user granted with the system folder picker. */
class PickedFolders(private val context: Context, private val io: CoroutineDispatcher = Dispatchers.IO) : FileSource {
    private var index: List<FoundFile> = emptyList(); private var builtAt = 0L; private var builtFor = emptySet<Uri>()
    private val lock = Mutex()
    fun folders(): List<Uri> = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map { it.uri }
    override fun available() = folders().isNotEmpty()

    override suspend fun find(q: FileQuery): List<FoundFile> = lock.withLock {
        val f = folders().toSet()
        if (f != builtFor || System.currentTimeMillis() - builtAt > 5 * 60_000) { index = withContext(io) { f.flatMap { walk(it) } }; builtAt = System.currentTimeMillis(); builtFor = f }
        index.asSequence().filter { q.matches(it.name, it.mime, it.modified) }.sortedByDescending { it.modified }.take(q.limit).toList()
    }

    private suspend fun walk(tree: Uri): List<FoundFile> {
        val out = ArrayList<FoundFile>()
        val queue = ArrayDeque(listOf(Triple(DocumentsContract.getTreeDocumentId(tree), "", 0)))
        // Bounded, so that a huge folder cannot stall search or fill memory.
        while (queue.isNotEmpty() && out.size < 5000) {
            coroutineContext.ensureActive()
            val (id, path, depth) = queue.removeFirst()
            runCatching {
                context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 6 && !name.startsWith(".")) queue += Triple(c.getString(0), "$path$name/", depth + 1) }
                        else out += FoundFile(name, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(2), c.getLong(3), path)
                    }
                }
            }.onFailure { if (it is CancellationException) throw it; Log.w("PickedFolders", "Folder unreadable", it) }
        }
        return out
    }
}

object SettingsIndex {
    class Entry(val title: String, val words: String, val action: String?, val route: String? = null)
    val entries = listOf(
        Entry("Wi-Fi", "internet network wireless", Settings.ACTION_WIFI_SETTINGS), Entry("Bluetooth", "headphones pair devices", Settings.ACTION_BLUETOOTH_SETTINGS), Entry("Airplane mode", "flight offline", Settings.ACTION_AIRPLANE_MODE_SETTINGS),
        Entry("Mobile network", "data sim roaming cellular", Settings.ACTION_NETWORK_OPERATOR_SETTINGS), Entry("Data usage", "mobile limit", "android.settings.DATA_USAGE_SETTINGS"), Entry("NFC", "tap pay contactless", Settings.ACTION_NFC_SETTINGS), Entry("VPN", "private network", Settings.ACTION_VPN_SETTINGS),
        Entry("Display", "brightness screen timeout font night dark", Settings.ACTION_DISPLAY_SETTINGS), Entry("Sound", "volume ringtone vibration", Settings.ACTION_SOUND_SETTINGS), Entry("Battery saver", "power charge", Settings.ACTION_BATTERY_SAVER_SETTINGS),
        Entry("Storage", "space free memory", Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Entry("Apps", "applications uninstall force stop", Settings.ACTION_APPLICATION_SETTINGS), Entry("Default apps", "browser launcher home", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Entry("Notifications", "alerts app notifications", "android.settings.NOTIFICATION_SETTINGS"), Entry("Do not disturb", "silent quiet zen", "android.settings.ZEN_MODE_SETTINGS"), Entry("Location", "gps maps", Settings.ACTION_LOCATION_SOURCE_SETTINGS), Entry("Security", "lock screen fingerprint password pin face", Settings.ACTION_SECURITY_SETTINGS),
        Entry("Privacy", "permissions camera microphone", Settings.ACTION_PRIVACY_SETTINGS), Entry("Accessibility", "talkback magnification captions", Settings.ACTION_ACCESSIBILITY_SETTINGS), Entry("Language", "locale region", Settings.ACTION_LOCALE_SETTINGS), Entry("Keyboard", "input autocorrect", Settings.ACTION_INPUT_METHOD_SETTINGS),
        Entry("Date and time", "clock timezone", Settings.ACTION_DATE_SETTINGS), Entry("Accounts", "sync google", Settings.ACTION_SYNC_SETTINGS), Entry("Cast", "screen mirror tv", Settings.ACTION_CAST_SETTINGS), Entry("Print", "printer", Settings.ACTION_PRINT_SETTINGS), Entry("Developer options", "usb debugging", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Entry("About phone", "version android update model", Settings.ACTION_DEVICE_INFO_SETTINGS),
        Entry("Launcher: Wallpaper", "background picture", null, "wallpaper"), Entry("Launcher: Home Screen", "grid dock pages lock transition columns", null, "home"), Entry("Launcher: Icons", "icon pack shape size labels dots", null, "icons"), Entry("Launcher: App drawer", "layout library bubbles hide", null, "drawer"),
        Entry("Launcher: Gestures", "swipe double tap pinch", null, "gestures"), Entry("Launcher: Assistant", "ai gemini gemma model daily flow quiet hours", null, "assistant"), Entry("Launcher: Backup", "restore export", null, "backup"),
    )
    fun find(q: String): List<SearchResult> = entries.mapNotNull { e ->
        val s = maxOf(Fuzzy.score(q, e.title.removePrefix("Launcher: ")), Fuzzy.score(q.removeSuffix("settings").trim(), e.title), e.words.split(' ').maxOf { if (Fuzzy.fold(q).length >= 3) Fuzzy.score(q, it) * 0.75f else 0f })
        if (s < 0.55f) null else SearchResult("set:${e.title}", SectionKind.SETTINGS, e.title, if (e.route != null) "UX Launcher" else "Android settings", s,
            e.route?.let { Target.Launcher(it) } ?: Target.Open(AIntent(e.action)))
    }.sortedByDescending { it.score }.take(4)
}

class SearchEngine(
    private val context: Context, private val apps: AppRepository, private val money: CurrencyRepository,
    private val files: List<FileSource>, private val messages: MessageSource?,
    private val io: CoroutineDispatcher = Dispatchers.IO, private val today: () -> LocalDate = LocalDate::now,
) {
    /** Emits as soon as each source answers, so apps never wait for files or the network. Cancel by collecting a new query. */
    fun search(raw: String, s: LauncherSettings, hidden: Set<String>, usage: Map<String, Int>): Flow<List<SearchSection>> = channelFlow {
        val q = QueryUnderstanding.parse(raw, today())
        val found = java.util.EnumMap<SectionKind, List<SearchResult>>(SectionKind::class.java)
        val lock = Mutex()
        suspend fun put(k: SectionKind, r: List<SearchResult>) = lock.withLock {
            if (r.isEmpty() && k !in found) return@withLock
            found[k] = r
            send(found.entries.filter { it.value.isNotEmpty() }.map { SearchSection(it.key, it.value) })
        }
        fun source(k: SectionKind, vararg scopes: Scope, f: suspend () -> List<SearchResult>) {
            if (q.scope != Scope.ALL && q.scope !in scopes) return
            launch(io) {
                val r = try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("SearchEngine", "$k failed", e); emptyList() }
                put(k, r)
            }
        }
        send(emptyList())
        source(SectionKind.ANSWER) { answers(raw) }
        source(SectionKind.APPS, Scope.APPS) { findApps(q.text, hidden, usage) }
        if (q.text.length >= 2) source(SectionKind.SHORTCUTS, Scope.APPS) { shortcuts(q.text, hidden) }
        if (s.searchContacts && q.text.length >= 2) source(SectionKind.CONTACTS, Scope.CONTACTS) { contacts(q.text) }
        if (q.text.length >= 2) source(SectionKind.SETTINGS, Scope.SETTINGS) { SettingsIndex.find(q.text) }
        if (s.searchMessages && messages?.available() == true && q.text.length >= 3) source(SectionKind.MESSAGES, Scope.MESSAGES) {
            messages.find(q.text, 6).map { m -> SearchResult("msg:${m.id}", SectionKind.MESSAGES, m.from, m.body.replace('\n', ' ').take(140) + " · " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(m.date)),
                target = Target.Open(AIntent(AIntent.ACTION_VIEW, Uri.parse("sms:" + Uri.encode(m.from))))) }
        }
        if (s.searchFiles && (q.text.length >= 3 || q.kind != null || q.from != null)) source(SectionKind.FILES, Scope.FILES) {
            files.filter { it.available() }.flatMap { it.find(FileQuery(q.text, q.kind, q.from, q.to)) }.distinctBy { it.name to it.modified }.sortedByDescending { it.modified }.take(12).map { f ->
                SearchResult("file:${f.uri}", SectionKind.FILES, f.name, listOf(f.where.trimEnd('/'), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(f.modified))).filter { it.isNotBlank() }.joinToString(" · "),
                    target = Target.Open(AIntent(AIntent.ACTION_VIEW).setDataAndType(f.uri, f.mime ?: "*/*").addFlags(AIntent.FLAG_GRANT_READ_URI_PERMISSION)))
            }
        }
        if (s.searchWeb && q.text.isNotBlank()) source(SectionKind.WEB, Scope.WEB) { listOf(web(if (q.scope == Scope.WEB) q.text else raw.trim(), s.webSearchUrl)) }
    }

    private suspend fun answers(raw: String): List<SearchResult> = buildList {
        Calculator.eval(raw)?.let { v -> val t = Calculator.format(v); add(answer("calc", t, "${raw.trim()} =", t)) }
        Units.convert(raw)?.let { c -> val t = "${Calculator.format(round(c.to))} ${c.toUnit}"; add(answer("unit", t, "${Calculator.format(c.from)} ${c.fromUnit} =", t)) }
        MoneyParser.parse(raw)?.let { m ->
            money.convert(m)?.let { r ->
                val t = "%,.2f %s".format(r.value, m.to)
                val at = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(r.fetchedAt))
                add(answer("money", t, "%,.2f %s = · rate of %s, updated %s%s".format(m.amount, m.from, r.asOf, at, if (r.stale) " (offline, may be old)" else ""), t))
            }
        }
    }
    private fun round(v: Double) = java.math.BigDecimal(v).round(java.math.MathContext(7)).toDouble()
    private fun answer(id: String, title: String, sub: String, copy: String) = SearchResult(id, SectionKind.ANSWER, title, sub, 1f, Target.Copy(copy))

    private fun findApps(q: String, hidden: Set<String>, usage: Map<String, Int>): List<SearchResult> = rankApps(q, apps.apps.value.orEmpty().filter { it.key.toString() !in hidden }, usage).map { (a, s) ->
        SearchResult("app:${a.key}", SectionKind.APPS, a.label, if (a.isWork) "Work" else "", s, Target.App(a), a)
    }

    private suspend fun shortcuts(q: String, hidden: Set<String>): List<SearchResult> {
        val byPkg = apps.apps.value.orEmpty().filter { it.key.toString() !in hidden }.associateBy { it.key.pkg to it.userHandle }
        return apps.allShortcuts().mapNotNull { s ->
            val app = byPkg[s.`package` to s.userHandle] ?: return@mapNotNull null
            val label = (s.longLabel ?: s.shortLabel)?.toString() ?: return@mapNotNull null
            val sc = maxOf(Fuzzy.score(q, label), Fuzzy.score(q, "${app.label} $label"))
            if (sc < 0.7f) null else SearchResult("sc:${s.`package`}:${s.id}", SectionKind.SHORTCUTS, label, app.label, sc, Target.Shortcut(s.`package`, s.id, app), app)
        }.sortedByDescending { it.score }.take(5)
    }

    private fun contacts(q: String): List<SearchResult> {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val c = ContactsContract.Contacts.CONTENT_FILTER_URI.buildUpon().appendEncodedPath(Uri.encode(q)).build()
        val out = ArrayList<SearchResult>()
        context.contentResolver.query(c, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.HAS_PHONE_NUMBER), null, null, null)?.use { cur ->
            while (cur.moveToNext() && out.size < 6) {
                val name = cur.getString(2) ?: continue
                val phone = if (cur.getInt(3) > 0) phone(cur.getLong(0)) else null
                out += SearchResult("con:${cur.getString(1)}", SectionKind.CONTACTS, name, phone.orEmpty(), Fuzzy.score(q, name), Target.Open(AIntent(AIntent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(cur.getLong(0), cur.getString(1)))), phone = phone)
            }
        }
        return out.sortedByDescending { it.score }
    }
    private fun phone(id: Long): String? = context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
        arrayOf(id.toString()), "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC")?.use { if (it.moveToFirst()) it.getString(0) else null }

    companion object {
        /** Match quality first; how often an app is opened only breaks near-ties. */
        fun rankApps(q: String, apps: List<AppInfo>, usage: Map<String, Int>, limit: Int = 8): List<Pair<AppInfo, Float>> = apps.mapNotNull { a ->
            val s = maxOf(Fuzzy.score(q, a.label), if (q.length >= 3) a.key.pkg.split('.').drop(1).maxOfOrNull { Fuzzy.score(q, it) * 0.6f } ?: 0f else 0f)
            if (s < 0.27f) null else a to (s + (kotlin.math.ln(1f + (usage[a.key.toString()] ?: 0)) * 0.02f).coerceAtMost(0.1f))
        }.sortedWith(compareByDescending<Pair<AppInfo, Float>> { it.second }.thenBy { it.first.label.lowercase() }).take(limit)

        private val site = Regex("^(?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:[/?#]\\S*)?$", RegexOption.IGNORE_CASE)
        fun web(q: String, template: String): SearchResult {
            if (site.matches(q)) return SearchResult("web", SectionKind.WEB, "Open $q", "Website", target = Target.Open(AIntent(AIntent.ACTION_VIEW, Uri.parse(if (q.startsWith("http", true)) q else "https://$q"))))
            return SearchResult("web", SectionKind.WEB, "Search the web for “$q”", Uri.parse(template).host.orEmpty(), target = Target.Open(AIntent(AIntent.ACTION_VIEW, Uri.parse(template.replace("%s", URLEncoder.encode(q, "UTF-8"))))))
        }
    }
}
