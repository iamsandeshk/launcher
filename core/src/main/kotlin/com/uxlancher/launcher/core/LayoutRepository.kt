package com.uxlancher.launcher.core

import android.util.AtomicFile
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class LayoutSnapshot(val pages: List<PageEntity>, val items: List<ItemEntity>)

data class HomeLayout(val pages: List<PageEntity>, val items: List<ItemEntity>) {
    private val byContainer = items.groupBy { it.container }
    private val byPage = byContainer[Container.DESKTOP].orEmpty().groupBy { it.pageId }
    val dock: List<ItemEntity> = byContainer[Container.DOCK].orEmpty().sortedBy { it.rank }
    fun page(id: Long) = byPage[id].orEmpty()
    fun children(id: Long) = byContainer[id].orEmpty().sortedBy { it.rank }
    fun item(id: Long) = items.firstOrNull { it.id == id }
    /** Where an app is shown, preferring [pageId]; used for the return-to-icon animation. */
    fun find(app: String, pageId: Long?): ItemEntity? {
        val hits = items.filter { it.app == app && it.type == ItemType.APP }
        return hits.firstOrNull { it.container == Container.DESKTOP && it.pageId == pageId }
            ?: hits.firstOrNull { it.container == Container.DOCK }
    }
}

/**
 * All home-screen edits. Each public call is a single transaction, so a crash or a kill leaves either the old layout or
 * the new one, never half of each. After every edit a JSON snapshot is written atomically; it restores the layout if the
 * database file itself is ever lost.
 */
class LayoutRepository(private val db: LauncherDb, private val snapshotFile: File) {
    private val dao = db.layout()
    val layout: Flow<HomeLayout> = combine(dao.pages(), dao.items(), ::HomeLayout).distinctUntilChanged()

    private suspend fun <T> edit(block: suspend () -> T): T {
        val r = db.withTransaction { block() }
        saveSnapshot()
        return r
    }

    private suspend fun saveSnapshot() = withContext(Dispatchers.IO) {
        val file = AtomicFile(snapshotFile)
        val bytes = LauncherJson.encodeToString(LayoutSnapshot.serializer(), snapshot()).encodeToByteArray()
        runCatching {
            val out = file.startWrite()
            try { out.write(bytes); file.finishWrite(out) } catch (e: java.io.IOException) { file.failWrite(out); throw e }
        }.onFailure { Log.w(TAG, "Snapshot not saved", it) }
        Unit
    }

    suspend fun snapshot() = db.withTransaction { LayoutSnapshot(dao.pagesNow(), dao.itemsNow()) }
    suspend fun items() = dao.itemsNow()
    suspend fun item(id: Long) = dao.item(id)
    suspend fun children(id: Long) = dao.inContainer(id)
    suspend fun isEmpty() = dao.pagesNow().isEmpty()

    /** Returns true if a snapshot was restored into an empty database. */
    suspend fun recoverIfEmpty(cols: Int, rows: Int): Boolean {
        if (!isEmpty()) return false
        val snap = withContext(Dispatchers.IO) {
            runCatching { LauncherJson.decodeFromString<LayoutSnapshot>(AtomicFile(snapshotFile).readFully().decodeToString()) }.getOrNull()
        } ?: return false
        if (snap.pages.isEmpty()) return false
        replaceAll(snap, cols, rows)
        return true
    }

    suspend fun replaceAll(s: LayoutSnapshot, cols: Int, rows: Int) {
        edit {
            dao.clearItems(); dao.clearPages()
            dao.insertPages(s.pages.distinctBy { it.id }); dao.insertAll(s.items.distinctBy { it.id })
            repairInTx(cols, rows)
        }
    }

    /** Fixes orphans, overlaps, out-of-grid items and dead containers. Run at start and after a grid change. */
    suspend fun repair(cols: Int, rows: Int) = edit { repairInTx(cols, rows) }

