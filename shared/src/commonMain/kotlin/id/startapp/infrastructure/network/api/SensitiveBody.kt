package id.startapp.infrastructure.network.api

import id.startapp.domain.types.NetworkError
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.serialization.ContentConvertException
import kotlinx.serialization.SerializationException

/**
 * Reads an answer that holds something private. A parse error quotes the answer it failed on, and
 * errors are sent on to crash reports, so it is replaced by one that says nothing.
 */
internal suspend inline fun <reified T> HttpResponse.readSensitive(): T = try {
    body<T>()
} catch (_: ContentConvertException) {
    throw NetworkError.UnknownError()
} catch (_: SerializationException) {
    throw NetworkError.UnknownError()
}
