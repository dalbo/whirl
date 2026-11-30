package au.howesthat.whirl.feature.thread

import org.junit.Test
import kotlin.test.assertEquals

class FindAndMarkerTest {

    @Test
    fun `a step keeps to the current match by id when matches are added in front or dropped`() {
        // "Post 2 of 3" on reply 20.
        assertEquals(30L, stepMatch(listOf(10L, 20L, 30L), current = 20L, by = 1))
        // Load earlier adds two matches in front: the next is still 30, not the post now third in the list.
        assertEquals(30L, stepMatch(listOf(1L, 2L, 10L, 20L, 30L), current = 20L, by = 1))
        assertEquals(10L, stepMatch(listOf(1L, 2L, 10L, 20L, 30L), current = 20L, by = -1))
        // A load that drops the current match's page starts again from the first (or last).
        assertEquals(40L, stepMatch(listOf(40L, 50L), current = 20L, by = 1))
        assertEquals(50L, stepMatch(listOf(40L, 50L), current = 20L, by = -1))
    }

    @Test
    fun `stepping wraps round, starts at either end, and has nowhere to go with no matches`() {
        assertEquals(10L, stepMatch(listOf(10L, 20L), current = 20L, by = 1))
        assertEquals(20L, stepMatch(listOf(10L, 20L), current = 10L, by = -1))
        assertEquals(10L, stepMatch(listOf(10L, 20L), current = null, by = 1))
        assertEquals(20L, stepMatch(listOf(10L, 20L), current = null, by = -1))
        assertEquals(null, stepMatch(emptyList(), current = 10L, by = 1))
    }

    @Test
    fun `below the New posts marker a row is one post earlier`() {
        // Two header rows, then posts 0..4 with the marker above post 2: rows 2, 3, [marker] 4, 5, 6, 7.
        val rowsToPosts = (0..7).map { postAtRow(it, headerCount = 2, markerAt = 2, postCount = 5) }
        assertEquals(listOf(0, 0, 0, 1, 2, 2, 3, 4), rowsToPosts, "the marker row is the post below it")
        // No marker: rows map straight on, and rows past the posts (Mark as read) are the last post.
        assertEquals(listOf(0, 0, 1, 2, 3, 4, 4), (1..7).map { postAtRow(it, headerCount = 2, markerAt = -1, postCount = 5) })
    }
}
