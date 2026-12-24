package id.startapp.presentation.util

import id.startapp.core.error.AppError
import id.startapp.core.error.toAppError
import id.startapp.domain.types.NetworkError
import id.startapp.presentation.words.Phrase

/** What the client words a refusal with when the server sends no sentence. */
private val defaultThrottleMessage = NetworkError.TooManyRequests(retryAfterSeconds = 0).message

/** The text to show a person for this error. A server's own message stays as it was sent. */
fun NetworkError.sentence(): Phrase = when (this) {
    is NetworkError.ValidationError ->
        Phrase(errors["message"] ?: errors["general"] ?: firstFieldError ?: "error.validation_failed")
    is NetworkError.TooManyRequests ->
        Phrase(if (message == defaultThrottleMessage) "error.too_many_requests" else message)
    is NetworkError.ConflictError -> Phrase("error.conflict")
    else -> kindSentence()
}

/** The sentence for this kind of error, whatever the server said about it. */
fun NetworkError.kindSentence(): Phrase = when (val error = toAppError()) {
    is AppError.Connectivity -> Phrase("error.connectivity")
    is AppError.Timeout -> Phrase("error.timeout")
    is AppError.Unauthorized -> Phrase("error.unauthorized")
    is AppError.Forbidden -> Phrase("error.forbidden")
    is AppError.NotFound -> Phrase("error.not_found")
    is AppError.Server -> Phrase("error.server", mapOf("status" to (error.cause as NetworkError.ServerError).statusCode))
    is AppError.Validation -> Phrase((error.cause as NetworkError.ValidationError).firstFieldError ?: "error.validation")
    is AppError.Unknown -> Phrase("error.unknown")
}
