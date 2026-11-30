package au.howesthat.whirl.core.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.ConcurrentHashMap
import java.time.ZoneId
import androidx.core.app.Person
import au.howesthat.whirl.core.data.AppVisits
import au.howesthat.whirl.core.data.LibraryRepository
import au.howesthat.whirl.core.data.NotifyStyle
import au.howesthat.whirl.core.data.Settings
import au.howesthat.whirl.core.data.SettingsRepository
import au.howesthat.whirl.core.model.WatchAction
import au.howesthat.whirl.core.data.SendResult
import au.howesthat.whirl.core.data.WatchQueue
import au.howesthat.whirl.core.data.WatchedRepository
import au.howesthat.whirl.core.database.NotifiedDao
import au.howesthat.whirl.core.database.NotifiedEntity
import au.howesthat.whirl.core.model.ThreadId
import au.howesthat.whirl.core.model.WatchedThread
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The watched-thread notifications (PLAN.md §1.3): one `get=watched&watchedmode=0` call per check, alerting only when
 * some thread has a reply newer than the one last notified for it. Settings › Notification style picks
 * - [NotifyStyle.SUMMARY]: one inbox-style notification listing the unread threads, with Mark read and Unwatch for
 *   all of them; tapping opens Watched and removes it, or with "keep until read" leaves it up until they are read;
 * - [NotifyStyle.PER_THREAD]: one notification per thread (tagged with its id, grouped under a summary), each with its
 *   own Mark read and Unwatch; tapping opens that thread and removes it. Only threads with a new reply alert.
 *
 * Between checks, [sync] keeps whatever is showing in step with the watched list in the app (read, marked read or
 * unwatched there), without alerting and without bringing back a dismissed notification.
 *
 * While the app is in the foreground ([AppVisits.inForeground]) it never posts over what you are doing: a check posts
 * only its new replies, silently, and otherwise, like [sync], only takes away (a thread read in the app). A re-post,
 * even a silent one, showed as a new notification on some phones (Martin's report, Whirl thread reply 76937234), so
 * nothing unchanged is posted again then, and a sync never posts an unchanged notification in the background either
 * (such as the first sync in a new process, which runs before the app counts as in the foreground).
 */
@Singleton
class WatchedNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val watched: WatchedRepository,
    private val queue: WatchQueue,
    private val notified: NotifiedDao,
    private val library: LibraryRepository,
    private val visits: AppVisits,
    private val fetcher: NewPostsFetcher,
) {
    private val manager = NotificationManagerCompat.from(context)

    /** A check and a sync can overlap; each posts from what it read, so they take turns. */
    private val posting = Mutex()

    /**
     * The new posts last fetched for each thread showing (Settings › Show new posts), so a sync keeps them; a thread
     * with newer replies gets them from its next check. Gone with the process: what is showing keeps its posts (an
     * unchanged notification is not posted again), and one that changes shows the counts.
     */
    private val newPosts = ConcurrentHashMap<ThreadId, NewPosts>()

    /** One check. Network and API failures propagate (the worker decides whether to retry). */
    suspend fun check(): CheckOutcome {
        val s = settings.settings.first()
        if (!s.watchedNotify || settings.apiKey() == null) {
            cancel()
            return CheckOutcome(CheckResult.OFF)
        }
        // Blocked: skip the call and record nothing, so the threads still alert once notifications are allowed.
        if (!canNotify()) return CheckOutcome(CheckResult.BLOCKED)
        val me = settings.account.first()?.userId
        val before = notified.all().associate { it.threadId to it.lastDate }
        val unread = watched.fetchUnread()
        val plan = planAlert(unread, before, me, s.ignoreOwnRepliesWatched, library.mutedThreads.first())
        // The new posts for threads about to alert (docs/plans/notification-posts.md); a thread without new replies
        // keeps what it had, a thread with them shows the counts if its page could not be fetched.
        val alerting = plan.threads.filter { it.id in plan.newIds }
        val fetched = if (s.showPostsInNotifications && alerting.isNotEmpty()) fetcher.fetch(alerting, me, s.ignoreOwnRepliesWatched) else emptyMap()
        if (s.showPostsInNotifications) {
            newPosts.keys.retainAll((plan.threads.map { it.id } - plan.newIds).toSet())
            newPosts.putAll(fetched)
        } else {
            newPosts.clear()
        }
        posting.withLock {
            when {
                !visits.inForeground -> render(plan.threads, plan.newIds, s)
                // In the app the list is in front of you: nothing new only takes away, as a sync does, and new replies
                // are posted without sound, vibration or a pop-up, leaving the rest as it is.
                plan.newIds.isEmpty() -> removeRead(plan.threads, s)
                else -> render(plan.threads, plan.newIds, s, alert = false, onlyChanged = true)
            }
        }
        // Muted threads are recorded too, so one unmuted later alerts only for a reply newer than this.
        val seen = notifiable(unread, me, s.ignoreOwnRepliesWatched)
        notified.put(seen.map { NotifiedEntity(it.id.value, it.lastDate.toInstant().toEpochMilli()) })
        notified.keepOnly(seen.map { it.id.value })
        // "posts 2/3": how many alerting threads got their posts, of those that were tried.
        val detail = if (s.showPostsInNotifications && alerting.isNotEmpty()) {
            "posts ${fetched.size}/${alerting.size.coerceAtMost(NewPostsFetcher.MAX_THREADS)}"
        } else {
            null
        }
        return CheckOutcome(CheckResult.OK, unreadThreads = plan.threads.size, newThreads = plan.newIds.size, detail = detail)
    }

    /** Brings what is showing in line with [unread] (the app's Unread list) and the style setting, silently. */
    suspend fun sync(unread: List<WatchedThread>) = sync { unread }

    /**
     * [sync] against the Unread list as it is now, read under the posting lock. [keepInSync] uses this rather than the
     * list its flow emitted: a sync for a button's local change that runs late, after the send was rejected, rolled back
     * and [keep] posted the notification again, would otherwise take it away with the stale list.
     */
    private suspend fun syncNow() = sync { watched.watched(unreadOnly = true).first().value }

    private suspend fun sync(read: suspend () -> List<WatchedThread>) {
        val s = settings.settings.first()
        if (!s.watchedNotify || !canNotify()) return
        posting.withLock {
            val threads = notifiable(read(), settings.account.first()?.userId, s.ignoreOwnRepliesWatched, library.mutedThreads.first())
            newPosts.keys.retainAll(threads.map { it.id }.toSet())
            if (!s.showPostsInNotifications) newPosts.clear()
            val restyled = showingInOtherStyle(s.notifyStyle)
            val postsTurnedOff = !s.showPostsInNotifications && showingPosts()
            // A style change, or Show new posts turned off, is made in Settings, so in the foreground too it is applied to
            // what is showing.
            if (visits.inForeground && !restyled && !postsTurnedOff) removeRead(threads, s)
            else render(threads, newIds = emptySet(), s, onlyChanged = true)
        }
    }

    /**
     * [sync] in the foreground: takes away what [threads] no longer has, and never posts. The summary cannot change
     * without a re-post, so when its list would change it goes: you are in the app, where the list is.
     */
    private fun removeRead(threads: List<WatchedThread>, s: Settings) {
        val now = threads.associate { it.id.value to it.unreadCount }
        if (now.isEmpty()) return cancel()
        val active = context.getSystemService(NotificationManager::class.java).activeNotifications
        when (s.notifyStyle) {
            NotifyStyle.SUMMARY -> {
                val summary = active.firstOrNull { it.id == NOTIFICATION_ID && it.tag == null } ?: return
                if (summary.notification.extras.shownThreads() != now) manager.cancel(NOTIFICATION_ID)
            }
            NotifyStyle.PER_THREAD -> {
                val showing = active.filter { it.id == THREAD_NOTIFICATION_ID }.mapNotNull { it.tag }
                val gone = showing.filter { it !in now }
                gone.forEach { manager.cancel(it, THREAD_NOTIFICATION_ID) }
                if (gone.size == showing.size) manager.cancel(GROUP_SUMMARY_ID)
            }
        }
    }

    /** Something is showing in the other style: the style was just changed (in Settings), so carry it over. */
    private fun showingInOtherStyle(style: NotifyStyle): Boolean {
        val active = context.getSystemService(NotificationManager::class.java).activeNotifications
        return when (style) {
            NotifyStyle.SUMMARY -> active.any { it.id == THREAD_NOTIFICATION_ID }
            NotifyStyle.PER_THREAD -> active.any { it.id == NOTIFICATION_ID && it.tag == null }
        }
    }

    /** Some notification showing has new posts in it. */
    private fun showingPosts(): Boolean = context.getSystemService(NotificationManager::class.java).activeNotifications
        .any { it.notification.extras.getBoolean(EXTRA_WITH_POSTS) }

    /** Runs [sync] whenever the app's Unread list or the notification settings change. Called once at startup. */
    fun keepInSync(scope: CoroutineScope) {
        scope.launch {
            val shape = settings.settings.map {
                listOf(it.notifyStyle, it.notifyKeepUntilRead, it.ignoreOwnRepliesWatched, it.watchedNotify, it.showPostsInNotifications)
            }
                .distinctUntilChanged()
            combine(watched.watched(unreadOnly = true).map { it.value }.distinctUntilChanged(), shape, library.mutedThreads) { _, _, _ -> }
                .collect { syncNow() }
        }
        // A mute lasts while the thread is watched: each new fetch of the All list forgets the others. Only a fetch made
        // after start counts (the cached list can be stale: a thread watched on the website since is missing), and the
        // fetch time is written in the transaction that stores the list, so the list read here is the new one.
        scope.launch {
            watched.allFetchedAt.distinctUntilChanged().drop(1).filterNotNull()
                .collect { library.keepMutedOnly(watched.watchedAsFetched()) }
        }
    }

    /** The notification's "Don't notify": mutes [ids] and takes them out of what is showing. */
    suspend fun mute(ids: List<ThreadId>) {
        library.setMuted(ids, muted = true)
        ids.forEach { manager.cancel(it.value, THREAD_NOTIFICATION_ID) }
        sync(watched.watched(unreadOnly = true).first().value)
    }

    fun cancel() = manager.cancelAll()

    /**
     * A notification button: sends [action] for [ids] at once and removes them from the notifications. With no network
     * it stays queued and is sent later, so the notification goes. False, keeping the notification, if Whirlpool
     * rejected it (rolled back) or an account switch dropped it.
     */
    suspend fun act(action: WatchAction, ids: List<ThreadId>): Boolean {
        val posts = ids.mapNotNull { id -> newPosts[id]?.let { id to it } }.toMap()
        val sent = when (queue.awaitSend(queue.perform(action, ids, undoable = false), ACT_WAIT)) {
            SendResult.SentOrQueued -> true
            is SendResult.Rejected, SendResult.Dropped -> false
        }
        if (sent) {
            // The summary is gone along with its threads; a thread's own notification takes the rest with it.
            manager.cancel(NOTIFICATION_ID)
            ids.forEach { manager.cancel(it.value, THREAD_NOTIFICATION_ID) }
            sync(watched.watched(unreadOnly = true).first().value)
        } else {
            keep(ids, posts)
        }
        return sent
    }

    /**
     * [act] failed: the action was applied to the lists at once and then rolled back, and a sync in between took the
     * notification away (a sync never brings one back). Posts it again, silently, with the [posts] it had.
     */
    private suspend fun keep(ids: List<ThreadId>, posts: Map<ThreadId, NewPosts>) {
        val s = settings.settings.first()
        if (!s.watchedNotify || !canNotify()) return
        posting.withLock {
            val unread = watched.watched(unreadOnly = true).first().value
            val threads = notifiable(unread, settings.account.first()?.userId, s.ignoreOwnRepliesWatched, library.mutedThreads.first())
            if (s.showPostsInNotifications) posts.filterKeys { id -> threads.any { it.id == id } }.forEach { (id, p) -> newPosts.putIfAbsent(id, p) }
            render(threads, newIds = emptySet(), s, alert = false, onlyChanged = true, restore = ids.toSet())
        }
    }

    /** Creates the channel; safe to call repeatedly. Called at startup so its settings exist before the first alert. */
    fun createChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_WATCHED, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_watched))
                .setDescription(context.getString(R.string.channel_watched_description))
                .build(),
        )
    }

    /**
     * Shows [threads]: the ones in [newIds] with an alert, the rest only where something is already showing for them
     * (or they are in [restore]). Switching style carries what was showing over to the new style. With [onlyChanged],
     * a notification showing just as it would be posted is left alone.
     */
    private fun render(
        threads: List<WatchedThread>,
        newIds: Set<ThreadId>,
        s: Settings,
        alert: Boolean = true,
        onlyChanged: Boolean = false,
        restore: Set<ThreadId> = emptySet(),
    ) {
        if (threads.isEmpty()) return cancel()
        val active = context.getSystemService(NotificationManager::class.java).activeNotifications
        val summary = active.firstOrNull { it.id == NOTIFICATION_ID && it.tag == null }?.notification
        val summaryShowing = summary != null
        val threadsShowing = active.filter { it.id == THREAD_NOTIFICATION_ID }.mapNotNull { n -> n.tag?.let { it to n.notification } }.toMap()
        createChannel()
        when (s.notifyStyle) {
            NotifyStyle.SUMMARY -> {
                val showing = summaryShowing || threadsShowing.isNotEmpty() || threads.any { it.id in restore }
                manager.cancel(GROUP_SUMMARY_ID)
                threadsShowing.keys.forEach { manager.cancel(it, THREAD_NOTIFICATION_ID) }
                val unchanged = onlyChanged && summary != null && summary.shows(threads, s) &&
                    (summary.flags and Notification.FLAG_AUTO_CANCEL != 0) == !s.notifyKeepUntilRead
                when {
                    newIds.isNotEmpty() -> showSummary(threads, alert = alert, s.notifyKeepUntilRead)
                    showing && !unchanged -> showSummary(threads, alert = false, s.notifyKeepUntilRead)
                }
            }
            NotifyStyle.PER_THREAD -> {
                // Coming from the summary style: everything it listed was showing.
                if (summaryShowing) manager.cancel(NOTIFICATION_ID)
                val ids = threads.map { it.id.value }.toSet()
                (threadsShowing.keys - ids).forEach { manager.cancel(it, THREAD_NOTIFICATION_ID) }
                val toShow = threads.filter { it.id in newIds || summaryShowing || it.id.value in threadsShowing || it.id in restore }
                toShow.forEach { thread ->
                    val unchanged = onlyChanged && thread.id !in newIds && threadsShowing[thread.id.value]?.shows(listOf(thread), s) == true
                    if (!unchanged) showThread(thread, alert = alert && thread.id in newIds)
                }
                val group = active.firstOrNull { it.id == GROUP_SUMMARY_ID && it.tag == null }?.notification
                val groupUnchanged = onlyChanged && toShow.none { it.id in newIds } && group?.shows(toShow, s) == true
                when {
                    toShow.isEmpty() -> manager.cancel(GROUP_SUMMARY_ID)
                    !groupUnchanged -> showGroupSummary(toShow)
                }
            }
        }
    }

    /** This notification, as posted, lists [threads] with their counts, and has no posts that [s] would now leave out. */
    private fun Notification.shows(threads: List<WatchedThread>, s: Settings): Boolean =
        extras.shownThreads() == threads.associate { it.id.value to it.unreadCount } &&
            (s.showPostsInNotifications || !extras.getBoolean(EXTRA_WITH_POSTS))

    private fun canNotify(): Boolean = canPostNotifications(context)

    /** Title and text only, for the lock screen. */
    private fun NotificationCompat.Builder.listingCounts(threads: List<WatchedThread>): NotificationCompat.Builder {
        val res = context.resources
        val count = threads.sumOf { it.unreadCount }
        val single = threads.singleOrNull()
        return setContentTitle(single?.title ?: res.getQuantityString(R.plurals.notify_title, count))
            .setContentText(
                if (single != null) res.getQuantityString(R.plurals.notify_unread_posts, count, count)
                else context.getString(
                    R.string.notify_replies_in_threads,
                    res.getQuantityString(R.plurals.notify_replies, count, count),
                    res.getQuantityString(R.plurals.notify_threads, threads.size, threads.size),
                ),
            )
    }

    /** Title, text and inbox lines for a list of threads. */
    private fun NotificationCompat.Builder.listing(threads: List<WatchedThread>): NotificationCompat.Builder {
        val res = context.resources
        val posts = threads.sumOf { it.unreadCount }
        val single = threads.singleOrNull()
        val title = single?.title ?: res.getQuantityString(R.plurals.notify_title, posts)
        val text = if (single != null) {
            res.getQuantityString(R.plurals.notify_unread_posts, posts, posts)
        } else {
            context.getString(
                R.string.notify_replies_in_threads,
                res.getQuantityString(R.plurals.notify_replies, posts, posts),
                res.getQuantityString(R.plurals.notify_threads, threads.size, threads.size),
            )
        }
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        threads.take(MAX_LINES).forEach { thread ->
            // With new posts: "Thread — Poster: what they wrote", for the newest.
            val newest = newPosts[thread.id]?.posts?.lastOrNull()
            style.addLine(
                if (newest == null) context.getString(R.string.notify_line, thread.title, thread.unreadCount)
                else context.getString(R.string.notify_line_post, thread.title, newest.author, newest.text.lineSequence().first().ifEmpty { context.getString(R.string.notify_quote) }),
            )
        }
        if (threads.size > MAX_LINES) style.setSummaryText(context.getString(R.string.notify_more, threads.size - MAX_LINES))
        return setContentTitle(title).setContentText(text).setStyle(style).setNumber(posts)
    }

    private fun builder(alert: Boolean) = NotificationCompat.Builder(context, CHANNEL_WATCHED)
        .setSmallIcon(R.drawable.ic_stat_whirl)
        .setCategory(NotificationCompat.CATEGORY_SOCIAL)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setOnlyAlertOnce(!alert)
        .setSilent(!alert)

    /** Mark read and Unwatch; a single thread's notification also offers Don't notify. */
    private fun NotificationCompat.Builder.actions(ids: List<ThreadId>, key: String): NotificationCompat.Builder {
        val raw = ids.map { it.value }.toTypedArray()
        addAction(0, context.getString(R.string.notify_mark_read), action(NotificationActionReceiver.ACTION_MARK_READ, raw, key))
        addAction(0, context.getString(R.string.notify_unwatch), action(NotificationActionReceiver.ACTION_UNWATCH, raw, key))
        if (key.isNotEmpty()) addAction(0, context.getString(R.string.notify_mute), action(NotificationActionReceiver.ACTION_MUTE, raw, key))
        return this
    }

    // canNotify() checks POST_NOTIFICATIONS; lint does not follow the helper.
    @SuppressLint("MissingPermission")
    private fun showSummary(threads: List<WatchedThread>, alert: Boolean, keepUntilRead: Boolean) {
        val notification = builder(alert)
            .listing(threads)
            .addExtras(shownExtras(threads))
            // With posts in its lines, the lock screen shows only the title and counts.
            .apply { if (threads.any { newPosts.containsKey(it.id) }) setPublicVersion(builder(alert = false).listingCounts(threads).build()) }
            .setAutoCancel(!keepUntilRead)
            .setContentIntent(openWatched())
            .actions(threads.map { it.id }, key = "")
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    @SuppressLint("MissingPermission")
    private fun showGroupSummary(threads: List<WatchedThread>) {
        val notification = builder(alert = false)
            .listing(threads)
            .setGroup(GROUP_WATCHED)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(openWatched())
            .addExtras(shownExtras(threads))
            .build()
        manager.notify(GROUP_SUMMARY_ID, notification)
    }

    @SuppressLint("MissingPermission")
    private fun showThread(thread: WatchedThread, alert: Boolean) {
        val posts = thread.unreadCount
        val notification = builder(alert)
            .setContentTitle(thread.title)
            .setContentText(context.resources.getQuantityString(R.plurals.notify_unread_posts, posts, posts))
            .setSubText(thread.forumName)
            .setWhen(thread.lastDate.toInstant().toEpochMilli())
            .setShowWhen(true)
            .setNumber(posts)
            .setGroup(GROUP_WATCHED)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(openThread(thread))
            .actions(listOf(thread.id), key = thread.id.value)
            .addExtras(shownExtras(listOf(thread)))
            .apply { newPosts[thread.id]?.let { conversation(thread, it) } }
            .build()
        manager.notify(thread.id.value, THREAD_NOTIFICATION_ID, notification)
    }

    /**
     * A thread's new posts as a conversation: each post a message from its poster, oldest first, with "+N earlier posts"
     * beside the forum when not all of them fit (as a message it would be the reader's). The lock screen shows only the
     * thread and its count ([setPublicVersion]).
     */
    private fun NotificationCompat.Builder.conversation(thread: WatchedThread, new: NewPosts): NotificationCompat.Builder {
        val me = Person.Builder().setName(context.getString(R.string.notify_you)).build()
        val style = NotificationCompat.MessagingStyle(me).setConversationTitle(thread.title).setGroupConversation(true)
        val start = new.posts.firstNotNullOfOrNull { it.postedAt }?.atZone(SYDNEY)?.toInstant()?.toEpochMilli() ?: thread.lastDate.toInstant().toEpochMilli()
        if (new.earlier > 0) {
            val earlier = context.resources.getQuantityString(R.plurals.notify_earlier, new.earlier, new.earlier)
            setSubText(context.getString(R.string.notify_sub_earlier, thread.forumName, earlier))
        }
        new.posts.forEach { post ->
            val at = post.postedAt?.atZone(SYDNEY)?.toInstant()?.toEpochMilli() ?: start
            val poster = Person.Builder().setName(post.author).setKey(post.authorId.toString()).build()
            style.addMessage(post.text.ifEmpty { context.getString(R.string.notify_quote) }, at, poster)
        }
        val posts = thread.unreadCount
        val public = NotificationCompat.Builder(context, CHANNEL_WATCHED)
            .setSmallIcon(R.drawable.ic_stat_whirl)
            .setContentTitle(thread.title)
            .setContentText(context.resources.getQuantityString(R.plurals.notify_unread_posts, posts, posts))
            .build()
        return setStyle(style).setPublicVersion(public).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
    }

    /** What a notification for [threads] shows ([EXTRA_SHOWN], [EXTRA_WITH_POSTS]), so a later render can tell if it changed. */
    private fun shownExtras(threads: List<WatchedThread>) = Bundle().apply {
        putStringArray(EXTRA_SHOWN, threads.map { "${it.id.value}:${it.unreadCount}" }.toTypedArray())
        putBoolean(EXTRA_WITH_POSTS, threads.any { newPosts.containsKey(it.id) })
    }

    private fun launchIntent() = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
        .setPackage(context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun openWatched(): PendingIntent =
        PendingIntent.getActivity(
            context, 0, launchIntent().putExtra(EXTRA_OPEN_WATCHED, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Opens [thread] as a tap in Watched would (MainActivity reads the extras). */
    private fun openThread(thread: WatchedThread): PendingIntent {
        val intent = launchIntent()
            .putExtra(EXTRA_THREAD_ID, thread.id.value)
            .putExtra(EXTRA_FORUM_ID, thread.forumId)
            .putExtra(EXTRA_LAST_PAGE, thread.lastPage)
            .putExtra(EXTRA_LAST_READ_POST, thread.lastReadPost)
            .putExtra(EXTRA_UNREAD_COUNT, thread.unreadCount)
        return PendingIntent.getActivity(
            context, thread.id.value.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** [key] keeps one thread's buttons from replacing another's (PendingIntents match on action and request code). */
    private fun action(name: String, ids: Array<String>, key: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).setAction(name).putExtra(NotificationActionReceiver.EXTRA_IDS, ids)
        return PendingIntent.getBroadcast(context, (name + key).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CHANNEL_WATCHED = "watched_threads"
        /** The summary style's notification. */
        const val NOTIFICATION_ID = 1
        /** The per-thread style's group summary. */
        const val GROUP_SUMMARY_ID = 2
        /** The per-thread style's notifications, tagged with the thread id. */
        const val THREAD_NOTIFICATION_ID = 3
        private const val GROUP_WATCHED = "au.howesthat.whirl.WATCHED"
        /** How long a button waits for the send; a receiver has about 10 s. */
        private val ACT_WAIT = 5.seconds

        /** Boolean extra on the launch intent: open the Watched screen. */
        const val EXTRA_OPEN_WATCHED = "au.howesthat.whirl.OPEN_WATCHED"

        /** Extras on the launch intent from a thread's notification: open that thread as Watched would. */
        const val EXTRA_THREAD_ID = "au.howesthat.whirl.THREAD_ID"
        const val EXTRA_FORUM_ID = "au.howesthat.whirl.FORUM_ID"
        const val EXTRA_LAST_PAGE = "au.howesthat.whirl.LAST_PAGE"
        const val EXTRA_LAST_READ_POST = "au.howesthat.whirl.LAST_READ_POST"
        const val EXTRA_UNREAD_COUNT = "au.howesthat.whirl.UNREAD_COUNT"

        private const val MAX_LINES = 6

        /** Whirlpool's times are Sydney's (`Post.postedAt`). */
        private val SYDNEY = ZoneId.of("Australia/Sydney")

        /** On each notification: the threads it lists, as "id:unread", so a sync can tell if it changed. */
        private const val EXTRA_SHOWN = "au.howesthat.whirl.SHOWN_THREADS"

        /** On each notification: whether it shows new posts, so turning Show new posts off can take them away. */
        private const val EXTRA_WITH_POSTS = "au.howesthat.whirl.WITH_POSTS"

        private fun Bundle.shownThreads(): Map<String, Int> = getStringArray(EXTRA_SHOWN).orEmpty().associate { entry ->
            entry.substringBeforeLast(':') to (entry.substringAfterLast(':').toIntOrNull() ?: -1)
        }
    }
}
