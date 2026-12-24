package id.startapp.infrastructure.repository

import id.startapp.application.demo.TodoService
import id.startapp.core.usecase.toUseCases
import id.startapp.domain.types.Result
import id.startapp.infrastructure.database.DatabaseManager
import id.startapp.infrastructure.database.dao.TodoDao
import id.startapp.infrastructure.sync.createInMemoryDriver
import id.startapp.presentation.resource.todoResource
import id.startapp.presentation.words.Words
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The sample resource over a real database. JVM only, where the in-memory driver is. */
class TodoResourceTest {

    @BeforeTest
    fun openDatabase() {
        DatabaseManager.close()
        DatabaseManager.initDriver(createInMemoryDriver())
    }

    @AfterTest
    fun closeDatabase() = DatabaseManager.close()

    private val service = TodoService(TodoCrudRepository(TodoRepositoryImpl(TodoDao())).toUseCases())
    private val resource = todoResource(service)
    private val form = assertNotNull(resource.form)

    private fun filled(vararg input: Pair<String, String>) = input.fold(form.blank()) { value, (key, text) ->
        assertNotNull(form.fields.single { it.key == key }.write(value, text))
    }

    private suspend fun page(number: Int = 1, limit: Int = 20, filters: Map<String, String> = emptyMap()) =
        (service.getAll(page = number, limit = limit, filters = filters) as Result.Success).data

    @Test
    fun `create, search, edit and delete a todo`() = runTest {
        service.create(filled("title" to "Buy milk", "priority" to "HIGH", "dueDate" to "2026-03-05"))
        service.create(filled("title" to "Call home"))

        assertEquals(2, page().total)
        assertTrue(page(limit = 1).hasNext)
        val milk = page(filters = mapOf("title[contain]" to "MILK")).data.single()
        assertEquals("High", milk.priorityLabel)

        val loaded = form.of(milk)
        assertEquals("2026-03-05", form.fields.single { it.key == "dueDate" }.read(loaded))
        service.update(resource.id(milk), loaded.copy(isCompleted = true))
        val updated = (service.getById(milk.id) as Result.Success).data
        assertEquals(milk.createdAt, updated.createdAt)
        assertEquals("Done", Words.english(assertNotNull(resource.line(updated).status)))

        service.delete(milk.id)
        assertEquals(listOf("Call home"), page().data.map { it.title })
    }
}
