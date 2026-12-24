package id.startapp.presentation.ui.components.input

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import id.startapp.application.validators.PasswordValidator
import id.startapp.application.validators.PasswordValidator.PasswordError
import id.startapp.presentation.words.LocalWords

@Composable
private fun PasswordRequirementItem(isMet: Boolean, text: String) {
    val color = if (isMet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val state = LocalWords.current(if (isMet) "auth.requirement_met" else "auth.requirement_missing")

    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(
            imageVector = if (isMet) Icons.Default.Check else Icons.Default.Close,
            contentDescription = null,
            tint = color,
            modifier = Modifier.width(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/**
 * The rules a new password has to meet, each marked as met or not by [password].
 */
@Composable
fun PasswordRequirements(
    password: String,
    modifier: Modifier = Modifier
) {
    val words = LocalWords.current
    val errors = (PasswordValidator.validate(password) as? PasswordValidator.ValidationResult.Invalid)
        ?.errors.orEmpty()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PasswordRequirementItem(
            isMet = PasswordError.TOO_SHORT !in errors,
            text = words("auth.requirement_length", mapOf("length" to PasswordValidator.MIN_LENGTH)),
        )
        PasswordRequirementItem(PasswordError.NO_LETTER !in errors, words("auth.requirement_letter"))
        PasswordRequirementItem(PasswordError.NO_DIGIT !in errors, words("auth.requirement_digit"))
    }
}
