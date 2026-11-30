package au.howesthat.whirl.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import au.howesthat.whirl.core.data.Account
import au.howesthat.whirl.core.data.AccountGeneration
import au.howesthat.whirl.core.data.LibraryRepository
import au.howesthat.whirl.core.data.NotifyStyle
import au.howesthat.whirl.core.data.SettingsRepository
import au.howesthat.whirl.core.model.WatchAction
import au.howesthat.whirl.core.data.WatchSendScheduler
import au.howesthat.whirl.core.data.WatchedRepository
import au.howesthat.whirl.core.database.NotifiedEntity
import au.howesthat.whirl.core.database.RoomTransactor
import au.howesthat.whirl.core.database.WhirlDatabase
import au.howesthat.whirl.core.model.ThreadId
import au.howesthat.whirl.core.network.RetryPolicy
import au.howesthat.whirl.core.network.WhirlpoolApi
import au.howesthat.whirl.core.network.WhirlpoolHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import au.howesthat.whirl.core.data.WatchedStore
import au.howesthat.whirl.core.data.AppVisits
import au.howesthat.whirl.core.scraper.ThreadPageParser
import au.howesthat.whirl.core.network.WhirlpoolUrls
import au.howesthat.whirl.core.network.WhirlpoolWeb
import au.howesthat.whirl.core.data.Choice
import au.howesthat.whirl.core.data.ForumRepository
import au.howesthat.whirl.core.data.ThreadPageRepository
import au.howesthat.whirl.core.data.WatchQueue

