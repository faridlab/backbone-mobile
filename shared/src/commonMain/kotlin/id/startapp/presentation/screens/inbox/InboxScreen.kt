package id.startapp.presentation.screens.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.startapp.domain.notification.InboxNotification
import id.startapp.presentation.ui.components.feedback.LoadingIndicator
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.util.DateFormatUtils
import id.startapp.presentation.words.LocalWords
import id.startapp.presentation.words.Phrase
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.Instant

/** Lines of a message shown before its notification is opened. */
private const val CLOSED_LINES = 2

/**
 * The notification tray. A notification's link is not offered, because the app has no screen a
 * server's address could open; its text is all that shows.
 */
@Composable
fun InboxScreen(viewModel: InboxViewModel) {
    val state by viewModel.state.collectAsState(Dispatchers.Main.immediate)
    Scaffold(
        topBar = { TopBar(viewModel, state) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val failure = state.failure
            if (failure != null && state.items.isNotEmpty()) {
                Notice(failure, "common.try_again") { viewModel.onIntent(InboxIntent.Refresh) }
            }
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = { viewModel.onIntent(InboxIntent.Refresh) },
                modifier = Modifier.fillMaxSize(),
            ) {
                // One list also when there is nothing to show, so that it can still be pulled.
                LazyColumn(Modifier.fillMaxSize()) {
                    if (state.items.isEmpty()) {
                        item { Box(Modifier.fillParentMaxSize(), Alignment.Center) { NoRows(viewModel, state) } }
                    }
                    items(state.items, key = { it.id }) { item ->
                        NotificationRow(item) { viewModel.onIntent(InboxIntent.Open(item.id)) }
                        HorizontalDivider()
                    }
                    if (state.hasMore) item { More(viewModel, state) }
                }
            }
        }
    }
}

@Composable
private fun TopBar(viewModel: InboxViewModel, state: InboxState) {
    val words = LocalWords.current
    BackboneTopBar(title = words("inbox.title"), actions = {
        IconButton(onClick = { viewModel.onIntent(InboxIntent.Refresh) }) {
            Icon(Icons.Default.Refresh, contentDescription = words("inbox.refresh"))
        }
        IconButton(
            onClick = { viewModel.onIntent(InboxIntent.MarkAllRead) },
            enabled = state.unreadCount > 0 || state.items.any { !it.isRead },
        ) {
            Icon(Icons.Default.DoneAll, contentDescription = words("inbox.mark_all_read"))
        }
    })
}

@Composable
private fun NoRows(viewModel: InboxViewModel, state: InboxState) {
    val failure = state.failure
    when {
        state.isLoading -> LoadingIndicator()
        failure != null -> Notice(failure, "common.try_again") { viewModel.onIntent(InboxIntent.Refresh) }
        else -> Text(
            text = LocalWords.current("inbox.empty"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}

@Composable
private fun More(viewModel: InboxViewModel, state: InboxState) {
    val failure = state.moreFailure
    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
        when {
            state.isLoadingMore -> LoadingIndicator()
            failure != null -> Notice(failure, "common.try_again") { viewModel.onIntent(InboxIntent.LoadMore) }
            else -> TextButton(onClick = { viewModel.onIntent(InboxIntent.LoadMore) }) {
                Text(LocalWords.current("inbox.load_more"))
            }
        }
    }
}

@Composable
private fun Notice(message: Phrase, action: String, onAction: () -> Unit) {
    val words = LocalWords.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(words(message), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        TextButton(onClick = onAction) { Text(words(action)) }
    }
}

/** Unread is said in words and set in bold, not only coloured. Tapping shows the whole message. */
@Composable
private fun NotificationRow(item: InboxNotification, onOpen: () -> Unit) {
    var isOpen by rememberSaveable(item.id) { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable {
            isOpen = !isOpen
            if (isOpen) onOpen()
        },
        overlineContent = if (item.isRead) {
            null
        } else {
            { Text(LocalWords.current("inbox.unread"), color = MaterialTheme.colorScheme.primary) }
        },
        headlineContent = {
            Text(item.title, fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.Bold)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.message,
                    maxLines = if (isOpen) Int.MAX_VALUE else CLOSED_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                localTime(item.createdAt)?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        },
    )
}

/** The time as this device writes it, or nothing when the server's text is no time. */
private fun localTime(createdAt: String?): String? = createdAt?.let {
    try {
        DateFormatUtils.formatDateTime(Instant.parse(it))
    } catch (_: IllegalArgumentException) {
        null
    }
}
