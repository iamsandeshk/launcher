package com.uxlancher.launcher.core

import kotlinx.serialization.Serializable

@Serializable
data class BackupFile(
    val format: Int = FORMAT, val createdAt: Long, val settings: LauncherSettings, val layout: LayoutSnapshot,
    val apps: List<AppPref> = emptyList(), val tasks: List<TaskEntity> = emptyList(),
    /** Focus modes, limits, history and the note; never what is running. Older backups do not have it. */
    val focus: FocusState? = null, val focusLayouts: Map<String, LayoutSnapshot> = emptyMap(),
) { companion object { const val FORMAT = 1 } }

class BackupException(message: String) : Exception(message)

class BackupManager(private val settings: SettingsStore, private val layout: LayoutRepository, private val db: LauncherDb, private val tasks: TaskRepository, private val focus: FocusRepository? = null, private val spaces: HomeSpaces? = null, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun export(): String { val f = focus?.current(); return LauncherJson.encodeToString(BackupFile.serializer(),
        BackupFile(createdAt = now(), settings = settings.current(), layout = layout.snapshot(), apps = db.apps().prefsNow(), tasks = tasks.allNow(),
            focus = f?.idle(), focusLayouts = f?.let { s -> spaces?.all(s.modes.map { it.id })?.mapValues { it.value.snapshot() } }.orEmpty())) }

    private fun FocusState.idle() = copy(nights = emptyList(), tokensUsed = emptyList(), session = null, timer = null, passes = emptyMap(), skipUntil = emptyMap(), silenced = 0, silencedBefore = 0, modes = modes.map { if (it.wallpaper == it.photo) it.copy(wallpaper = null) else it })

    /** Parses and validates everything before changing anything. Widget ids belong to one device, so slots are re-bound. */
    suspend fun restore(json: String) {
        val b = parse(json)
        val s = b.settings.sanitized().copy(onboarded = true)
        // A custom wallpaper photo lives in this app's private files and is not in the backup.
        val w = if (s.wallpaper.startsWith("preset:") || s.wallpaper == "system") s.wallpaper else LauncherSettings().wallpaper
        layout.replaceAll(b.layout.copy(items = b.layout.items.map { it.copy(widgetId = 0) }), s.columns, s.rows)
        db.apps().clearPrefs(); db.apps().upsertAll(b.apps)
        tasks.replaceAll(b.tasks.distinctBy { it.id })
        settings.update { s.copy(wallpaper = w) }
        // A backup must not be a way out of a locked focus.
        if (focus != null && b.focus != null && !focus.current().guarded) {
            val f = b.focus.sanitized().idle(); val ids = f.modes.map { it.id }
            // The level that a running focus has set stays known, so that it is put back now.
            val before = focus.current().modes.map { it.id }; focus.change { old -> f.copy(silenced = old.silenced, silencedBefore = old.silencedBefore, nights = old.nights, tokensUsed = old.tokensUsed) }
            (before - ids.toSet()).forEach { spaces?.delete(it) }
            if (spaces != null) for (id in ids) b.focusLayouts[id]?.takeIf { it.pages.isNotEmpty() }?.let { l -> spaces.of(id).replaceAll(l.copy(items = l.items.map { it.copy(widgetId = 0) }), s.columns, s.rows) }
        }
    }

    companion object {
        fun parse(json: String): BackupFile {
            val b = try { LauncherJson.decodeFromString<BackupFile>(json) } catch (e: IllegalArgumentException) { throw BackupException("This is not a UX Launcher backup.") }
            if (b.format > BackupFile.FORMAT) throw BackupException("This backup was made by a newer version of UX Launcher.")
            if (b.layout.pages.isEmpty()) throw BackupException("This backup has no Home Screen pages.")
            return b
        }
    }
}