    private suspend fun repairInTx(cols: Int, rows: Int) {
        if (dao.pagesNow().none { it.kind == PageKind.GRID }) dao.insertPage(PageEntity(position = dao.pagesNow().size))
        dao.updatePages(dao.pagesNow().mapIndexed { i, p -> p.copy(position = i) })
        val pages = dao.pagesNow()
        val gridIds = pages.filter { it.kind == PageKind.GRID }.map { it.id }.toSet()
        val all = dao.itemsNow()
        val holders = all.filter { it.type == ItemType.FOLDER || it.type == ItemType.STACK }.map { it.id }.toSet()
        // Children whose folder is gone come back to the desktop instead of vanishing.
        val lost = all.filter {
            (it.container == Container.DESKTOP && it.pageId !in gridIds) ||
                (it.container > 0 && it.container !in holders) || (it.container <= 0 && it.container != Container.DESKTOP && it.container != Container.DOCK)
        }.toMutableList()
        for (page in gridIds) {
            val here = dao.onPage(page).associateBy { it.id }
            val fit = GridEngine.refit(here.mapValues { it.value.rect }, cols, rows)
            val moved = fit.placed.mapNotNull { (id, r) -> here.getValue(id).takeIf { it.rect != r }?.at(r) }
            if (moved.isNotEmpty()) dao.update(moved)
            lost += fit.overflow.map { here.getValue(it) }
        }
        // Park them off-page first so their stale cells do not count as occupied.
        val parked = lost.distinctBy { it.id }.map { it.copy(container = Container.DESKTOP, pageId = -1) }
        dao.update(parked)
        parked.forEach { placeAnywhere(it, cols, rows) }
        dao.inContainer(Container.DOCK).mapIndexed { i, it -> it.copy(rank = i) }.let { dao.update(it) }
        collapseHolders()
    }

    /** Empty folders and stacks disappear; a holder with one child turns back into that child. */
    private suspend fun collapseHolders() {
        for (h in dao.itemsNow().filter { it.type == ItemType.FOLDER || it.type == ItemType.STACK }) {
            val kids = dao.inContainer(h.id)
            when (kids.size) {
                0 -> dao.delete(listOf(h.id))
                1 -> {
                    dao.delete(listOf(h.id))
                    dao.update(listOf(kids[0].copy(container = h.container, pageId = h.pageId, x = h.x, y = h.y, w = h.w, h = h.h, rank = h.rank)))
                }
                else -> dao.update(kids.mapIndexed { i, k -> k.copy(rank = i) })
            }
        }
    }

    private suspend fun placeAnywhere(item: ItemEntity, cols: Int, rows: Int, prefer: Long? = null): Long {
        val w = item.w.coerceIn(1, cols); val h = item.h.coerceIn(1, rows)
        val pages = dao.pagesNow().filter { it.kind == PageKind.GRID }.sortedBy { if (it.id == prefer) -1 else it.position }
        for (p in pages) {
            val taken = dao.onPage(p.id).filter { it.id != item.id }.map { it.rect }
            GridEngine.findFree(w, h, taken, cols, rows)?.let { return store(item.copy(container = Container.DESKTOP, pageId = p.id).at(it)) }
        }
        val id = dao.insertPage(PageEntity(position = dao.pagesNow().size))
        return store(item.copy(container = Container.DESKTOP, pageId = id, x = 0, y = 0, w = w, h = h))
    }

    private suspend fun store(i: ItemEntity): Long = if (i.id == 0L) dao.insert(i) else { dao.update(listOf(i)); i.id }

    // Pages -------------------------------------------------------------------------------------------------------

    suspend fun addPage(kind: PageKind = PageKind.GRID, index: Int? = null): Long = edit {
        val pages = dao.pagesNow()
        if (kind == PageKind.SMART) pages.firstOrNull { it.kind == PageKind.SMART }?.let { return@edit it.id }
        val at = (index ?: pages.size).coerceIn(0, pages.size)
        dao.updatePages(pages.filter { it.position >= at }.map { it.copy(position = it.position + 1) })
        dao.insertPage(PageEntity(position = at, kind = kind))
    }

    /** Deletes a page and what is on it. The last grid page cannot be deleted. Returns the removed widget ids. */
    suspend fun deletePage(id: Long): List<Int>? = edit {
        val pages = dao.pagesNow()
        val p = pages.firstOrNull { it.id == id } ?: return@edit null
        if (p.kind == PageKind.GRID && pages.count { it.kind == PageKind.GRID } == 1) return@edit null
        val widgets = deleteTree(dao.onPage(id).map { it.id })
        dao.deletePage(id)
        dao.updatePages(pages.filter { it.id != id }.mapIndexed { i, e -> e.copy(position = i) })
        widgets
    }

