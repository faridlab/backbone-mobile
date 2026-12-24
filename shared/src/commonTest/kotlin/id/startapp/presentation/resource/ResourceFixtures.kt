package id.startapp.presentation.resource

import id.startapp.core.mapper.BaseEntityMapper
import id.startapp.core.service.BaseCrudService
import id.startapp.core.usecase.CrudRepository
import id.startapp.core.usecase.CrudUseCases
import id.startapp.core.usecase.toUseCases
import id.startapp.core.validator.BaseEntityValidator
import id.startapp.core.validator.ValidationResult
import id.startapp.core.viewmodel.ResourceForm
import id.startapp.core.viewmodel.intField
import id.startapp.core.viewmodel.textField
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import kotlinx.coroutines.CompletableDeferred

data class Note(val id: String, val title: String, val count: Int? = null, val hidden: String = "kept")

data class NoteForm(val title: String = "", val count: Int? = null, val hidden: String = "")

/** A repository whose answers a test can fail or hold back, and which counts what it was asked. */
class NoteRepository(count: Int = 0) : CrudRepository<Note> {
    val notes = MutableList(count) { Note(id = "$it", title = "note $it") }
    var error: NetworkError? = null
    var gate: CompletableDeferred<Unit>? = null
    val calls = mutableListOf<String>()
    val createKeys = mutableListOf<String?>()
    private var nextId = count

    private suspend fun <T> answer(call: String, block: () -> Result<T>): Result<T> {
        calls += call
        gate?.await()
        return error?.let { Result.Error(it) } ?: block()
    }

    override suspend fun findById(id: String) = answer("get $id") { one(id) }

    override suspend fun findFreshById(id: String) = answer("fresh get $id") { one(id) }

    override suspend fun findAll(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ) = answer("list $page $filters") { pageOf(page, limit, filters) }

    override suspend fun findAllFresh(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ) = answer("fresh list $page $filters") { pageOf(page, limit, filters) }

    override suspend fun create(entity: Note, idempotencyKey: String?): Result<Note> {
        createKeys += idempotencyKey
        return answer("create") {
            val created = entity.copy(id = "${nextId++}")
            notes += created
            Result.Success(created)
        }
    }

    override suspend fun update(id: String, entity: Note) = answer("update $id") {
        val updated = entity.copy(id = id)
        notes[notes.indexOfFirst { it.id == id }] = updated
        Result.Success(updated)
    }

    override suspend fun delete(id: String) = answer("delete $id") {
        notes.removeAll { it.id == id }
        Result.Success(Unit)
    }

    private fun one(id: String): Result<Note> =
        notes.firstOrNull { it.id == id }?.let { Result.Success(it) } ?: Result.Error(NetworkError.NotFound(id))

    private fun pageOf(page: Int, limit: Int, filters: Map<String, String>): Result<PaginatedApiResponse<Note>> {
        val all = notes.filter { it.title.contains(filters["title[contain]"].orEmpty()) }
        val totalPages = (all.size + limit - 1) / limit
        return Result.Success(
            PaginatedApiResponse(
                all.drop((page - 1) * limit).take(limit), all.size, page, limit, totalPages,
                hasNext = page < totalPages, hasPrev = page > 1,
            ),
        )
    }
}

private object NoteMapper : BaseEntityMapper<Note, Note, NoteForm> {
    override fun toDto(entity: Note) = entity
    override fun toDomain(dto: Note) = dto
    override fun toEntity(formData: NoteForm) =
        Note(id = "", title = formData.title, count = formData.count, hidden = formData.hidden)
}

private object NoteValidator : BaseEntityValidator<NoteForm>() {
    override fun validate(formData: NoteForm) = if (formData.title == "bad") {
        ValidationResult.invalid(mapOf("title" to listOf("Title is bad")))
    } else {
        ValidationResult.Valid
    }
}

class NoteService(useCases: CrudUseCases<Note>) :
    BaseCrudService<Note, Note, NoteForm>(useCases, NoteMapper, NoteValidator)

val noteForm = ResourceForm<Note, NoteForm>(
    fields = listOf(
        textField("title", "Title", { it.title }, { f, v -> f.copy(title = v.orEmpty()) }, required = true),
        intField("item_count", "Count", { it.count }, { f, v -> f.copy(count = v) }),
    ),
    blank = { NoteForm() },
    of = { NoteForm(it.title, it.count, it.hidden) },
)

fun noteResource(repository: NoteRepository, searchable: Boolean = true) = Resource(
    name = "note",
    title = "Notes",
    service = NoteService(repository.toUseCases()),
    id = { it.id },
    line = { ListLine(it.title) },
    rows = { listOf(DetailRow("Title", it.title)) },
    form = noteForm,
    searchFilter = if (searchable) "title[contain]" else null,
)
