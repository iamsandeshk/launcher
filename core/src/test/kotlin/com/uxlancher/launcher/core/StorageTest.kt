package com.uxlancher.launcher.core

import android.app.Application
import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StorageTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var db: LauncherDb
    private lateinit var repo: LayoutRepository
    private fun app(n: String) = ItemEntity(type = ItemType.APP, container = Container.DESKTOP, app = "p.$n/c#0")
    private fun widget(n: String, id: Int) = ItemEntity(type = ItemType.WIDGET, container = Container.DESKTOP, widgetId = id, widgetProvider = "p.$n/w", w = 2, h = 2)
    private suspend fun now() = repo.layout.first()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ctx, LauncherDb::class.java).build()
        repo = LayoutRepository(db, java.io.File(tmp.root, "layout.json"))
    }
    @After fun close() = db.close()

    private suspend fun seedPage(): Long { repo.seed(listOf(AppKey("d", "c")), emptyList(), 4, 4); return now().pages.last().id }

    @Test fun seedIsIdempotent() = runTest { seedPage(); seedPage(); assertEquals(2, now().pages.size); assertEquals(1, now().dock.size) }

    @Test fun foldersFormAndDissolve() = runTest {
        val p = seedPage()
        val a = repo.add(app("a"), 4, 4, p); val b = repo.add(app("b"), 4, 4, p); val c = repo.add(app("c"), 4, 4, p)
        val cell = now().item(b)!!.rect
        assertTrue(repo.combine(now().item(a)!!, b))
        val f = now().items.single { it.type == ItemType.FOLDER }
        assertEquals(cell, f.rect); assertEquals(listOf(b, a), now().children(f.id).map { it.id })
        assertTrue(repo.combine(now().item(c)!!, f.id)); assertEquals(3, now().children(f.id).size)
        repo.reorderIn(f.id, c, 0); assertEquals(c, now().children(f.id).first().id)
        assertTrue(repo.dropOnPage(now().item(c)!!, p, GridRect(3, 3), 4, 4))
        repo.remove(listOf(a))
        // One member left: the folder turns back into it, in the same cell.
        assertTrue(now().items.none { it.type == ItemType.FOLDER }); assertEquals(cell, now().item(b)!!.rect)
    }

    @Test fun widgetsStackButDoNotMixWithApps() = runTest {
        val p = seedPage()
        val a = repo.add(app("a"), 4, 4, p); val w1 = repo.add(widget("x", 11), 4, 4, p); val w2 = repo.add(widget("y", 12), 4, 4, p)
        assertFalse(repo.combine(now().item(a)!!, w1)); assertFalse(repo.combine(now().item(w1)!!, a))
        assertTrue(repo.combine(now().item(w2)!!, w1))
        val s = now().items.single { it.type == ItemType.STACK }
        assertEquals(2, s.w); assertEquals(listOf(11, 12), repo.remove(listOf(s.id)))
        assertFalse(repo.dropOnDock(widget("z", 13), 0, 5))
    }

    @Test fun dockRespectsLimitAndOrder() = runTest {
        val p = seedPage()
        val a = repo.add(app("a"), 4, 4, p); val b = repo.add(app("b"), 4, 4, p)
        assertTrue(repo.dropOnDock(now().item(a)!!, 0, 2)); assertFalse(repo.dropOnDock(now().item(b)!!, 0, 2))
        assertEquals(a, now().dock.first().id); assertEquals(listOf(0, 1), now().dock.map { it.rank })
    }

    @Test fun pagesReorderAndLastGridPageStays() = runTest {
        val p = seedPage(); val q = repo.addPage()
        repo.movePage(q, 0); assertEquals(q, now().pages.first().id); assertEquals(listOf(0, 1, 2), now().pages.map { it.position })
        assertNotNull(repo.deletePage(q)); assertNull(repo.deletePage(p))
    }

    @Test fun shrinkingTheGridKeepsEverything() = runTest {
        val p = seedPage()
        repeat(16) { repo.add(app("n$it"), 4, 4, p) }
        val before = now().items.size
        repo.repair(3, 3)
        assertEquals(before, now().items.size)
        now().pages.forEach { pg -> val r = now().page(pg.id).map { it.rect }; r.forEachIndexed { i, x -> assertTrue(x.inside(3, 3)); r.drop(i + 1).forEach { assertFalse(x.overlaps(it)) } } }
    }

    @Test fun repairRescuesDamagedRows() = runTest {
        val p = seedPage(); val d = db.layout()
        d.insert(app("over1").copy(pageId = p)); d.insert(app("over2").copy(pageId = p))
        d.insert(app("badpage").copy(pageId = 999)); d.insert(app("badfolder").copy(container = 777)); d.insert(app("out").copy(pageId = p, x = 50))
        repo.repair(4, 4)
        val l = now(); assertEquals(5, l.page(p).size); assertEquals(5, l.page(p).map { it.rect }.toSet().size)
    }

    @Test fun snapshotRestoresALostDatabase() = runTest {
        val p = seedPage(); repo.add(app("a"), 4, 4, p); val want = now()
        val db2 = Room.inMemoryDatabaseBuilder(ctx, LauncherDb::class.java).build()
        val again = LayoutRepository(db2, java.io.File(tmp.root, "layout.json"))
        assertTrue(again.recoverIfEmpty(4, 4)); assertEquals(want.items, again.layout.first().items); assertFalse(again.recoverIfEmpty(4, 4))
        db2.close()
    }

    @Test fun failedEditRollsBack() = runTest {
        val p = seedPage(); repo.add(app("a"), 4, 4, p); val before = now()
        // Fail inside the transaction, after the old layout was already cleared.
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER boom BEFORE INSERT ON items WHEN NEW.app = 'p.x/c#0' BEGIN SELECT RAISE(ABORT, 'boom'); END")
        val bad = LayoutSnapshot(before.pages, listOf(app("ok").copy(id = 1, pageId = p), app("x").copy(id = 2, pageId = p)))
        assertTrue(runCatching { repo.replaceAll(bad, 4, 4) }.isFailure)
        assertEquals(before, now())
    }

    @Test fun uninstallCleansUp() = runTest {
        val p = seedPage(); repo.add(app("a"), 4, 4, p); repo.add(widget("a", 9), 4, 4, p); repo.add(app("b"), 4, 4, p)
        assertEquals(listOf(9), repo.removePackage("p.a", 0)); assertEquals(listOf("p.b/c#0"), now().page(p).map { it.app })
    }

    @Test fun backupRoundTripAndRejectsGarbage() = runTest {
        val p = seedPage(); repo.add(app("a"), 4, 4, p); repo.add(widget("w", 3), 4, 4, p)
        val store = SettingsStore(DataStoreFactory.create(SettingsSerializer, scope = backgroundScope) { java.io.File(tmp.root, "s.json") }, backgroundScope)
        store.update { it.copy(columns = 5, rows = 5, userName = "Ada") }
        val tasks = TaskRepository(ctx, db.tasks()); tasks.add("Buy milk", null, false)
        db.apps().upsert(AppPref("p.a/c#0", hidden = true))
        val b = BackupManager(store, repo, db, tasks); val json = b.export()
        repo.remove(now().items.map { it.id }); store.update { LauncherSettings() }; db.apps().clearPrefs(); tasks.replaceAll(emptyList())
        b.restore(json)
        assertEquals("Ada", store.current().userName); assertEquals(2, now().page(p).size); assertEquals(0, now().items.first { it.type == ItemType.WIDGET }.widgetId)
        assertTrue(db.apps().prefsNow().single().hidden); assertEquals("Buy milk", tasks.allNow().single().title)
        val keep = now()
        for (bad in listOf("", "{}", "not json", json.replace("\"format\":1", "\"format\":99"))) assertThrows(BackupException::class.java) { BackupManager.parse(bad) }
        assertEquals(keep, now())
    }

    private fun focus(scope: kotlinx.coroutines.CoroutineScope, now: () -> Long = System::currentTimeMillis) = FocusRepository(ctx, DataStoreFactory.create(FocusSerializer, scope = scope) { java.io.File(tmp.root, "f${System.nanoTime()}.json") }, scope, now)

    @Test fun aFocusHasPagesOfItsOwn() = runTest {
        val p = seedPage(); repo.add(app("a"), 4, 4, p); val before = now(); val spaces = HomeSpaces(ctx); assertFalse(spaces.exists("work"))
        val w = spaces.of("work"); w.seed(emptyList(), listOf(AppKey("p.z", "c")), 4, 4); w.add(widget("w", 77), 4, 4)
        assertEquals(before, now()); assertTrue(spaces.exists("work")); assertEquals(listOf(77), spaces.delete("work")); assertFalse(spaces.exists("work")); assertTrue(spaces.of("work").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { spaces.of("../launcher") }; spaces.delete("work")
    }

    @Test fun focusSilencesThePhoneAndPutsItBack() = runTest {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java); org.robolectric.Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true); nm.setInterruptionFilter(1)
        val f = focus(backgroundScope); f.start("work"); assertEquals(2, nm.currentInterruptionFilter)
        assertNull("a locked focus is not replaced", f.mode("work") { it.copy(exit = ExitLock.WAIT) }.let { f.start("reading"); f.current().takeIf { it.session?.mode != "work" } })
        f.stop(); assertEquals(1, nm.currentInterruptionFilter)
        // The user changed it meanwhile: that stays.
        f.start("work"); nm.setInterruptionFilter(3); f.stop(); assertEquals(3, nm.currentInterruptionFilter)
    }

    @Test fun focusIsInTheBackupButNotWhatRuns() = runTest {
        seedPage(); val store = SettingsStore(DataStoreFactory.create(SettingsSerializer, scope = backgroundScope) { java.io.File(tmp.root, "s2.json") }, backgroundScope)
        val f = focus(backgroundScope); val spaces = HomeSpaces(ctx); spaces.of("reading").seed(emptyList(), listOf(AppKey("p.z", "c")), 4, 4)
        f.change { it.copy(note = "hello", rules = mapOf("p.a" to AppRule(30))) }; f.mode("work") { it.copy(name = "Office", wallpaper = it.photo) }; f.start("work")
        val b = BackupManager(store, repo, db, TaskRepository(ctx, db.tasks()), f, spaces); f.night(7, "only here"); val json = b.export(); assertFalse("only here" in json)
        // A locked focus is not left by restoring a file, and what was written at night outlives a restore.
        b.restore(json); assertNotNull(f.current().session); assertEquals("only here", f.current().nights.single().text)
        f.stop(); f.change { FocusState() }; spaces.of("reading").replaceAll(LayoutSnapshot(listOf(PageEntity(1, 0)), emptyList()), 4, 4); b.restore(json)
        f.current().let { assertNull(it.session); assertEquals("hello", it.note); assertEquals("Office", it.modes.first().name); assertNull(it.modes.first().wallpaper); assertEquals(30, it.rules["p.a"]!!.minutes) }
        assertEquals("p.z/c#0", spaces.of("reading").items().single().app); spaces.delete("reading")
        // A backup from version 1.0 has no focus part and leaves the modes alone.
        val old = LauncherJson.encodeToString(BackupFile.serializer(), BackupFile.serializer().let { BackupManager.parse(json).copy(focus = null, focusLayouts = emptyMap()) }); b.restore(old); assertEquals("hello", f.current().note)
    }

    @Test fun corruptSettingsFallBack() = runTest {
        val f = java.io.File(tmp.root, "bad.json").apply { writeText("{{{") }
        val ds = DataStoreFactory.create(SettingsSerializer, androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { LauncherSettings(onboarded = true) }, scope = backgroundScope) { f }
        assertTrue(ds.data.first().onboarded)
    }

    @Test fun usageCounts() = runTest { db.apps().touch("a", 1); db.apps().touch("a", 2); val u = db.apps().usage().first().single(); assertEquals(2, u.count); assertEquals(2L, u.lastUsed) }
}
