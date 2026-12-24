package id.startapp.presentation.resource

import id.startapp.application.demo.TodoFormData
import id.startapp.application.demo.TodoService
import id.startapp.application.demo.toFormData
import id.startapp.core.viewmodel.ResourceForm
import id.startapp.core.viewmodel.choiceField
import id.startapp.core.viewmodel.dateField
import id.startapp.core.viewmodel.switchField
import id.startapp.core.viewmodel.textField
import id.startapp.domain.demo.entity.Todo
import id.startapp.domain.demo.entity.TodoPriority

/** The sample resource: the demo todos. Copy its shape to register a resource of your own. */
fun todoResource(service: TodoService): Resource<Todo, TodoFormData> = Resource(
    name = "todo",
    title = "todo.title",
    service = service,
    id = { it.id },
    line = { ListLine(it.title, it.description, if (it.isCompleted) "todo.status.done" else "todo.status.open") },
    rows = { todo ->
        listOf(
            DetailRow("todo.field.title", todo.title),
            DetailRow("todo.field.description", todo.description ?: "-"),
            DetailRow("todo.field.priority", priorityKey(TodoPriority.fromInt(todo.priority)), isWord = true),
            DetailRow("todo.field.completed", if (todo.isCompleted) "common.yes" else "common.no", isWord = true),
            DetailRow("todo.field.due_date", todo.toFormData().dueDate?.toString() ?: "-"),
        )
    },
    form = ResourceForm(todoFields, blank = { TodoFormData() }, of = Todo::toFormData),
    searchFilter = "title[contain]",
)

private fun priorityKey(priority: TodoPriority) = "todo.priority.${priority.name.lowercase()}"

private val todoFields = listOf(
    textField<TodoFormData>(
        "title", "todo.field.title", { it.title }, { f, v -> f.copy(title = v.orEmpty()) }, required = true,
    ),
    textField(
        "description", "todo.field.description", { it.description }, { f, v -> f.copy(description = v) },
        multiline = true,
    ),
    choiceField(
        "priority",
        "todo.field.priority",
        TodoPriority.entries,
        { it.priority },
        { f, v -> f.copy(priority = v ?: TodoPriority.LOW) },
        required = true,
        optionLabel = ::priorityKey,
    ),
    switchField("isCompleted", "todo.field.completed", { it.isCompleted }, { f, v -> f.copy(isCompleted = v) }),
    dateField("dueDate", "todo.field.due_date", { it.dueDate }, { f, v -> f.copy(dueDate = v) }),
)