    suspend fun movePage(id: Long, to: Int) = edit {
        val pages = dao.pagesNow().toMutableList()
        val from = pages.indexOfFirst { it.id == id }
        if (from < 0) return@edit
        pages.add(to.coerceIn(0, pages.size - 1), pages.removeAt(from))
        dao.updatePages(pages.mapIndexed { i, p -> p.copy(position = i) })
    }

    // Items -------------------------------------------------------------------------------------------------------

    suspend fun add(item: ItemEntity, cols: Int, rows: Int, preferPage: Long? = null): Long =
        edit { placeAnywhere(item.copy(id = 0), cols, rows, preferPage) }

    /** Drop on the desktop, pushing neighbours aside. A new item has id 0. False means there was no room. */
    suspend fun dropOnPage(item: ItemEntity, pageId: Long, rect: GridRect, cols: Int, rows: Int): Boolean = edit {
        if (dao.pagesNow().none { it.id == pageId && it.kind == PageKind.GRID }) return@edit false
        val here = dao.onPage(pageId).associateBy { it.id }
        val next = GridEngine.place(item.id, rect, here.mapValues { it.value.rect }, cols, rows) ?: return@edit false
        dao.update(next.filterKeys { it != item.id }.mapNotNull { (id, r) -> here.getValue(id).takeIf { it.rect != r }?.at(r) })
        store(item.copy(container = Container.DESKTOP, pageId = pageId, rank = 0).at(rect))
        rerankDock(); collapseHolders()
        true
    }

    suspend fun dropOnDock(item: ItemEntity, index: Int, max: Int): Boolean = edit {
        if (item.type == ItemType.WIDGET || item.type == ItemType.STACK) return@edit false
        val dock = dao.inContainer(Container.DOCK).filter { it.id != item.id }.toMutableList()
        if (dock.size >= max) return@edit false
        val at = index.coerceIn(0, dock.size)
        val id = store(item.copy(container = Container.DOCK, pageId = 0, x = 0, y = 0, w = 1, h = 1, rank = at))
        dock.add(at, dao.item(id)!!)
        dao.update(dock.mapIndexed { i, e -> e.copy(rank = i) })
        collapseHolders()
        true
    }

    /** Drop [item] on another icon or widget: joins its folder or stack, or makes a new one in the target's place. */
    suspend fun combine(item: ItemEntity, targetId: Long): Boolean = edit {
        val target = dao.item(targetId) ?: return@edit false
        if (target.id == item.id) return@edit false
        val widget = item.type == ItemType.WIDGET
        val holderType = if (widget) ItemType.STACK else ItemType.FOLDER
        val ok = when (target.type) {
            ItemType.APP, ItemType.SHORTCUT -> item.type == ItemType.APP || item.type == ItemType.SHORTCUT
            ItemType.WIDGET -> widget
            else -> target.type == holderType && (widget || item.type == ItemType.APP || item.type == ItemType.SHORTCUT)
        }
        if (!ok) return@edit false
        val holder = if (target.type == holderType) target.id else {
            val id = dao.insert(target.copy(id = 0, type = holderType, app = null, shortcutId = null, widgetId = 0, widgetProvider = null,
                title = if (widget) null else ""))
            dao.update(listOf(target.copy(container = id, pageId = 0, x = 0, y = 0, rank = 0)))
            id
        }
        val rank = dao.inContainer(holder).size
        store(item.copy(container = holder, pageId = 0, x = 0, y = 0, w = if (widget) item.w else 1, h = if (widget) item.h else 1, rank = rank))
        rerankDock(); collapseHolders()
        true
    }

