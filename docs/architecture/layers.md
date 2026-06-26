# Layers — Clean Architecture in this codebase

This skeleton follows Clean Architecture, with **MVI** on the presentation side and **offline-first SWR** on the data side. The `shared/src/commonMain/kotlin/id/startapp/` tree already encodes the layers — keep edits inside the right one.

## The dependency rule

**Dependencies point inward. Inner layers MUST NOT know about outer layers.**

```
┌──────────────────────────────────────────────────────────────┐
│  Frameworks & Drivers       (presentation/ui, Decompose      │
│                              components, android/, ios/)     │
│  ┌────────────────────────────────────────────────────────┐  │
│  │  Interface Adapters       (infrastructure)             │  │
│  │  ┌──────────────────────────────────────────────────┐  │  │
│  │  │  Application Business Rules   (application)      │  │  │
│  │  │  ┌────────────────────────────────────────────┐  │  │  │
│  │  │  │  Enterprise Business Rules   (domain)      │  │  │  │
│  │  │  └────────────────────────────────────────────┘  │  │  │
│  │  └──────────────────────────────────────────────────┘  │  │
│  └────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────┘
```

If you're in `domain/` and you `import io.ktor.…` or `import app.cash.sqldelight.…` — stop, that's a leak.

## Folder → layer mapping

All paths below are under `shared/src/commonMain/kotlin/id/startapp/` unless noted.

| Folder | Layer | Responsibility |
|---|---|---|
| [`core/`](../../shared/src/commonMain/kotlin/id/startapp/core/) | Cross-cutting helpers | `BaseViewModel`, form/validator/mapper helpers, url/api builders, project logger, error envelope, base use-case/service contracts. Leaf — no inbound deps. |
| [`domain/`](../../shared/src/commonMain/kotlin/id/startapp/domain/) | Enterprise Business Rules | Entities, value objects, repository **interfaces**, auth types. In a clean skeleton these are hand-written (e.g. `auth`, `demo/Todo`); schema-derived entities, when codegen is used, land under `generated/` instead — see below. |
| [`application/`](../../shared/src/commonMain/kotlin/id/startapp/application/) | Application Business Rules | Use cases, application services, validators, workflows. Hand-written workflow services extracted from ViewModels — see [`service-layer.md`](./service-layer.md). |
| [`infrastructure/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/) | Interface Adapters | Ktor `ApiClient`s, SQLDelight DAOs, `OfflineFirstRepository<T>` (SWR), Koin DI, secure storage, sync/outbox, push, monitoring, caching, crypto, media handlers. |
| [`presentation/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/) | Frameworks & Drivers | MVI ViewModels, Compose UI under `ui/`, Decompose components, presentation `util/`. |
| `android/` (project root, not under `shared/`) | Frameworks & Drivers | Android `Activity`, `Application`, FCM, Sentry init. |
| `ios/` (project root) | Frameworks & Drivers | Swift entry, Keychain bridge, iOS lifecycle. |

> A clean skeleton ships **no** `generated/` tree. When you run `metaphor schema generate:kotlin` (binary `metaphor-schema`), schema-derived code lands under `id.startapp/generated/<module>/<layer>/` (package `id.startapp.generated.*`) and is **100% generator-owned**. Customize generated code via a sibling `*Extensions.kt` that imports the generated symbol, or strictly inside `// <<< CUSTOM … // END CUSTOM` zones. **Never** edit a generated file outside a CUSTOM zone — the next regen wipes it.

## Where the typical building blocks live

| Building block | Location |
|---|---|
| Entities | [`domain/auth/`](../../shared/src/commonMain/kotlin/id/startapp/domain/auth/), [`domain/demo/`](../../shared/src/commonMain/kotlin/id/startapp/domain/demo/), or `domain/<module>/`; schema-derived → `generated/<module>/` |
| Value objects | [`domain/types/`](../../shared/src/commonMain/kotlin/id/startapp/domain/types/) |
| Repository **interfaces** | `domain/<module>/` (e.g. `AuthRepository` under `domain/auth/`) |
| Repository **impls** | [`infrastructure/repository/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/) (extend `OfflineFirstRepository<T>`) |
| Ktor API clients | [`infrastructure/network/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/network/) |
| SQLDelight DAOs / schema | [`infrastructure/database/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/database/) + `shared/src/commonMain/sqldelight/` |
| Koin DI | [`infrastructure/di/DiModule.kt`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/di/) (single composition-root module) |
| Use cases | [`application/usecases/`](../../shared/src/commonMain/kotlin/id/startapp/application/usecases/) (e.g. login/logout/refresh/register/verify) |
| Workflow services | [`application/`](../../shared/src/commonMain/kotlin/id/startapp/application/) (e.g. `security/`, `validators/`) — see [`service-layer.md`](./service-layer.md) |
| ViewModels | [`presentation/viewmodel/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/viewmodel/) (extend `BaseViewModel<State, Intent, Effect>`) |
| Screens | [`presentation/ui/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/ui/) |
| Decompose components | [`presentation/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/) (kept alongside the presentation layer) |
| Presentation utilities | [`presentation/util/`](../../shared/src/commonMain/kotlin/id/startapp/presentation/util/) (e.g. `collectAsCacheState()` in `CacheState.kt`) |
| Background sync | [`infrastructure/sync/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/sync/) |
| Secure storage (expect/actual) | [`infrastructure/storage/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/storage/) |

## User interaction flow

For a typical screen that lists data and lets the user act on it (e.g. a list of `Todo`, or any `<Entity>`):

