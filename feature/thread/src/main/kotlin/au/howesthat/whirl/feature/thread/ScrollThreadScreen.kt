package au.howesthat.whirl.feature.thread

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import au.howesthat.whirl.core.data.ArchiveRepository
import au.howesthat.whirl.core.model.PostBody
import au.howesthat.whirl.core.model.WatchAction
import au.howesthat.whirl.core.ui.ErrorState
import au.howesthat.whirl.core.ui.FindHighlight
import au.howesthat.whirl.core.ui.FindStep
import au.howesthat.whirl.core.ui.NavIcon
import au.howesthat.whirl.core.ui.NavIconButton
import au.howesthat.whirl.core.ui.OnFindShortcut
import au.howesthat.whirl.core.ui.PostBodyView
import au.howesthat.whirl.core.ui.ScrollThumb
import au.howesthat.whirl.core.ui.rememberScrollThumb
import au.howesthat.whirl.core.ui.scrollThumbDrag
import au.howesthat.whirl.core.ui.errorMessage
import au.howesthat.whirl.core.ui.readableWidth
import au.howesthat.whirl.core.ui.rememberOpenInBrowser
import au.howesthat.whirl.core.ui.topBarSubtleColor
import au.howesthat.whirl.core.ui.whirlTopBarColors
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.NumberFormat

/** A row of the scroll reader's list. */
internal sealed interface ScrollRow {
    val key: Any

    data object Status : ScrollRow { override val key = "status" }
    data class Note(val body: PostBody) : ScrollRow { override val key = "note" }
    data class Earlier(val page: Int, val pages: Int, val label: String?) : ScrollRow { override val key = "earlier" }
    data object NewPosts : ScrollRow { override val key = "new_posts" }
    data class Gap(val missing: Int, val before: Int) : ScrollRow { override val key = "gap_$before" }
    data class PostRow(val post: UiPost) : ScrollRow { override val key: Any = post.post.replyId }
    data class Later(val page: Int, val pages: Int, val label: String?) : ScrollRow { override val key = "later" }
    data object MarkRead : ScrollRow { override val key = "mark_read" }
    /** The archive lags the thread: [count] newer posts, from [from], are only on the thread's own pages. */
    data class Behind(val count: Int, val from: Int) : ScrollRow { override val key = "behind" }
    data class FilterHeader(val filtered: Filtered, val pages: Int, val toPost: Int?) : ScrollRow { override val key = "filter" }
    /** Find's offer to search the earlier pages for [query]. */
    data class SearchThread(val query: String) : ScrollRow { override val key = "search_thread" }
}

/**
 * The rows for [state]: status, moderator note, "Load earlier", the posts with a divider where the archive left posts
 * out and the "New posts" marker before [firstUnread], "Load later", and Mark as read at the newest post.
 */
