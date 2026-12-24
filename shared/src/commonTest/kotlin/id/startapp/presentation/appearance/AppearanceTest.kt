package id.startapp.presentation.appearance

import id.startapp.infrastructure.repository.FakeKeyValueStorage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppearanceTest {

    private val storage = FakeKeyValueStorage()

    private suspend fun restarted() = Appearance(storage).apply { load() }.choice.value

    @Test
    fun `nothing is known until the saved choice is read`() = runTest {
        val appearance = Appearance(storage)
        assertNull(appearance.choice.value)

        appearance.load()

        assertEquals(ThemeMode.System, appearance.choice.value)
    }

    @Test
    fun `a choice applies at once and survives a restart`() = runTest {
        val appearance = Appearance(storage)

        appearance.choose(ThemeMode.Dark)

        assertEquals(ThemeMode.Dark, appearance.choice.value)
        assertEquals(ThemeMode.Dark, restarted())
    }

    @Test
    fun `following the device again is restored too`() = runTest {
        val appearance = Appearance(storage)
        appearance.choose(ThemeMode.Light)
        appearance.choose(ThemeMode.System)

        assertEquals(ThemeMode.System, restarted())
    }

    @Test
    fun `a choice made while reading is kept`() = runTest {
        storage.putString("appearance", "light")
        val appearance = Appearance(storage)
        appearance.choose(ThemeMode.Dark)

        appearance.load()

        assertEquals(ThemeMode.Dark, appearance.choice.value)
    }

    @Test
    fun `an unknown saved value follows the device`() = runTest {
        storage.putString("appearance", "purple")

        assertEquals(ThemeMode.System, restarted())
    }

    @Test
    fun `the device decides only when the person has not`() {
        assertEquals(true, ThemeMode.System.isDark(deviceDark = true))
        assertEquals(false, ThemeMode.System.isDark(deviceDark = false))
        assertEquals(false, ThemeMode.Light.isDark(deviceDark = true))
        assertEquals(true, ThemeMode.Dark.isDark(deviceDark = false))
    }
}
