package au.howesthat.whirl.feature.news

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import au.howesthat.whirl.core.data.NewsRepository
import au.howesthat.whirl.core.model.NewsItem
import au.howesthat.whirl.core.network.WhirlpoolApi
import au.howesthat.whirl.core.network.WhirlpoolUrls
import au.howesthat.whirl.core.ui.rememberNow
import au.howesthat.whirl.core.ui.ErrorState
import au.howesthat.whirl.core.ui.ListScreenState
import au.howesthat.whirl.core.ui.NavIcon
import au.howesthat.whirl.core.ui.NavIconButton
import au.howesthat.whirl.core.model.TextQuery
import au.howesthat.whirl.core.ui.EmptyState
import au.howesthat.whirl.core.ui.FindBar
import au.howesthat.whirl.core.ui.FindButton
import au.howesthat.whirl.core.ui.OnFindShortcut
import au.howesthat.whirl.core.ui.UpdatedAgo
import au.howesthat.whirl.core.ui.errorMessage
import au.howesthat.whirl.core.ui.rememberOpenInBrowser
import au.howesthat.whirl.core.ui.whirlTopBarColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import javax.inject.Inject
import au.howesthat.whirl.core.ui.KeyboardAwareInsets

/** Where a news item opens: Whirlpool's redirect to the article. */
private val urls = WhirlpoolUrls()

fun newsUrl(item: NewsItem) = urls.newsArticle(item.id).toString()

/** A day's news, newest day first, as 2.14.12 grouped it. */
data class NewsDay(val date: LocalDate, val items: List<NewsItem>)

fun groupByDay(items: List<NewsItem>, zone: ZoneId): List<NewsDay> =
    items.sortedByDescending { it.date }
        .groupBy { it.date.atZoneSameInstant(zone).toLocalDate() }
        .map { (date, list) -> NewsDay(date, list) }

/** Find in list: articles whose title, source or blurb match [query]; days left empty drop. */
fun filterNews(days: List<NewsDay>, query: TextQuery): List<NewsDay> =
    if (query.isBlank) days
    else days.map { day -> day.copy(items = day.items.filter { query.matches(it.title, it.source, it.blurb) }) }.filter { it.items.isNotEmpty() }

data class NewsState(val days: List<NewsDay>?, val updatedAt: Instant?)

@HiltViewModel
class NewsViewModel @Inject constructor(private val repo: NewsRepository, savedState: SavedStateHandle, api: WhirlpoolApi) : ViewModel() {
    private val screen = ListScreenState(viewModelScope, savedState).apply { retryWhenKeyAccepted(api.keyRejected) { repo.refresh(force = true) } }
    val query: StateFlow<String?> = screen.query
    val refreshing: StateFlow<Boolean> = screen.refreshing
    val error: StateFlow<Throwable?> = screen.error

    fun setQuery(query: String?) = screen.setQuery(query)

    val state: StateFlow<NewsState> = combine(repo.news, query) { news, query ->
        NewsState(news.updatedAt?.let { _ -> filterNews(groupByDay(news.value, ZoneId.systemDefault()), TextQuery(query)) }, news.updatedAt)
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewsState(null, null))

    init {
        refresh(force = false)
    }

    fun refresh(force: Boolean = true) = screen.refreshSame(force) { repo.refresh(force) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(navIcon: NavIcon, viewModel: NewsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val browser = rememberOpenInBrowser()
    OnFindShortcut { if (query == null) viewModel.setQuery("") }
    Scaffold(
        contentWindowInsets = KeyboardAwareInsets,
        topBar = {
            val find = query
            if (find == null) {
                TopAppBar(
                    colors = whirlTopBarColors(),
                    title = { Text(stringResource(R.string.news_title)) },
                    navigationIcon = { NavIconButton(navIcon) },
                    actions = {
                        FindButton { viewModel.setQuery("") }
                        IconButton(onClick = { viewModel.refresh() }) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                    },
                )
            } else {
                // Whirlpool's search finds threads, not news: no chip here.
                FindBar(
                    query = find,
                    onQueryChange = viewModel::setQuery,
                    onClose = { viewModel.setQuery(null) },
                    label = stringResource(au.howesthat.whirl.core.ui.R.string.find_in, stringResource(R.string.news_title)),
                    matches = state.days?.sumOf { it.items.size },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { viewModel.refresh() }, modifier = Modifier.padding(padding).fillMaxSize()) {
            val failed = error
            val days = state.days
            if (days == null && failed != null) {
                ErrorState(failed, onRetry = { viewModel.refresh() }, modifier = Modifier.fillMaxWidth(), onOpenInBrowser = { browser(urls.news().toString()) })
            } else {
                val today = LocalDate.now()
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "updated") {
                        UpdatedAgo(state.updatedAt, rememberNow(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        failed?.let { Text(errorMessage(it), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                    }
                    if (days != null && days.isEmpty() && !query.isNullOrBlank()) {
                        item(key = "empty") {
                            EmptyState(stringResource(au.howesthat.whirl.core.ui.R.string.find_none, query.orEmpty().trim()), Modifier.fillMaxWidth())
                        }
                    }
                    days.orEmpty().forEach { day ->
                        item(key = "d-${day.date}") { DayHeader(dayLabel(day.date, today)) }
                        items(day.items, key = { it.id }) { item ->
                            ListItem(
                                modifier = Modifier.clickable { browser(newsUrl(item)) },
                                overlineContent = { Text(item.source, maxLines = 1) },
                                content = { Text(item.title) },
                                supportingContent = item.blurb.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis) } },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun dayLabel(date: LocalDate, today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (date) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> if (date.isAfter(today.minusDays(7))) {
            date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        } else {
            DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(date)
        }
    }
}

@Composable
private fun DayHeader(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, Modifier.fillMaxWidth().semantics { heading() }.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}
