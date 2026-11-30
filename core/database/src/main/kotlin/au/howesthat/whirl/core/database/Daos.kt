package au.howesthat.whirl.core.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

/** An abstract class rather than an interface for [legacyFavouriteIds], which reads a table Room no longer declares. */
@Dao
abstract class ForumDao(private val db: RoomDatabase) {
    @Query("SELECT * FROM forums ORDER BY sort")
    abstract fun observeAll(): Flow<List<ForumEntity>>

    @Query("SELECT id FROM forums WHERE is_private = 1")
    abstract suspend fun privateIds(): List<Int>

    @Query("DELETE FROM forums")
    abstract suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(forums: List<ForumEntity>)

    /** Replaces the forum list, keeping what has been learned about private forums. */
    @Transaction
    open suspend fun replaceAll(forums: List<ForumEntity>) {
        val private = privateIds().toSet()
        deleteAll()
        insertAll(forums.map { if (it.id in private) it.copy(isPrivate = true) else it })
    }

    @Query("UPDATE forums SET is_private = :isPrivate WHERE id = :id")
    abstract suspend fun setPrivate(id: Int, isPrivate: Boolean)

    @Query("UPDATE forums SET is_private = 0")
    abstract suspend fun clearPrivate()

    /**
     * v1.8's favourites, read once to move them to the library store (`LibraryRepository`); null when the table is
     * gone (dropped by [dropLegacyFavourites], or never made: installs since v8). Room stopped declaring the table in
     * v8, but its migration keeps it, so a phone that skipped v1.9 still has its favourites to move.
     */
    open suspend fun legacyFavouriteIds(): List<Int>? = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        val exists = sql.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$LEGACY_FAVOURITES'").use { it.moveToFirst() }
        if (!exists) return@withTransaction null
        sql.query("SELECT forum_id FROM $LEGACY_FAVOURITES").use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }
    }

    /** Drops v1.8's favourites table, once its rows are safely in the library store. */
    open suspend fun dropLegacyFavourites() = db.withTransaction {
        db.openHelper.writableDatabase.execSQL("DROP TABLE IF EXISTS $LEGACY_FAVOURITES")
    }

    private companion object {
        const val LEGACY_FAVOURITES = "favourite_forums"
    }
}

/** The columns `get=threads` and `get=recent` provide. */
data class ApiThreadColumns(
    val id: String,
    val title: String,
    @ColumnInfo(name = "forum_id") val forumId: Int,
    @ColumnInfo(name = "forum_name") val forumName: String,
    @ColumnInfo(name = "group_name") val groupName: String?,
    val replies: Int,
    @ColumnInfo(name = "first_user_id") val firstUserId: Long,
    @ColumnInfo(name = "first_user_name") val firstUserName: String,
    @ColumnInfo(name = "first_date") val firstDate: Long,
    @ColumnInfo(name = "last_user_id") val lastUserId: Long,
    @ColumnInfo(name = "last_user_name") val lastUserName: String,
    @ColumnInfo(name = "last_date") val lastDate: Long,
    @ColumnInfo(name = "is_unread") val isUnread: Boolean,
)

/** The columns `get=watched` provides. */
data class WatchedThreadColumns(
    val id: String,
    val title: String,
    @ColumnInfo(name = "forum_id") val forumId: Int,
    @ColumnInfo(name = "forum_name") val forumName: String,
    val replies: Int,
    @ColumnInfo(name = "first_user_id") val firstUserId: Long,
    @ColumnInfo(name = "first_user_name") val firstUserName: String,
    @ColumnInfo(name = "first_date") val firstDate: Long,
    @ColumnInfo(name = "last_user_id") val lastUserId: Long,
    @ColumnInfo(name = "last_user_name") val lastUserName: String,
    @ColumnInfo(name = "last_date") val lastDate: Long,
    @ColumnInfo(name = "unread_count") val unreadCount: Int,
    @ColumnInfo(name = "last_read_post") val lastReadPost: Int,
    @ColumnInfo(name = "last_page") val lastPage: Int,
)

@Dao
interface ThreadDao {
    @Query(
        """SELECT t.* FROM thread_source s JOIN threads t ON t.id = s.thread_id
           WHERE s.source = :source AND s.`key` = :key ORDER BY s.position""",
    )
    fun observeSource(source: ThreadSource, key: String): Flow<List<ThreadEntity>>

    @Query("SELECT * FROM threads WHERE id = :id")
    suspend fun get(id: String): ThreadEntity?

