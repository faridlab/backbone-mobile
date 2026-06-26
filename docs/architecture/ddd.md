# DDD — Domain-Driven Design in this codebase

This skeleton is organized around **bounded contexts**. Each context is owned by its upstream module/schema and projected into Kotlin via `metaphor schema generate:kotlin` (binary `metaphor-schema`). The DDD vocabulary in this doc maps to concrete folders so you know where to look — and where to push back.

The clean skeleton ships a single sample context, `auth` (plus a tiny `demo/Todo`), so the patterns below are illustrated with those rather than a product domain.

## Ubiquitous language

Entity names in code map 1:1 to the business glossary. Keep them aligned with what stakeholders say. In this skeleton the names are deliberately minimal:

- `User`, `AuthToken` (the `auth` context)
- `Todo` (the `demo` context)

When you add a real domain, its entity names come from the owning schema — pick names a domain expert would recognize.

**MUST** keep names aligned with what business stakeholders say. Renaming an entity is a cross-cutting change that touches generated Kotlin, SQLDelight schema, DI bindings, and ViewModels — coordinate before doing it (and do it in the owning schema/module first, then re-generate).

## Bounded contexts

Bounded contexts are **not** authored by hand in this app. Each context is defined by its **owning upstream module/schema** and projected into `id.startapp/generated/<module>/<layer>/` (package `id.startapp.generated.*`) by codegen. This app is the integration point on the mobile side, not the source of truth.

The clean skeleton ships only the sample `auth` context (and `demo/Todo`); there is no `generated/` tree until you run codegen.

**To add or change a bounded context:**

- **MUST** change schema, business rules, or invariants in the **owning schema/module**, then re-run `metaphor schema generate:kotlin` to refresh the generated tree under `id.startapp/generated/`.
- **NEVER** add domain logic to this app's `domain/` to "hack around" a gap in the owning schema. That permanently forks behaviour on the mobile side from the server.
- Composition glue (workflow services that span two contexts, MVI plumbing, navigation) does belong here.

## DDD building blocks → code

### Entities

Objects with identity. Hand-written entities live under [`domain/`](../../shared/src/commonMain/kotlin/id/startapp/domain/) (e.g. `domain/auth/`, `domain/demo/`); schema-derived entities land under `generated/<module>/` after codegen.

- **MUST** carry a stable identifier (usually `kotlin.Uuid` or platform `Uuid`).
- **MUST** enforce invariants at construction (`init { require(...) }`).
- **MUST** be `@Serializable` (kotlinx.serialization) so the framework can move them through SWR plumbing.
- Generated entities are 100% generator-owned. If you must extend one, add a sibling `*Extensions.kt` next to it, or stay strictly inside a `// <<< CUSTOM ... // END CUSTOM` block. **Never** edit generated code outside a CUSTOM zone — the next regen wipes it.

### Value objects

Equality-by-value, no identity. Live in [`domain/types/`](../../shared/src/commonMain/kotlin/id/startapp/domain/types/).

- **MUST** be immutable. Mutation = return a new value.
- **MUST** validate on construction. Invalid states should be unrepresentable.
- Examples: `Email`, `Money`, `PhoneNumber`, `Address` (when used as a component, not an entity).
- **SHOULD** prefer `@JvmInline value class` for one-field VOs to avoid allocation.

### Aggregates

A cluster of entities + value objects with a single root entity. Writes go through the root.

