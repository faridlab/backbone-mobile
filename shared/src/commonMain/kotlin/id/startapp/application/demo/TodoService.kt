package id.startapp.application.demo

import id.startapp.core.mapper.BaseEntityMapper
import id.startapp.core.service.BaseCrudService
import id.startapp.core.usecase.CrudUseCases
import id.startapp.core.validator.BaseEntityValidator
import id.startapp.core.validator.ValidationResult
import id.startapp.core.validator.applyRules
import id.startapp.core.validator.maxLength
import id.startapp.core.validator.requiredString
import id.startapp.domain.demo.entity.Todo
import id.startapp.domain.demo.entity.TodoPriority
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private const val TITLE_MAX_LENGTH = 120
private const val MILLIS_PER_DAY = 86_400_000L

data class TodoFormData(
    val title: String = "",
    val description: String? = null,
    val priority: TodoPriority = TodoPriority.LOW,
    val isCompleted: Boolean = false,
    val dueDate: LocalDate? = null,
)

/** A due date is a calendar day, kept as the start of that day in UTC. */
fun Todo.toFormData(): TodoFormData = TodoFormData(
    title = title,
    description = description,
    priority = TodoPriority.fromInt(priority),
    isCompleted = isCompleted,
    dueDate = dueDate?.toLocalDateTime(TimeZone.UTC)?.date,
)

private object TodoMapper : BaseEntityMapper<Todo, Todo, TodoFormData> {
    override fun toDto(entity: Todo) = entity

    override fun toDomain(dto: Todo) = dto

    // The repository assigns the id, and keeps the creation time of an existing record.
    override fun toEntity(formData: TodoFormData) = Todo(
        id = "",
        title = formData.title.trim(),
        description = formData.description,
        isCompleted = formData.isCompleted,
        priority = formData.priority.value,
        dueDate = formData.dueDate?.let { Instant.fromEpochMilliseconds(it.toEpochDays() * MILLIS_PER_DAY) },
        createdAt = Clock.System.now(),
    )
}

private object TodoValidator : BaseEntityValidator<TodoFormData>() {
    override fun validate(formData: TodoFormData): ValidationResult {
        val errors = buildErrors(
            "title" to applyRules(formData.title, requiredString("Title"), maxLength("Title", TITLE_MAX_LENGTH)),
        )
        return if (errors.isEmpty()) ValidationResult.Valid else ValidationResult.invalid(errors)
    }
}

class TodoService(useCases: CrudUseCases<Todo>) :
    BaseCrudService<Todo, Todo, TodoFormData>(useCases, TodoMapper, TodoValidator)
