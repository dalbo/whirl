package au.howesthat.whirl.core.notifications

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import au.howesthat.whirl.core.data.ForumRepository
import au.howesthat.whirl.core.data.ThreadPageRepository
import au.howesthat.whirl.core.database.WhirlDatabase
import au.howesthat.whirl.core.model.ThreadId
import au.howesthat.whirl.core.model.UserRef
import au.howesthat.whirl.core.model.WatchedThread
import au.howesthat.whirl.core.model.notificationText
import au.howesthat.whirl.core.network.RetryPolicy
import au.howesthat.whirl.core.network.WhirlpoolApi
import au.howesthat.whirl.core.network.WhirlpoolHttp
import au.howesthat.whirl.core.network.WhirlpoolUrls
import au.howesthat.whirl.core.network.WhirlpoolWeb
import au.howesthat.whirl.core.scraper.PostBodyParser
import au.howesthat.whirl.core.scraper.ThreadPageParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.OffsetDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The new posts a check fetches for its notifications (`docs/plans/notification-posts.md` step 3). In real time
 * (runBlocking): under runTest's virtual time the fetcher's time limit passes at once while a fetch runs on a real thread.
 */
@RunWith(RobolectricTestRunner::class)
class NewPostsFetcherTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val server = MockWebServer().apply { start() }
    private val db = Room.inMemoryDatabaseBuilder(context, WhirlDatabase::class.java).allowMainThreadQueries().build()
    private val client = WhirlpoolHttp.client("Whirl/test")
    private val clock = Clock.systemUTC()
    private val forums = ForumRepository(WhirlpoolApi(client, { null }, server.url("/api/"), RetryPolicy.NONE), db.forumDao(), db.fetchLogDao(), clock)
    private val pages = ThreadPageRepository(WhirlpoolWeb(client, WhirlpoolUrls(server.url("/")), RetryPolicy.NONE), db.threadPageDao(), forums, clock, Dispatchers.Default)
    private val fetcher = NewPostsFetcher(pages, Dispatchers.Default)

    private val html = File(System.getProperty("whirl.fixtures"), "html/thread_97r5wzn3_last.html").readText()
    private val page = ThreadPageParser.parse(html)

    @After
    fun tearDown() {
        server.close()
        db.close()
    }

    private fun enqueuePage(code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(if (code == 200) html else "").build())

    private fun watched(id: String, unread: Int, lastRead: Int = page.posts.last().number - unread) = WatchedThread(
        ThreadId(id), "A thread", page.posts.last().number - 1, 9, "Desktops", OffsetDateTime.now(), UserRef(1, "a"),
        OffsetDateTime.now(), UserRef(2, "b"), unread, lastRead, page.page,
    )

    @Test
    fun `the unread posts on the last page, oldest first, as text`() = runBlocking {
        enqueuePage()
        val found = fetcher.fetch(listOf(watched("97r5wzn3", unread = 3)), myUserId = null, ignoreOwn = false)
        val posts = assertNotNull(found[ThreadId("97r5wzn3")])
        val expected = page.posts.takeLast(3)
        assertEquals(expected.map { it.number }, posts.posts.map { it.number })
        assertEquals(expected.map { it.author.name }, posts.posts.map { it.author })
        assertEquals(PostBodyParser.parse(expected.last().bodyHtml).notificationText(), posts.posts.last().text)
        assertEquals(0, posts.earlier)
        assertTrue(server.takeRequest().url.toString().contains("p=-1"), "the last page")
        // Stored, so tapping the notification opens it from the cache.
        assertEquals(page.posts.size, pages.page(ThreadId("97r5wzn3"), page.page).first()?.value?.posts?.size)
    }

    @Test
    fun `the newest five, with the rest counted as earlier, and my own left out when asked`() = runBlocking {
        enqueuePage()
        val many = fetcher.fetch(listOf(watched("97r5wzn3", unread = 12)), myUserId = null, ignoreOwn = false).values.single()
        assertEquals(page.posts.takeLast(5).map { it.number }, many.posts.map { it.number })
        assertEquals(7, many.earlier)

        // The page is fresh in the cache now: no second request.
        val me = page.posts.last().author.id
        val mine = fetcher.fetch(listOf(watched("97r5wzn3", unread = 2)), myUserId = me, ignoreOwn = true).values.single()
        assertTrue(mine.posts.none { it.authorId == me })
        assertEquals(0, mine.earlier, "my own post left out is not an earlier post")
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a failing page leaves its thread out, and rate limiting stops the rest`() = runBlocking {
        enqueuePage(code = 404)
        enqueuePage()
        val found = fetcher.fetch(listOf(watched("aaaa1111", unread = 2), watched("bbbb2222", unread = 2)), null, false)
        assertEquals(setOf(ThreadId("bbbb2222")), found.keys, "the first failed, the second still came")

        enqueuePage(code = 429)
        enqueuePage()
        val limited = fetcher.fetch(listOf(watched("cccc3333", unread = 2), watched("dddd4444", unread = 2)), null, false)
        assertEquals(emptyMap(), limited)
        assertEquals(3, server.requestCount, "nothing more asked of Whirlpool after a 429")
    }

    @Test
    fun `a Cloudflare challenge or a network failure stops the rest`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").body("").build())
        enqueuePage()
        assertEquals(emptyMap(), fetcher.fetch(listOf(watched("aaaa1111", unread = 2), watched("bbbb2222", unread = 2)), null, false))
        assertEquals(1, server.requestCount, "nothing more asked of Whirlpool after a challenge")

        // No network: one try, not one (and one timeout) per thread.
        var attempts = 0
        val offline = client.newBuilder().addInterceptor { attempts++; throw IOException("offline") }.build()
        val offlinePages = ThreadPageRepository(WhirlpoolWeb(offline, WhirlpoolUrls(server.url("/")), RetryPolicy.NONE), db.threadPageDao(), forums, clock, Dispatchers.Default)
        val found = NewPostsFetcher(offlinePages, Dispatchers.Default).fetch(listOf(watched("cccc3333", unread = 2), watched("dddd4444", unread = 2)), null, false)
        assertEquals(emptyMap(), found)
        assertEquals(1, attempts)
    }

    @Test
    fun `at most five threads`() = runBlocking {
        repeat(6) { enqueuePage() }
        val threads = (1..6).map { watched("t$it", unread = 1) }
        assertEquals(5, fetcher.fetch(threads, null, false).size)
        assertEquals(5, server.requestCount)
    }
}
