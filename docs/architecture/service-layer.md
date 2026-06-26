# Workflow services for coordinating ViewModels

A pattern for the point where a ViewModel stops being a thin presenter and
starts orchestrating network calls, cache writes, and error mapping by hand.

> The skeleton currently ships **no** workflow services — `auth` and
> `demo/Todo` are simple enough that their ViewModels talk to a single repo.
> This document describes the pattern to reach for *when* a screen grows past
> that point, so the growth lands in a consistent place instead of being
> reinvented per screen.

See also: [`README.md`](./README.md) · [`layers.md`](layers.md) ·
[`ddd.md`](ddd.md) · [`solid.md`](solid.md) · [`clean-code.md`](clean-code.md) ·
[`ai-guidelines.md`](ai-guidelines.md) ·
[`../SWR_MIGRATION.md`](../SWR_MIGRATION.md) ·
[`../ARCHITECTURE.md`](../ARCHITECTURE.md).

## Problem

A ViewModel under `presentation/viewmodel/` injects one or more `*ApiClient`
types directly, alongside an `Offline<Entity>Repository`. As a screen grows,
this shape accumulates:

```
<Domain>ViewModel
  ├── <Entity>ApiClient            // raw network
  ├── <OtherEntity>ApiClient       // and another, and another…
  └── Offline<Entity>Repository    // cache + SWR
```

This contradicts the layering rule (see [`layers.md`](layers.md)):

> screen → service → repository (no raw network in the UI layer)

and it means each ViewModel re-implements **retry, error mapping, and cache
invalidation per call site**. A typical symptom: after a write the ViewModel
calls `repo.cacheOne(...)` and then manually re-loads the list to refresh the
screen — duplicating the SWR write-through the
[`OfflineFirstRepository<T>`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/OfflineFirstRepository.kt)
already provides (`observeAll` / `getAll` / `invalidateLists` / `cacheOne`).
Once two or three call sites carry that boilerplate, it drifts out of sync.

## Why not just extend the generated `*Service` / `BaseCrudService`?

The generated CRUD services under `core/service` already extend
[`BaseCrudService`](../../shared/src/commonMain/kotlin/id/startapp/core/service/)
and route through the generic
[`CrudUseCases`](../../shared/src/commonMain/kotlin/id/startapp/core/usecase/).
They are **not** the right home for a screen workflow, because:

1. `BaseCrudService` operates on the generated `*FormData` / `*DTO` types. A
   ViewModel works in domain entities and typed request DTOs — those don't map
   onto the generic form contract one-to-one.
2. `BaseCrudService` routes every call through `CrudUseCases`, i.e. the generic
   CRUD endpoint. Many screen workflows need **non-generic routes** — e.g. a
   create flow that must POST to a nested route so the backend writes a parent
   row and a join/pivot row in one transaction — which the generic contract
   can't express.
3. Multi-call transactions (touching several `*ApiClient`s for one user
   action) don't fit a single-entity CRUD service at all.

Folding these into `BaseCrudService` would mean redesigning the generic CRUD
contract — out of scope, and it would couple unrelated screens to one service.

## Decision

When a ViewModel grows to inject **multiple `*ApiClient`s + a repository**, or
needs non-generic / multi-call orchestration, extract a **workflow service**
named by the *screen domain*, not by the entity.

The skeleton has no `application/services/` directory yet. Create one per area
on demand:

```
application/<area>/services/<Domain>WorkflowService.kt
```

A workflow service:

- Takes the `<Entity>ApiClient`(s) and the `Offline<Entity>Repository` as
  constructor parameters.
- Exposes only the operations the ViewModel actually calls — `list` / `observe`,
  `create`, `update`, `delete`.
- **Encapsulates the SWR write-through**: after a successful write it does the
  `cacheOne(...)` / `invalidateLists()` itself, so the observed list re-emits
  automatically and the ViewModel never re-implements the refresh.