    @Upsert(entity = ThreadEntity::class)
    suspend fun upsertApi(threads: List<ApiThreadColumns>)

    @Upsert(entity = ThreadEntity::class)
    suspend fun upsertWatched(threads: List<WatchedThreadColumns>)

    @Query("DELETE FROM thread_source WHERE source = :source AND `key` = :key")
    suspend fun clearSource(source: ThreadSource, key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(rows: List<ThreadSourceEntity>)

    @Transaction
    suspend fun replaceSource(source: ThreadSource, key: String, ids: List<String>) {
        clearSource(source, key)
        insertSource(ids.mapIndexed { i, id -> ThreadSourceEntity(source, key, id, i) })
    }

    /** Replaces one list; threads that dropped off every list go too. */
    @Transaction
    suspend fun replaceApiList(source: ThreadSource, key: String, threads: List<ApiThreadColumns>) {
        upsertApi(threads)
        replaceSource(source, key, threads.map { it.id })
        deleteOrphans()
    }

    /**
     * Replaces one watched list. Orphans are left for the caller, which may still re-add pending actions to it in the
     * same transaction ([deleteOrphans] after).
     */
    @Transaction
    suspend fun replaceWatchedList(key: String, threads: List<WatchedThreadColumns>) {
        upsertWatched(threads)
        replaceSource(ThreadSource.WATCHED, key, threads.map { it.id })
    }

    /** Local effect of "mark read", applied before the API call (2.14.12 behaviour). */
    @Query("UPDATE threads SET unread_count = 0, last_read_post = replies + 1, is_unread = 0 WHERE id IN (:ids)")
    suspend fun markRead(ids: List<String>)

    @Query("DELETE FROM thread_source WHERE source = :source AND thread_id IN (:ids)")
    suspend fun removeFromSource(source: ThreadSource, ids: List<String>)

    @Query("DELETE FROM thread_source WHERE source = :source AND `key` = :key AND thread_id IN (:ids)")
    suspend fun removeFromSourceKey(source: ThreadSource, key: String, ids: List<String>)

    @Query("SELECT * FROM threads WHERE id IN (:ids)")
    suspend fun getAll(ids: List<String>): List<ThreadEntity>

    @Upsert
    suspend fun upsert(threads: List<ThreadEntity>)

    @Query("SELECT * FROM thread_source WHERE source = :source AND thread_id IN (:ids)")
    suspend fun sourceRows(source: ThreadSource, ids: List<String>): List<ThreadSourceEntity>

    @Query("SELECT MAX(position) FROM thread_source WHERE source = :source AND `key` = :key")
    suspend fun maxPosition(source: ThreadSource, key: String): Int?

    /** Ids on any watched list (Unread or All). */
    @Query("SELECT DISTINCT thread_id FROM thread_source WHERE source = 'WATCHED'")
    fun observeWatchedIds(): Flow<List<String>>

    /**
     * Drops threads no list refers to any more, except those a queued watch action names: an Unwatch takes its thread
     * off every list until it is sent, and Undo or a failure puts it back.
     */
    @Query(
        """DELETE FROM threads WHERE id NOT IN (SELECT thread_id FROM thread_source)
           AND NOT EXISTS (SELECT 1 FROM pending_watch p WHERE ',' || p.thread_ids || ',' LIKE '%,' || threads.id || ',%')""",
    )
    suspend fun deleteOrphans()

    /** Puts back a thread's read position (a Mark as read that failed). */
    @Query("UPDATE threads SET unread_count = :unreadCount, last_read_post = :lastReadPost, is_unread = :isUnread WHERE id = :id")
    suspend fun setReadState(id: String, unreadCount: Int?, lastReadPost: Int?, isUnread: Boolean?)
}

@Dao
interface NewsDao {
    @Query("SELECT * FROM news ORDER BY date DESC")
    fun observeAll(): Flow<List<NewsEntity>>

    @Query("DELETE FROM news")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(news: List<NewsEntity>)

    @Transaction
    suspend fun replaceAll(news: List<NewsEntity>) {
        deleteAll()
        insertAll(news)
    }
}

@Dao
interface FetchLogDao {
    @Query("SELECT fetched_at FROM fetch_log WHERE `key` = :key")
    suspend fun fetchedAt(key: String): Long?

    @Query("SELECT fetched_at FROM fetch_log WHERE `key` = :key")
    fun observeFetchedAt(key: String): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: FetchLogEntity)

    @Query("DELETE FROM fetch_log")
    suspend fun clear()

