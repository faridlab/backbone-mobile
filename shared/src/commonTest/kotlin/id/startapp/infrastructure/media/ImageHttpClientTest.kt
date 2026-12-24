package id.startapp.infrastructure.media

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNull

class ImageHttpClientTest {

    @Test
    fun `a picture request carries no credential`() = runTest {
        val engine = MockEngine { respond("") }

        imageHttpClient(engine).get("https://example.com/picture.png")

        val headers = engine.requestHistory.single().headers
        assertNull(headers[HttpHeaders.Authorization])
        assertNull(headers[HttpHeaders.Cookie])
    }
}