- **MUST** keep aggregates small. If a root manages > ~5 entities, split.
- **MUST** route writes through the root's repository — don't bypass with a sub-entity repo.
- **NEVER** stage cross-aggregate transactions in `application/`. Use a domain event (recorded into the outbox in [`infrastructure/sync/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/sync/)) and let the subscription handle the other aggregate.
- On the UI side, the MVI `State` is the *read model* of an aggregate — it's a projection, not the aggregate itself. Treat state mutations as projections of domain events.

### Repositories

The boundary between domain and storage.

- **Interface** lives in [`domain/`](../../shared/src/commonMain/kotlin/id/startapp/domain/) (e.g. `AuthRepository` under `domain/auth/`). It speaks in entities and value objects.
- **Impl** lives in [`infrastructure/repository/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/) extending `OfflineFirstRepository<T>` (see `AuthRepositoryImpl`, `TodoRepositoryImpl`). It speaks in SQLDelight + Ktor.
- The default impl is [`OfflineFirstRepository<T>`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/repository/OfflineFirstRepository.kt) with **cache-first + SWR semantics**:
  - `observeAll(...)` returns a `Flow<CacheRead<...>>` — emits the cached list **immediately**, then revalidates from the network in the background.
  - Override `fetchListSinceFromApi(...)` to fetch only the delta (rows changed since the newest cached row) so SWR is incremental rather than stale-until-TTL.
  - **MUST** call `invalidateLists()` after every successful write so the new state isn't hidden behind the cache TTL on the next read.
  - Writes go through the outbox in `infrastructure/sync/` so the UI updates optimistically and reconciles on the next sync.
- **MUST** prefer the SWR base unless you have a documented reason to bypass cache (e.g. an authoritative confirmation that must not be served stale).

### Application services / use cases

Thin orchestration over domain + repository.

- Simple use cases live under [`application/usecases/`](../../shared/src/commonMain/kotlin/id/startapp/application/usecases/) (e.g. login/logout/refresh/register/verify for the `auth` context).
- **Hand-written workflow services** that span repositories or encapsulate SWR write-through orchestration live under [`application/`](../../shared/src/commonMain/kotlin/id/startapp/application/), keeping that logic out of ViewModels.
- See [`service-layer.md`](./service-layer.md) for the workflow-service extraction pattern.
- **MUST NOT** put Ktor or SQLDelight types in services. They speak domain types and call repository interfaces.

### Domain events

- Recorded into the **outbox** in [`infrastructure/sync/`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/sync/) (`OutboxManager`) so they survive offline → online transitions.
- `SyncEngine` / `BackgroundSyncManager` (Android: WorkManager; iOS: native background tasks) drains the outbox on connectivity.
- The skeleton ships no concrete `SyncHandler`; register a handler per syncable entity via `SyncEntityRegistry.register(...)`.
- Subscribers live close to whatever side effect they trigger; keep them thin.

## Anti-corruption layer

Cross-context translation happens at the boundary between contexts. The pattern is:

- Each context owns its own types (hand-written under `domain/<context>/`, or generated under `generated/<module>/`).
- If a workflow needs data from two contexts, the workflow service in `application/` accepts both repositories and translates between them via mapper helpers in [`core/mapper/`](../../shared/src/commonMain/kotlin/id/startapp/core/mapper/).
- **NEVER** let one context's entity directly import another context's entity. If the dependency is real, surface it via a mapper or an `application/` translation step.
- **NEVER** duplicate an entity definition across contexts. One module owns it; others reference by ID and translate.

## Bounded-context boundaries (MUST / NEVER)

- **MUST** keep changes within a single bounded context per PR. Cross-context changes need an explicit "this is a cross-context change" note.
- **MUST** prefer owning-schema changes (+ re-gen) over local Kotlin overrides. Overrides become permanent forks of the schema.
- **NEVER** let presentation reach across contexts. If a screen needs data from two contexts, it composes two workflow services — it doesn't query two repositories.
- **NEVER** make `// <<< CUSTOM` blocks carry business rules that should live in the owning schema. CUSTOM is for mobile-specific glue (e.g. platform integration), not for hiding feature work that didn't fit upstream.

## When to use framework primitives vs writing your own

| You need… | Use this first | Hand-roll only if… |
|---|---|---|
| Cached list of an entity | `OfflineFirstRepository.observeAll(...)` | Non-CRUD aggregation (e.g. a dashboard report). |
| New ViewModel | `BaseViewModel<State, Intent, Effect>` | You need behaviour that genuinely isn't MVI (rare; almost always a smell). |
| New dependency | Add a binding in the Koin module [`infrastructure/di/DiModule.kt`](../../shared/src/commonMain/kotlin/id/startapp/infrastructure/di/DiModule.kt) | — (always go through DI; never `new` services directly in code). |
| Background work | `SyncEngine` / `BackgroundSyncManager` + outbox | One-off platform integration that can't run via WorkManager. |
| Form validation | [`core/validator/`](../../shared/src/commonMain/kotlin/id/startapp/core/validator/) | Domain-specific business rules — wrap the core validator, don't replace it. |
| Reading cache state in UI | `collectAsCacheState()` ([`presentation/util/CacheState.kt`](../../shared/src/commonMain/kotlin/id/startapp/presentation/util/CacheState.kt)) | — (never re-derive loading/error/data flags by hand). |
| New screen navigation | Decompose component in `presentation/navigation/` | — (never roll your own back-stack). |

When in doubt: search `core/` and `infrastructure/` for an existing primitive before writing a new one. The search query is usually just the noun (`Repository`, `ViewModel`, `UseCase`).

## See also

- [`README.md`](./README.md) — index of architecture docs.
- [`layers.md`](./layers.md) — Clean Architecture layout and the dependency rule.
- [`solid.md`](./solid.md) — SOLID with Kotlin/Compose examples.
- [`clean-code.md`](./clean-code.md) — naming, file size, errors, Coroutines, Compose.
- [`service-layer.md`](./service-layer.md) — extracting workflow services from ViewModels.
- [`ai-guidelines.md`](./ai-guidelines.md) — MUST/SHOULD/NEVER rules for AI assistants.
- [`../SWR_MIGRATION.md`](../SWR_MIGRATION.md) — Stale-While-Revalidate migration recipes.
- [`../ARCHITECTURE.md`](../ARCHITECTURE.md) — high-level architecture overview.