internal fun scrollRows(state: ScrollUiState, firstUnread: Int?, markReadButton: Boolean, findQuery: String? = null): List<ScrollRow> = buildList {
    val thread = state.thread
    add(ScrollRow.Status)
    val filtered = state.filtered
    if (filtered != null) {
        add(ScrollRow.FilterHeader(filtered, thread?.pages?.size ?: 1, state.posts.lastOrNull()?.post?.number))
        filtered.posts.forEach { add(ScrollRow.PostRow(it)) }
        return@buildList
    }
    if (!findQuery.isNullOrBlank() && state.canLoadEarlier) add(ScrollRow.SearchThread(findQuery))
    state.note?.let { add(ScrollRow.Note(it)) }
    if (thread != null && state.canLoadEarlier) {
        val index = state.window.first().index - 1
        add(ScrollRow.Earlier(index + 1, thread.pages.size, thread.pages[index].label))
    }
    var previous: Int? = null
    for (post in state.posts) {
        val n = post.post.number
        // Within the window, a jump in numbering is posts the archive leaves out (hidden by a moderator).
        if (previous != null && n > previous + 1) add(ScrollRow.Gap(n - previous - 1, n))
        if (n == firstUnread) add(ScrollRow.NewPosts)
        add(ScrollRow.PostRow(post))
        previous = n
    }
    if (thread != null && state.canLoadLater) {
        val index = state.window.last().index + 1
        add(ScrollRow.Later(index + 1, thread.pages.size, thread.pages[index].label))
    }
    // Mark as read only at the thread's newest post: where the archive lags the thread, the newer posts are not here yet.
    if (state.atEnd && state.behind > 0) {
        add(ScrollRow.Behind(state.behind, (state.posts.lastOrNull()?.post?.number ?: 0) + 1))
    } else if (markReadButton && state.atNewest) add(ScrollRow.MarkRead)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScrollThread(
    viewModel: ScrollThreadViewModel,
    navIcon: NavIcon,
    onWatched: () -> Unit,
    onReadInPages: (topPost: Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReplyDraftTitle(state.title)
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val myUserId by viewModel.myUserId.collectAsStateWithLifecycle()
    val firstUnread by viewModel.firstUnread.collectAsStateWithLifecycle()
    val isWatched by viewModel.isWatched.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val request by viewModel.scrollTo.collectAsStateWithLifecycle()
    val findQuery by viewModel.findQuery.collectAsStateWithLifecycle()
    val find by viewModel.findMatches.collectAsStateWithLifecycle()
    val browser = rememberOpenInBrowser()
    val list = rememberLazyListState()
    // The current match by reply id, not by position: Load earlier adds matches in front, and a load can drop a page.
    var currentMatch by remember(findQuery) { mutableStateOf<Long?>(null) }
    // The step that made it current; its post brings the match into view once.
    var findStep by remember(findQuery) { mutableStateOf<FindStep?>(null) }
    val matchIds = find?.replyIds.orEmpty()
    val findIndex = matchIds.indexOf(currentMatch)
    OnFindShortcut { if (findQuery == null) viewModel.setFindQuery("") }

    val rows = remember(state, firstUnread, isWatched, settings.watchedAutoMarkAsRead, findQuery) {
        scrollRows(state, firstUnread, markReadButton = isWatched && !settings.watchedAutoMarkAsRead, findQuery = findQuery)
    }

    // Bring the requested post into view once its rows exist.
    LaunchedEffect(request, rows) {
        val r = request ?: return@LaunchedEffect
        if (r.top) {
            list.scrollToItem(0)
            viewModel.scrollHandled()
            return@LaunchedEffect
        }
        val posts = rows.filterIsInstance<ScrollRow.PostRow>()
        if (posts.isEmpty()) return@LaunchedEffect
        val target = r.indexIn(posts.map { it.post.post }) ?: return@LaunchedEffect
        // The first unread post scrolls to its marker.
        val post = posts[target]
        val row = rows.indexOf(post)
        val marker = if (post.post.post.number == firstUnread) rows.indexOf(ScrollRow.NewPosts).takeIf { it >= 0 } else null
        list.scrollToItem(marker ?: row)
        viewModel.scrollHandled()
    }
    // A drag outranks a pending scroll (it cancels scrollToItem part way): drop the request, or it would fire on the
    // next change to the rows, moving the posts from under the reader.
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) viewModel.scrollHandled() }
    }
    // The post at the top, for process death and switching to pages.
    LaunchedEffect(list, rows) {
        snapshotFlow { list.firstVisibleItemIndex }.distinctUntilChanged().collect { i ->
            val post = rows.drop(i).firstNotNullOfOrNull { (it as? ScrollRow.PostRow)?.post?.post?.number }
            post?.let(viewModel::setTopPost)
        }
    }

    val numbers = NumberFormat.getIntegerInstance()
    val range = state.posts.takeIf { it.isNotEmpty() }?.let {
        stringResource(R.string.scroll_posts_range, numbers.format(it.first().post.number), numbers.format(it.last().post.number))
    }.orEmpty()

    Column(modifier) {
        val query = findQuery
        if (query != null) {
            // The bar is handed a lambda that reads the current step: Compose keeps the first `::step` it is given
            // (references to one local function are equal), and that one held the matches and index from when find
            // opened, so next and previous did nothing.
            val step by rememberUpdatedState { by: Int ->
                stepMatch(matchIds, currentMatch, by)?.let {
                    currentMatch = it
                    findStep = FindStep()
                    viewModel.showMatch(it)
                }
            }
            ThreadFindBar(
                query = query,
                onQueryChange = viewModel::setFindQuery,
                onClose = { viewModel.setFindQuery(null) },
                pageOf = range,
                matchCount = matchIds.size,
                index = findIndex,
                onStep = { step(it) },
                windowInsets = TopAppBarDefaults.windowInsets.only(WindowInsetsSides.Top),
            )
        } else TopAppBar(
            colors = whirlTopBarColors(),
            windowInsets = TopAppBarDefaults.windowInsets.only(WindowInsetsSides.Top),
            title = {
                Column {
                    Text(state.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(range, style = MaterialTheme.typography.labelSmall, color = topBarSubtleColor())
                }
            },
            navigationIcon = { NavIconButton(navIcon) },
            actions = {
                DraftChip()
                IconButton(onClick = viewModel::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                ThreadMenu(
                    isWatched = isWatched,
                    onWatchAction = viewModel::perform,
                    isMuted = isMuted,
                    onSetMuted = viewModel::setMuted,
                    myUserId = myUserId,
                    onUsersPosts = { viewModel.showMyPosts() },
                    onOpPosts = viewModel::showOpPosts,
                    onModeratorPosts = viewModel::showModeratorPosts,
                    onRepPosts = viewModel::showRepPosts,
                    onFirst = viewModel::first,
                    onLast = viewModel::last,
                    onGoTo = null,
                    onReply = { browser(viewModel.replyToThreadUrl()) },
                    onOpenInBrowser = { browser(viewModel.threadUrl()) },
                    onWatched = onWatched,
                    onFind = { viewModel.setFindQuery("") },
                    scrolling = true,
                    onSwitchMode = { onReadInPages(viewModel.topPost()) },
                )
            },
        )

        val base = MaterialTheme.typography.bodyMedium
        val size = settings.postFontSize.sp
        val textStyle = base.copy(fontSize = size.sp, lineHeight = (size * 1.4f).sp)
        val opening = state.window.isEmpty()
        // Dragging the thumb shows the post number it has reached.
        val thumb = rememberScrollThumb(list) { index ->
            rows.drop(index).firstNotNullOfOrNull { (it as? ScrollRow.PostRow)?.post?.post?.number }?.let { "#" + numbers.format(it) }
        }
        PullToRefreshBox(
            isRefreshing = state.loading == ScrollLoad.REFRESH,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().scrollThumbDrag(thumb),
        ) {
            when {
                opening && state.error != null -> ErrorState(
                    state.error!!,
                    onRetry = viewModel::refresh,
                    modifier = Modifier.fillMaxWidth(),
                    onOpenInBrowser = { browser(viewModel.threadUrl()) },
                )
                opening -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        items(rows, key = { it.key }) { row ->
                            when (row) {
                                ScrollRow.Status -> StatusRow(state)
                                is ScrollRow.Note -> NoteRow(row.body, textStyle, viewModel)
                                is ScrollRow.Earlier -> LoadRow(
                                    stringResource(R.string.scroll_load_earlier),
                                    pageLabel(row.page, row.pages, row.label),
                                    loading = state.loading == ScrollLoad.EARLIER,
                                    onClick = viewModel::loadEarlier,
                                )
                                ScrollRow.NewPosts -> NewPostsMarker()
                                is ScrollRow.Gap -> Text(
                                    pluralStringResource(R.plurals.scroll_posts_missing, row.missing, row.missing),
                                    Modifier.readableWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                is ScrollRow.PostRow -> {
                                    val post = row.post
                                    PostFrame {
                                        PostItem(
                                            post = post,
                                            textStyle = textStyle,
                                            isMine = myUserId != null && post.post.author.id == myUserId,
                                            onLink = viewModel::openLink,
                                            onQuote = viewModel::openQuote,
                                            onUser = { viewModel.openUser(post.post.author.id) },
                                            onUsersPosts = { viewModel.showUsersPosts(post.post.author.id, post.post.author.name) },
                                            onReply = { browser(viewModel.replyToPostUrl(post.post)) },
                                            onEdit = { browser(viewModel.editPostUrl(post.post)) },
                                            onReport = { browser(viewModel.reportPostUrl(post.post)) },
                                            onOpenInBrowser = { browser(viewModel.postUrl(post.post)) },
                                            highlight = find?.takeIf { post.post.replyId in it.replyIds }
                                                ?.let { FindHighlight(it.query, current = post.post.replyId == currentMatch, step = findStep) },
                                        )
                                    }
                                }
                                is ScrollRow.Later -> LoadRow(
                                    stringResource(R.string.scroll_load_later),
                                    pageLabel(row.page, row.pages, row.label),
                                    loading = state.loading == ScrollLoad.LATER,
                                    onClick = viewModel::loadLater,
                                )
                                is ScrollRow.FilterHeader -> FilterHeaderRow(row, viewModel)
                                is ScrollRow.SearchThread -> LoadRow(
                                    stringResource(R.string.scroll_search_earlier),
                                    stringResource(R.string.scroll_search_for, row.query),
                                    loading = false,
                                    onClick = { viewModel.searchThread(row.query) },
                                )
                                is ScrollRow.Behind -> LoadRow(
                                    stringResource(R.string.scroll_behind_read_in_pages),
                                    pluralStringResource(R.plurals.scroll_behind, row.count, row.count),
                                    loading = false,
                                    onClick = { onReadInPages(row.from) },
                                )
                                ScrollRow.MarkRead -> Box(Modifier.readableWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    FilledTonalButton(onClick = { viewModel.perform(WatchAction.MARK_READ) }) {
                                        Icon(Icons.Default.Check, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(stringResource(R.string.mark_read))
                                    }
                                }
                            }
                        }
                    }
                    ScrollThumb(thumb, Modifier.align(Alignment.CenterEnd))
                }
            }
        }
    }
}

@Composable
private fun pageLabel(page: Int, pages: Int, label: String?): String =
    if (label != null) stringResource(R.string.scroll_archive_page_dated, page, pages, label)
    else stringResource(R.string.scroll_archive_page, page, pages)

@Composable
private fun StatusRow(state: ScrollUiState) {
    val loading = state.loading
    // Announced politely: a load finishing, failing, or the reader going offline.
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        val error = state.error
        val message = when {
            error is ArchiveLimit -> stringResource(R.string.scroll_limit)
            error != null -> errorMessage(error)
            state.offline -> stringResource(R.string.scroll_offline)
            else -> null
        }
        message?.let {
            Text(
                it,
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        if (loading == ScrollLoad.EARLIER || loading == ScrollLoad.LATER) {
            Text(
                stringResource(R.string.scroll_loading),
                Modifier.readableWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoteRow(note: PostBody, textStyle: androidx.compose.ui.text.TextStyle, viewModel: ScrollThreadViewModel) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(),
        modifier = Modifier.readableWidth().cardGutter(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.moderator_note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            PostBodyView(note, onLink = viewModel::openLink, onQuote = viewModel::openQuote, textStyle = textStyle)
        }
    }
}

/** "Load earlier posts" / "Load later posts": an explicit button, since content appearing on its own is disorienting. */
@Composable
private fun LoadRow(text: String, detail: String, loading: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.readableWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OutlinedButton(onClick = onClick, enabled = !loading) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp)
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            }
            Text(text)
        }
        Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun filterLabel(filter: ReaderFilter): String = when (filter) {
    is ReaderFilter.User -> stringResource(R.string.post_users_posts, filter.name)
    ReaderFilter.Mine -> stringResource(R.string.filter_mine)
    ReaderFilter.Op -> stringResource(R.string.filter_op)
    ReaderFilter.Moderators -> stringResource(R.string.filter_mods)
    ReaderFilter.Reps -> stringResource(R.string.filter_reps)
    is ReaderFilter.Text -> stringResource(R.string.scroll_search_for, filter.query)
}

/**
 * The filter in force, what it found and where it looked ("12 posts in posts 45,601–46,125"), with Search earlier
 * pages (or its progress and Stop) and Show all posts.
 */
@Composable
private fun FilterHeaderRow(row: ScrollRow.FilterHeader, viewModel: ScrollThreadViewModel) {
    val f = row.filtered
    val numbers = NumberFormat.getIntegerInstance()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(),
        modifier = Modifier.readableWidth().cardGutter(),
    ) {
        Column(
            Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(filterLabel(f.filter), style = MaterialTheme.typography.titleSmall)
            val range = row.toPost?.let { stringResource(R.string.scroll_filter_range, numbers.format(f.fromPost), numbers.format(it)) }.orEmpty()
            Text(
                pluralStringResource(R.plurals.scroll_filter_found, f.posts.size, f.posts.size, range),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (f.stoppedBy) {
                ArchiveRepository.Stop.DAILY_CAP -> stringResource(R.string.scroll_limit)
                ArchiveRepository.Stop.RATE_LIMITED -> stringResource(R.string.scroll_rate_limited)
                null -> null
            }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val progress = f.progress
                if (progress != null) {
                    Text(
                        stringResource(R.string.scroll_searching, f.fromIndex, row.pages),
                        Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    OutlinedButton(onClick = viewModel::stopSearch) { Text(stringResource(R.string.scroll_stop)) }
                } else if (f.fromIndex > 0) {
                    FilledTonalButton(onClick = viewModel::searchEarlier) { Text(stringResource(R.string.scroll_search_earlier)) }
                }
                OutlinedButton(onClick = viewModel::clearFilter) { Text(stringResource(R.string.scroll_show_all)) }
            }
        }
    }
}
