package id.startapp.presentation.util

import id.startapp.core.error.toAppError
import id.startapp.domain.types.NetworkError

/**
 * Shared extension to extract a user-friendly message from NetworkError.
 *
 * Prioritises structured validation messages, then falls back to the
 * generic error message.
 */
fun NetworkError.userMessage(): String = when (this) {
    is NetworkError.ValidationError -> {
        errors["message"] ?: errors["general"] ?: firstFieldError ?: message
    }
    else -> message ?: "Terjadi kesalahan"
}

/** The text to show a person for this error. */
fun NetworkError.sentence(): String = when (this) {
    is NetworkError.ValidationError, is NetworkError.TooManyRequests -> userMessage()
    is NetworkError.ConflictError -> "This record was changed or already exists."
    else -> toAppError().displayMessage
}