    /** Deletes entries whose key matches the SQL LIKE [pattern]. */
    @Query("DELETE FROM fetch_log WHERE `key` LIKE :pattern")
    suspend fun deleteMatching(pattern: String)
}

@Dao
interface NotifiedDao {
    @Query("SELECT * FROM notified")
    suspend fun all(): List<NotifiedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entries: List<NotifiedEntity>)

    /** Forgets threads that are no longer unread; a later reply is then newer than nothing. */
    @Query("DELETE FROM notified WHERE thread_id NOT IN (:ids)")
    suspend fun keepOnly(ids: List<String>)
}

@Dao
interface ThreadPageDao {
    @Query("SELECT * FROM thread_pages WHERE thread_id = :threadId AND page = :page")
    fun observePage(threadId: String, page: Int): Flow<ThreadPageEntity?>

    @Query("SELECT * FROM posts WHERE thread_id = :threadId AND page = :page ORDER BY reply_num")
    fun observePosts(threadId: String, page: Int): Flow<List<PostEntity>>

    @Query("SELECT * FROM posts WHERE thread_id = :threadId AND page = :page ORDER BY reply_num")
    suspend fun posts(threadId: String, page: Int): List<PostEntity>

    @Query("SELECT fetched_at FROM thread_pages WHERE thread_id = :threadId AND page = :page")
    suspend fun fetchedAt(threadId: String, page: Int): Long?

    /** The page count seen most recently for a thread, to open its last page from the cache. */
    @Query("SELECT page_count FROM thread_pages WHERE thread_id = :threadId ORDER BY fetched_at DESC LIMIT 1")
    suspend fun lastKnownPageCount(threadId: String): Int?

    @Query("UPDATE thread_pages SET accessed_at = :at WHERE thread_id = :threadId AND page = :page")
    suspend fun touch(threadId: String, page: Int, at: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: ThreadPageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPosts(posts: List<PostEntity>)

    @Query("DELETE FROM posts WHERE thread_id = :threadId AND page = :page")
    suspend fun deletePosts(threadId: String, page: Int)

    /** Deletes all but the [keep] most recently opened pages; their posts go with them. */
    @Query(
        """DELETE FROM thread_pages WHERE rowid NOT IN
           (SELECT rowid FROM thread_pages ORDER BY accessed_at DESC, fetched_at DESC LIMIT :keep)""",
    )
    suspend fun evict(keep: Int)

    @Query("SELECT COUNT(*) FROM thread_pages")
    suspend fun pageCount(): Int

    /** Replaces one page and its posts, then trims the cache to [keep] pages. */
    @Transaction
    suspend fun store(page: ThreadPageEntity, posts: List<PostEntity>, keep: Int) {
        // REPLACE on the page row would cascade-delete its posts anyway; delete explicitly so the intent is visible.
        deletePosts(page.threadId, page.page)
        insertPage(page)
        insertPosts(posts)
        evict(keep)
    }
}

@Dao
interface CheckLogDao {
    @Query("SELECT * FROM check_log ORDER BY started_at DESC, id DESC")
    fun observe(): Flow<List<CheckLogEntity>>

    /** When the most recent check started (epoch milliseconds), or null before the first. */
    @Query("SELECT MAX(started_at) FROM check_log")
    suspend fun latestStartedAt(): Long?

    @Insert
    suspend fun insert(entry: CheckLogEntity)

    @Query("DELETE FROM check_log WHERE id NOT IN (SELECT id FROM check_log ORDER BY started_at DESC, id DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    /** Adds [entry] and keeps only the [keep] most recent. */
    @Transaction
    suspend fun add(entry: CheckLogEntity, keep: Int) {
        insert(entry)
        trim(keep)
    }
}

/** The watch actions waiting to be sent ([PendingWatchEntity]). Claims and Undo are single conditional statements. */
@Dao
interface PendingWatchDao {
    @Query("SELECT * FROM pending_watch ORDER BY id")
    suspend fun all(): List<PendingWatchEntity>

    @Insert
    suspend fun insert(row: PendingWatchEntity): Long

    /** Marks [id] as being sent; 0 if it was undone or already claimed. */
    @Query("UPDATE pending_watch SET state = 'SENDING' WHERE id = :id AND state = 'WAITING'")
    suspend fun claim(id: Long): Int

    /** Undo: removes [id] only while it is still waiting; 0 if it is too late. */
    @Query("DELETE FROM pending_watch WHERE id = :id AND state = 'WAITING'")
    suspend fun deleteWaiting(id: Long): Int

