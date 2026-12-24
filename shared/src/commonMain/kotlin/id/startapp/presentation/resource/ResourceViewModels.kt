package id.startapp.presentation.resource

import androidx.compose.runtime.Stable
import id.startapp.core.viewmodel.BaseCrudListViewModel
import id.startapp.core.viewmodel.CrudListIntent
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private const val SEARCH_DELAY_MS = 300L

/** The list of one resource: paging and refresh from the base class, plus its search. */
class ResourceListViewModel<E : Any>(
    private val resource: Resource<E, *>,
    context: CoroutineContext = EmptyCoroutineContext,
) : BaseCrudListViewModel<E, E>(resource.service.useCases, context) {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private var searchJob: Job? = null

    override fun mapToDto(entity: E): E = entity

    override fun extractId(dto: E): String = resource.id(dto)

    override fun filters(): Map<String, String> {
        val filter = resource.searchFilter ?: return emptyMap()
        val text = _query.value.trim()
        return if (text.isEmpty()) emptyMap() else mapOf(filter to text)
    }

    fun search(text: String) {
        if (resource.searchFilter == null || text == _query.value) return
        _query.value = text
        // The pages on screen answer the old text, so none may be added to them.
        setState { copy(hasNext = false) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_DELAY_MS)
            onIntent(CrudListIntent.Load)
        }
    }
}

@Stable
data class CrudDetailState<E>(
    val item: E? = null,
    val isLoading: Boolean = false,
    val loadError: NetworkError? = null,
    val isConfirmingDelete: Boolean = false,
    val isDeleting: Boolean = false,
    val deleteError: NetworkError? = null,
    val isDeleted: Boolean = false,
) : UiState

sealed class CrudDetailIntent : UiIntent {
    object Load : CrudDetailIntent()
    object AskDelete : CrudDetailIntent()
    object CancelDelete : CrudDetailIntent()
    object ConfirmDelete : CrudDetailIntent()
}

/** The detail reports through its state, which survives a screen being rebuilt; it sends no effects. */
sealed class CrudDetailEffect : UiEffect

/** One record and its deletion. */
class ResourceDetailViewModel<E : Any>(
    private val resource: Resource<E, *>,
    val id: String,
    context: CoroutineContext = EmptyCoroutineContext,
) : BaseViewModel<CrudDetailState<E>, CrudDetailIntent, CrudDetailEffect>(context) {

    private var loadJob: Job? = null

    override fun initialState() = CrudDetailState<E>()

    override fun handleIntent(intent: CrudDetailIntent) {
        when (intent) {
            CrudDetailIntent.Load -> load()
            CrudDetailIntent.AskDelete -> setState { copy(isConfirmingDelete = true, deleteError = null) }
            CrudDetailIntent.CancelDelete -> setState { copy(isConfirmingDelete = false) }
            CrudDetailIntent.ConfirmDelete -> delete()
        }
    }

    private fun load() {
        loadJob?.cancel()
        setState { copy(isLoading = true, loadError = null) }
        loadJob = viewModelScope.launch {
            when (val result = resource.service.useCases.getById(id)) {
                is Result.Success -> setState { copy(item = result.data, isLoading = false) }
                is Result.Error -> setState { copy(isLoading = false, loadError = result.error) }
            }
        }
    }

    private fun delete() {
        if (!currentState.isConfirmingDelete || currentState.isDeleting) return
        setState { copy(isConfirmingDelete = false, isDeleting = true) }
        launch {
            when (val result = resource.service.delete(id)) {
                is Result.Success -> setState { copy(isDeleting = false, isDeleted = true) }
                is Result.Error -> setState { copy(isDeleting = false, deleteError = result.error) }
            }
        }
    }
}
