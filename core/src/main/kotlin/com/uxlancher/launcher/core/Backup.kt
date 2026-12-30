package com.uxlancher.launcher.core

import kotlinx.serialization.Serializable

@Serializable
data class BackupFile(
    val format: Int = FORMAT, val createdAt: Long, val settings: LauncherSettings, val layout: LayoutSnapshot,
    val apps: List<AppPref> = emptyList(), val tasks: List<TaskEntity> = emptyList(),
) { companion object { const val FORMAT = 1 } }

class BackupException(message: String) : Exception(message)

class BackupManager(private val settings: SettingsStore, private val layout: LayoutRepository, private val db: LauncherDb, private val tasks: TaskRepository, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun export(): String = LauncherJson.encodeToString(BackupFile.serializer(),
        BackupFile(createdAt = now(), settings = settings.current(), layout = layout.snapshot(), apps = db.apps().prefsNow(), tasks = tasks.allNow()))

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
