package id.startapp.presentation.resource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.startapp.core.viewmodel.CrudListIntent
import id.startapp.core.viewmodel.CrudListState
import id.startapp.presentation.ui.components.button.FabButton
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.feedback.EmptyState
import id.startapp.presentation.ui.components.feedback.ErrorScreen
import id.startapp.presentation.ui.components.feedback.LoadingIndicator
import id.startapp.presentation.ui.components.input.SearchField
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.util.sentence
import id.startapp.presentation.words.LocalWords
import kotlinx.coroutines.Dispatchers

@Composable
internal fun <E : Any, F : Any> ResourceListScreen(
    component: ResourceComponent<E, F>,
    viewModel: ResourceListViewModel<E>,
) {
    val resource = component.resource
    val state by viewModel.state.collectAsState(Dispatchers.Main.immediate)
    val query by viewModel.query.collectAsState(Dispatchers.Main.immediate)
    val words = LocalWords.current
    Scaffold(
        topBar = { BackboneTopBar(title = words(resource.title), showBackButton = true, onBackClick = component::back) },
        floatingActionButton = {
            if (component.canCreate) {
                FabButton(onClick = component::openCreate, icon = Icons.Default.Add, contentDescription = words("resource.create"))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (resource.searchFilter != null) {
                SearchField(query = query, onQueryChange = viewModel::search, modifier = Modifier.padding(16.dp))
            }
            if (state.items.isNotEmpty()) FailureNotice(viewModel, state)
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = { viewModel.onIntent(CrudListIntent.Refresh) },
                modifier = Modifier.fillMaxSize(),
            ) {
                ListBody(component, viewModel, state, isSearching = query.isNotBlank())
            }
        }
    }
}

@Composable
private fun <E : Any, F : Any> ListBody(
    component: ResourceComponent<E, F>,
    viewModel: ResourceListViewModel<E>,
    state: CrudListState<E>,
    isSearching: Boolean,
) {
    val words = LocalWords.current
    val error = state.error
    when {
        state.items.isNotEmpty() -> Records(component, viewModel, state)
        state.isLoading || state.isRefreshing -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
        // Scrollable, so that these two can be pulled to refresh as well.
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item {
                Box(Modifier.fillParentMaxSize()) {
                    if (error != null) {
                        ErrorScreen(
                            message = words(error.sentence()),
                            onRetry = { viewModel.onIntent(CrudListIntent.Load) },
                        )
                    } else {
                        EmptyState(message = words(if (isSearching) "resource.no_matches" else "resource.empty"))
                    }
                }
            }
        }
    }
}

@Composable
private fun <E : Any, F : Any> Records(
    component: ResourceComponent<E, F>,
    viewModel: ResourceListViewModel<E>,
    state: CrudListState<E>,
) {
    val resource = component.resource
    val words = LocalWords.current
    LazyColumn(Modifier.fillMaxSize()) {
        items(state.items, key = resource.id) { record ->
            val line = resource.line(record)
            ListItem(
                headlineContent = { Text(line.title) },
                supportingContent = line.subtitle?.let { { Text(it) } },
                trailingContent = line.status?.let { { Text(words(it)) } },
                modifier = Modifier.clickable { component.openDetail(resource.id(record)) },
            )
            HorizontalDivider()
        }
        item { NextPage(viewModel, state) }
    }
}

/** Stays above the records, so that a failed refresh or next page is seen wherever the list is. */
@Composable
private fun <E : Any> FailureNotice(viewModel: ResourceListViewModel<E>, state: CrudListState<E>) {
    val words = LocalWords.current
    val error = state.error ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(words(error.sentence()))
        val retry = if (state.hasNext) CrudListIntent.LoadNextPage else CrudListIntent.Refresh
        TertiaryButton(text = words("common.try_again"), onClick = { viewModel.onIntent(retry) })
    }
}

/** Loads the next page when it scrolls into view. */
@Composable
private fun <E : Any> NextPage(viewModel: ResourceListViewModel<E>, state: CrudListState<E>) {
    if (!state.hasNext || state.error != null) return
    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
        LaunchedEffect(state.items.size) { viewModel.onIntent(CrudListIntent.LoadNextPage) }
        LoadingIndicator()
    }
}
