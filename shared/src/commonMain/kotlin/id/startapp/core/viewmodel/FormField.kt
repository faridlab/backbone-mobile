package id.startapp.core.viewmodel

import kotlinx.datetime.LocalDate

/** How a form field is edited. */
sealed interface FieldKind {
    data class Text(val multiline: Boolean = false) : FieldKind
    data class Number(val decimal: Boolean = false) : FieldKind
    data object Switch : FieldKind
    data class Choice(val options: List<ChoiceOption>) : FieldKind
    data object Date : FieldKind
}

/** [label] is a key of the words table, or the text itself; so is [FormField.label]. */
data class ChoiceOption(val value: String, val label: String)

/**
 * One input of a form over [F].
 *
 * The form keeps every input as text, so that unsaved input can be stored as it was typed. [read]
 * gives the text for a form value. [write] puts a text back, or returns null when the text cannot
 * be read as the field's type. Build fields with [textField], [intField] and the others below.
 *
 * [key] names the field as validation errors name it, so that they land on it.
 */
class FormField<F>(
    val key: String,
    val label: String,
    val kind: FieldKind,
    val required: Boolean,
    val read: (F) -> String,
    val write: (F, String) -> F?,
)

fun <F> textField(
    key: String,
    label: String,
    get: (F) -> String?,
    set: (F, String?) -> F,
    required: Boolean = false,
    multiline: Boolean = false,
): FormField<F> = FormField(
    key, label, FieldKind.Text(multiline), required,
    read = { get(it).orEmpty() },
    write = { form, text -> set(form, text.ifBlank { null }) },
)

fun <F> intField(
    key: String,
    label: String,
    get: (F) -> Int?,
    set: (F, Int?) -> F,
    required: Boolean = false,
): FormField<F> = parsedField(key, label, FieldKind.Number(), required, get, set) { it.toIntOrNull() }

fun <F> longField(
    key: String,
    label: String,
    get: (F) -> Long?,
    set: (F, Long?) -> F,
    required: Boolean = false,
): FormField<F> = parsedField(key, label, FieldKind.Number(), required, get, set) { it.toLongOrNull() }

fun <F> decimalField(
    key: String,
    label: String,
    get: (F) -> Double?,
    set: (F, Double?) -> F,
    required: Boolean = false,
): FormField<F> = parsedField(key, label, FieldKind.Number(decimal = true), required, get, set) {
    it.toDoubleOrNull()
}

fun <F> switchField(
    key: String,
    label: String,
    get: (F) -> Boolean,
    set: (F, Boolean) -> F,
): FormField<F> = FormField(
    key, label, FieldKind.Switch, required = false,
    read = { get(it).toString() },
    write = { form, text -> set(form, text.toBoolean()) },
)

/** A pick from [options]. An option is told apart by its `toString()`, as generated enums are. */
fun <F, T : Any> choiceField(
    key: String,
    label: String,
    options: List<T>,
    get: (F) -> T?,
    set: (F, T?) -> F,
    required: Boolean = false,
    optionLabel: (T) -> String = { it.toString() },
): FormField<F> = parsedField(
    key, label, FieldKind.Choice(options.map { ChoiceOption(it.toString(), optionLabel(it)) }), required, get, set,
) { text -> options.firstOrNull { it.toString() == text } }

fun <F> dateField(
    key: String,
    label: String,
    get: (F) -> LocalDate?,
    set: (F, LocalDate?) -> F,
    required: Boolean = false,
): FormField<F> = parsedField(key, label, FieldKind.Date, required, get, set, ::parseDate)

/** The date written as `2026-01-31`, or null. */
fun parseDate(text: String): LocalDate? = try {
    LocalDate.parse(text)
} catch (_: IllegalArgumentException) {
    null
}

private fun <F, T : Any> parsedField(
    key: String,
    label: String,
    kind: FieldKind,
    required: Boolean,
    get: (F) -> T?,
    set: (F, T?) -> F,
    parse: (String) -> T?,
): FormField<F> = FormField(
    key, label, kind, required,
    read = { get(it)?.toString().orEmpty() },
    write = { form, text ->
        if (text.isBlank()) set(form, null) else parse(text.trim())?.let { set(form, it) }
    },
)
