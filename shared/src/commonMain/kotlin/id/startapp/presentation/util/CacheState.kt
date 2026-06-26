package id.startapp.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import id.startapp.domain.types.NetworkError
import id.startapp.domain.types.Result
import id.startapp.infrastructure.repository.CacheRead
import kotlinx.coroutines.flow.Flow

/**
 * Snapshot of an SWR Flow's current state — what to render right now.
 *
 * Produced by [collectAsCacheState] from a `Flow<CacheRead<T>>`. Designed to
 * be the simplest possible binding for list screens:
 *
 * ```kotlin
 * val state = remember(refreshTrigger, filter) {
 *     repo.observeAllFiltered(filter = filter)
 * }.collectAsCacheState()
 *
 * LinearProgressIndicator(
 *     modifier = Modifier.fillMaxWidth().alpha(if (state.isRevalidating) 1f else 0f)
 * )
 * LazyColumn { items(state.data?.data ?: emptyList(), key = { it.id }) { Row(it) } }
 * if (state.error != null && state.data == null) ErrorView(state.error)
 * ```
 *
 * @property data the latest data from the Flow (cached or merged); null until
 *   the first emission lands
 * @property isRevalidating true while the SWR Flow is asking the server for
 *   changes — drives the "checking for updates" indicator
 * @property error the error from the last fresh-fetch emission, if it failed;
 *   not set during the leading cached emission so the screen never shows a
 *   spurious error while cached data is on screen
 */
data class CacheState<T>(
    val data: T? = null,
    val isRevalidating: Boolean = false,
    val error: NetworkError? = null,
)

/**
 * Compose-side glue that subscribes to a `Flow<CacheRead<T>>` and exposes
 * a single [CacheState] you can read from your UI.
 *
 * Each migration to SWR boils down to:
 * 1. `val state = repo.observeAllFiltered(...).collectAsCacheState()`
 * 2. Read `state.data` for the list, `state.isRevalidating` for the shimmer,
 *    `state.error` for an error toast (only set after the first successful
 *    cached emission, never displayed *over* cached data).
 *
 * Errors during the leading cached emission are swallowed — the cache is
 * already on screen, and a transient network error mid-revalidation
 * shouldn't replace it with an error UI.
 */
@Composable
fun <T> Flow<CacheRead<T>>.collectAsCacheState(): CacheState<T> {
    var state by remember { mutableStateOf(CacheState<T>()) }

    LaunchedEffect(this) {
        collect { read ->
            state = when (val r = read.result) {
                is Result.Success -> state.copy(
                    data = r.data,
                    isRevalidating = read.isRevalidating,
                    error = null,
                )
                is Result.Error -> if (read.isRevalidating) {
                    // Leading cached emission shouldn't surface errors — cache
                    // is on screen; we'll find out from the fresh emission.
                    state.copy(isRevalidating = true)
                } else {
                    state.copy(
                        isRevalidating = false,
                        error = r.error,
                    )
                }
            }
        }
    }

    return state
}
