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
import id.startapp.presentation.words.LocalWords
import kotlinx.coroutines.Dispatchers

@Composable
internal fun <E : Any, F : Any, FE, FF> ResourceFormScreen(
    component: ResourceComponent<E, F>,
    viewModel: BaseCrudFormViewModel<FE, FF>,
) {
    val state by viewModel.state.collectAsState(Dispatchers.Main.immediate)
    val words = LocalWords.current
    Scaffold(
        topBar = {
            BackboneTopBar(
                title = words(if (viewModel.id == null) "resource.create" else "resource.edit"),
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
                    message = words(loadError.sentence()),
                    onRetry = { viewModel.onIntent(CrudFormIntent.Load) },
                )
                else -> Inputs(viewModel, state)
            }
        }
    }
    if (state.isConfirmingDiscard) {
        ConfirmDialog(
            title = words("resource.discard_question"),
            confirm = words("resource.discard"),
            dismiss = words("resource.keep_editing"),
            onConfirm = component::discard,
            onDismiss = { viewModel.onIntent(CrudFormIntent.KeepEditing) },
        )
    }
}

@Composable
private fun <E, F> Inputs(viewModel: BaseCrudFormViewModel<E, F>, state: CrudFormState) {
    val words = LocalWords.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        viewModel.fields.forEach { field ->
            FormInput(
                field = field,
                value = state.values[field.key].orEmpty(),
                error = state.fieldErrors[field.key]?.let { words(it) },
                enabled = state.canEdit,
                onChange = { viewModel.onIntent(CrudFormIntent.Change(field.key, it)) },
            )
        }
        state.error?.let { Text(words(it), color = MaterialTheme.colorScheme.error) }
        PrimaryLoadingButton(
            text = words("resource.save"),
            onClick = { viewModel.onIntent(CrudFormIntent.Submit) },
            enabled = state.canEdit,
            isLoading = state.isSaving,
        )
    }
}