- Returns the typed
  [`Result<E>`](../../shared/src/commonMain/kotlin/id/startapp/domain/types/)
  for write operations, leaving the ViewModel to map success/failure to UI
  state.
- Logs with `AppLogger.withTag(serviceName)` (see
  [`core/logging`](../../shared/src/commonMain/kotlin/id/startapp/core/logging/))
  for breadcrumb visibility.

Name it by the screen domain so it does **not** collide with a generated
`<Entity>Service`. Qualify with `Workflow`, `Book`, or `Coordinator` —
e.g. `<Domain>WorkflowService`.

## Before / after

**Before** — the ViewModel owns the network call and the manual refresh:

```kotlin
class <Domain>ViewModel(
    private val <entity>Api: <Entity>ApiClient,
    private val <entity>Repo: Offline<Entity>Repository,
) : BaseViewModel<<Domain>State, <Domain>Intent, <Domain>Effect>(...) {
    // ...
    when (result) {
        is Result.Success -> {
            <entity>Repo.cacheOne(result.data.id, result.data)   // manual cache
            sendEffect(ShowSnackbar(...))
            state.parentId?.let { load<Entity>s(it) }            // manual reload
        }
        is Result.Failure -> { /* map error per call site */ }
    }
}
```

**After** — the service writes through; the observed list re-emits on its own:

```kotlin
class <Domain>ViewModel(
    private val service: <Domain>WorkflowService,
) : BaseViewModel<<Domain>State, <Domain>Intent, <Domain>Effect>(...) {
    // ...
    when (service.create(request)) {
        is Result.Success -> sendEffect(ShowSnackbar(...))       // observe<Entity>s re-emits
        is Result.Failure -> sendEffect(ShowError(...))
    }
}
```

Note the **3-parameter** `BaseViewModel<S : UiState, I : UiIntent, E : UiEffect>`
form (see
[`presentation/viewmodel/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/viewmodel/)).

## Migration recipe

For a ViewModel that injects one or more `*ApiClient`s:

1. **Name by screen domain.** Pick a name that won't clash with a generated
   `<Entity>Service` — `<Domain>WorkflowService`.
2. **Create the file.** `application/<area>/services/<Domain>WorkflowService.kt`
   (create the `services/` directory in that area — none exists yet).
3. **Move the calls.** Relocate every `apiClient.X()` and `repo.X()` call from
   the ViewModel into service methods. Where the ViewModel had a manual
   `cacheOne` + reload after a write, fold it into the service method so the
   write-through lives in one place.
4. **Slim the ViewModel.** Change its constructor to take the service; drop the
   `*ApiClient` and (usually) the `Offline<Entity>Repository` imports.
5. **Wire Koin.** All bindings live in the single
   [`infrastructure/di/DiModule.kt`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/di/DiModule.kt),
   registered via `initKoin { modules(...) }`:
   ```kotlin
   single { <Domain>WorkflowService(api = get(), repo = get()) }
   factory { <Domain>ViewModel(service = get()) }
   ```
6. **Verify.** Build the shared module and exercise the screen on an
   emulator / simulator (see [`../ARCHITECTURE.md`](../ARCHITECTURE.md) and
   [`ai-guidelines.md`](ai-guidelines.md) for what counts as verification).

## Anti-patterns

- **No pure pass-through service.** If the service only forwards `*ApiClient`
  calls without adding cache write-through, error mapping, or multi-call
  orchestration, the indirection earns nothing — leave the ViewModel on the
  api/repo directly until the workflow actually grows.
- **Don't clash with generated `*Service` names.** Generated `<Entity>Service`
  types already exist under `core/service`. Distinguish the workflow service
  with a screen-domain qualifier (`Workflow`, `Book`, `Coordinator`).
- **Services are stateless coordinators.** No `BaseViewModel` UI state inside a
  service — state lives in the ViewModel; the service just coordinates
  repositories and clients and returns `Result<E>`.
