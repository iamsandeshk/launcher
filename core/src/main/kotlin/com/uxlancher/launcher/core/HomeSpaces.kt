package com.uxlancher.launcher.core

import android.content.Context
import androidx.room.Room
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Pages and dock that belong to one focus. Each has a database file of its own, so nothing that happens during a focus can
 * touch the usual Home Screen, and a crash in the middle of a switch has nothing to undo.
 */
class HomeSpaces(private val c: Context) {
    private val open = ConcurrentHashMap<String, Pair<LauncherDb, LayoutRepository>>()
    private fun name(id: String): String { require(FocusMode.validId.matches(id)); return "focus-$id.db" }
    private fun snapshot(id: String) = File(c.filesDir, "focus-$id-layout.json")
    @Synchronized fun of(id: String): LayoutRepository = open.getOrPut(id) { val db = Room.databaseBuilder(c, LauncherDb::class.java, name(id)).build(); db to LayoutRepository(db, snapshot(id)) }.second
    fun exists(id: String) = open.containsKey(id) || c.getDatabasePath(name(id)).exists() || snapshot(id).exists()
    /** Every layout that was ever made for one of [ids]. */
    fun all(ids: List<String>) = ids.filter(::exists).associateWith(::of)
    /** Returns the widget ids to release. */
    suspend fun delete(id: String): List<Int> {
        if (!exists(id)) return emptyList()
        val ids = of(id).snapshot().items.map { it.widgetId }.filter { it != 0 }
        synchronized(this) { open.remove(id)?.first?.close(); c.deleteDatabase(name(id)); snapshot(id).delete() }
        return ids
    }
}

/** What is left of a layout when some apps are hidden: folders shrink, and empty ones go. The stored layout is not changed. */
fun HomeLayout.without(hidden: Set<String>): HomeLayout {
    if (hidden.isEmpty()) return this
    // Widgets of a hidden app would still show what is in it.
    val packages = hidden.map { it.substringBefore('/') }.toSet()
    val kept = items.filter { it.widgetProvider == null || it.widgetProvider.substringBefore('/') !in packages }.filter { it.app == null || it.type != ItemType.APP && it.type != ItemType.SHORTCUT || it.app !in hidden }
    val used = kept.map { it.container }.toSet()
    return HomeLayout(pages, kept.filter { it.type != ItemType.FOLDER && it.type != ItemType.STACK || it.id in used })
}
