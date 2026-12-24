package id.startapp.infrastructure.repository

import id.startapp.core.usecase.CrudRepository
import id.startapp.domain.demo.entity.Todo
import id.startapp.domain.demo.repository.TodoRepository
import id.startapp.domain.types.Result
import id.startapp.infrastructure.pagination.PaginatedApiResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock

/** The demo todos, stored on the device only, behind the contract the CRUD screens use. */
class TodoCrudRepository(private val todos: TodoRepository) : CrudRepository<Todo> {

    override suspend fun findById(id: String): Result<Todo> =
        withContext(Dispatchers.Default) { todos.getTodoById(id) }

    /** Newest first whatever the sort asked for; the only filter is `title[contain]`. */
    override suspend fun findAll(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<Todo>> = withContext(Dispatchers.Default) {
        val text = filters["title[contain]"].orEmpty()
        todos.getTodos().map { all -> pageOf(all.filter { it.title.contains(text, ignoreCase = true) }, page, limit) }
    }

    /** Needs no key: a create on the device cannot succeed without its answer arriving. */
    override suspend fun create(
        entity: Todo,
        idempotencyKey: String?,
    ): Result<Todo> = withContext(Dispatchers.Default) {
        todos.createTodo(entity.copy(id = "todo_${Clock.System.now().toEpochMilliseconds()}_${(0..999).random()}"))
    }

    override suspend fun update(id: String, entity: Todo): Result<Todo> = withContext(Dispatchers.Default) {
        when (val existing = todos.getTodoById(id)) {
            is Result.Success -> todos.updateTodo(entity.copy(id = id, createdAt = existing.data.createdAt))
            is Result.Error -> existing
        }
    }

    override suspend fun delete(id: String): Result<Unit> =
        withContext(Dispatchers.Default) { todos.deleteTodo(id) }

    private fun pageOf(all: List<Todo>, page: Int, limit: Int): PaginatedApiResponse<Todo> {
        val totalPages = (all.size + limit - 1) / limit
        return PaginatedApiResponse(
            data = all.drop((page - 1) * limit).take(limit),
            total = all.size,
            page = page,
            limit = limit,
            totalPages = totalPages,
            hasNext = page < totalPages,
            hasPrev = page > 1,
        )
    }
}
