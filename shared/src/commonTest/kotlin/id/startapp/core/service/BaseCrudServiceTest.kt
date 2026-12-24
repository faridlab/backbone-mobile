package id.startapp.core.service

import id.startapp.core.mapper.BaseEntityMapper
import id.startapp.core.mapper.required
import id.startapp.core.test.FakeCrudRepository
import id.startapp.core.usecase.toUseCases
import id.startapp.core.validator.BaseEntityValidator
import id.startapp.core.validator.ValidationResult
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BaseCrudServiceTest {

    private data class Item(val id: String, val dueDate: String)
    private data class ItemForm(val dueDate: String? = null)

    private object ItemMapper : BaseEntityMapper<Item, Item, ItemForm> {
        override fun toDto(entity: Item): Item = entity
        override fun toDomain(dto: Item): Item = dto
        override fun toEntity(formData: ItemForm): Item = Item("1", formData.dueDate.required("dueDate"))
    }

    // Generated validators check text fields only, so a missing date gets past them.
    private object AcceptAll : BaseEntityValidator<ItemForm>() {
        override fun validate(formData: ItemForm): ValidationResult = ValidationResult.Valid
    }

    private val repository = FakeCrudRepository(mutableListOf(Item("1", "2026-01-01")), Item::id)
    private val service =
        object : BaseCrudService<Item, Item, ItemForm>(repository.toUseCases(), ItemMapper, AcceptAll) {}

    private val dueDateRequired =
        Result.Error(NetworkError.ValidationError(mapOf("dueDate" to "required")))

    @Test
    fun `create reports a missing required field instead of throwing`() = runTest {
        assertEquals(dueDateRequired, service.create(ItemForm()))
        assertEquals(0, repository.createCallCount)
    }

    @Test
    fun `update reports a missing required field instead of throwing`() = runTest {
        assertEquals(dueDateRequired, service.update("1", ItemForm()))
        assertEquals(0, repository.updateCallCount)
    }

    @Test
    fun `a complete form is saved`() = runTest {
        assertEquals(Result.Success(Item("1", "2026-02-02")), service.update("1", ItemForm("2026-02-02")))
    }
}
