# Clean Code — naming, size, errors, comments

Rules below are MUST/SHOULD/NEVER. When in conflict with [`solid.md`](./solid.md) or [`layers.md`](./layers.md), those win.

## Naming (Kotlin conventions, restated because LLMs slip)

- **MUST** use `camelCase` for functions, methods, properties, parameters, local variables.
- **MUST** use `PascalCase` (UpperCamelCase) for classes, objects, interfaces, enums, type aliases, type parameters.
- **MUST** use `SCREAMING_SNAKE_CASE` for top-level `const val` and `companion object` constants.
- **MUST** use lowercase dotted package names (`id.startapp.application.auth`).
- **MUST** name file after the primary class/object it contains (`AuthViewModel.kt`). Multi-class file is allowed but the file name reflects the dominant concept.
- **SHOULD** match the business term. `Todo`, not `TodoObj`. `User`, not `UsrEntity`.
- **NEVER** use Hungarian notation (`sName`, `iCount`, `pClient`).
- **NEVER** use abbreviations the business doesn't use (`acct`, `usr`, `tok` — write `account`, `user`, `token`).
- **MUST** prefix Composables with intent (`TodoRow`, `LoginForm`); use `PascalCase` (this is the Compose convention).

## File size (granularity)

- **MUST** split a hand-written file when it exceeds **500 lines**. The split must follow a real seam — by responsibility, by sealed-class variant, by `internal` companion — not by line count alone.
- **SHOULD** keep new hand-written files under ~300 lines.
- Generated files are gated at **250 lines** by [`./gradlew :shared:checkGeneratedFileSizes`](../../shared/build.gradle.kts). **NEVER** disable this gate. If a generated file is too large, fix the schema upstream so it splits at the source.
- **NEVER** split arbitrarily to satisfy the line count (e.g. `AuthViewModelPart2.kt`). If there's no real seam, the file is doing too much — refactor responsibilities first.
- **NEVER** edit a generated file outside a `// <<< CUSTOM ... // END CUSTOM` zone. Splitting a generated file means fixing the generator (`metaphor schema generate:kotlin`) or the schema upstream.

## Function size

- **SHOULD** keep functions under ~50 lines. Longer needs a reason (a state-machine `when` with 20 arms, a Compose layout with genuinely many slots).
- **MUST** split a function once it has more than one clear "and then" step — extract each step into a named helper.
- **MUST NOT** add a function whose body is one line just to "make it composable" if it has one caller. Inline.
- Composables follow the same rule. A `@Composable` over ~80 lines is usually two Composables in a trench coat.

## Error handling

