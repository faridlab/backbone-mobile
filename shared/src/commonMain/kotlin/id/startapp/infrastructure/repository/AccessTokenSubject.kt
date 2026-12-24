package id.startapp.infrastructure.repository

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val tokenBase64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

/**
 * The user id (`sub` claim) inside a JWT access token, or null when the token does not say.
 *
 * The signature is not checked: the token comes straight from the sign-in answer, and the id is
 * only used to tell whether the data on this device belongs to the same user.
 */
internal fun accessTokenSubject(accessToken: String): String? {
    val payload = accessToken.split(".").takeIf { it.size == JWT_PARTS }?.get(1) ?: return null
    // Both decoders report bad input as IllegalArgumentException.
    val claims = runCatching {
        Json.parseToJsonElement(tokenBase64.decode(payload).decodeToString())
    }.getOrNull() as? JsonObject
    val subject = claims?.get("sub") as? JsonPrimitive
    return subject?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}

private const val JWT_PARTS = 3
