package id.startapp.presentation.words

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.intl.Locale
import id.startapp.infrastructure.storage.KeyValueStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val STORAGE_KEY = "language"

/** A language the app has words for. */
enum class Language(val code: String) {
    English("en"),
    Indonesian("id"),
    ;

    companion object {
        /** The language of a tag such as `id-ID`, or null when there are no words for it. */
        fun of(tag: String?): Language? {
            val language = tag?.substringBefore('-')?.substringBefore('_')?.lowercase()
            // Android releases before 14 can still report the old code for Indonesian.
            val code = if (language == "in") Indonesian.code else language
            return entries.firstOrNull { it.code == code }
        }
    }
}

/**
 * A text to show, kept as what to look up so that it follows a change of language.
 *
 * @property key a key of the words table; text that is no key, such as a server's message, shows as it is
 * @property args values for the `{name}` placeholders; a [Phrase] value is looked up itself
 * @property count picks the `.one` or `.other` form of [key] and fills `{count}`
 */
data class Phrase(val key: String, val args: Map<String, Any> = emptyMap(), val count: Long? = null)

/** Looks words up in one language. */
class Translator internal constructor(
    private val words: Map<String, String>,
    private val fallback: Map<String, String>,
) {
    /** The text of [key]; English when this language lacks it, and [key] itself when both do. */
    operator fun invoke(key: String, args: Map<String, Any> = emptyMap(), count: Long? = null): String {
        val entry = when (count) {
            null -> key
            1L -> "$key.one"
            else -> "$key.other"
        }
        val text = words[entry] ?: fallback[entry] ?: return key
        val values = if (count == null) args else args + ("count" to count)
        return values.entries.fold(text) { filled, (name, value) ->
            filled.replace("{$name}", if (value is Phrase) invoke(value) else value.toString())
        }
    }

    operator fun invoke(phrase: Phrase): String = invoke(phrase.key, phrase.args, phrase.count)
}

/**
 * The app's words: the built-in ones, what a product [add]s, and the language they show in.
 *
 * The language is the saved choice, else the device's when there are words for it, else English.
 */
class Words(
    private val storage: KeyValueStorage,
    private val deviceLanguage: () -> String = { Locale.current.language },
) {
    private val added = mutableMapOf<Language, Map<String, String>>()
    private val chosen = MutableStateFlow<Language?>(null)

    /** The language the person picked; null follows the device. */
    val choice: StateFlow<Language?> = chosen.asStateFlow()

    /** The language to show for [choice]. */
    fun language(choice: Language? = this.choice.value): Language =
        choice ?: Language.of(deviceLanguage()) ?: Language.English

    /** Reads the saved choice. */
    suspend fun load() {
        val saved = Language.of(storage.getString(STORAGE_KEY))
        // A choice made while reading is newer.
        chosen.compareAndSet(null, saved)
    }

    /** Saves [language] and shows it at once; null follows the device again. */
    suspend fun choose(language: Language?) {
        chosen.value = language
        storage.putString(STORAGE_KEY, language?.code)
    }

    /** Adds words, or replaces built-in ones. Call at startup, before the first screen is shown. */
    fun add(language: Language, words: Map<String, String>) {
        added[language] = added[language].orEmpty() + words
    }

    fun translator(language: Language = language()): Translator {
        val fallback = table(Language.English)
        return Translator(if (language == Language.English) fallback else table(language), fallback)
    }

    private fun table(language: Language): Map<String, String> {
        val builtIn = when (language) {
            Language.English -> englishWords
            Language.Indonesian -> indonesianWords
        }
        return builtIn + added[language].orEmpty()
    }

    companion object {
        /** The built-in English words, for a composable that is shown outside the app's root. */
        val english = Translator(englishWords, englishWords)
    }
}

/** The words of the current language, provided by the app's root. */
val LocalWords = staticCompositionLocalOf { Words.english }

private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L

/** A wait in the largest whole unit it fills: seconds, minutes or hours. */
fun durationPhrase(seconds: Long): Phrase = when {
    seconds < SECONDS_PER_MINUTE -> Phrase("duration.seconds", count = seconds)
    seconds < SECONDS_PER_HOUR -> Phrase("duration.minutes", count = seconds / SECONDS_PER_MINUTE)
    else -> Phrase("duration.hours", count = seconds / SECONDS_PER_HOUR)
}
