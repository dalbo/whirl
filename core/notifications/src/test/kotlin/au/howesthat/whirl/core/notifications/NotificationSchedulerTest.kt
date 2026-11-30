package au.howesthat.whirl.core.notifications

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import au.howesthat.whirl.core.data.Account
import au.howesthat.whirl.core.data.AccountGeneration
import au.howesthat.whirl.core.data.LibraryRepository
import au.howesthat.whirl.core.data.Settings
import au.howesthat.whirl.core.data.SettingsFile
import au.howesthat.whirl.core.data.SettingsRepository
import au.howesthat.whirl.core.data.WatchSendScheduler
import au.howesthat.whirl.core.data.WatchedRepository
import au.howesthat.whirl.core.database.RoomTransactor
import au.howesthat.whirl.core.database.WhirlDatabase
import au.howesthat.whirl.core.network.WhirlpoolApi
import au.howesthat.whirl.core.network.WhirlpoolHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import au.howesthat.whirl.core.data.WatchedStore
import au.howesthat.whirl.core.data.WatchQueue

@RunWith(RobolectricTestRunner::class)
class NotificationSchedulerTest {
    private val clock = Clock.fixed(Instant.parse("2026-11-05T00:00:00Z"), ZoneOffset.UTC)

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, WhirlDatabase::class.java).allowMainThreadQueries().build()
    private val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val settings = SettingsRepository(context)
    private val api = WhirlpoolApi(WhirlpoolHttp.client("t"), { null })
    private val store = WatchedStore(db.threadDao(), db.fetchLogDao(), db.pendingWatchDao(), RoomTransactor(db), AccountGeneration(), clock)
    private val watched = WatchedRepository(api, store)
    private val library = LibraryRepository(context, db.forumDao())
    private val notifier = WatchedNotifier(context, settings, watched, WatchQueue(api, store, watched, WatchSendScheduler.None, Dispatchers.Default, appScope), db.notifiedDao(), library, au.howesthat.whirl.core.data.AppVisits(),
        // Never reached: these tests leave new posts off.
        NewPostsFetcher(
            au.howesthat.whirl.core.data.ThreadPageRepository(
                au.howesthat.whirl.core.network.WhirlpoolWeb(WhirlpoolHttp.client("t"), au.howesthat.whirl.core.network.WhirlpoolUrls()),
                db.threadPageDao(), au.howesthat.whirl.core.data.ForumRepository(api, db.forumDao(), db.fetchLogDao(), clock), clock, Dispatchers.Default,
            ),
            Dispatchers.Default,
        ),
    )
    private val alarm = CheckAlarm(context, db.checkLogDao(), clock)
    private val scheduler = NotificationScheduler(context, settings, notifier, alarm, appScope)

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    @After
    fun tearDown() {
        appScope.cancel()
        db.close()
    }

    private fun work(): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(NotificationScheduler.WORK_NAME).get()

    @Test
    fun `scheduled at the interval, never under 15 minutes, and cancelled`() = runTest {
        scheduler.apply(60)
        assertEquals(clock.instant().plusSeconds(60 * 60), alarm.next(), "the alarm too")
        val info = work().single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(TimeUnit.MINUTES.toMillis(60), info.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(TimeUnit.MINUTES.toMillis(NotificationScheduler.FLEX_MINUTES), info.periodicityInfo!!.flexIntervalMillis, "runs late in each period")

        scheduler.apply(240)
        val updated = work().single()
        assertEquals(info.id, updated.id, "the same work, updated in place")
        assertEquals(TimeUnit.MINUTES.toMillis(240), updated.periodicityInfo!!.repeatIntervalMillis)

        scheduler.apply(5)
        assertEquals(TimeUnit.MINUTES.toMillis(15), work().single().periodicityInfo!!.repeatIntervalMillis)

        scheduler.apply(null)
        assertTrue(work().all { it.state == WorkInfo.State.CANCELLED })
        assertNull(alarm.next())
    }

    @Test
    fun `follows the settings`() = runTest {
        settings.signIn("k", Account(216903, "d@llin"))
        settings.setSetupDone()
        settings.update { it.copy(watchedNotify = true, notifyIntervalMinutes = 30) }
        scheduler.start()
        // The settings flow runs on a real scope, so wait in wall-clock time.
        suspend fun until(check: () -> Boolean) = withContext(Dispatchers.Default) { withTimeout(10_000) { while (!check()) delay(20) } }
        until { work().any { it.state == WorkInfo.State.ENQUEUED && it.periodicityInfo?.repeatIntervalMillis == TimeUnit.MINUTES.toMillis(30) } }
        settings.update { it.copy(watchedNotify = false) }
        until { work().all { it.state == WorkInfo.State.CANCELLED } }
    }

    @Test
    fun `an imported interval re-arms the check like the switch does`() = runTest {
        settings.signIn("k", Account(216903, "d@llin"))
        settings.setSetupDone()
        settings.update { it.copy(watchedNotify = true, notifyIntervalMinutes = 60) }
        scheduler.start()
        suspend fun until(check: () -> Boolean) = withContext(Dispatchers.Default) { withTimeout(10_000) { while (!check()) delay(20) } }
        fun every(minutes: Long) = work().any { it.state == WorkInfo.State.ENQUEUED && it.periodicityInfo?.repeatIntervalMillis == TimeUnit.MINUTES.toMillis(minutes) }
        until { every(60) }

        val read = SettingsFile.read(SettingsFile.write(Settings(watchedNotify = true, notifyIntervalMinutes = 240), emptySet(), emptySet(), "1.10.0"))
        val import = (read as SettingsFile.Read.Imported).import
        settings.update { import.applyTo(it) } // as Settings › Backup's Apply does
        until { every(240) }
    }
}
