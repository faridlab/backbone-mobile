package id.startapp.presentation.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import id.startapp.infrastructure.media.RemoteImageCache
import id.startapp.presentation.ui.components.media.RemoteImage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val TIMEOUT_MS = 10_000L

/** A single red pixel. */
private val PNG = Base64.decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
)

@OptIn(ExperimentalTestApi::class)
class RemoteImageTest {

    private val unavailable = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Image unavailable")
    private val available = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)

    private fun loader(engine: MockEngine) = RemoteImageCache.newLoader(PlatformContext.INSTANCE, engine)

    @AfterTest
    fun tearDown() = RemoteImageCache.clear()

    @Test
    fun `a picture is fetched without a credential and kept until the cache is cleared`() {
        RemoteImageCache.clear()
        val engine = MockEngine { respond(PNG, headers = headersOf(HttpHeaders.ContentType, "image/png")) }
        val address = "https://example.com/kept.png"

        repeat(2) {
            // A new loader each time, so that only the disk can answer without a request.
            runComposeUiTest {
                val loader = loader(engine)
                setContent { RemoteImage(address, "A picture", loader, Modifier.size(40.dp)) }
                waitUntil(timeoutMillis = TIMEOUT_MS) { loader.memoryCache?.keys?.isNotEmpty() == true }
                onNodeWithContentDescription("A picture").assert(available)
            }
        }

        val request = engine.requestHistory.single()
        assertNull(request.headers[HttpHeaders.Authorization])
        assertNull(request.headers[HttpHeaders.Cookie])

        RemoteImageCache.clear()
        runComposeUiTest {
            val loader = loader(engine)
            setContent { RemoteImage(address, "A picture", loader, Modifier.size(40.dp)) }
            waitUntil(timeoutMillis = TIMEOUT_MS) { loader.memoryCache?.keys?.isNotEmpty() == true }
        }
        assertEquals(2, engine.requestHistory.size)
    }

    @Test
    fun `a refused picture says that it is unavailable`() = runComposeUiTest {
        val loader = loader(MockEngine { respond("", HttpStatusCode.NotFound) })
        setContent { RemoteImage("https://example.com/gone.png", "A picture", loader, Modifier.size(40.dp)) }

        waitUntil(timeoutMillis = TIMEOUT_MS) {
            onNodeWithContentDescription("A picture").fetchSemanticsNode()
                .config.contains(SemanticsProperties.StateDescription)
        }
        onNodeWithContentDescription("A picture").assert(unavailable)
    }

    @Test
    fun `no address is unavailable and asks nothing`() = runComposeUiTest {
        val engine = MockEngine { respond("") }
        val loader = loader(engine)
        setContent { RemoteImage(" ", "A picture", loader, Modifier.size(40.dp)) }

        onNodeWithContentDescription("A picture").assert(unavailable)
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun `a colour filter recolours the picture`() = runComposeUiTest {
        val loader = loader(MockEngine { respond(PNG, headers = headersOf(HttpHeaders.ContentType, "image/png")) })
        var filter by mutableStateOf<ColorFilter?>(null)
        setContent {
            RemoteImage("https://example.com/red.png", "A picture", loader, Modifier.size(40.dp), colorFilter = filter)
        }
        waitUntil(timeoutMillis = TIMEOUT_MS) { loader.memoryCache?.keys?.isNotEmpty() == true }
        val picture = onNodeWithContentDescription("A picture")
        assertEquals(Color.Red, picture.captureToImage().toPixelMap().run { this[width / 2, height / 2] })

        filter = ColorFilter.tint(Color.Green)
        waitForIdle()

        assertEquals(Color.Green, picture.captureToImage().toPixelMap().run { this[width / 2, height / 2] })
    }
}
