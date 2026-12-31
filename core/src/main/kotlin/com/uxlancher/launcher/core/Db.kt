package com.uxlancher.launcher.core

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable @Entity(tableName = "pages")
data class PageEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val position: Int, val kind: PageKind = PageKind.GRID)

@Serializable @Entity(tableName = "items", indices = [Index("container"), Index("pageId")])
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: ItemType,
    val container: Long,
    val pageId: Long = 0,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 1,
    val h: Int = 1,
    /** Order inside the dock, a folder or a stack. */
    val rank: Int = 0,
    val app: String? = null,
    val shortcutId: String? = null,
    val title: String? = null,
    val widgetId: Int = 0,
    val widgetProvider: String? = null,
) {
    val rect get() = GridRect(x, y, w, h)
    val appKey get() = app?.let(AppKey::parse)
    fun at(r: GridRect) = copy(x = r.x, y = r.y, w = r.w, h = r.h)
}

@Serializable @Entity(tableName = "app_prefs")
data class AppPref(
    @PrimaryKey val app: String,
    val hidden: Boolean = false,
    val label: String? = null,
    val iconPack: String? = null,
    val iconDrawable: String? = null,
    val category: String? = null,
)

@Entity(tableName = "usage")
data class UsageEntity(@PrimaryKey val app: String, val count: Int, val lastUsed: Long)

@Entity(tableName = "rates")
data class RateEntity(@PrimaryKey val code: String, val perEur: Double, val fetchedAt: Long, val asOf: String)

@Serializable enum class TaskState { OPEN, DONE, SKIPPED }

@Serializable @Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long? = null,
    val remind: Boolean = false,
    val state: TaskState = TaskState.OPEN,
    val snoozedUntil: Long = 0,
    val createdAt: Long,
    val finishedAt: Long? = null,
)

@Dao
interface LayoutDao {
    @Query("SELECT * FROM pages ORDER BY position") fun pages(): Flow<List<PageEntity>>
    @Query("SELECT * FROM items ORDER BY rank, id") fun items(): Flow<List<ItemEntity>>
    @Query("SELECT * FROM pages ORDER BY position") suspend fun pagesNow(): List<PageEntity>
    @Query("SELECT * FROM items ORDER BY rank, id") suspend fun itemsNow(): List<ItemEntity>
    @Query("SELECT * FROM items WHERE id = :id") suspend fun item(id: Long): ItemEntity?
    @Query("SELECT * FROM items WHERE container = :c ORDER BY rank, id") suspend fun inContainer(c: Long): List<ItemEntity>
    @Query("SELECT * FROM items WHERE container = ${Container.DESKTOP} AND pageId = :p") suspend fun onPage(p: Long): List<ItemEntity>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(i: ItemEntity): Long
    @Insert suspend fun insertAll(i: List<ItemEntity>)
    @Update suspend fun update(i: List<ItemEntity>)
    @Query("DELETE FROM items WHERE id IN (:ids)") suspend fun delete(ids: List<Long>)
    @Insert suspend fun insertPage(p: PageEntity): Long
    @Insert suspend fun insertPages(p: List<PageEntity>)
    @Update suspend fun updatePages(p: List<PageEntity>)
    @Query("DELETE FROM pages WHERE id = :id") suspend fun deletePage(id: Long)
    @Query("DELETE FROM pages") suspend fun clearPages()
    @Query("DELETE FROM items") suspend fun clearItems()
}

@Dao
interface AppDao {
    @Query("SELECT * FROM app_prefs") fun prefs(): Flow<List<AppPref>>
    @Query("SELECT * FROM app_prefs") suspend fun prefsNow(): List<AppPref>
    @Query("SELECT * FROM app_prefs WHERE app = :app") suspend fun pref(app: String): AppPref?
    @Upsert suspend fun upsert(p: AppPref)
    @Upsert suspend fun upsertAll(p: List<AppPref>)
    @Query("DELETE FROM app_prefs") suspend fun clearPrefs()
    @Query("SELECT * FROM usage") fun usage(): Flow<List<UsageEntity>>
    @Query("INSERT INTO usage(app, count, lastUsed) VALUES(:app, 1, :now) ON CONFLICT(app) DO UPDATE SET count = count + 1, lastUsed = :now")
    suspend fun touch(app: String, now: Long)
    @Query("SELECT * FROM rates") suspend fun rates(): List<RateEntity>
    @Upsert suspend fun putRates(r: List<RateEntity>)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY CASE WHEN dueAt IS NULL THEN 1 ELSE 0 END, dueAt, id") fun all(): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks") suspend fun allNow(): List<TaskEntity>
    @Query("SELECT * FROM tasks WHERE id = :id") suspend fun get(id: Long): TaskEntity?
    @Insert suspend fun insert(t: TaskEntity): Long
    @Insert suspend fun insertAll(t: List<TaskEntity>)
    @Update suspend fun update(t: TaskEntity)
    @Query("DELETE FROM tasks WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM tasks") suspend fun clear()
}

@Database(
    entities = [PageEntity::class, ItemEntity::class, AppPref::class, UsageEntity::class, RateEntity::class, TaskEntity::class],
    version = 1, exportSchema = true,
)
abstract class LauncherDb : RoomDatabase() {
    abstract fun layout(): LayoutDao
    abstract fun apps(): AppDao
    abstract fun tasks(): TaskDao
}
