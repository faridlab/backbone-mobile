package id.startapp.presentation.resource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import id.startapp.core.viewmodel.ChoiceOption
import id.startapp.core.viewmodel.FieldKind
import id.startapp.core.viewmodel.FormField
import id.startapp.core.viewmodel.parseDate
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.input.AppTextField
import id.startapp.presentation.ui.components.input.DropdownField
import id.startapp.presentation.ui.components.input.textfields.DateTextField
import id.startapp.presentation.words.LocalWords

private const val MULTILINE_MIN_LINES = 3

@Composable
internal fun <F> FormInput(
    field: FormField<F>,
    value: String,
    error: String?,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    val label = LocalWords.current(field.label)
    val input = Input(if (field.required) "$label *" else label, value, error, enabled, onChange)
    when (val kind = field.kind) {
        is FieldKind.Text -> TextInput(input, KeyboardType.Text, kind.multiline)
        is FieldKind.Number -> TextInput(input, if (kind.decimal) KeyboardType.Decimal else KeyboardType.Number)
        FieldKind.Switch -> SwitchInput(input)
        is FieldKind.Choice -> ChoiceInput(input, kind.options, field.required)
        FieldKind.Date -> DateInput(input, field.required)
    }
}

/** What every kind of input shows and reports. */
private class Input(
    val label: String,
    val value: String,
    val error: String?,
    val enabled: Boolean,
    val onChange: (String) -> Unit,
)

@Composable
private fun TextInput(input: Input, keyboard: KeyboardType, multiline: Boolean = false) {
    AppTextField(
        value = input.value,
        onValueChange = input.onChange,
        label = input.label,
        error = input.error,
        enabled = input.enabled,
        singleLine = !multiline,
        minLines = if (multiline) MULTILINE_MIN_LINES else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
private fun SwitchInput(input: Input) {
    WithError(input.error) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(input.label)
            Switch(
                checked = input.value.toBoolean(),
                onCheckedChange = { input.onChange(it.toString()) },
                enabled = input.enabled,
            )
        }
    }
}

@Composable
private fun ChoiceInput(input: Input, options: List<ChoiceOption>, required: Boolean) {
    val words = LocalWords.current
    WithError(input.error) {
        DropdownField(
            label = input.label,
            selectedOption = options.firstOrNull { it.value == input.value },
            options = options,
            onOptionSelected = { input.onChange(it.value) },
            enabled = input.enabled,
            displayText = { words(it.label) },
        )
        ClearButton(input, required)
    }
}

@Composable
private fun DateInput(input: Input, required: Boolean) {
    WithError(input.error) {
        DateTextField(
            date = parseDate(input.value),
            onDateChange = { input.onChange(it?.toString().orEmpty()) },
            externalLabel = input.label,
            enabled = input.enabled,
            error = input.error,
        )
        ClearButton(input, required)
    }
}

// For the inputs that have no place of their own for an error.
@Composable
private fun WithError(error: String?, input: @Composable () -> Unit) {
    Column {
        input()
        error?.let { ErrorText(it) }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

// A picked value cannot be erased by typing, so an optional one gets a button.
@Composable
private fun ClearButton(input: Input, required: Boolean) {
    if (!required && input.value.isNotEmpty()) {
        TertiaryButton(text = LocalWords.current("common.clear"), onClick = { input.onChange("") }, enabled = input.enabled)
    }
}
