package id.startapp.presentation.resource

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.feedback.ErrorScreen
import id.startapp.presentation.ui.components.feedback.LoadingIndicator
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.util.sentence
import kotlinx.coroutines.Dispatchers

@Composable
internal fun <E : Any, F : Any> ResourceDetailScreen(
    component: ResourceComponent<E, F>,
    viewModel: ResourceDetailViewModel<E>,
) {
    val state by viewModel.state.collectAsState(Dispatchers.Main.immediate)
    Scaffold(
        topBar = {
            BackboneTopBar(title = component.resource.title, showBackButton = true, onBackClick = component::back)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val item = state.item
            val loadError = state.loadError
            when {
                item != null -> Record(component, viewModel, state, item)
                loadError != null -> ErrorScreen(
                    message = loadError.sentence(),
                    onRetry = { viewModel.onIntent(CrudDetailIntent.Load) },
                )
                else -> LoadingIndicator(Modifier.align(Alignment.Center))
            }
        }
    }
    if (state.isConfirmingDelete) {
        ConfirmDialog(
            title = "Delete this record?",
            confirm = "Delete",
            dismiss = "Cancel",
            onConfirm = { viewModel.onIntent(CrudDetailIntent.ConfirmDelete) },
            onDismiss = { viewModel.onIntent(CrudDetailIntent.CancelDelete) },
        )
    }
}

@Composable
private fun <E : Any, F : Any> Record(
    component: ResourceComponent<E, F>,
    viewModel: ResourceDetailViewModel<E>,
    state: CrudDetailState<E>,
    item: E,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        component.resource.rows(item).forEach { row ->
            ListItem(overlineContent = { Text(row.label) }, headlineContent = { Text(row.value) })
            HorizontalDivider()
        }
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            state.deleteError?.let { Text(it.sentence(), color = MaterialTheme.colorScheme.error) }
            if (component.canEdit) {
                PrimaryButtonFullWidth(
                    text = "Edit",
                    onClick = { component.openEdit(viewModel.id) },
                    enabled = !state.isDeleting,
                )
            }
            if (component.canDelete) {
                TertiaryButton(
                    text = if (state.isDeleting) "Deleting..." else "Delete",
                    onClick = { viewModel.onIntent(CrudDetailIntent.AskDelete) },
                    enabled = !state.isDeleting,
                )
            }
        }
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        confirmButton = { TertiaryButton(text = confirm, onClick = onConfirm) },
        dismissButton = { TertiaryButton(text = dismiss, onClick = onDismiss) },
    )
}
