package au.howesthat.whirl.feature.thread

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import au.howesthat.whirl.core.data.AccountGeneration
import au.howesthat.whirl.core.data.ArchiveRepository
import au.howesthat.whirl.core.model.ThreadId
import au.howesthat.whirl.core.data.ForumRepository
import au.howesthat.whirl.core.data.LibraryRepository
import au.howesthat.whirl.core.data.SettingsRepository
import au.howesthat.whirl.core.data.ThreadPageRepository
import au.howesthat.whirl.core.data.WatchQueue
import au.howesthat.whirl.core.data.WatchSendScheduler
import au.howesthat.whirl.core.data.WatchedRepository
import au.howesthat.whirl.core.data.WatchedStore
import au.howesthat.whirl.core.database.ArchivePageEntity
import au.howesthat.whirl.core.database.ArchivePostEntity
import au.howesthat.whirl.core.database.RoomTransactor
import au.howesthat.whirl.core.database.WhirlDatabase
import au.howesthat.whirl.core.model.TextQuery
import au.howesthat.whirl.core.model.searchText
import au.howesthat.whirl.core.network.RetryPolicy
import au.howesthat.whirl.core.network.WhirlpoolApi
import au.howesthat.whirl.core.network.WhirlpoolHttp
import au.howesthat.whirl.core.network.WhirlpoolUrls
import au.howesthat.whirl.core.network.WhirlpoolWeb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.UnknownHostException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScrollThreadViewModelTest {

    private val server = MockWebServer().apply { start() }
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), WhirlDatabase::class.java)
        .allowMainThreadQueries().build()
    private val client = WhirlpoolHttp.client("Whirl/test").newBuilder()
        .dns { host -> if (host == "localhost" || host == "127.0.0.1") Dns.SYSTEM.lookup(host) else throw UnknownHostException(host) }
        .build()
    private val clock = TestClock(Instant.parse("2026-11-08T00:00:00Z"))
    private val api = WhirlpoolApi(client, { null }, server.url("/api/"), RetryPolicy.NONE)
    private val web = WhirlpoolWeb(client, WhirlpoolUrls(server.url("/")), RetryPolicy.NONE)
    private val forums = ForumRepository(api, db.forumDao(), db.fetchLogDao(), clock)
    private val pages = ThreadPageRepository(web, db.threadPageDao(), forums, clock, Dispatchers.Default)
    private val archive = ArchiveRepository(web, db.archiveDao(), pages, clock, Dispatchers.Default)
    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext())
    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store = WatchedStore(db.threadDao(), db.fetchLogDao(), db.pendingWatchDao(), RoomTransactor(db), AccountGeneration(), clock)
    private val lists = WatchedRepository(api, store)
    private val queue = WatchQueue(api, store, lists, WatchSendScheduler.None, Dispatchers.Default, appScope)

    private val viewModels = ViewModelStore()
    private val created = mutableListOf<ScrollThreadViewModel>()
    private var count = 0

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        viewModels.clear()
        runBlocking { withTimeout(5_000) { created.forEach { it.viewModelScope.coroutineContext.job.join() } } }
        Dispatchers.resetMain()
        appScope.cancel()
        server.close()
        db.close()
    }

    private fun enqueue(name: String) =
        server.enqueue(MockResponse.Builder().body(File(System.getProperty("whirl.fixtures"), "html/$name").readText()).build())

    private fun viewModel(route: ThreadRoute, saved: SavedStateHandle = SavedStateHandle()): ScrollThreadViewModel {
        val factory = viewModelFactory {
            initializer { ScrollThreadViewModel(route, archive, pages, settings, lists, queue, LibraryRepository(ApplicationProvider.getApplicationContext(), db.forumDao()), saved, Dispatchers.Default) }
        }
        return ViewModelProvider.create(viewModels, factory)["vm${count++}", ScrollThreadViewModel::class].also { created += it }
    }

    private suspend fun <T> await(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { block() } }

    @Test
    fun `the last page opens the newest archive page at its newest post`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        val state = await { vm.state.first { it.window.isNotEmpty() } }
        assertEquals("Geforce RTX Discussion", state.title)
        assertEquals(57, state.window.single().index)
        assertEquals(524, state.posts.size)
        assertTrue(state.canLoadEarlier)
        assertTrue(state.atEnd)
        assertEquals(ScrollRequest(last = true), await { vm.scrollTo.filterNotNull().first() })
    }

    @Test
    fun `a post opens its archive page, and the saved top post wins after process death`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", 2286, scrollToPost = 45710, fromWatched = true))
        assertEquals(ScrollRequest(number = 45710), await { vm.scrollTo.filterNotNull().first() })
        vm.setTopPost(45750)

        // Restored: the cache serves it, at the saved post rather than the route's.
        val restored = viewModel(ThreadRoute("97r5wzn3", 2286, scrollToPost = 45710), SavedStateHandle(mapOf("scrollAnchor" to 45750)))
        assertEquals(ScrollRequest(number = 45750), await { restored.scrollTo.filterNotNull().first() })
        assertEquals(45750, restored.topPost())
    }

    @Test
    fun `find matches posts in the window`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        await { vm.state.first { it.window.isNotEmpty() } }
        vm.setFindQuery("5090")
        val matches = await { vm.findMatches.filterNotNull().first() }
        assertTrue(matches.replyIds.isNotEmpty())
        val posts = vm.state.value.posts.associateBy { it.post.replyId }
        assertTrue(matches.replyIds.all { it in posts })
    }

    @Test
    fun `refresh with nothing new leaves the reader where it is`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        // The opening request is set just after the window: wait for it, so it cannot arrive after the refresh's.
        assertEquals(ScrollRequest(last = true), await { vm.scrollTo.filterNotNull().first() })
        vm.scrollHandled()
        vm.setTopPost(45700)
        val before = vm.state.value.window

        vm.refresh()
        await { vm.state.first { it.loading == null } }
        assertEquals(null, vm.scrollTo.value, "the page on screen is updated in place, with no scroll")
        assertEquals(before, vm.state.value.window)
        // The cached archive page still holds the newest post, so it is not fetched again.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a cached thread opens from the cache`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val first = viewModel(ThreadRoute("97r5wzn3", -1))
        await { first.state.first { it.window.isNotEmpty() } }

        val again = viewModel(ThreadRoute("97r5wzn3", -1))
        val state = await { again.state.first { it.window.isNotEmpty() && it.loading == null } }
        assertEquals(524, state.posts.size)
        assertEquals(ScrollRequest(last = true), again.scrollTo.value)
        assertEquals(2, server.requestCount, "nothing fetched for the second open")
    }

    @Test
    fun `a filter shows the window's matches, and searching earlier stops when Whirlpool says slow down`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        val opened = await { vm.state.first { it.window.isNotEmpty() } }
        // The opening request is set just after the window: wait for it, so it cannot replace the filter's.
        await { vm.scrollTo.filterNotNull().first() }
        val poster = opened.posts.first().post.author
        vm.filterTo(ReaderFilter.User(poster.id, poster.name))
        val filtered = await { vm.state.first { it.filtered?.posts?.isNotEmpty() == true } }.filtered!!
        assertEquals(ScrollRequest(top = true), vm.scrollTo.value, "results start at their header")
        assertTrue(filtered.posts.all { it.post.author.id == poster.id })
        assertEquals(opened.posts.count { it.post.author.id == poster.id }, filtered.posts.size)
        assertEquals(57, filtered.fromIndex)
        assertEquals(2, server.requestCount, "the window's page is cached: nothing fetched")

        server.enqueue(MockResponse.Builder().code(429).body("").build())
        vm.searchEarlier()
        val stopped = await { vm.state.first { it.filtered?.stoppedBy != null } }.filtered!!
        assertEquals(ArchiveRepository.Stop.RATE_LIMITED, stopped.stoppedBy)
        assertEquals(null, stopped.progress)
        assertEquals(filtered.posts, stopped.posts, "what was found stays")
        server.takeRequest()
        server.takeRequest()
        assertEquals("/archive/97r5wzn3-57", server.takeRequest().target)

        vm.setTopPost(filtered.posts.last().post.number)
        vm.clearFilter()
        assertEquals(null, vm.state.value.filtered)
        assertEquals(ScrollRequest(number = filtered.posts.last().post.number), vm.scrollTo.value, "back at the post, among all the others")
    }

    @Test
    fun `find while filtered matches only the posts the filter shows, and never steps to a hidden one`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        val opened = await { vm.state.first { it.window.isNotEmpty() } }
        await { vm.scrollTo.filterNotNull().first() }
        val poster = opened.posts.first().post.author
        vm.filterTo(ReaderFilter.User(poster.id, poster.name))
        val filtered = await { vm.state.first { it.filtered?.posts?.isNotEmpty() == true } }.filtered!!
        // A word in both a post the filter shows and one it hides.
        val hiddenPosts = opened.posts.filter { it.post.author.id != poster.id }
        val word = filtered.posts.flatMap { it.body.searchText().split(Regex("\\W+")) }.filter { it.length > 3 }
            .first { w -> hiddenPosts.any { matchesFind(it, TextQuery(w)) } }
        val hidden = hiddenPosts.first { matchesFind(it, TextQuery(word)) }.post.replyId

        vm.setFindQuery(word)
        val matches = await { vm.findMatches.filterNotNull().first() }
        val shown = filtered.posts.map { it.post.replyId }
        assertEquals(shown.filter { id -> matchesFind(filtered.posts.first { it.post.replyId == id }, TextQuery(word)) }, matches.replyIds)
        assertTrue(hidden !in matches.replyIds)

        vm.scrollHandled()
        vm.showMatch(hidden)
        assertEquals(null, vm.scrollTo.value, "a post not on screen is never asked for: the request would never be handled")
        vm.showMatch(matches.replyIds.first())
        assertEquals(ScrollRequest(replyId = matches.replyIds.first()), vm.scrollTo.value)
    }

    @Test
    fun `a filter from the paged reader applies once the window opens`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1, filter = ReaderFilter.Moderators.code))
        val state = await { vm.state.first { it.filtered != null && it.window.isNotEmpty() } }
        assertEquals(ReaderFilter.Moderators, state.filtered!!.filter)
    }

    /** The RTX archive page cut after post [last], as a cached copy from before the newer posts arrived. */
    private fun archiveUpTo(last: Int): String {
        val html = File(System.getProperty("whirl.fixtures"), "html/archive_97r5wzn3_last.html").readText()
        val next = html.indexOf("data-replynum=\"${last + 1}\"")
        return html.substring(0, html.lastIndexOf("<div id=\"rr", next)) + "</div></body></html>"
    }

    /** Archive page 57 (posts 44801 to 45600) cached whole, as if read before: two posts will do. */
    private suspend fun cachePage57(vm: ScrollThreadViewModel) {
        val path = vm.state.value.thread!!.pages[56].path
        val dao = db.archiveDao()
        dao.insertPage(ArchivePageEntity("97r5wzn3", path, 44801, 45600, fetchedAt = 0, accessedAt = 0))
        dao.insertPosts(
            (44801..44802).map { n ->
                ArchivePostEntity(
                    "97r5wzn3", path, replyId = n.toLong(), replyNum = n, userId = 1, userName = "a", userGroup = null, quip = null,
                    postCount = null, postedText = null, postedAt = null, editedText = null, isOp = false, isDeleted = false,
                    shortUrl = null, bodyHtml = "<p>Post $n</p>", repOf = null,
                )
            },
        )
    }

    @Test
    fun `refresh at an earlier page still adds new posts to the newest page in the window`() = runTest {
        // Page 58 cached up to 45790. The opening check fails, so the reader shows it as cached (a check that worked
        // would bring it up to the thread's 45797 at once).
        server.enqueue(MockResponse.Builder().body(archiveUpTo(45790)).build())
        archive.loadPages(ThreadId("97r5wzn3"), listOf("/archive/97r5wzn3-58"), ArchiveRepository.Need.BODIES)
        server.enqueue(MockResponse.Builder().code(500).body("").build())
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        await { vm.scrollTo.filterNotNull().first() }
        await { vm.state.first { it.loading == null } }
        vm.scrollHandled()
        cachePage57(vm)
        vm.loadEarlier()
        val both = await { vm.state.first { it.window.size == 2 && it.loading == null } }
        assertEquals(45790, both.posts.last().post.number)

        // The top of the screen is on page 57, which never changes; the thread's last page has seven new posts.
        vm.setTopPost(44801)
        clock.now = clock.now.plusSeconds(20) // past the refresh throttle
        enqueue("thread_97r5wzn3_last.html")
        vm.refresh()
        val refreshed = await { vm.state.first { it.loading == null } }
        assertEquals(45797, refreshed.posts.last().post.number)
        assertEquals(both.window.first(), refreshed.window.first())
        assertEquals(null, vm.scrollTo.value, "the reader stays where it is")
        assertEquals(3, server.requestCount, "the thread's last page once more, and no archive page")
    }

    @Test
    fun `Load earlier while the opening check runs waits for it rather than stopping it`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        server.enqueue(MockResponse.Builder().body(archiveUpTo(45790)).build())
        val before = viewModel(ThreadRoute("97r5wzn3", -1))
        await { before.state.first { it.window.isNotEmpty() && it.loading == null } }
        cachePage57(before)

        // Opened again later: the cached page shows at once while the check for new posts waits on the network.
        clock.now = clock.now.plusSeconds(600)
        server.enqueue(
            MockResponse.Builder().body(File(System.getProperty("whirl.fixtures"), "html/thread_97r5wzn3_last.html").readText())
                .headersDelay(500, TimeUnit.MILLISECONDS).build(),
        )
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        await { vm.state.first { it.window.isNotEmpty() } }
        assertEquals(ScrollLoad.OPEN, vm.state.value.loading)
        vm.loadEarlier()
        val state = await { vm.state.first { it.loading == null } }
        assertEquals(2, state.window.size)
        assertEquals(45797, state.posts.last().post.number, "the check's new posts arrived")
    }

    @Test
    fun `release stops searching earlier pages and lets the window go`() = runTest {
        enqueue("thread_97r5wzn3_last.html")
        enqueue("archive_97r5wzn3_last.html")
        val vm = viewModel(ThreadRoute("97r5wzn3", -1))
        val opened = await { vm.state.first { it.window.isNotEmpty() } }
        await { vm.scrollTo.filterNotNull().first() }
        val poster = opened.posts.first().post.author
        vm.filterTo(ReaderFilter.User(poster.id, poster.name))
        await { vm.state.first { it.filtered?.posts?.isNotEmpty() == true } }

        server.enqueue(MockResponse.Builder().code(429).body("").headersDelay(300, TimeUnit.MILLISECONDS).build())
        // The window's own search may still be finishing on another thread (the app runs both on the main thread),
        // and can clear the progress: ask until the earlier search is seen running.
        await { while (vm.state.value.filtered?.progress == null) { vm.searchEarlier(); delay(100) } }
        vm.release()
        assertEquals(ScrollUiState(), vm.state.value)
        // The search would have stopped on the slow down here, had it still been running.
        await { delay(600) }
        assertEquals(ScrollUiState(), vm.state.value)
    }
}

private class TestClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
}
