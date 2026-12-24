package id.startapp.presentation.screens.auth

import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.network.parseApiErrorBody
import id.startapp.presentation.util.kindSentence
import id.startapp.presentation.util.sentence
import id.startapp.presentation.words.Phrase
import id.startapp.presentation.words.durationPhrase

/** What a sign-in or account form shows above itself for a refusal that belongs to no field. */
internal fun NetworkError.formMessage(): Phrase = when {
    // The server's own reason, such as a registration that is switched off.
    this is NetworkError.Forbidden ->
        parseApiErrorBody(errorBody)?.sentence?.let { Phrase(it) } ?: kindSentence()
    this !is NetworkError.TooManyRequests -> kindSentence()
    // One second is what the error reader fills in when the server names no wait.
    retryAfterSeconds <= 1 -> sentence()
    else -> Phrase("login.throttled", mapOf("duration" to durationPhrase(retryAfterSeconds.toLong())))
}