- **MUST** use **sealed `…Error` classes** or the project's typed `Result<T>` for layer boundaries (repository / service / VM). The skeleton ships `sealed class Result<T>` with `Success(data)` / `Error(error: NetworkError)` and `sealed class NetworkError` under [`domain/types/`](../../shared/src/commonMain/kotlin/id/startapp/domain/types/CommonResult.kt). **`kotlin.Result` is not used.**
- **MUST** let `Flow<T>` errors flow through `.catch { }`. **NEVER** wrap an entire `collect { }` in `try { … } catch { … }` if the goal is to handle stream errors — use the operator.
- **MUST** propagate `CancellationException` (don't catch `Throwable` blindly; rethrow `CancellationException` if you do).
- **NEVER** `throw` for control flow. Throw only for genuinely exceptional, programmer-error conditions.
- **NEVER** swallow exceptions silently (`try { … } catch { /* nothing */ }`). Either handle, log with context, or propagate.
- **NEVER** `runBlocking` in production code. Allowed only in `main()` for Android `Application` init and in tests.
- **NEVER** `!!` (non-null assert) outside of tests. Either use `?.`/`?:`/`requireNotNull(... ) { "…" }` with a message, or fix the source of nullability.

## Logging

- **MUST** use the project logger [`AppLogger`](../../shared/src/commonMain/kotlin/id/startapp/core/logging/AppLogger.kt) — it wraps platform loggers (Logcat on Android, `print()` + crash reporter on iOS). Obtain a tagged instance with `AppLogger.withTag("…")` and log via `d { }` / `i { }` / `e(throwable) { }`.
- **NEVER** call `println(...)`, `Log.d(...)`, `NSLog(...)`, or `System.err.…` directly in `shared/`. Those bypass platform routing.
- **MUST** attach structured fields (key/value pairs) rather than interpolating values into the message string.
- **SHOULD** log at the layer where the decision happens. Don't log the same event in repository and VM and screen.
- **NEVER** log secrets (JWTs, API keys, raw password bodies, PII like phone numbers / emails / full addresses unless explicitly required for debugging *behind* a debug-flag gate).

## Comments policy

- **Default: write no comments.** Well-named identifiers explain the *what*.
- **Comments MUST explain *why*, never *what*.** "Increments counter" — delete. "Counter resets at midnight UTC because the billing window aligns there" — keep.
- **NEVER** write task-tracking comments: `// added for ticket SAP-123`, `// per reviewer's request`, `// see PR #456`. PRs and git log own that.
- **NEVER** write "removed X" or "previously did Y" trailing comments. Just remove the code.
- **NEVER** leave commented-out code. Delete it; git remembers.
- KDoc (`/** … */`) on public APIs in `shared/` is **SHOULD** when the public contract is non-obvious. Short — one paragraph + an example if needed.

## Simplicity (MUST form of the behavioural rule)

- **MUST** write the minimum code that satisfies the request. Nothing speculative.
- **MUST NOT** add features beyond what was asked. No "while I'm here…".
- **MUST NOT** introduce an abstraction for a single caller. Inline.
- **MUST NOT** add "flexibility" or "configurability" that wasn't requested. YAGNI.
- **MUST NOT** add error handling for scenarios the type system already rules out.
- **SHOULD** ask: *"Would a senior engineer say this is overcomplicated?"* If yes, simplify before submitting.

## Async / coroutines

- **MUST** scope coroutines to a real lifecycle:
  - In ViewModels: the scope `BaseViewModel<S, I, E>` already gives you.
  - In Decompose components: the component scope.
  - In Composables: `LaunchedEffect`, `rememberCoroutineScope()`, or `DisposableEffect`.
- **NEVER** `GlobalScope.launch`. Anywhere. (Test setup is the only exception, and even then prefer `runTest`.)
- **MUST** use `Dispatchers.Default` for CPU work, `Dispatchers.IO` for blocking IO that has no suspending alternative, `Dispatchers.Main` for UI.
- **MUST** use `kotlinx.coroutines.sync.Mutex`, not Java `synchronized(...)`, when guarding state across `suspend` boundaries.
- **MUST** make `suspend` functions actually suspend. If a function doesn't await anything, drop the `suspend` modifier.
- **NEVER** block a coroutine with `Thread.sleep(...)` or platform blocking calls — use `delay(...)` or async equivalents.

## Compose

- **MUST** hoist state. The screen owns nothing; the ViewModel does. Composables receive `state` + lambdas.
- **MUST** wrap side effects in `LaunchedEffect`, `DisposableEffect`, `SideEffect`, etc. **NEVER** call `viewModel.something()` directly during composition.
- **SHOULD** use `derivedStateOf { … }` for state that's cheaply derived from other state — avoids extra recompositions.
- **SHOULD** use `key(...)` blocks when reordering lists to keep state identity stable.
- **NEVER** use `remember { mutableStateOf(...) }` to hold data that comes from a repository — that data lives in the ViewModel state.

## Tests

- **MUST** add tests for any new use case / workflow service. Tests live in `shared/src/commonTest/kotlin/...` (shared) or platform `*Test` source sets.
- **MUST** keep test names descriptive: `fun \`rejects login when token is expired\`()`, not `fun test_auth_1()`.
- **MUST NOT** assert against full response bodies when only one field matters. Tests should pinpoint the contract, not the encoding.
- **SHOULD** prefer real SQLDelight + Ktor `MockEngine` over deep mocking. Mocks lie about migrations and serialization.
- Run with `./gradlew :shared:check` (JVM + common) and `./gradlew :shared:iosSimulatorArm64Test` (iOS).

## Imports

- **MUST** group imports `kotlin/kotlinx → external (io.ktor, org.koin, androidx, app.cash.sqldelight, …) → project (id.startapp.…)`, blank line between groups (matches `ktlint` default).
- **NEVER** wildcard-import entity packages (`import id.startapp.domain.auth.*`). Be specific.
- **SHOULD** prefer `import id.startapp.Type` once at the top over fully-qualifying inline.

## Customizing generated code

- The generator (`metaphor schema generate:kotlin`) owns everything under the `id.startapp.generated.*` namespace. Treat it as read-only.
- **PREFER** adding behaviour in a sibling hand-written `*Extensions.kt` that imports the generated symbol, over editing generated code.
- Where a generated file exposes `// <<< CUSTOM ... // END CUSTOM` zones, keep edits **strictly inside** the markers — anything outside is clobbered on the next regen.

## Checks before submitting

```bash
./gradlew :shared:compileDebugKotlinAndroid    # compile shared (Android variant)
./gradlew :shared:check                        # shared logic tests
./gradlew :shared:checkGeneratedFileSizes      # 250-line cap on generated code
./gradlew detekt                               # static analysis
wc -l <changed files>                          # any new hand-written file > 500 lines? split.
```
