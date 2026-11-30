package au.howesthat.whirl.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import au.howesthat.whirl.core.model.Block
import au.howesthat.whirl.core.model.Inline
import au.howesthat.whirl.core.model.PostBody
import au.howesthat.whirl.core.model.TextQuery
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class FindStepTest {

    @get:Rule val compose = createComposeRule()

    // A post far taller than the screen, its only match at the end.
    private val body = PostBody(
        (1..80).map { Block.Paragraph(listOf(Inline.Text("Line $it of a long post."))) } +
            Block.Paragraph(listOf(Inline.Text("The nbn at last."))),
    )

    @Test
    fun `a step brings the match into view once, not again when the post is scrolled away and back`() {
        var step by mutableStateOf(FindStep())
        lateinit var list: LazyListState
        compose.setContent {
            WhirlTheme(darkTheme = false) {
                list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), state = list) {
                    item(key = "post") {
                        PostBodyView(body, onLink = {}, onQuote = {}, highlight = FindHighlight(TextQuery("nbn"), current = true, step = step))
                    }
                    items(40) { Box(Modifier.height(200.dp)) }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(0, list.firstVisibleItemIndex)
        val brought = list.firstVisibleItemScrollOffset
        assertTrue(brought > 0, "the match, at the end of the post, is brought into view")

        // Away, so the post leaves the composition, then back to the post's top: it is composed again.
        compose.runOnIdle { list.requestScrollToItem(30) }
        compose.waitForIdle()
        assertEquals(30, list.firstVisibleItemIndex)
        compose.runOnIdle { list.requestScrollToItem(0) }
        compose.waitForIdle()
        assertEquals(0 to 0, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset, "the reader stays where they went")

        // A new step to the same match (Next with one match) brings it into view again.
        compose.runOnIdle { step = FindStep() }
        compose.waitForIdle()
        assertEquals(0 to brought, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset)
    }
}
