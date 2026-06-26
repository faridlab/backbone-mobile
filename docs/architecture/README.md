# Architecture Docs — backbone-mobile

This folder is the **detailed orientation** for anyone (human or AI) writing code in this Kotlin Multiplatform mobile skeleton. The root [`CLAUDE.md`](../../CLAUDE.md) is a lean entry point and [`../ARCHITECTURE.md`](../ARCHITECTURE.md) is the high-level map; the deep rules live here.

**Read this first for any non-trivial work.** Skim [`../ARCHITECTURE.md`](../ARCHITECTURE.md) and [`ai-guidelines.md`](./ai-guidelines.md) before touching code.

## Index

| Doc | What it covers |
|---|---|
| [`../ARCHITECTURE.md`](../ARCHITECTURE.md) | High-level map: the five layers, package layout under `id.startapp`, MVI, offline-first, DI, dependency policy. Start here. |
| [`layers.md`](./layers.md) | Clean Architecture in depth. `shared/` folder → layer mapping, the dependency rule, user-interaction flow, and what each layer MUST / MUST NOT import. |
| [`ddd.md`](./ddd.md) | DDD applied here: bounded contexts (projected from the owning module via codegen), entities vs value objects vs aggregates, repositories (`OfflineFirstRepository`), use cases, anti-corruption layer. |
| [`solid.md`](./solid.md) | The five SOLID principles with Kotlin/Compose "good vs violation" examples grounded in this codebase. |
| [`clean-code.md`](./clean-code.md) | Naming, function size, 500-line file split, error handling (sealed `Result<T>` / `NetworkError`), comment policy, Coroutines / Compose rules. |
| [`ai-guidelines.md`](./ai-guidelines.md) | Behavioural rules every AI assistant MUST follow on this codebase. Cross-links into the other docs. |
| [`service-layer.md`](./service-layer.md) | The workflow-service pattern: extracting multi-ApiClient orchestration out of ViewModels into `application/<area>/services/`. |
| [`../SWR_MIGRATION.md`](../SWR_MIGRATION.md) | Stale-While-Revalidate: how `OfflineFirstRepository.observeAll(...)` + `collectAsCacheState()` make a list screen render cached data instantly and refresh in the background. |

## Conventions in these docs

- **MUST / SHOULD / NEVER** — rule strength, same voice as the rest of this repo's `CLAUDE.md`.
- Every concrete claim cites a file path so it's verifiable (and so the doc rots loudly if the code moves).
- These docs describe the **skeleton** (`id.startapp`, sample `auth` + `demo/Todo` domains). When you fork this into a product app, the same rules apply under your own base package; schema-derived code is generated into `<pkg>/generated/` by `metaphor schema generate:kotlin` and is 100% generator-owned.