```
Compose screen (presentation/ui/…)
    │   user gesture
    ▼
Decompose component (presentation/…)
    │   delegates to
    ▼
MVI ViewModel (presentation/viewmodel/…)        ← extends BaseViewModel<State, Intent, Effect>
    │   on intent → call into
    ▼
Use case OR workflow service (application/…)
    │
    ▼
Repository interface (domain/<module>/…)
    │   resolved via Koin to
    ▼
OfflineFirstRepository<T> impl (infrastructure/repository/…)
    │      ┌──────────────────────────────┐
    │      │   SWR: cache-first, then     │
    │      │   revalidate                 │
    │      ▼                              ▼
    │   SQLDelight DAO            Ktor ApiClient
    │   (local cache)             (network)
    │      │                              │
    │      └─────────────┬────────────────┘
    │                    ▼
    │          observeAll(…) → Flow<CacheRead<…>>
    ▼
collectAsCacheState() → State (mutate VM state)
    │
    ▼
Compose recomposes
```

The repo exposes `getById` / `getAll` / `refresh` / `invalidateLists` / `invalidateAll` / `delete` plus `observeAll(…)` returning `Flow<CacheRead<…>>`; override `fetchListSinceFromApi` for true delta sync. Side effects (toast, navigation, snackbar) flow out through the `Effect` channel on `BaseViewModel`, not by mutating state.

## Layer rules (MUST / NEVER)

### `core/`

- **MUST** stay free of feature-specific code. It's the helper layer everyone imports.
- **MUST NOT** import any other `shared/` layer.

### `domain/`

- **MUST** be pure Kotlin. Standard library + `kotlinx.coroutines.flow.Flow` + `kotlinx.serialization` only.
- **NEVER** import `io.ktor.*`, `app.cash.sqldelight.*`, `androidx.compose.*`, `org.koin.*`, or any platform-specific API.
- **MUST** declare repository **interfaces** here; implementations live in `infrastructure/`.
- **SHOULD** put invariants in constructors (`init { require(...) }`) or value-object factories, not in services.

### `application/`

- **MUST** depend only on `domain/` and `core/`.
- **NEVER** import Ktor or SQLDelight directly. Go through a repository interface.
- **NEVER** import Compose. Application code is platform-free.
- **MUST** keep use cases small. Multi-step orchestration goes in a workflow service (see [`service-layer.md`](./service-layer.md)).

### `infrastructure/`

- **MUST** implement domain interfaces, not invent new public ones.
- **MUST** keep Ktor / SQLDelight / `expect`/`actual` platform glue contained here.
- **NEVER** be imported from `domain/` or `application/` — the composition root (Koin in `infrastructure/di/DiModule.kt`) wires concrete impls into use cases.

### `presentation/`

- **MUST** call into `application/` (use cases / workflow services) — not into repositories or API clients directly.
- **NEVER** import `io.ktor.*` or `app.cash.sqldelight.*` from a ViewModel.
- Composables **MUST NOT** call repositories, API clients, or DAOs directly. Always go through a ViewModel (or, for stateless leaf components, accept data via parameters).
- ViewModels **MUST** extend `BaseViewModel<State, Intent, Effect>`. Don't roll your own coroutine scope on the side.
- Navigation logic **MUST** live in Decompose components, not in ViewModels or Composables.

### `android/` and `ios/`

- Platform glue only. **NEVER** business logic. **NEVER** SQL or HTTP.
- Secrets / API keys come from `local.properties` or platform-secure config; **NEVER** hardcoded.

## Common cross-layer mistakes (don't make these)

- Putting a DTO in `domain/` "because it's shared". DTOs are application or presentation concerns; domain has entities and value objects.
- Implementing a repository inside `application/`. Move it to `infrastructure/repository/`.
- Injecting `HttpClient` or `SqlDriver` into a ViewModel. The pool/client stays in `infrastructure/`; ViewModels receive a use case or workflow service.
- A Composable that calls a repository directly to "save time". That couples the UI to data access — go through a ViewModel.
- Hand-rolling a coroutine scope (`val scope = CoroutineScope(...)`) inside a ViewModel. Use the scope `BaseViewModel` already gives you.
- Using `GlobalScope.launch` anywhere. Always scope to a component / VM.
- Editing a generated file (under `generated/`) outside a `// <<< CUSTOM` zone. The next regen wipes you out.

## Verification before merging

```bash
./gradlew :shared:compileDebugKotlinAndroid     # shared compiles (Android)
./gradlew :shared:check                          # shared logic tests
./gradlew :shared:checkGeneratedFileSizes        # 250-line cap on generated code (don't disable)
./gradlew detekt                                 # static analysis
./gradlew :android:testDebugUnitTest             # Android unit tests
./gradlew :shared:iosSimulatorArm64Test          # iOS unit tests (Apple Silicon)
./gradlew :android:installDebug                  # smoke test on emulator
```

If detekt complains about an unused import in a layer it shouldn't be in (e.g. `io.ktor.*` in `domain/`), don't `@Suppress(...)` it — fix the layer.

## See also

- [`README.md`](./README.md) — docs index.
- [`../ARCHITECTURE.md`](../ARCHITECTURE.md) — high-level architecture overview.
- [`ddd.md`](./ddd.md) — bounded contexts, entities, repositories, workflow services.
- [`solid.md`](./solid.md) — SOLID with Kotlin/Compose examples.
- [`clean-code.md`](./clean-code.md) — naming, file size, errors, Coroutines, Compose.
- [`service-layer.md`](./service-layer.md) — extracting workflow services from ViewModels.
- [`ai-guidelines.md`](./ai-guidelines.md) — MUST/SHOULD/NEVER rules every AI assistant follows here.
- [`../SWR_MIGRATION.md`](../SWR_MIGRATION.md) — Stale-While-Revalidate migration recipes.
</content>
</invoke>