    @Query("DELETE FROM pending_watch WHERE id = :id")
    suspend fun delete(id: Long)

    /** The Undo offer went away: send [id] as soon as possible. */
    @Query("UPDATE pending_watch SET send_after = MIN(send_after, :now) WHERE id = :id")
    suspend fun makeDue(id: Long, now: Long)

    /** A send that did not get through: back to waiting, one attempt more, with [ids] still to send. */
    suspend fun release(id: Long, ids: List<String>) = releaseJoined(id, ThreadIdsConverter.join(ids))

    @Query("UPDATE pending_watch SET state = 'WAITING', attempts = attempts + 1, thread_ids = :threadIds WHERE id = :id")
    suspend fun releaseJoined(id: Long, threadIds: String)

    /** Sends cut off by the process ending; called only when nothing is being sent. */
    @Query("UPDATE pending_watch SET state = 'WAITING' WHERE state = 'SENDING'")
    suspend fun resetSending()

    @Query("DELETE FROM pending_watch")
    suspend fun clear()
}

@Dao
interface ArchiveDao {
    @Query("SELECT * FROM archive_threads WHERE thread_id = :threadId")
    suspend fun thread(threadId: String): ArchiveThreadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putThread(thread: ArchiveThreadEntity)

    @Query("UPDATE archive_threads SET searched_day = :day, searched_today = :count WHERE thread_id = :threadId")
    suspend fun setSearched(threadId: String, day: Long, count: Int)

    @Query("SELECT * FROM archive_pages WHERE thread_id = :threadId AND path = :path")
    suspend fun page(threadId: String, path: String): ArchivePageEntity?

    /** The thread's cached pages, newest posts last. */
    @Query("SELECT * FROM archive_pages WHERE thread_id = :threadId ORDER BY first")
    suspend fun pages(threadId: String): List<ArchivePageEntity>

    @Query("SELECT * FROM archive_posts WHERE thread_id = :threadId AND path = :path ORDER BY reply_num")
    suspend fun posts(threadId: String, path: String): List<ArchivePostEntity>

    @Query("SELECT * FROM archive_posts WHERE thread_id = :threadId AND reply_id IN (:replyIds) ORDER BY reply_num")
    suspend fun postsByIds(threadId: String, replyIds: List<Long>): List<ArchivePostEntity>

    @Query("SELECT reply_id FROM archive_posts WHERE thread_id = :threadId AND path = :path")
    suspend fun keptIds(threadId: String, path: String): List<Long>

    @Query("SELECT * FROM archive_index WHERE thread_id = :threadId AND path = :path ORDER BY reply_num")
    suspend fun index(threadId: String, path: String): List<ArchiveIndexEntity>

    /** Paths of the pages whose posts are in the index (fetched at least once, bodies or not). */
    @Query("SELECT DISTINCT path FROM archive_index WHERE thread_id = :threadId")
    suspend fun indexedPaths(threadId: String): List<String>

    @Query("SELECT * FROM archive_index WHERE thread_id = :threadId AND user_id = :userId ORDER BY reply_num")
    suspend fun byUser(threadId: String, userId: Long): List<ArchiveIndexEntity>

    @Query("SELECT * FROM archive_index WHERE thread_id = :threadId AND is_op = 1 ORDER BY reply_num")
    suspend fun byOp(threadId: String): List<ArchiveIndexEntity>

    @Query("SELECT * FROM archive_index WHERE thread_id = :threadId AND user_group IN (:groups) ORDER BY reply_num")
    suspend fun byGroup(threadId: String, groups: List<String>): List<ArchiveIndexEntity>

    @Query("SELECT * FROM archive_index WHERE thread_id = :threadId AND (rep_of IS NOT NULL OR user_group = :repGroup) ORDER BY reply_num")
    suspend fun byReps(threadId: String, repGroup: String): List<ArchiveIndexEntity>

    @Query("UPDATE archive_pages SET accessed_at = :at WHERE thread_id = :threadId AND path = :path")
    suspend fun touch(threadId: String, path: String, at: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: ArchivePageEntity)

