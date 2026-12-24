# Architecture

Backbone follows DDD + Clean Architecture on Kotlin Multiplatform, structured as a modular monolith. It mirrors the backbone (Rust) architecture on the mobile side: every business module owns its own domain, bounded contexts do not leak entities, and the infrastructure layer is shared framework code.

> This file is the **high-level map**. For the deep rules — layer dependency contract, DDD building blocks, SOLID examples, clean-code limits, the workflow-service pattern, SWR, and the AI behavioural rules — see [`architecture/README.md`](architecture/README.md).

## Layers

```
┌─────────────────────────────────────────┐
│ presentation   MainActivity, Compose UI │   Android + iOS entry points
├─────────────────────────────────────────┤
│ application    use cases, validators    │   Orchestration + security
├─────────────────────────────────────────┤
│ domain         entities, repositories   │   Pure business contracts
├─────────────────────────────────────────┤
│ infrastructure http, db, sync, storage  │   I/O + platform integration
├─────────────────────────────────────────┤
│ core           ViewModel, CRUD, logger  │   Framework primitives
└─────────────────────────────────────────┘
```

The arrows only point down: `presentation` depends on `application`, `application` on `domain`, `infrastructure` implements `domain` interfaces, `core` sits underneath. A use case never imports from `presentation`; a repository interface never imports from `infrastructure`.

## Package layout

```
id.startapp
├── core/                  framework primitives
│   ├── api/               BaseCrudApiClient — paginated CRUD over HTTP
│   ├── auth/              permission checks
│   ├── error/             sealed errors
│   ├── logging/           KMP logger
│   ├── mapper/            DTO ↔ entity conversion helpers
│   ├── service/           cross-cutting service base classes
│   ├── usecase/           UseCase<Input, Output> interface + helpers
│   ├── validator/         Validator<T, E> + result types
│   └── viewmodel/         list and form ViewModels for CRUD screens
│
├── application/           orchestration
│   ├── security/          RateLimiter, token helpers
│   ├── demo/              TodoService sample
│   ├── usecases/auth/     Login / Logout / Refresh / Register / Verify ...
│   ├── utils/             formatDuration etc.
│   └── validators/        FieldValidators, PasswordValidator
│
├── domain/                business contracts (no Ktor, no Android)
│   ├── auth/entity/       AuthToken, User, LoginResult, RegisterResult, VerifyEmailResult
│   ├── auth/repository/   AuthRepository interface
│   ├── demo/              Todo sample — remove when you add a real module
│   └── types/             Result, NetworkError
│
├── infrastructure/        implementations
│   ├── auth/              BiometricAuthManager (expect/actual)
│   ├── cache/             CacheTTL policy
│   ├── crypto/            CryptoProvider, RecordCipher
│   ├── database/          DatabaseManager, dao/*
│   ├── di/                DiModule.kt — Koin modules
│   ├── events/            AppEventBus
│   ├── featureflags/      FeatureFlagManager + NoOp remote config
│   ├── media/             MediaCacheManager
│   ├── monitoring/        CrashReporter, Analytics, PerformanceMonitor (stubs)
│   ├── network/           HttpClientFactory, ConnectivityMonitor, api/*
│   ├── pagination/        cursor + offset helpers
│   ├── push/              PushNotificationManager (expect/actual)
│   ├── repository/        AuthRepositoryImpl, TodoRepositoryImpl, UserProfileCache
│   ├── storage/           KeyValueStorage, SecureStorage, TokenStorage
│   └── sync/              OutboxManager, SyncEngine, SyncWorker, VersionTracker
│
└── presentation/          UI
    ├── root/              app root and navigation
    ├── shell/             what a product adds: brand, tabs, intro pages (APP_LAYOUT.md)
    ├── screens/           onboarding, sign-in, the tabs, home and account
    ├── resource/          list, detail and form screens for registered records
    ├── ui/theme/          BackboneTheme, brand colors, BackboneTypography, shape and spacing constants
    ├── ui/components/     Compose library (inputs, cards, charts, map, media…)
    ├── ui/extensions/     Modifier helpers
    ├── ui/accessibility/  TestTags, a11y wrappers
    ├── util/              ReceiptFormatter, printing/*
    └── viewmodel/         BaseViewModel (MVI: state/intent/effect)
```

