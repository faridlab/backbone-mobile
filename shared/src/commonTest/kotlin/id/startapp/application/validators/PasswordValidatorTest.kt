package id.startapp.application.validators

import id.startapp.application.validators.PasswordValidator.PasswordError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Holds [PasswordValidator] to the rules the backend refuses a new password by. */
class PasswordValidatorTest {

    private fun errors(password: String): List<PasswordError> =
        when (val result = PasswordValidator.validate(password)) {
            PasswordValidator.ValidationResult.Valid -> emptyList()
            is PasswordValidator.ValidationResult.Invalid -> result.errors
        }

    @Test
    fun `eight characters with a letter and a digit are enough`() {
        assertTrue(PasswordValidator.isValid("abcdefg1"))
        assertTrue(PasswordValidator.isValid("ABCDEFG1"))
    }

    @Test
    fun `a long password is not refused`() {
        assertTrue(PasswordValidator.isValid("a1".repeat(200)))
    }

    @Test
    fun `each missing rule is named`() {
        assertEquals(listOf(PasswordError.TOO_SHORT), errors("abcdef1"))
        assertEquals(listOf(PasswordError.NO_LETTER), errors("12345678"))
        assertEquals(listOf(PasswordError.NO_DIGIT), errors("abcdefgh"))
        assertEquals(listOf(PasswordError.TOO_SHORT, PasswordError.NO_LETTER, PasswordError.NO_DIGIT), errors(""))
    }

    @Test
    fun `length is counted in bytes as the backend counts it`() {
        // Six characters that take eight bytes.
        assertTrue(PasswordValidator.isValid("ééabc1"))
    }

    @Test
    fun `only ASCII digits count as a number`() {
        assertEquals(listOf(PasswordError.NO_DIGIT), errors("abcdefg١"))
    }

    @Test
    fun `masking hides the password`() {
        assertEquals("********", PasswordValidator.maskPassword("a-long-password"))
        assertEquals("null", PasswordValidator.maskPassword(null))
    }
}
