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
    title = "Todos",
    service = service,
    id = { it.id },
    line = { ListLine(it.title, it.description, if (it.isCompleted) "Done" else "Open") },
    rows = { todo ->
        listOf(
            DetailRow("Title", todo.title),
            DetailRow("Description", todo.description ?: "-"),
            DetailRow("Priority", todo.priorityLabel),
            DetailRow("Completed", if (todo.isCompleted) "Yes" else "No"),
            DetailRow("Due date", todo.toFormData().dueDate?.toString() ?: "-"),
        )
    },
    form = ResourceForm(todoFields, blank = { TodoFormData() }, of = Todo::toFormData),
    searchFilter = "title[contain]",
)

private val todoFields = listOf(
    textField<TodoFormData>("title", "Title", { it.title }, { f, v -> f.copy(title = v.orEmpty()) }, required = true),
    textField("description", "Description", { it.description }, { f, v -> f.copy(description = v) }, multiline = true),
    choiceField(
        "priority",
        "Priority",
        TodoPriority.entries,
        { it.priority },
        { f, v -> f.copy(priority = v ?: TodoPriority.LOW) },
        required = true,
        optionLabel = { priority -> priority.name.lowercase().replaceFirstChar { it.uppercase() } },
    ),
    switchField("isCompleted", "Completed", { it.isCompleted }, { f, v -> f.copy(isCompleted = v) }),
    dateField("dueDate", "Due date", { it.dueDate }, { f, v -> f.copy(dueDate = v) }),
)