Android-only code lives under `shared/src/androidMain/kotlin/id/startapp/…`, iOS-only under `shared/src/iosMain/kotlin/…`. The KMP `expect/actual` contracts are declared in `commonMain` and implemented per platform.

## Source sets

| Source set          | Purpose                                              |
|---------------------|------------------------------------------------------|
| `commonMain`        | Platform-agnostic Kotlin                             |
| `androidMain`       | Android implementations (Ktor OkHttp, SQLDelight Android driver, EncryptedSharedPreferences, WorkManager) |
| `iosMain`           | iOS implementations (Ktor Darwin, SQLDelight Native driver, Keychain, NSUserDefaults) |
| `commonTest`        | Shared unit tests                                    |
| `androidTest`       | Instrumented tests                                   |

## MVI with BaseViewModel

`presentation/viewmodel/BaseViewModel.kt` implements Model-View-Intent. State is one immutable `UiState` value, intents are user or system events sent with `onIntent`, effects are one-shots (navigation, toast). `presentation/screens/login/LoginViewModel.kt` is a complete example; in outline:

```kotlin
class LoginViewModel(/* use cases */) : BaseViewModel<LoginState, LoginIntent, LoginEffect>() {
    override fun initialState() = LoginState()

    override fun handleIntent(intent: LoginIntent) {
        when (intent) {
            is LoginIntent.EmailChanged -> setState { copy(email = intent.value, emailError = null) }
            LoginIntent.Submit -> submit()
            // ...
        }
    }
}
```

## Offline-first + sync

Core DAOs (`CacheDao`, `OutboxDao`, `ConflictDao`, `SyncHistoryDao`, `MediaCacheDao`) are in place, together with the sync pipeline:

- `OutboxManager` — queues mutations when offline
- `SyncEngine` — drains the outbox when connectivity returns
- `SyncEntityRegistry` — the extension point where modules register their sync handlers
- `SyncWorker` (Android WorkManager-backed) — periodic reconciliation
- `ConflictDao` + `VersionTracker` — optimistic concurrency

The skeleton does not ship any concrete `SyncHandler`. Modules add their own by calling `SyncEntityRegistry.register(...)` in their DI module.

## DI (Koin)

`infrastructure/di/DiModule.kt` composes `platformModule` (expect/actual) with the shared modules:

- `platformModule`: SqlDriver, SecureStorage, TokenStorage, KeyValueStorage, ConnectivityMonitor
- `storageModule`: feature flags
- `databaseModule`: DAOs + sync components
- `networkModule`: authenticated/unauthenticated HttpClients, AuthApiClient, PushTokenApiClient
- `repositoryModule`: UserProfileCache, AuthRepositoryImpl, TodoRepositoryImpl
- `useCaseModule`: the auth use cases
- `resourceModule`: the records the CRUD screens offer
- `presentationModule`: what Home shows, the words and the default `AppShell`
- `productModule`: empty; a product's own definitions, loaded last so that they replace these

New modules add their own Koin modules in `initKoin { modules(…) }` — see [ADDING_A_MODULE.md](ADDING_A_MODULE.md).

## Dependency policy

- `domain` has no dependencies on any other layer or third-party framework (pure Kotlin + kotlinx.serialization/datetime)
- `application` depends only on `domain` + kotlinx.coroutines
- `infrastructure` depends on `domain` + Ktor + SQLDelight + platform SDKs
- `presentation` depends on `application` + Compose + Koin
- `core` is imported by any layer (it's the framework substrate)

No layer imports upward. Use cases do not call other use cases directly — compose by chaining results.
