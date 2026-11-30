package au.howesthat.whirl.core.notifications

import au.howesthat.whirl.core.data.DefaultDispatcher
import au.howesthat.whirl.core.data.ThreadPageRepository
import au.howesthat.whirl.core.model.ThreadId
import au.howesthat.whirl.core.model.WatchedThread
import au.howesthat.whirl.core.model.WhirlpoolError
import au.howesthat.whirl.core.model.notificationText
import au.howesthat.whirl.core.scraper.PostBodyParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/** A new post as a notification shows it. [text] is empty for a post that is only a quote. */
data class NewPost(val number: Int, val authorId: Long, val author: String, val text: String, val postedAt: LocalDateTime?)

/** The newest unread posts of a thread, oldest first; [earlier] more unread posts are not among them. */
data class NewPosts(val posts: List<NewPost>, val earlier: Int)

/**
 * The new posts for a check's notifications (`docs/plans/notification-posts.md`): the last page of each thread about to
 * alert, the same request as opening the thread at its end, stored in the cache so a tap opens it at once. At most
 * [MAX_THREADS] threads and [MAX_POSTS] posts each, within [TIME_LIMIT]; a thread that fails is left out, and the
 * notification shows it as before.
 */
class NewPostsFetcher @Inject constructor(
    private val pages: ThreadPageRepository,
    @DefaultDispatcher private val parsing: CoroutineDispatcher,
) {
    /** [threads] in the order they are shown; posts by [myUserId] are left out when [ignoreOwn]. */
    suspend fun fetch(threads: List<WatchedThread>, myUserId: Long?, ignoreOwn: Boolean): Map<ThreadId, NewPosts> {
        val found = mutableMapOf<ThreadId, NewPosts>()
        withTimeoutOrNull(TIME_LIMIT) {
            for (thread in threads.take(MAX_THREADS)) {
                try {
                    newPosts(thread, myUserId.takeIf { ignoreOwn })?.let { found[thread.id] = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: WhirlpoolError.RateLimited) {
                    break // Whirlpool asked us to slow down: the next check tries again.
                } catch (e: WhirlpoolError.Maintenance) {
                    break
                } catch (e: WhirlpoolError.Challenge) {
                    break // Cloudflare's protection: asking for more pages would only push against it.
                } catch (e: WhirlpoolError.Network) {
                    break // No network: the other threads would fail too, each after its own timeout.
                } catch (e: Exception) {
                    // This thread shows as before.
                }
            }
        }
        return found
    }

    private suspend fun newPosts(thread: WatchedThread, leaveOut: Long?): NewPosts? {
        val page = pages.load(thread.id, ThreadPageRepository.LAST_PAGE, thread.forumId)
        val posts = pages.page(thread.id, page).first()?.value?.posts ?: return null
        val unread = posts.filter { it.number > thread.lastReadPost && !it.isHidden && !it.isDeleted && it.author.id != leaveOut }
        if (unread.isEmpty()) return null
        val shown = unread.takeLast(MAX_POSTS)
        val parsed = withContext(parsing) {
            shown.map { NewPost(it.number, it.author.id, it.author.name, PostBodyParser.parse(it.bodyHtml).notificationText(), it.postedAt) }
        }
        // Earlier: the unread posts on earlier pages, and the showable ones that did not fit. Deleted, hidden and left-out
        // posts on this page are not earlier posts.
        val onEarlierPages = (thread.unreadCount - posts.count { it.number > thread.lastReadPost }).coerceAtLeast(0)
        return NewPosts(parsed, earlier = onEarlierPages + (unread.size - shown.size))
    }

    companion object {
        const val MAX_THREADS = 5
        const val MAX_POSTS = 5
        val TIME_LIMIT = 20.seconds
    }
}
