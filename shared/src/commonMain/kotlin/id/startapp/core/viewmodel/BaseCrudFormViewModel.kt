package id.startapp.core.viewmodel

import androidx.compose.runtime.Stable
import id.startapp.core.service.BaseCrudService
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.util.sentence
import id.startapp.presentation.viewmodel.BaseViewModel
import id.startapp.presentation.viewmodel.UiEffect
import id.startapp.presentation.viewmodel.UiIntent
import id.startapp.presentation.viewmodel.UiState
import id.startapp.presentation.words.Phrase
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What a form edits: its [fields], a [blank] value for a new record and the value [of] a saved one. */
class ResourceForm<E, F>(
    val fields: List<FormField<F>>,
    val blank: () -> F,
    val of: (E) -> F,
)

@Stable
data class CrudFormState(
    val values: Map<String, String> = emptyMap(),
    /** The values the record had when the form opened. */
    val initial: Map<String, String> = emptyMap(),
    /** By field key: a key of the words table or the server's own message. */
    val fieldErrors: Map<String, String> = emptyMap(),
    /** An error that belongs to no field. */
    val error: Phrase? = null,
    val isLoading: Boolean = false,
    val loadError: NetworkError? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val isConfirmingDiscard: Boolean = false,
) : UiState {
    val isDirty: Boolean get() = !isSaved && values != initial
    val canEdit: Boolean get() = !isLoading && loadError == null && !isSaving && !isSaved
}

sealed class CrudFormIntent : UiIntent {
    object Load : CrudFormIntent()
    data class Change(val key: String, val value: String) : CrudFormIntent()
    object Submit : CrudFormIntent()
    object AskDiscard : CrudFormIntent()
    object KeepEditing : CrudFormIntent()
}

/** The form reports through its state, which survives a screen being rebuilt; it sends no effects. */
sealed class CrudFormEffect : UiEffect

/**
 * Creates a record when [id] is null and edits record [id] otherwise.
 *
 * [restored] is what [changes] returned before the process was killed. It is laid over the record as
 * it is now, so that fields the user did not touch keep their current value.
 * [createKey] is likewise the one it had then.
 */
open class BaseCrudFormViewModel<E, F>(
    private val service: BaseCrudService<E, *, F>,
    private val form: ResourceForm<E, F>,
    val id: String?,
    private var restored: Map<String, String> = emptyMap(),
    createKey: String? = null,
    context: CoroutineContext = EmptyCoroutineContext,
) : BaseViewModel<CrudFormState, CrudFormIntent, CrudFormEffect>(context) {

    private var base: F? = null

    /**
     * Sent with a create, and the same again when that create is retried: after a timeout nobody
     * knows whether the first one arrived. Changed input is another record, so it gets a new key;
     * under the old one the server would answer with the record it made from the old input.
     */
    var createKey: String = createKey ?: newCreateKey()
        private set

    val fields: List<FormField<F>> get() = form.fields

    override fun initialState() = CrudFormState()

    init {
        if (id == null) show(form.blank()) else load(id)
    }

    /** The input that differs from the record: all there is to store to bring the form back. */
    fun changes(): Map<String, String> = with(currentState) {
        if (base == null) restored else values.filter { (key, value) -> initial[key] != value }
    }

    override fun handleIntent(intent: CrudFormIntent) {
        when (intent) {
            CrudFormIntent.Load -> if (id != null && currentState.loadError != null) load(id)
            is CrudFormIntent.Change -> change(intent.key, intent.value)
            CrudFormIntent.Submit -> submit()
            CrudFormIntent.AskDiscard -> setState { copy(isConfirmingDiscard = true) }
            CrudFormIntent.KeepEditing -> setState { copy(isConfirmingDiscard = false) }
        }
    }

    private fun load(id: String) {
        setState { copy(isLoading = true, loadError = null) }
        launch {
            when (val result = service.useCases.getById.fresh(id)) {
                is Result.Success -> show(form.of(result.data))
                is Result.Error -> setState { copy(isLoading = false, loadError = result.error) }
            }
        }
    }

    private fun show(value: F) {
        base = value
        val initial = form.fields.associate { it.key to it.read(value) }
        val values = initial + restored.filterKeys { it in initial }
        restored = emptyMap()
        setState { copy(values = values, initial = initial, isLoading = false) }
    }

    private fun change(key: String, value: String) {
        if (!currentState.canEdit) return
        if (value != currentState.values[key]) createKey = newCreateKey()
        setState {
            copy(values = values + (key to value), fieldErrors = fieldErrors - key, error = null)
        }
    }

    private fun submit() {
        val start = base ?: return
        if (!currentState.canEdit) return
        val (value, errors) = read(start)
        if (errors.isNotEmpty()) {
            setState { copy(fieldErrors = errors, error = null) }
            return
        }
        // Set before the request starts, so that a second tap finds it.
        setState { copy(isSaving = true, fieldErrors = emptyMap(), error = null) }
        launch {
            val result = if (id == null) service.create(value, createKey) else service.update(id, value)
            when (result) {
                is Result.Success -> setState { copy(isSaving = false, isSaved = true) }
                is Result.Error -> fail(result.error)
            }
        }
    }

    // Only changed inputs are written: reading a value as text and back may not give the same value.
    private fun read(start: F): Pair<F, Map<String, String>> {
        var value = start
        val errors = mutableMapOf<String, String>()
        for (field in form.fields) {
            val text = currentState.values[field.key].orEmpty()
            if (field.required && text.isBlank()) {
                errors[field.key] = "error.required"
            } else if (text != currentState.initial[field.key]) {
                val written = field.write(value, text)
                if (written == null) errors[field.key] = "error.invalid_value" else value = written
            }
        }
        return value to errors
    }

    private fun fail(error: NetworkError) {
        if (error !is NetworkError.ValidationError) {
            setState { copy(isSaving = false, error = error.sentence()) }
            return
        }
        // The server and the generated validator do not spell field names alike.
        val keys = form.fields.associate { it.key.normalized() to it.key }
        val (onFields, elsewhere) = error.errors.entries.partition { it.key.normalized() in keys }
        val rest = elsewhere.joinToString("\n") {
            if (it.key in UNNAMED_ERROR_KEYS) it.value else "${it.key}: ${it.value}"
        }
        setState {
            copy(
                isSaving = false,
                fieldErrors = onFields.associate { keys.getValue(it.key.normalized()) to it.value },
                error = when {
                    rest.isNotEmpty() -> Phrase(rest)
                    onFields.isEmpty() -> Phrase("error.validation_failed")
                    else -> null
                },
            )
        }
    }

    private fun String.normalized() = replace("_", "").lowercase()

    private companion object {
        val UNNAMED_ERROR_KEYS = setOf("general", "message")
    }
}

@OptIn(ExperimentalUuidApi::class)
private fun newCreateKey() = Uuid.random().toString()
