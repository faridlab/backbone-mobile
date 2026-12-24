package id.startapp.presentation.resource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.startapp.core.viewmodel.BaseCrudFormViewModel
import id.startapp.core.viewmodel.CrudFormIntent
import id.startapp.core.viewmodel.CrudFormState
import id.startapp.presentation.ui.components.button.PrimaryLoadingButton
import id.startapp.presentation.ui.components.feedback.ErrorScreen
import id.startapp.presentation.ui.components.feedback.LoadingIndicator
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.util.sentence
import kotlinx.coroutines.Dispatchers

@Composable
internal fun <E : Any, F : Any, FE, FF> ResourceFormScreen(
    component: ResourceComponent<E, F>,
    viewModel: BaseCrudFormViewModel<FE, FF>,
) {
    val state by viewModel.state.collectAsState(Dispatchers.Main.immediate)
    Scaffold(
        topBar = {
            BackboneTopBar(
                title = if (viewModel.id == null) "Create" else "Edit",
                showBackButton = true,
                onBackClick = component::back,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val loadError = state.loadError
            when {
                state.isLoading -> LoadingIndicator(Modifier.align(Alignment.Center))
                loadError != null -> ErrorScreen(
                    message = loadError.sentence(),
                    onRetry = { viewModel.onIntent(CrudFormIntent.Load) },
                )
                else -> Inputs(viewModel, state)
            }
        }
    }
    if (state.isConfirmingDiscard) {
        ConfirmDialog(
            title = "Discard your changes?",
            confirm = "Discard",
            dismiss = "Keep editing",
            onConfirm = component::discard,
            onDismiss = { viewModel.onIntent(CrudFormIntent.KeepEditing) },
        )
    }
}

@Composable
private fun <E, F> Inputs(viewModel: BaseCrudFormViewModel<E, F>, state: CrudFormState) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        viewModel.fields.forEach { field ->
            FormInput(
                field = field,
                value = state.values[field.key].orEmpty(),
                error = state.fieldErrors[field.key],
                enabled = state.canEdit,
                onChange = { viewModel.onIntent(CrudFormIntent.Change(field.key, it)) },
            )
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        PrimaryLoadingButton(
            text = "Save",
            onClick = { viewModel.onIntent(CrudFormIntent.Submit) },
            enabled = state.canEdit,
            isLoading = state.isSaving,
        )
    }
}
