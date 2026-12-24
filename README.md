# Backbone

Minimal Backbone KMP mobile application skeleton.

A runnable Kotlin Multiplatform starter for mobile (Android + iOS) with an offline-first
infrastructure, auth framework, and sync pipeline. Add business modules to it when
the `metaphor add module ... --to backbone` generator lands (or by hand).

## Docs

- [docs/GETTING_STARTED.md](docs/GETTING_STARTED.md) — prerequisites, first build, per-platform run instructions
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — layers, package layout, MVI, offline-first
- [docs/INFRASTRUCTURE.md](docs/INFRASTRUCTURE.md) — DI, HTTP, DB, storage, sync, monitoring, push, feature flags
- [docs/ADDING_A_MODULE.md](docs/ADDING_A_MODULE.md) — how to add a business bounded context
- [docs/CRUD_SCREENS.md](docs/CRUD_SCREENS.md) — list, detail and form screens for a registered entity
- [docs/TESTING.md](docs/TESTING.md) — test source sets, recipes, CI

## Run

```bash
# Android
./gradlew :android:assembleDebug
./gradlew :android:installDebug    # with a device / emulator attached

# iOS — open in Xcode and run the iosApp scheme (details in docs/GETTING_STARTED.md)
open ios/iosApp.xcodeproj
```

## What ships in the skeleton

- KMP shared module (`shared/`) — `commonMain`, `androidMain`, `iosMain`
- Android app entry (`android/`) — Compose, Koin DI, edge-to-edge Material 3
- iOS app (`ios/iosApp.xcodeproj`) — Swift entry point hosting the Compose UI, Koin DI
- **Core**: BaseViewModel (MVI), CRUD API base, mappers, validators, error types, logger
- **Infrastructure**:
  - Ktor HTTP client factory (authenticated + unauthenticated) with token refresh
  - SQLDelight DB (core tables only: `Todo`, cache, sync outbox/history/conflict, media cache)
  - SharedPreferences / Keychain storage abstraction
  - Auth repo skeleton with biometric support
  - Sync engine (`OutboxManager`, `SyncEngine`, `SyncWorker`, `VersionTracker`)
  - Monitoring (`CrashReporter`, `Analytics`, `PerformanceMonitor`) as no-op stubs
  - Connectivity monitor, feature flags, encryption of locally stored records
- **Presentation**: theme + a reusable Compose component library (inputs, cards,
  charts, feedback, media, tree, etc.), sign-in, home and account screens in a tabbed layout, and list, detail
  and form screens for registered records
- **Config**: Detekt rules, gradle wrapper 9.7, Kotlin 2.4, Compose Multiplatform

## What is NOT in the skeleton

- No business modules (no bersihir, bucket, corpus, sapiens)
- No business screens, and no settings or notification screens
- No `google-services.json` — and no Firebase dependency; see
  [docs/INFRASTRUCTURE.md](docs/INFRASTRUCTURE.md#push-notifications) to add push
- No OAuth

## Package & naming

- Root package: `id.startapp.*`
- Gradle root project: `backbone`
- Android `applicationId`: `id.startapp` (debug suffix `.debug`)
- Deep-link scheme: `mobileapp` (kept generic from upstream — rename to `backbone`
  in `AndroidManifest.xml`, `Info.plist`, and `AppDelegate.swift` if you prefer)

Modules you add should use `id.startapp.<module>.*` and plug into DI
through new Koin modules passed to `initKoin { modules(...) }`.

## Development

Override API URLs in `local.properties` (gitignored):

```properties
API_BASE_URL=http://192.168.1.50:3000
GRPC_WEB_URL=http://192.168.1.50:50051
GOOGLE_MAPS_API_KEY=your_key_here
```

Android emulator defaults to `http://10.0.2.2:3000` (the emulator host loopback).
A release build has no default: it stops until `API_BASE_URL` is an `https://` address.
iOS reads its address from `ios/Configuration`; see [docs/GETTING_STARTED.md](docs/GETTING_STARTED.md#api-address).
