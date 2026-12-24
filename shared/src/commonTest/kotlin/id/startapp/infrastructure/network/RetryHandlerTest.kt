package id.startapp.infrastructure.network

import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.ConnectivityException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.test.assertFailsWith

/**
 * Unit tests for retry mechanism.
 */
class RetryHandlerTest {

    @Test
    fun `retryWithBackoff returns success on first attempt`() = runTest {
        var attempts = 0
        val result = retryWithBackoff {
            attempts++
            "success"
        }

        assertTrue(result is RetryResult.Success)
        assertEquals("success", (result as RetryResult.Success).value)
        assertEquals(1, result.attempts)
        assertEquals(1, attempts)
    }

    @Test
    fun `retryWithBackoff retries on retryable error`() = runTest {
        var attempts = 0
        val result = retryWithBackoff(
            config = RetryConfig(maxAttempts = 3, initialDelay = 10.milliseconds)
        ) {
            attempts++
            if (attempts < 2) {
                throw IOException("Temporary failure")
            }
            "success"
        }

        assertTrue(result is RetryResult.Success)
        assertEquals(2, (result as RetryResult.Success).attempts)
        assertEquals(2, attempts)
    }

    @Test
    fun `retryWithBackoff fails after max attempts`() = runTest {
        var attempts = 0
        val result = retryWithBackoff(
            config = RetryConfig(maxAttempts = 3, initialDelay = 10.milliseconds)
        ) {
            attempts++
            throw IOException("Persistent failure")
        }

        assertTrue(result is RetryResult.Failure)
        assertEquals(3, (result as RetryResult.Failure).attempts)
        assertEquals(3, attempts)
    }

    @Test
    fun `retryWithBackoff propagates cancellation`() = runTest {
        var attempts = 0
        // Cancellation must propagate, not be caught or retried
        assertFailsWith<CancellationException> {
            retryWithBackoff(config = RetryConfig(maxAttempts = 3)) {
                attempts++
                throw CancellationException("Cancelled")
            }
        }

        assertEquals(1, attempts)
    }

    @Test
    fun `retryWithBackoff stops at a non-retryable error and reports the attempts made`() = runTest {
        var attempts = 0
        val result = retryWithBackoff(config = RetryConfig(maxAttempts = 3)) {
            attempts++
            throw IllegalStateException("Not retryable")
        }

        assertEquals(1, attempts)
        assertEquals(1, (result as RetryResult.Failure).attempts)
    }

    @Test
    fun `calculateBackoff returns zero for first attempt`() {
        val config = RetryConfig.default()
        val delay = calculateBackoff(0, config)
        assertTrue(delay == Duration.ZERO)
    }

    @Test
    fun `calculateBackoff increases exponentially`() {
        val config = RetryConfig(
            maxAttempts = 5,
            initialDelay = 100.milliseconds,
            backoffMultiplier = 2.0
        )

        // The base doubles each time; jitter moves it by at most 25% either way
        listOf(100.milliseconds, 200.milliseconds, 400.milliseconds).forEachIndexed { index, base ->
            assertTrue(calculateBackoff(index + 1, config) in base * 0.75..base * 1.25)
        }
    }

    @Test
    fun `calculateBackoff respects max delay`() {
        val config = RetryConfig(
            maxAttempts = 10,
            initialDelay = 1.seconds,
            maxDelay = 2.seconds,
            backoffMultiplier = 10.0 // Very aggressive multiplier
        )

        // Jitter is random, so sample enough delays to catch one above the cap
        repeat(100) {
            assertTrue(calculateBackoff(5, config) <= config.maxDelay)
        }
    }

    @Test
    fun `IOException is retryable`() {
        val error = IOException("Connection failed")
        assertTrue(error.isRetryable())
    }

    @Test
    fun `ConnectivityException is not retryable`() {
        val error = ConnectivityException()
        assertFalse(error.isRetryable())
    }

    @Test
    fun `NetworkError ConnectivityError is retryable`() {
        val error = NetworkError.ConnectivityError()
        assertTrue(error.isRetryable())
    }

    @Test
    fun `NetworkError ServerError 500 is retryable`() {
        val error = NetworkError.ServerError(500)
        assertTrue(error.isRetryable())
    }

    @Test
    fun `NetworkError ServerError 400 is not retryable`() {
        val error = NetworkError.ServerError(400)
        assertFalse(error.isRetryable())
    }

    @Test
    fun `NetworkError ValidationError is not retryable`() {
        val error = NetworkError.ValidationError(mapOf("field" to "error"))
        assertFalse(error.isRetryable())
    }

    @Test
    fun `retryWithBackoffResult returns Result Success`() = runTest {
        val result = retryWithBackoffResult { "success" }
        assertTrue(result is id.startapp.domain.types.Result.Success)
    }

    @Test
    fun `retryWithBackoffResult returns Result Error after exhaustion`() = runTest {
        val result = retryWithBackoffResult(
            config = RetryConfig(maxAttempts = 2, initialDelay = 10.milliseconds)
        ) {
            throw IOException("Failed")
        }
        assertTrue(result is id.startapp.domain.types.Result.Error)
    }
}
