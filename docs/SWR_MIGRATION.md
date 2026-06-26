# Stale-While-Revalidate (SWR) Guide

> Goal: every list screen renders cached data **instantly** on open and refreshes
> from the server in the **background** — no spinner, no wholesale flicker.

This is the contract `OfflineFirstRepository<T>` implements. Use it for any
list-rendering screen instead of calling a full-page network fetch on every open.

## What the repository gives you

| Capability | Where |
|---|---|
| `observeAll(...)` → `Flow<CacheRead<T>>` (cached snapshot, then revalidated) | [`OfflineFirstRepository`](../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/OfflineFirstRepository.kt) |
| `getAll(...)` / `getById(...)` cache-first suspend reads | same |
| Delta sync via `fetchListSinceFromApi(...)` override (`updated_at[gte]`) | subclass opt-in |
| `invalidateLists()` / `invalidateOne(id)` after writes | same |
| `delete(id)` with cache-consistent invalidation | same (override `deleteFromApi`) |
| Compose helper `Flow<CacheRead<T>>.collectAsCacheState()` | [`presentation/util/CacheState.kt`](../shared/src/commonMain/kotlin/id/startapp/presentation/util/CacheState.kt) |

`CacheRead<T>` carries `result` + `isRevalidating`; `observeAll` emits the cached
snapshot first (`isRevalidating = true`), then the validated/merged result
(`isRevalidating = false`). Empty cache → only the second emission fires.

## The SWR contract (MUST)

1. **Render the cached snapshot instantly on screen open** — no spinner, no flicker.
2. **Revalidate in the background.** If the repo overrides `fetchListSinceFromApi`,
   ask the server only for items modified since `max(updated_at)` in the cache
   (cheap delta), merge, and re-emit only if something changed.
3. **NEVER call a full-page network fetch on every screen open.** That flashes a
   wholesale replacement and burns bandwidth. Full fetch happens only on empty cache.
4. **Call `invalidateLists()` after every successful create / update / delete**, or
   the new state stays hidden under the cache TTL until the next pull-to-refresh.
5. **Wrap the scrollable area in `PullToRefreshBox`** and wire refresh to a force-reload.

## Pattern A — Composable calling the repo directly

For a screen that loads its list in a `LaunchedEffect`, `collectAsCacheState()`
makes SWR nearly free.

**Before:**
```kotlin
var items by remember { mutableStateOf<List<Todo>>(emptyList()) }
var isLoading by remember { mutableStateOf(true) }
var error by remember { mutableStateOf<String?>(null) }

LaunchedEffect(refreshTrigger) {
    isLoading = true
    when (val r = repo.getAll()) {
        is Result.Success -> { items = r.data.data; isLoading = false }
        is Result.Error   -> { error = r.error.message; isLoading = false }
    }
}
```

**After:**
```kotlin
val state = remember(refreshTrigger /*, any filter keys */) {
    repo.observeAll()
}.collectAsCacheState()

val items = state.data?.data ?: emptyList()
val isLoading = state.data == null && state.error == null

// Near the top of the content tree — a thin "checking for updates" bar:
AnimatedVisibility(
    visible = state.isRevalidating && !isRefreshing,
    enter = fadeIn(), exit = fadeOut(),
) {
    LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().height(2.dp),
    )
}
```

The screen renders cached data immediately; the progress bar shows while the
server is asked for changes; the list refreshes seamlessly when newer data arrives.

## Pattern B — MVI ViewModel with a state machine

For a `BaseViewModel<State, Intent, Effect>` that collects the Flow internally and
pushes updates into its `State`.

**State** (one field added):
```kotlin
data class FooState(
    val isLoading: Boolean = false,
    val isRevalidating: Boolean = false,   // ← add this
    val items: List<Foo> = emptyList(),
    val error: String? = null,
) : UiState
```

**Load** (replace the `repo.getAll()` block):
```kotlin
private fun loadItems(refresh: Boolean) {
    launch {
        if (refresh) {
            // Initial / pull-to-refresh: SWR — emits cached, then merged.
            repo.observeAll().collect { read ->
                when (val r = read.result) {
                    is Result.Success -> setState {
                        copy(
                            isLoading = false,
                            isRevalidating = read.isRevalidating,
                            items = r.data.data,
                            error = null,
                        )
                    }
                    is Result.Error -> if (!read.isRevalidating) {
                        setState { copy(isLoading = false, isRevalidating = false,
                                        error = "Failed to load items") }
                        sendEffect(FooEffect.ShowError("Failed to load items"))
                    }
                }
            }
        } else {
            // Pagination / load-more: keep using the suspend method (no SWR).
        }
    }
}
```

**Screen** (consume `state.isRevalidating` for the shimmer):
```kotlin
val state by viewModel.state.collectAsState()

AnimatedVisibility(visible = state.isRevalidating, enter = fadeIn(), exit = fadeOut()) {
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
}
```

## Adding delta sync to a repository

Every `OfflineFirstRepository<T>` gets `observeAll(...)` for free. For true
incremental refresh (instead of cache-with-TTL), override `fetchListSinceFromApi`
on the repo whose backend endpoint accepts `updated_at[gte]=...`:

```kotlin
override suspend fun fetchListSinceFromApi(
    page: Int, limit: Int, sortBy: String, sortDesc: Boolean, updatedSince: String,
): Result<PaginatedApiResponse<Todo>> =
    todoApi.getAll(page, limit, sortBy, sortDesc, updatedSince = updatedSince)
```

The base class derives the newest `updated_at` from the cached snapshot, asks the
server only for the changed slice, and merges by `id`. Repos without this override
fall back to cached + TTL + pull-to-refresh. Deletes don't surface in
`updated_at[gte]` queries, so always `invalidateLists()` after a delete.

## When SWR does NOT apply

- One-shot submits / mutations that aren't list reads.
- `getById(...)` detail reads (single entity, not a list).
- Form-data setup and one-shot aggregation/report calls.
