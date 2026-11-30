package au.howesthat.whirl.feature.threadlist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class WatchedTabsTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun `a tab tapped during the last one's animation still lands the pager on a page`() {
        var tab by mutableIntStateOf(0)
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState { 2 }
            PagerFollowsTab(pager, tab)
            HorizontalPager(pager, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        // All, then Unread a moment later, while the pager is still on its way to All.
        set { tab = 1 }
        // Three frames: under half way, so the pager still counts page 0 as current.
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.runOnUiThread { assert(pager.currentPageOffsetFraction != 0f) { "the pager is part way" } }
        set { tab = 0 }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0 to 0f, pager.currentPage to pager.currentPageOffsetFraction)
    }

    /** A tap's state change, applied as one on the UI thread would be (the clock is paused). */
    private fun set(change: () -> Unit) = compose.runOnUiThread {
        change()
        Snapshot.sendApplyNotifications()
    }
}
