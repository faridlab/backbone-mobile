package id.startapp.presentation.screens.account

import id.startapp.domain.auth.entity.SecondFactor
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.presentation.words.Phrase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers

class TwoFactorViewModelTest {

    private val settings = FakeTwoFactorSettings()

    private fun viewModel() = TwoFactorViewModel(settings, Dispatchers.Unconfined)

    private fun TwoFactorViewModel.send(code: String) {
        onIntent(TwoFactorIntent.CodeChanged(code))
        onIntent(TwoFactorIntent.Submit)
    }

    private val TwoFactorViewModel.step get() = currentState.step

    @Test
    fun `turning on shows the secret and then the backup codes once`() {
        val vm = viewModel()
        assertEquals(TwoFactorStep.Off, vm.step)

        vm.onIntent(TwoFactorIntent.TurnOn)
        assertEquals(TwoFactorStep.Setup(FakeTwoFactorSettings.SETUP), vm.step)

        vm.send("123456")
        assertEquals(TwoFactorStep.BackupCodes(FakeTwoFactorSettings.CODES), vm.step)
        assertEquals("", vm.currentState.code)

        vm.onIntent(TwoFactorIntent.Done)
        assertEquals(TwoFactorStep.On(10), vm.step)
    }

    @Test
    fun `a code that is not six digits is not sent`() {
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.TurnOn)

        vm.send("12ab")

        assertEquals("12", vm.currentState.code)
        assertEquals("error.code_six_digits", vm.currentState.codeError)
        assertEquals(listOf("start"), settings.calls)
    }

    @Test
    fun `a refused code is said on the field and the step stays`() {
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.TurnOn)
        settings.refusal = NetworkError.ValidationError(mapOf("general" to "the code is not valid"))

        vm.send("123456")

        assertEquals(TwoFactorStep.Setup(FakeTwoFactorSettings.SETUP), vm.step)
        assertEquals("two_factor.code_refused", vm.currentState.codeError)
    }

    @Test
    fun `turning off asks for a code or a backup code`() {
        settings.enrolled = true
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.AskTurnOff)
        vm.onIntent(TwoFactorIntent.ToggleBackupCode)

        vm.send("a1b2-c3d4")

        assertEquals(SecondFactor.BackupCode("a1b2-c3d4"), settings.turnedOffWith)
        assertEquals(TwoFactorStep.Off, vm.step)
    }

    @Test
    fun `new backup codes are shown after a current code`() {
        settings.enrolled = true
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.AskNewCodes)

        vm.send("123456")

        assertEquals(TwoFactorStep.BackupCodes(FakeTwoFactorSettings.CODES), vm.step)
    }

    @Test
    fun `cancelling drops the secret`() {
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.TurnOn)

        vm.onIntent(TwoFactorIntent.Cancel)

        assertEquals(TwoFactorStep.Off, vm.step)
    }

    @Test
    fun `a state that changed elsewhere is read again`() {
        val vm = viewModel()
        settings.enrolled = true
        settings.refusal = NetworkError.ConflictError()

        vm.onIntent(TwoFactorIntent.TurnOn)

        assertEquals(TwoFactorStep.On(10), vm.step)
        assertEquals(Phrase("two_factor.changed"), vm.currentState.message)
    }

    @Test
    fun `a status that cannot be read can be asked for again`() {
        settings.statusFailure = NetworkError.ConnectivityError()
        val vm = viewModel()
        assertEquals(TwoFactorStep.Unknown, vm.step)

        settings.statusFailure = null
        vm.onIntent(TwoFactorIntent.Reload)

        assertEquals(TwoFactorStep.Off, vm.step)
        assertNull(vm.currentState.message)
    }

    @Test
    fun `the state does not print the secret or a code`() {
        val vm = viewModel()
        vm.onIntent(TwoFactorIntent.TurnOn)
        assertFalse(FakeTwoFactorSettings.SETUP.secret in vm.currentState.toString())

        vm.send("123456")

        assertFalse(FakeTwoFactorSettings.CODES.first() in vm.currentState.toString())
    }
}