@RunWith(RobolectricTestRunner::class)
class WatchedNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val server = MockWebServer().apply { start() }
    private val db = Room.inMemoryDatabaseBuilder(context, WhirlDatabase::class.java).allowMainThreadQueries().build()
    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val settings = SettingsRepository(context)
    private val api = WhirlpoolApi(WhirlpoolHttp.client("Whirl/test"), settings::apiKey, server.url("/api/"), RetryPolicy.NONE)
    private val store = WatchedStore(db.threadDao(), db.fetchLogDao(), db.pendingWatchDao(), RoomTransactor(db), AccountGeneration(), Clock.systemUTC())
    private val watched = WatchedRepository(api, store)
    private val library = LibraryRepository(context, db.forumDao())
    private val queue = WatchQueue(api, store, watched, WatchSendScheduler.None, Dispatchers.Default, appScope)
    private val visits = AppVisits()
    private val pages = ThreadPageRepository(
        WhirlpoolWeb(WhirlpoolHttp.client("Whirl/test"), WhirlpoolUrls(server.url("/")), RetryPolicy.NONE), db.threadPageDao(),
        ForumRepository(api, db.forumDao(), db.fetchLogDao(), Clock.systemUTC()), Clock.systemUTC(), Dispatchers.Default,
    )
    private val notifier = WatchedNotifier(context, settings, watched, queue, db.notifiedDao(), library, visits, NewPostsFetcher(pages, Dispatchers.Default))
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() = runTest {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.signIn("k", Account(216903, "d@llin"))
        settings.update { it.copy(watchedNotify = true, ignoreOwnRepliesWatched = false, notifyStyle = NotifyStyle.SUMMARY, notifyKeepUntilRead = false, notifyPosts = Choice.DEFAULT) }
        library.setMuted(library.mutedThreads.first(), muted = false) // one library store per JVM
    }

    @After
    fun tearDown() {
        appScope.cancel()
        server.close()
        db.close()
    }

    private fun fixture(name: String) = File(System.getProperty("whirl.fixtures"), "api/$name").readText()

    private fun enqueue(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun shown(): Notification? = shadowOf(manager).getNotification(WatchedNotifier.NOTIFICATION_ID)

    private val unreadTwo get() = fixture("api_watched_mode0.json")

    private fun thread(id: String): Notification? = shadowOf(manager).getNotification(id, WatchedNotifier.THREAD_NOTIFICATION_ID)

    private fun groupSummary(): Notification? = shadowOf(manager).getNotification(WatchedNotifier.GROUP_SUMMARY_ID)

    private fun lines(n: Notification) = n.extras.getCharSequenceArray(NotificationCompat.EXTRA_TEXT_LINES)!!.map { it.toString() }

    private fun alerts(n: Notification) = n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0

    private suspend fun cachedUnread() = watched.watched(unreadOnly = true).first().value

    @Test
    fun `new replies alert once, listing every unread thread`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        val url = server.takeRequest().url
        assertEquals("watched", url.queryParameter("get"))
        assertEquals("0", url.queryParameter("watchedmode"))

        val n = assertNotNull(shown())
        assertEquals(WatchedNotifier.CHANNEL_WATCHED, n.channelId)
        assertEquals("New watched thread replies", n.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals("18210 new replies in 2 threads", n.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        val lines = n.extras.getCharSequenceArray(NotificationCompat.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(listOf("Bike Riding (683)", "Electric Vehicles (17527)"), lines)
        assertEquals(0, n.flags and Notification.FLAG_ONLY_ALERT_ONCE, "alerts")
        assertEquals(listOf("Mark read", "Unwatch"), n.actions.map { it.title.toString() })
        assertEquals(setOf("9yvx1663", "9q684xp3"), db.notifiedDao().all().map { it.threadId }.toSet())

        // Same replies again: the notification is refreshed without alerting.
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(assertNotNull(shown()).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)

        // Dismissed, and nothing new: it stays dismissed.
        manager.cancelAll()
        enqueue(unreadTwo)
        notifier.check()
        assertNull(shown())
    }

    @Test
    fun `a muted thread stays out of the notification and never alerts`() = runTest {
        library.setMuted(listOf(ThreadId("9q684xp3")), muted = true)
        enqueue(unreadTwo)
        notifier.check()
        val n = assertNotNull(shown())
        assertEquals("Bike Riding", n.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals(setOf("9yvx1663", "9q684xp3"), db.notifiedDao().all().map { it.threadId }.toSet(), "both recorded, so an unmute alerts only for newer replies")
        assertEquals(2, cachedUnread().size, "still in Watched")

        // Bike muted too: nothing left to show.
        library.setMuted(listOf(ThreadId("9yvx1663")), muted = true)
        notifier.sync(cachedUnread())
        assertNull(shown())
    }

    @Test
    fun `a thread's Don't notify button mutes it and removes its notification`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        enqueue(unreadTwo)
        notifier.check()
        val bike = assertNotNull(thread("9yvx1663"))
        assertEquals(listOf("Mark read", "Unwatch", "Don't notify"), bike.actions.map { it.title.toString() })
        val (action, ids) = assertNotNull(NotificationActionReceiver.parse(shadowOf(bike.actions[2].actionIntent).savedIntent))
        assertNull(action, "local, nothing to send")
        notifier.mute(ids)
        assertEquals(setOf(ThreadId("9yvx1663")), library.mutedThreads.first())
        assertNull(thread("9yvx1663"))
        assertEquals(listOf("Electric Vehicles (17527)"), lines(assertNotNull(groupSummary())))
    }

    @Test
    fun `a thread unmuted alerts only for replies after the ones it missed`() = runTest {
        library.setMuted(listOf(ThreadId("9q684xp3")), muted = true)
        enqueue(unreadTwo)
        notifier.check()
        library.setMuted(listOf(ThreadId("9q684xp3")), muted = false)
        manager.cancelAll()
        enqueue(unreadTwo)
        notifier.check()
        assertNull(shown(), "no new reply in either thread: nothing alerts")
    }

    private fun muted() = runBlocking { library.mutedThreads.first().map { it.value }.toSet() }

    /** Waits (in real time: the collectors run on [appScope]) until the mutes are [expected]. */
    private fun awaitMuted(expected: Set<String>) = runBlocking { withTimeout(5_000) { library.mutedThreads.first { m -> m.map { it.value }.toSet() == expected } } }

    @Test
    fun `mutes are forgotten after a new fetch of the All list, never against the cache at start`() = runTest {
        enqueue(fixture("api_watched_mode1.json"))
        watched.refresh(unreadOnly = false, force = true)
        // "9zzzzzzz" stands for a thread watched on the website since the cached All list was fetched.
        library.setMuted(listOf(ThreadId("9yvx1663"), ThreadId("9zzzzzzz")), muted = true)
        notifier.keepInSync(appScope)
        Thread.sleep(300)
        assertEquals(setOf("9yvx1663", "9zzzzzzz"), muted(), "the cached list is not a fresh fetch")

        enqueue(fixture("api_watched_mode1.json"))
        watched.refresh(unreadOnly = false, maxAge = Duration.ZERO)
        awaitMuted(setOf("9yvx1663"))
    }

    @Test
    fun `an Unwatch waiting for Undo keeps its mute`() = runTest {
        enqueue(fixture("api_watched_mode1.json"))
        watched.refresh(unreadOnly = false, force = true)
        library.setMuted(listOf(ThreadId("9yvx1663"), ThreadId("9zzzzzzz")), muted = true)
        notifier.keepInSync(appScope)
        queue.perform(WatchAction.UNWATCH, listOf(ThreadId("9yvx1663")), undoable = true)

        enqueue(fixture("api_watched_mode1.json"))
        watched.refresh(unreadOnly = false, maxAge = Duration.ZERO)
        awaitMuted(setOf("9yvx1663"))
    }

    @Test
    fun `a reply newer than the one notified alerts again`() = runTest {
        fun millis(date: String) = OffsetDateTime.parse(date).toInstant().toEpochMilli()
        // Both already notified at their current last posts: no alert, and nothing showing to refresh.
        db.notifiedDao().put(
            listOf(NotifiedEntity("9yvx1663", millis("2026-10-20T17:23:15+10:00")), NotifiedEntity("9q684xp3", millis("2026-10-20T14:28:45+10:00"))),
        )
        enqueue(unreadTwo)
        notifier.check()
        assertNull(shown())

        // 9yvx1663 was notified for an earlier post.
        db.notifiedDao().put(listOf(NotifiedEntity("9yvx1663", millis("2026-10-20T17:00:00+10:00"))))
        enqueue(unreadTwo)
        notifier.check()
        assertEquals(0, assertNotNull(shown()).flags and Notification.FLAG_ONLY_ALERT_ONCE)
    }

    @Test
    fun `nothing unread cancels, and forgets what was notified`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        assertNotNull(shown())
        enqueue(fixture("api_recent_14d.json").replace("\"RECENT\"", "\"WATCHED\""))
        notifier.check()
        assertNull(shown())
        assertEquals(emptyList(), db.notifiedDao().all())
    }

    @Test
    fun `one thread is named in the title`() = runTest {
        // With "ignore my own replies", a thread whose last post is mine (muli's, here) is left out.
        settings.signIn("k", Account(456291, "muli"))
        settings.update { it.copy(ignoreOwnRepliesWatched = true) }
        enqueue(unreadTwo)
        notifier.check()
        val n = assertNotNull(shown())
        assertEquals(1, n.extras.getCharSequenceArray(NotificationCompat.EXTRA_TEXT_LINES)!!.size)
        assertEquals("Bike Riding", n.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals("683 unread posts", n.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
    }

    @Test
    fun `alerts off cancels without calling the API`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        settings.update { it.copy(watchedNotify = false) }
        notifier.check()
        assertNull(shown())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `without permission nothing is posted`() = runTest {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.check()
        assertNull(shown())
        assertEquals(0, server.requestCount)
        assertEquals(emptyList(), db.notifiedDao().all(), "they alert once allowed")

        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        enqueue(unreadTwo)
        notifier.check()
        assertNotNull(shown())
    }

    @Test
    fun `the notification's Mark read button marks every listed thread read and removes it`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        val markRead = assertNotNull(shown()).actions.first()
        val intent = shadowOf(markRead.actionIntent).savedIntent
        val (action, ids) = assertNotNull(NotificationActionReceiver.parse(intent))
        assertEquals(WatchAction.MARK_READ, action)
        assertEquals(listOf(ThreadId("9yvx1663"), ThreadId("9q684xp3")), ids)

        server.takeRequest()
        enqueue(fixture("api_watched_mode1.json").replace("\"UNREAD\":683", "\"UNREAD\":0").replace("\"UNREAD\":17527", "\"UNREAD\":0"))
        assertTrue(notifier.act(assertNotNull(action), ids))
        assertEquals("9yvx1663,9q684xp3", server.takeRequest().url.queryParameter("watchedread"))
        assertNull(shown())
        assertEquals(emptyList(), watched.watched(unreadOnly = true).first().value)
    }

    /** The send is held back, so [WatchedNotifier.keepInSync] sees the action applied before it is rolled back. */
    private fun enqueueRejected() = server.enqueue(
        MockResponse.Builder().code(500).body(fixture("api_cmd_bogus_id_500.html")).headersDelay(500, TimeUnit.MILLISECONDS).build(),
    )

    @Test
    fun `a failed button keeps the notification`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        notifier.keepInSync(appScope)
        enqueueRejected()
        enqueue(fixture("api_watched_mode1.json"))
        assertFalse(notifier.act(WatchAction.UNWATCH, listOf(ThreadId("9yvx1663"))))
        Thread.sleep(300) // the rollback's sync
        assertEquals(2, lines(assertNotNull(shown())).size)
        assertEquals(2, watched.watched(unreadOnly = true).first().value.size, "rolled back")
    }

    @Test
    fun `a failed button keeps a thread's own notification and its posts`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts())
        enqueuePage()
        enqueuePage()
        notifier.check()
        notifier.keepInSync(appScope)
        enqueueRejected()
        enqueue(fixture("api_watched_mode1.json"))
        assertFalse(notifier.act(WatchAction.MARK_READ, listOf(ThreadId("9yvx1663"))))
        Thread.sleep(300)
        val bike = assertNotNull(thread("9yvx1663"), "back, as it was")
        assertFalse(alerts(bike))
        assertNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(bike))
        assertNotNull(thread("9q684xp3"))
    }

    @Test
    fun `a tap removes the summary, unless it is kept until read`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(assertNotNull(shown()).flags and Notification.FLAG_AUTO_CANCEL != 0)
        settings.update { it.copy(notifyKeepUntilRead = true) }
        notifier.sync(cachedUnread())
        assertEquals(0, assertNotNull(shown()).flags and Notification.FLAG_AUTO_CANCEL)
    }

    @Test
    fun `one per thread, each thread gets its own notification and buttons, under a silent group summary`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        enqueue(unreadTwo)
        notifier.check()
        assertNull(shown())

        val bike = assertNotNull(thread("9yvx1663"))
        assertEquals("Bike Riding", bike.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals("683 unread posts", bike.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertTrue(alerts(bike))
        assertTrue(bike.flags and Notification.FLAG_AUTO_CANCEL != 0, "a tap opens the thread and removes it")
        val (action, ids) = assertNotNull(NotificationActionReceiver.parse(shadowOf(bike.actions.first().actionIntent).savedIntent))
        assertEquals(WatchAction.MARK_READ, action)
        assertEquals(listOf(ThreadId("9yvx1663")), ids)
        val open = shadowOf(bike.contentIntent).savedIntent
        assertEquals("9yvx1663", open.getStringExtra(WatchedNotifier.EXTRA_THREAD_ID))
        assertEquals(683, open.getIntExtra(WatchedNotifier.EXTRA_UNREAD_COUNT, -1), "so it opens at the first unread post")
        assertNotNull(thread("9q684xp3"))

        val summary = assertNotNull(groupSummary())
        assertEquals(listOf("Bike Riding (683)", "Electric Vehicles (17527)"), lines(summary))
        assertFalse(alerts(summary))

        // Nothing new: a dismissed thread stays dismissed, and the summary lists only what is left.
        manager.cancel("9yvx1663", WatchedNotifier.THREAD_NOTIFICATION_ID)
        enqueue(unreadTwo)
        notifier.check()
        assertNull(thread("9yvx1663"))
        assertFalse(alerts(assertNotNull(thread("9q684xp3"))))
        assertEquals(listOf("Electric Vehicles (17527)"), lines(assertNotNull(groupSummary())))
    }

    @Test
    fun `one per thread, only the thread with a new reply alerts`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        db.notifiedDao().put(listOf(NotifiedEntity("9q684xp3", OffsetDateTime.parse("2026-10-20T14:28:45+10:00").toInstant().toEpochMilli())))
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(alerts(assertNotNull(thread("9yvx1663"))))
        assertNull(thread("9q684xp3"), "already notified, and not showing")
    }

    @Test
    fun `sync follows the app's unread list without alerting or coming back once dismissed`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        val unread = cachedUnread()

        // Read in the app: the summary drops it, silently.
        notifier.sync(unread.filter { it.id.value == "9q684xp3" })
        val n = assertNotNull(shown())
        assertEquals("Electric Vehicles", n.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertFalse(alerts(n))

        // Dismissed: a sync does not bring it back.
        manager.cancelAll()
        notifier.sync(unread)
        assertNull(shown())

        // Everything read: gone.
        enqueue(unreadTwo)
        notifier.check()
        notifier.sync(emptyList())
        assertNull(shown())
    }

    @Test
    fun `sync drops a thread read in the app from the per-thread notifications`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        enqueue(unreadTwo)
        notifier.check()
        val ev = assertNotNull(thread("9q684xp3"))
        notifier.sync(cachedUnread().filter { it.id.value == "9q684xp3" })
        assertNull(thread("9yvx1663"))
        assertTrue(ev === thread("9q684xp3"), "left as it is, not posted again")
        assertEquals(listOf("Electric Vehicles (17527)"), lines(assertNotNull(groupSummary())))
        notifier.sync(emptyList())
        assertNull(thread("9q684xp3"))
        assertNull(groupSummary())
    }

    private val page = File(System.getProperty("whirl.fixtures"), "html/thread_97r5wzn3_last.html").readText()
    private val lastPost = ThreadPageParser.parse(page).posts.last()

    /** The watched fixture with both threads' last-read post set so that [unread] posts of [page] are new. */
    private fun watchedWithNewPosts(unread: Int = 2) = unreadTwo
        .replace(Regex("\"LASTREAD\":\\s*\\d+"), "\"LASTREAD\":${lastPost.number - unread}")
        .replace(Regex("\"UNREAD\":\\s*\\d+"), "\"UNREAD\":$unread")

    private fun enqueuePage(code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(if (code == 200) page else "").build())

    @Test
    fun `with new posts on, each thread's notification is a conversation of its new posts`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts())
        enqueuePage()
        enqueuePage()
        val outcome = notifier.check()
        assertEquals("posts 2/2", outcome.detail)
        val n = assertNotNull(thread("9yvx1663"))
        val style = assertNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n))
        assertEquals("Bike Riding", style.conversationTitle.toString())
        assertEquals(2, style.messages.size)
        assertEquals(lastPost.author.name, style.messages.last().person?.name.toString())
        assertTrue(alerts(n))
        // The lock screen gets the thread and its count only.
        val public = assertNotNull(n.publicVersion)
        assertEquals("2 unread posts", public.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(public))
    }

    @Test
    fun `with new posts on, the summary's lines name the newest poster, and a failed page shows the count`() = runBlocking<Unit> {
        settings.update { it.copy(notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts(unread = 7))
        enqueuePage()
        enqueuePage(code = 500)
        assertEquals("posts 1/2", notifier.check().detail)
        val lines = lines(assertNotNull(shown()))
        assertTrue(lines[0].startsWith("Bike Riding — ${lastPost.author.name}: "), lines[0])
        assertEquals("Electric Vehicles (7)", lines[1])
        assertNotNull(assertNotNull(shown()).publicVersion)
    }

    @Test
    fun `with new posts off, no page is fetched`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.OFF) }
        enqueue(watchedWithNewPosts())
        assertNull(notifier.check().detail)
        assertEquals(1, server.requestCount)
        assertNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(assertNotNull(thread("9yvx1663"))))
    }

    @Test
    fun `in the app, new replies are posted silently and a read never re-posts`() = runTest {
        visits.onForeground()
        enqueue(unreadTwo)
        notifier.check()
        val first = assertNotNull(shown())
        assertFalse(alerts(first), "silent while the app is open")
        assertEquals(2, lines(first).size)

        // Nothing changed: left as it is, not posted again.
        notifier.sync(cachedUnread())
        assertTrue(first === shown(), "not re-posted")

        // A thread read in the app: the summary goes rather than being re-posted with one line.
        notifier.sync(cachedUnread().filter { it.id.value == "9q684xp3" })
        assertNull(shown())

        // Back in the background, a check alerts as usual for anything new.
        visits.onBackground()
        db.notifiedDao().keepOnly(emptyList())
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(alerts(assertNotNull(shown())))
    }

    @Test
    fun `in the app, a thread read takes its own notification away and leaves the rest as they are`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        enqueue(unreadTwo)
        notifier.check()
        val kept = assertNotNull(thread("9q684xp3"))
        visits.onForeground()
        notifier.sync(cachedUnread().filter { it.id.value == "9q684xp3" })
        assertNull(thread("9yvx1663"))
        assertTrue(kept === thread("9q684xp3"), "not re-posted")
        assertNotNull(groupSummary())
        notifier.sync(emptyList())
        assertNull(thread("9q684xp3"))
        assertNull(groupSummary())
    }

    @Test
    fun `changing the style carries a showing notification over, in the app too`() = runTest {
        visits.onForeground()
        enqueue(unreadTwo)
        notifier.check()
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        notifier.sync(cachedUnread())
        assertNull(shown())
        assertFalse(alerts(assertNotNull(thread("9yvx1663"))))
        assertNotNull(thread("9q684xp3"))

        settings.update { it.copy(notifyStyle = NotifyStyle.SUMMARY) }
        notifier.sync(cachedUnread())
        assertNull(thread("9yvx1663"))
        assertNull(groupSummary())
        assertEquals(2, lines(assertNotNull(shown())).size)
    }

    @Test
    fun `the worker retries network failures, gives up on the rest, records every run and sets the alarm`() = runTest {
        val clock = TestClock()
        val alarm = CheckAlarm(context, db.checkLogDao(), clock)
        val history = CheckHistory(context, db.checkLogDao(), settings, clock, alarm)
        settings.setSetupDone()
        settings.update { it.copy(notifyIntervalMinutes = 240) }
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                WatchedCheckWorker(appContext, workerParameters, notifier, history, alarm, settings)
        }
        // WorkManager counts a scheduled run as attempt 0; the test builder starts at 1 unless told.
        fun worker(attempt: Int = 0) = TestListenableWorkerBuilder<WatchedCheckWorker>(context).setWorkerFactory(factory).setRunAttemptCount(attempt).build()
        enqueue(unreadTwo)
        val ok = worker().doWork()
        assertIs<ListenableWorker.Result.Success>(ok)
        assertNotNull(shown())
        val firstCheck = clock.now
        assertEquals(firstCheck.plusSeconds(240 * 60), alarm.next(), "the alarm, an interval after the check")

        // The fallback falling due just after the alarm's check: skipped, not recorded, and the alarm stays.
        clock.advanceMinutes(3)
        assertIs<ListenableWorker.Result.Success>(worker().doWork())
        assertEquals(1, history.records.first().size)
        assertEquals(firstCheck.plusSeconds(240 * 60), alarm.next())

        // The alarm's run and an overdue fallback run starting together: the second waits, then is skipped.
        clock.advanceMinutes(240)
        enqueue(unreadTwo)
        enqueue(unreadTwo)
        listOf(async(Dispatchers.Default) { worker().doWork() }, async(Dispatchers.Default) { worker().doWork() }).awaitAll()
        assertEquals(2, history.records.first().size, "one check, not two")

        clock.advanceMinutes(240)
        server.close()
        assertIs<ListenableWorker.Result.Retry>(worker().doWork())
        assertIs<ListenableWorker.Result.Success>(worker(attempt = 3).doWork(), "the next period tries again")

        // Newest first.
        val records = history.records.first()
        assertEquals(listOf(CheckResult.NETWORK, CheckResult.NETWORK, CheckResult.OK, CheckResult.OK), records.map { it.outcome.result })
        assertEquals(listOf(3, 0, 0, 0), records.map { it.attempt })
        assertEquals(CheckOutcome(CheckResult.OK, unreadThreads = 2, newThreads = 2), records.last().outcome)
        assertEquals("Network", records.first().outcome.detail)
        assertEquals(240, records.first().intervalMinutes)
        assertEquals(clock.now.plusSeconds(240 * 60), alarm.next(), "from the retry, the last check")

        settings.update { it.copy(watchedNotify = false) }
        alarm.cancel()
        clock.advanceMinutes(240)
        worker().doWork()
        assertNull(alarm.next(), "not set again once the alerts are off")
    }

    @Test
    fun `a check says why it fetched nothing`() = runTest {
        assertEquals(CheckOutcome(CheckResult.OK, unreadThreads = 2, newThreads = 2), run { enqueue(unreadTwo); notifier.check() })
        assertEquals(CheckOutcome(CheckResult.OK, unreadThreads = 2, newThreads = 0), run { enqueue(unreadTwo); notifier.check() })
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(CheckResult.BLOCKED, notifier.check().result)
        settings.update { it.copy(watchedNotify = false) }
        assertEquals(CheckResult.OFF, notifier.check().result)
    }

    @Test
    fun `the history keeps the most recent checks`() = runTest {
        val history = CheckHistory(context, db.checkLogDao(), settings, Clock.systemUTC(), CheckAlarm(context, db.checkLogDao(), Clock.systemUTC()))
        repeat(CheckHistory.KEEP + 5) { i -> history.record(Instant.ofEpochSecond(i * 3600L), attempt = 0, CheckOutcome(CheckResult.OK, unreadThreads = i)) }
        val records = history.records.first()
        assertEquals(CheckHistory.KEEP, records.size)
        assertEquals(CheckHistory.KEEP + 4, records.first().outcome.unreadThreads)
        assertEquals(5, records.last().outcome.unreadThreads)
    }

    @Test
    fun `in the app, a check with nothing new leaves the summary as it is`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        val first = assertNotNull(shown())
        visits.onForeground()
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(first === shown(), "not re-posted")
    }

    @Test
    fun `in the app, a check posts only the thread with a new reply`() = runTest {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD) }
        enqueue(unreadTwo)
        notifier.check()
        val bike = assertNotNull(thread("9yvx1663"))
        val ev = assertNotNull(thread("9q684xp3"))
        visits.onForeground()
        enqueue(unreadTwo)
        notifier.check()
        assertTrue(bike === thread("9yvx1663"), "nothing new: not re-posted")
        assertTrue(ev === thread("9q684xp3"))

        // A newer reply in Bike Riding: posted, silently; Electric Vehicles is left as it is.
        db.notifiedDao().put(listOf(NotifiedEntity("9yvx1663", OffsetDateTime.parse("2026-10-20T17:00:00+10:00").toInstant().toEpochMilli())))
        enqueue(unreadTwo)
        notifier.check()
        val newer = assertNotNull(thread("9yvx1663"))
        assertFalse(bike === newer)
        assertFalse(alerts(newer))
        assertTrue(ev === thread("9q684xp3"))
    }

    @Test
    fun `a sync with nothing changed re-posts nothing`() = runTest {
        enqueue(unreadTwo)
        notifier.check()
        val first = assertNotNull(shown())
        notifier.sync(cachedUnread())
        assertTrue(first === shown(), "not re-posted")
    }

    @Test
    fun `a new process's first sync keeps the posts it does not have`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts())
        enqueuePage()
        enqueuePage()
        notifier.check()
        val bike = assertNotNull(thread("9yvx1663"))
        val group = assertNotNull(groupSummary())

        // The app opened after its process died: a new notifier, with no posts in memory, syncs at start, before the
        // app counts as in the foreground.
        val fresh = WatchedNotifier(context, settings, watched, queue, db.notifiedDao(), library, AppVisits(), NewPostsFetcher(pages, Dispatchers.Default))
        fresh.sync(cachedUnread())
        assertTrue(bike === thread("9yvx1663"), "not re-posted")
        assertTrue(group === groupSummary())
        assertNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(assertNotNull(thread("9yvx1663"))))
    }

    @Test
    fun `turning new posts off takes them out of what is showing, in the app too`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts())
        enqueuePage()
        enqueuePage()
        notifier.check()
        visits.onForeground()
        notifier.keepInSync(appScope)
        settings.update { it.copy(notifyPosts = Choice.OFF) }
        // The sync runs on appScope and re-posts one thread after another, then the group summary. Wait for all of it
        // (tolerating a moment with a notification missing): waiting on the first thread alone let the asserts below race
        // the rest of the sync on a slow CI machine.
        fun settled(): Boolean {
            val shown = listOf("9yvx1663", "9q684xp3").map { thread(it) }
            return shown.all { it != null && NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) == null } &&
                groupSummary()?.let { lines(it) } == listOf("Bike Riding (2)", "Electric Vehicles (2)")
        }
        withTimeout(10_000) { while (!settled()) delay(50) }
        val bike = assertNotNull(thread("9yvx1663"))
        assertEquals("2 unread posts", bike.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertFalse(alerts(bike))
        assertNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(assertNotNull(thread("9q684xp3"))))
        assertEquals(listOf("Bike Riding (2)", "Electric Vehicles (2)"), lines(assertNotNull(groupSummary())))
    }

    @Test
    fun `the earlier posts are counted under the thread, not sent by the reader`() = runBlocking<Unit> {
        settings.update { it.copy(notifyStyle = NotifyStyle.PER_THREAD, notifyPosts = Choice.ON) }
        enqueue(watchedWithNewPosts(unread = 7))
        enqueuePage()
        enqueuePage()
        notifier.check()
        val n = assertNotNull(thread("9yvx1663"))
        val style = assertNotNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n))
        assertEquals(NewPostsFetcher.MAX_POSTS, style.messages.size, "the posts only")
        assertTrue(style.messages.all { it.person != null }, "none from the reader")
        assertTrue(n.extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT).toString().endsWith("+2 earlier posts"))
    }
}
