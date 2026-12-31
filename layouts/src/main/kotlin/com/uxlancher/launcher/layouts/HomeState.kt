package com.uxlancher.launcher.layouts

import android.content.pm.ShortcutInfo
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import com.uxlancher.launcher.core.AppInfo
import com.uxlancher.launcher.core.GridRect
import com.uxlancher.launcher.core.HomeLayout
import com.uxlancher.launcher.core.ItemEntity
import com.uxlancher.launcher.core.LauncherSettings
import com.uxlancher.launcher.gestures.DragController

/** What is being held. A new item (from a drawer or the widget picker) has id 0. */
data class DragPayload(val item: ItemEntity, val app: AppInfo?, val fromDrawer: Boolean = false)

data class HomeModel(
    val settings: LauncherSettings, val layout: HomeLayout, val apps: Map<String, AppInfo>, val labels: Map<String, String> = emptyMap(),
    val dots: Map<Pair<String, Long>, Int> = emptyMap(), val hidden: Set<String> = emptySet(), val usage: Map<String, Int> = emptyMap(),
    /** The name of the focus that keeps the layout locked, if one does, and whose pages these are ("" for the usual ones). */
    val lockedBy: String? = null, val space: String = "",
) {
    val visible: List<AppInfo> by lazy { apps.values.filter { it.key.toString() !in hidden }.sortedBy { label(it).lowercase() } }
    fun app(i: ItemEntity) = i.app?.let(apps::get)
    fun label(a: AppInfo) = labels[a.key.toString()] ?: a.label
    fun label(i: ItemEntity): String = i.title?.takeIf { it.isNotBlank() } ?: app(i)?.let(::label) ?: if (i.type == com.uxlancher.launcher.core.ItemType.FOLDER) "Folder" else i.app?.substringBefore('/')?.substringAfterLast('.') ?: "Widget"
    fun badge(i: ItemEntity): Int = if (!settings.notificationDots) 0 else i.appKey?.let { dots[it.pkg to it.user] } ?: if (i.id != 0L) layout.children(i.id).sumOf { badge(it) } else 0
    fun badge(a: AppInfo): Int = if (settings.notificationDots) dots[a.key.pkg to a.key.user] ?: 0 else 0
}

/** Implemented by the app. Everything here is a finished user decision. */
interface HomeActions {
    fun launch(app: AppInfo, bounds: Rect)
    fun launchShortcut(item: ItemEntity, bounds: Rect)
    fun launchShortcut(s: ShortcutInfo, bounds: Rect)
    suspend fun shortcuts(app: AppInfo): List<ShortcutInfo>
    suspend fun shortcutImage(s: ShortcutInfo): ImageBitmap?
    fun drop(p: DragPayload, target: DropTarget, selection: List<Long>)
    fun remove(ids: List<Long>)
    fun rename(id: Long, title: String)
    fun makeFolder(ids: List<Long>, pageId: Long)
    fun moveToPage(ids: List<Long>, pageId: Long)
    fun resize(id: Long, to: GridRect)
    fun reconfigure(item: ItemEntity)
    fun canReconfigure(item: ItemEntity): Boolean
    fun bindRestored(item: ItemEntity)
    fun editIcon(app: AppInfo)
    fun appInfo(app: AppInfo, bounds: Rect)
    fun uninstall(app: AppInfo)
    fun hide(app: AppInfo)
    fun addToHome(app: AppInfo)
    fun addPage()
    fun unstack(stackId: Long, childId: Long)
    fun openDrawer()
    fun addShortcut(s: ShortcutInfo)
    /** The picture of a pinned shortcut, or null to fall back to the app's icon. */
    suspend fun shortcutImage(item: ItemEntity): ImageBitmap?
}

@Stable
class HomeState {
    val drag = DragController<DragPayload>()
    /** Last known place of every icon, for launch and return animations. Not observable on purpose. */
    val bounds = HashMap<Long, Rect>()
    val selection = mutableStateListOf<Long>()
    var selecting by mutableStateOf(false)
    var openFolder by mutableStateOf<Long?>(null)
    var folderFrom by mutableStateOf(Rect.Zero)
    var resizing by mutableStateOf<Long?>(null)
    var target by mutableStateOf<DropTarget>(DropTarget.None)
    /** Item which is being animated back into place after an app closes. */
    var returning by mutableStateOf<Long?>(null)

    var pageRect = Rect.Zero
    var dockRect = Rect.Zero
    var removeZone = Rect.Zero
    var uninstallZone = Rect.Zero
    var folderGrid = Rect.Zero
    var folderPanel = Rect.Zero
    var folderCell = 1f

    fun toggle(id: Long) { if (!selection.remove(id)) selection.add(id) }
    fun endSelection() { selecting = false; selection.clear() }

    /** Closes the topmost temporary surface. Returns false when there was none. */
    fun back(): Boolean = when {
        drag.dragging -> { drag.cancel(); true }
        drag.menuVisible -> { drag.dismissMenu(); true }
        resizing != null -> { resizing = null; true }
        openFolder != null -> { openFolder = null; true }
        selecting -> { endSelection(); true }
        else -> false
    }

    fun resolve(p: DragPayload, center: Offset, finger: Offset, m: HomeModel, pageId: Long?): DropTarget {
        val f = openFolder
        if (f != null) {
            if (folderPanel.contains(finger)) return if (p.item.container == f) DropTarget.InFolder(f, DropResolver.folderIndex(center, folderGrid, 4, folderCell, m.layout.children(f).size)) else DropTarget.None
            openFolder = null
        }
        return DropResolver.resolve(p.item, center, finger, DropScene(pageRect, pageId, pageId?.let(m.layout::page).orEmpty(), m.settings.columns, m.settings.rows,
            dockRect, m.layout.dock, m.settings.dockCount, removeZone, uninstallZone))
    }
}
