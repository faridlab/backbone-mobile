package id.startapp.presentation.appearance

import id.startapp.infrastructure.storage.KeyValueStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val STORAGE_KEY = "appearance"

/** Which colours the app shows in. */
enum class ThemeMode(val code: String) {
    /** As the device is set. */
    System("system"),
    Light("light"),
    Dark("dark"),
    ;

    fun isDark(deviceDark: Boolean): Boolean = when (this) {
        System -> deviceDark
        Light -> false
        Dark -> true
    }
}

/** The person's choice of colours, saved on the device. */
class Appearance(private val storage: KeyValueStorage) {
    private val chosen = MutableStateFlow<ThemeMode?>(null)

    /** Null until the saved choice has been read; nothing should be drawn before that. */
    val choice: StateFlow<ThemeMode?> = chosen.asStateFlow()

    /** Reads the saved choice. */
    suspend fun load() {
        val code = storage.getString(STORAGE_KEY)
        // A choice made while reading is newer.
        chosen.compareAndSet(null, ThemeMode.entries.firstOrNull { it.code == code } ?: ThemeMode.System)
    }

    /** Saves [mode] and shows it at once. */
    suspend fun choose(mode: ThemeMode) {
        chosen.value = mode
        storage.putString(STORAGE_KEY, mode.code)
    }
}