    @androidx.room.Update
    suspend fun updatePage(page: ArchivePageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPosts(posts: List<ArchivePostEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIndex(rows: List<ArchiveIndexEntity>)

    @Query("DELETE FROM archive_posts WHERE thread_id = :threadId AND path = :path")
    suspend fun deletePosts(threadId: String, path: String)

    @Query("DELETE FROM archive_index WHERE thread_id = :threadId AND path = :path")
    suspend fun deleteIndex(threadId: String, path: String)

    /**
     * Keeps [openThreadId]'s pages and the [keep] most recently opened pages of other threads, deleting the rest; their
     * posts go with them. The index stays.
     */
    @Query(
        """DELETE FROM archive_pages WHERE thread_id != :openThreadId AND rowid NOT IN
           (SELECT rowid FROM archive_pages WHERE thread_id != :openThreadId
            ORDER BY accessed_at DESC, fetched_at DESC LIMIT :keep)""",
    )
    suspend fun evict(keep: Int, openThreadId: String)

    @Query("UPDATE archive_pages SET complete = 0 WHERE thread_id = :threadId AND path = :path")
    suspend fun setIncomplete(threadId: String, path: String)

    /** A page known to be missing posts: no longer whole, and out of the index, so it is fetched when next needed. */
    @Transaction
    suspend fun markPartial(threadId: String, path: String) {
        setIncomplete(threadId, path)
        deleteIndex(threadId, path)
    }

    /** Marks the thread opened [at] now, so [forgetBefore] keeps it ([ArchiveThreadEntity.fetchedAt]). */
    @Query("UPDATE archive_threads SET fetched_at = :at WHERE thread_id = :threadId")
    suspend fun touchThread(threadId: String, at: Long)

    /** Forgets threads neither fetched nor opened since [before]: their list, index and any pages left. */
    @Transaction
    suspend fun forgetBefore(before: Long) {
        deleteIndexOfStale(before)
        deletePagesOfStale(before)
        deleteStaleThreads(before)
    }

    @Query("DELETE FROM archive_index WHERE thread_id IN (SELECT thread_id FROM archive_threads WHERE fetched_at < :before)")
    suspend fun deleteIndexOfStale(before: Long)

    @Query("DELETE FROM archive_pages WHERE thread_id IN (SELECT thread_id FROM archive_threads WHERE fetched_at < :before)")
    suspend fun deletePagesOfStale(before: Long)

    @Query("DELETE FROM archive_threads WHERE fetched_at < :before")
    suspend fun deleteStaleThreads(before: Long)

    @Query("SELECT COUNT(*) FROM archive_pages")
    suspend fun pageCount(): Int

    /**
     * A scanned page: its index rows replaced, the bodies of [kept] posts added to what it already has, and the page
     * row kept (complete stays complete) or added as incomplete. Then trims the page cache to [keep] pages.
     */
    @Transaction
    suspend fun storeScanned(
        thread: ArchiveThreadEntity,
        page: ArchivePageEntity,
        kept: List<ArchivePostEntity>,
        index: List<ArchiveIndexEntity>,
        keep: Int,
    ) {
        putThread(thread)
        val existing = page(page.threadId, page.path)
        if (existing == null) insertPage(page.copy(complete = false)) else touch(page.threadId, page.path, page.accessedAt)
        insertPosts(kept)
        deleteIndex(page.threadId, page.path)
        insertIndex(index)
        evict(keep, openThreadId = page.threadId)
    }

    /** New posts at the end of a cached page: [page] with its new last post, and the posts and index rows to add. */
    @Transaction
    suspend fun append(page: ArchivePageEntity, posts: List<ArchivePostEntity>, index: List<ArchiveIndexEntity>) {
        // An update, not REPLACE: replacing the row would cascade-delete the posts already on the page.
        updatePage(page)
        insertPosts(posts)
        insertIndex(index)
    }

    /** Replaces one page, its posts and its index rows, then trims the page cache to [keep] pages. */
    @Transaction
    suspend fun store(
        thread: ArchiveThreadEntity,
        page: ArchivePageEntity,
        posts: List<ArchivePostEntity>,
        index: List<ArchiveIndexEntity>,
        keep: Int,
    ) {
        putThread(thread)
        deletePosts(page.threadId, page.path)
        deleteIndex(page.threadId, page.path)
        insertPage(page)
        insertPosts(posts)
        insertIndex(index)
        evict(keep, openThreadId = page.threadId)
    }
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE thread_id = :threadId")
    fun observe(threadId: String): Flow<DraftEntity?>

    @Query("SELECT * FROM drafts WHERE thread_id = :threadId")
    suspend fun get(threadId: String): DraftEntity?

    /** Newest first, for Drafts. */
    @Query("SELECT * FROM drafts ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<DraftEntity>>

    @Upsert
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE thread_id = :threadId")
    suspend fun delete(threadId: String)
}
