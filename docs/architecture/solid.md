# SOLID — in this codebase

Each principle with a "good in this codebase" and a "violation looks like" pair. When in doubt, prefer the framework's pre-shaped abstractions (`BaseViewModel`, `OfflineFirstRepository`, Koin DI) over inventing a new one.

See also: [`README.md`](./README.md), [`../ARCHITECTURE.md`](../ARCHITECTURE.md), [`layers.md`](./layers.md), [`ddd.md`](./ddd.md), [`clean-code.md`](./clean-code.md), [`service-layer.md`](./service-layer.md), [`ai-guidelines.md`](./ai-guidelines.md), [`../SWR_MIGRATION.md`](../SWR_MIGRATION.md).

## S — Single Responsibility

A class/object/function has one reason to change.

**Good:**
- One ViewModel per screen: [`presentation/viewmodel/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/viewmodel/) has one MVI ViewModel per screen (e.g. `LoginViewModel`, `TodoListViewModel`). Each owns one screen's state.
- One repository per entity: each `OfflineFirstRepository<T>` impl in [`infrastructure/repository/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/) handles one entity's persistence (e.g. one for `User`, one for `Todo`).
- One workflow service per multi-step flow: an `AuthService` encapsulates login → token persistence → session bootstrap, not "auth + sync + analytics" — see [`service-layer.md`](./service-layer.md).
- Composables are leaves: a `@Composable fun TodoRow(...)` renders one row; navigation lives elsewhere.

**Violation looks like:**
- A `mega_viewmodel.kt` that drives auth, the todo list, and sync status.
- A `MiscService` with unrelated methods (`login`, `formatDate`, `uploadAvatar`).
- A repository whose `getAll()` also mutates audit tables (push to a workflow service or domain event).
- A `@Composable` that opens a Ktor client, queries the API, parses JSON, and renders the result.

## O — Open / Closed

Open for extension, closed for modification.

**Good:**
- Adding a new entity end-to-end = new generated `domain/`/`infrastructure/` files under `id.startapp.generated.*` + new `*ViewModel` + new screen, with no edits to existing entities or to the framework.
- Custom behaviour added to generated code goes in a sibling `*Extensions.kt` (importing the generated symbol) or inside `// <<< CUSTOM` zones in generated files. The next regen preserves them.
- New screen variants extend by adding another `@Composable`/route — never by branching inside an existing screen with `if (variant == X)`.

**Violation looks like:**
- Editing a generated file under `id.startapp.generated.*` outside a `// <<< CUSTOM` zone "just this once". Next regen wipes it; debugging becomes confusion.
- Adding a `when (entityKind) { … }` switch in a shared helper instead of letting each entity supply its own behaviour via an interface or sealed hierarchy.
- Copy-pasting an existing `<ViewModel>` and tweaking three lines instead of extracting the shared base.

## L — Liskov Substitution

Subtypes must be usable wherever the supertype is. For Kotlin: interface impls and `expect`/`actual` pairs must honour the supertype's contract.

**Good:**
- Every `<Repository>` impl in [`infrastructure/repository/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/) returns the same `Flow`/`Result` shape the interface promises, no extra preconditions (e.g. `AuthRepository`, `TodoRepository`).
- `Flow<T>` impls don't throw outside the `.catch { }` operator; errors flow through the typed channel.
- `expect class SecureStorage` / `actual class SecureStorage` on Android and iOS expose the same surface — calling code doesn't need to know which platform it's on.

**Violation looks like:**
- A repository impl that throws on a missing row instead of returning empty/`null` like its siblings.
- An interface method that's `suspend fun` but the impl blocks on `Thread.sleep(...)` (different real-world behaviour from sibling impls).
- An `expect class` whose iOS `actual` swallows errors silently while the Android `actual` propagates them.

## I — Interface Segregation

Many small, focused interfaces beat one fat interface.

**Good:**
- `OfflineFirstRepository<T>` exposes a small, focused surface (`observeAll`, `getAll`, `invalidateLists`, write helpers) instead of one giant `RepositoryGod` interface.
- Mapper / validator / form helpers in [`core/`](../../shared/src/commonMain/kotlin/id/startapp/core/) are split by responsibility — pick the one you need; don't import a god-helper.
- Decompose components expose only what their parent needs (a `back()` callback, a `state: StateFlow<...>`), not the whole VM.

**Violation looks like:**
- A `MegaRepository` interface with `observeAll`, `search`, `analyze`, `export`, forcing every entity (`User`, `Todo`, …) to implement all four even when only `observeAll` is wanted.
- A ViewModel that exposes its entire mutable state field directly to Composables (now any Composable can call any mutator).
- A util object that bundles unrelated functions (`StringUtils.toJson() + parseDate() + formatMoney()`) — split into focused helpers.

## D — Dependency Inversion

Depend on abstractions, not concretions. Inner layers define the abstractions; outer layers implement them.

**Good:**
- `domain/<module>/<Entity>Repository.kt` (e.g. `domain/auth/AuthRepository.kt`) defines repository interfaces in terms of entities and value objects, with no `io.ktor` or `app.cash.sqldelight`.
- [`infrastructure/repository/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/) provides Ktor + SQLDelight-backed impls.
- **Koin DI** (the single [`infrastructure/di/DiModule.kt`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/di/DiModule.kt)) is the composition root: it builds the concrete impls and hands them up as interfaces.
- ViewModels receive a workflow service or use case at construction (Koin-injected); they never reach for a global pool or build their own `HttpClient`.

**Violation looks like:**
- A ViewModel that imports `io.ktor.client.HttpClient` and constructs one inline.
- A domain entity (e.g. `User`) that takes a `SqlDriver` to "fetch related data on validate".
- A Composable that calls `getKoin().get<…>()` directly (Koin field injection in Composables is allowed, but reaching the global Koin from arbitrary leaf code couples everything to DI internals — prefer `koinViewModel()` and parameter injection).

## How SOLID maps to the typical change

| Change | Principle most at risk |
|---|---|
| Adding a new entity end-to-end | **O** (extend without modifying), **S** (one folder per layer) |
| Adding a new screen over existing data | **S** (don't bloat the existing ViewModel), **I** (don't expand the service interface) |
| Adding cross-cutting behaviour (audit, analytics) | **D** (use a workflow service / middleware, don't sprinkle into VMs) |
| Specialising a repository | **L** (still honour the interface), **I** (split read/write if applicable) |
| Replacing storage (SQLDelight → Realm) | **D** (depend on interfaces, not crates) — if this is painful, your services or VMs were importing SQLDelight types. |

## Quick checks before submitting

- Open the diff. For each touched file, name the **one** reason it changed. If you can't, it's doing more than one thing.
- `grep -rn "import io.ktor" shared/src/commonMain/kotlin/id/startapp/domain` and same for `…/application` — should return nothing.
- `grep -rn "import app.cash.sqldelight" shared/src/commonMain/kotlin/id/startapp/domain` and same for `…/application` — should return nothing.
- `grep -rn "import androidx.compose" shared/src/commonMain/kotlin/id/startapp/domain` and same for `…/application` — should return nothing.
- For any new interface: is there exactly one impl and one caller, both in the same module? If yes, you probably don't need the interface — inline.
- For any edit to a generated file: is it inside `// <<< CUSTOM` (or moved to a sibling `*Extensions.kt`)? If no, revert.

Verify your change actually builds: `./gradlew :shared:compileDebugKotlinAndroid`, `./gradlew :shared:check`, `./gradlew detekt`, and for UI work `./gradlew :android:installDebug`.
</content>
</invoke>
