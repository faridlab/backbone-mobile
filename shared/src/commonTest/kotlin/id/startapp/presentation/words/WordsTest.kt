package id.startapp.presentation.words

import id.startapp.core.error.toAppError
import id.startapp.domain.types.NetworkError
import id.startapp.infrastructure.repository.FakeKeyValueStorage
import id.startapp.presentation.util.sentence
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WordsTest {

    private val storage = FakeKeyValueStorage()

    private fun words(device: String = "en") = Words(storage, deviceLanguage = { device })

    private fun placeholders(text: String) = Regex("\\{\\w+\\}").findAll(text).map { it.value }.toSet()

    @Test
    fun `both languages have the same keys and placeholders`() {
        assertEquals(englishWords.keys, indonesianWords.keys)
        englishWords.forEach { (key, text) ->
            assertEquals(placeholders(text), placeholders(indonesianWords.getValue(key)), key)
        }
    }

    @Test
    fun `the device language is used when supported and English otherwise`() {
        assertEquals(Language.Indonesian, words("id").language())
        assertEquals(Language.Indonesian, words("in").language())
        assertEquals(Language.Indonesian, words("id-ID").language())
        assertEquals(Language.English, words("fr").language())
    }

    @Test
    fun `the saved choice wins over the device and survives a restart`() = runTest {
        words("en").choose(Language.Indonesian)

        val restarted = words("en")
        assertNull(restarted.choice.value)
        restarted.load()

        assertEquals(Language.Indonesian, restarted.choice.value)
        assertEquals(Language.Indonesian, restarted.language())
    }

    @Test
    fun `choosing nothing follows the device again`() = runTest {
        val words = words("id")
        words.choose(Language.English)
        words.choose(null)

        val restarted = words("id")
        restarted.load()

        assertNull(restarted.choice.value)
        assertEquals(Language.Indonesian, words.language())
    }

    @Test
    fun `an unknown saved language is ignored`() = runTest {
        storage.putString("language", "xx")
        val words = words("id")

        words.load()

        assertEquals(Language.Indonesian, words.language())
    }

    @Test
    fun `a product adds words and overrides them per language`() {
        val words = words()
        words.add(Language.English, mapOf("home.title" to "Start", "shop.title" to "Shop"))

        val english = words.translator(Language.English)
        val indonesian = words.translator(Language.Indonesian)

        assertEquals("Start", english("home.title"))
        assertEquals("Beranda", indonesian("home.title"))
        // A word with no Indonesian text shows in English.
        assertEquals("Shop", indonesian("shop.title"))
    }

    @Test
    fun `a missing key shows itself`() {
        assertEquals("no.such.key", Words.english("no.such.key"))
        assertEquals("Server said {x}", Words.english("Server said {x}"))
        assertEquals("things", Words.english("things", count = 2))
    }

    @Test
    fun `placeholders and counts are filled in`() {
        val english = Words.english

        assertEquals("Something went wrong on our end (503).", english("error.server", mapOf("status" to 503)))
        assertEquals("1 minute", english("duration.minutes", count = 1))
        assertEquals("2 minutes", english("duration.minutes", count = 2))
        assertEquals(
            "Too many attempts. Try again in 1 hour.",
            english(Phrase("login.throttled", mapOf("duration" to durationPhrase(3_600)))),
        )
        assertEquals(Phrase("duration.seconds", count = 59), durationPhrase(59))
    }

    @Test
    fun `error sentences read in English as the error classes word them`() {
        listOf(
            NetworkError.ConnectivityError(),
            NetworkError.TimeoutError(),
            NetworkError.Unauthorized(),
            NetworkError.Forbidden(),
            NetworkError.NotFound("x"),
            NetworkError.ServerError(502),
            NetworkError.UnknownError(),
        ).forEach { error ->
            assertEquals(error.toAppError().displayMessage, Words.english(error.sentence()))
        }
        assertEquals(
            NetworkError.TooManyRequests(1).message,
            Words.english(NetworkError.TooManyRequests(1).sentence()),
        )
    }
}
