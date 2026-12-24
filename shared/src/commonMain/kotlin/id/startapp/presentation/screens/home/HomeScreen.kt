package id.startapp.presentation.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.feedback.EmptyState
import id.startapp.presentation.ui.components.feedback.LoadingScreen
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.words.LocalWords

@Composable
fun HomeScreen(component: HomeComponent) {
    val state by component.viewModel.state.collectAsState()
    val slot by component.openResource.subscribeAsState()
    val open = slot.child?.instance

    when {
        // Also before an open resource: it asks for the grants while it composes.
        state.isLoading -> LoadingScreen()
        open != null -> open.Content()
        else -> HomeList(state, onOpen = component::open, onIntent = component.viewModel::onIntent)
    }
}

@Composable
private fun HomeList(state: HomeState, onOpen: (String) -> Unit, onIntent: (HomeIntent) -> Unit) {
    val words = LocalWords.current
    Scaffold(
        topBar = {
            BackboneTopBar(
                title = words("home.title"),
                actions = {
                    TertiaryButton(
                        text = words("home.sign_out"),
                        onClick = { onIntent(HomeIntent.SignOut) },
                        enabled = !state.isSigningOut,
                    )
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.entries.isEmpty()) {
                EmptyState(message = words("home.empty"))
            } else {
                LazyColumn {
                    items(state.entries, key = { it.id }) { entry ->
                        ListItem(
                            headlineContent = { Text(words(entry.title)) },
                            modifier = Modifier.clickable { onOpen(entry.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    state.unsentChanges?.let { UnsentChangesDialog(it, onIntent) }
}

@Composable
private fun UnsentChangesDialog(count: Long, onIntent: (HomeIntent) -> Unit) {
    val words = LocalWords.current
    AlertDialog(
        onDismissRequest = { onIntent(HomeIntent.CancelSignOut) },
        title = { Text(words("home.unsent_title")) },
        text = { Text(words("home.unsent_body", mapOf("count" to count))) },
        confirmButton = {
            TertiaryButton(text = words("home.sign_out"), onClick = { onIntent(HomeIntent.ConfirmSignOut) })
        },
        dismissButton = {
            TertiaryButton(text = words("common.cancel"), onClick = { onIntent(HomeIntent.CancelSignOut) })
        },
    )
}