    suspend fun makeFolder(ids: List<Long>, title: String, pageId: Long, cols: Int, rows: Int): Boolean = edit {
        val items = ids.mapNotNull { dao.item(it) }.filter { it.type == ItemType.APP || it.type == ItemType.SHORTCUT }
        if (items.size < 2) return@edit false
        val anchor = items.first()
        // Free the members' cells first so the folder can take the first one.
        dao.update(items.map { it.copy(container = Container.DESKTOP, pageId = -1) })
        val folder = ItemEntity(type = ItemType.FOLDER, container = anchor.container, pageId = anchor.pageId, x = anchor.x, y = anchor.y, rank = anchor.rank, title = title)
        val id = if (anchor.container > 0) placeAnywhere(folder, cols, rows, pageId) else dao.insert(folder)
        dao.update(items.mapIndexed { i, it -> it.copy(container = id, pageId = 0, x = 0, y = 0, rank = i) })
        rerankDock(); collapseHolders()
        true
    }

    suspend fun reorderIn(container: Long, id: Long, to: Int) = edit {
        val l = dao.inContainer(container).toMutableList()
        val from = l.indexOfFirst { it.id == id }
        if (from >= 0) {
            l.add(to.coerceIn(0, l.size - 1), l.removeAt(from))
            dao.update(l.mapIndexed { i, e -> e.copy(rank = i) })
        }
    }

    suspend fun moveManyToPage(ids: List<Long>, pageId: Long, cols: Int, rows: Int) = edit {
        for (id in ids) dao.item(id)?.let { item ->
            dao.update(listOf(item.copy(container = Container.DESKTOP, pageId = -1)))
            placeAnywhere(item.copy(container = Container.DESKTOP, pageId = -1), cols, rows, pageId)
        }
        rerankDock(); collapseHolders()
    }

    suspend fun resize(id: Long, wanted: GridRect, cols: Int, rows: Int, minW: Int, minH: Int): Boolean = edit {
        val item = dao.item(id) ?: return@edit false
        val r = GridEngine.resize(item.rect, wanted, dao.onPage(item.pageId).filter { it.id != id }.map { it.rect }, cols, rows, minW, minH)
        if (r != item.rect) dao.update(listOf(item.at(r)))
        r != item.rect
    }

    suspend fun rename(id: Long, title: String) = edit { dao.item(id)?.let { dao.update(listOf(it.copy(title = title))) } }

    /** Points a restored widget slot at a widget id which was allocated on this device. */
    suspend fun bindWidget(id: Long, widgetId: Int) = edit { dao.item(id)?.let { dao.update(listOf(it.copy(widgetId = widgetId))) } }

    /** Returns widget ids which the caller must release from the AppWidgetHost. */
    suspend fun remove(ids: List<Long>): List<Int> = edit { deleteTree(ids).also { rerankDock(); collapseHolders() } }

    suspend fun removePackage(pkg: String, user: Long): List<Int> = edit {
        val gone = dao.itemsNow().filter {
            it.appKey?.let { k -> k.pkg == pkg && k.user == user } == true ||
                (user == 0L && it.widgetProvider?.substringBefore('/') == pkg)
        }.map { it.id }
        deleteTree(gone).also { rerankDock(); collapseHolders() }
    }

    private suspend fun deleteTree(ids: List<Long>): List<Int> {
        val all = dao.itemsNow()
        val set = ids.toSet()
        val doomed = all.filter { it.id in set || it.container in set }
        doomed.map { it.id }.chunked(500).forEach { dao.delete(it) }
        return doomed.filter { it.type == ItemType.WIDGET && it.widgetId != 0 }.map { it.widgetId }
    }

    private suspend fun rerankDock() = dao.update(dao.inContainer(Container.DOCK).mapIndexed { i, e -> e.copy(rank = i) })

    /** First run: a smart page, one grid page, and a dock. */
    suspend fun seed(dock: List<AppKey>, home: List<AppKey>, cols: Int, rows: Int) = edit {
        if (dao.pagesNow().isNotEmpty()) return@edit
        dao.insertPage(PageEntity(position = 0, kind = PageKind.SMART))
        val page = dao.insertPage(PageEntity(position = 1))
        dock.forEachIndexed { i, k -> dao.insert(ItemEntity(type = ItemType.APP, container = Container.DOCK, rank = i, app = k.toString())) }
        // Fill from the bottom row up, within thumb reach.
        home.take(cols * rows).forEachIndexed { i, k ->
            dao.insert(ItemEntity(type = ItemType.APP, container = Container.DESKTOP, pageId = page, x = i % cols, y = rows - 1 - i / cols, app = k.toString()))
        }
    }

    private companion object { const val TAG = "LayoutRepository" }
}
