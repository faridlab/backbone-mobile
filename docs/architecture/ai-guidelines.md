# AI Guidelines — must-follow rules for Claude on this codebase

These rules bias toward caution over speed. For trivial tasks, use judgment. For anything non-trivial, follow them in order.

## 1. Think before coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

- **MUST** state your assumptions explicitly before you write code. If you're guessing, say so.
- **MUST** present alternatives when multiple interpretations of the request exist. Don't pick silently.
- **MUST** push back when a simpler approach exists. Say so plainly.
- **MUST** stop and ask when something is unclear. Name what's confusing — don't soldier on with a guess.
- **SHOULD** read the relevant files first (use Read / Grep), not invent based on plausible-sounding names.

## 2. Simplicity first

**Minimum code that solves the problem. Nothing speculative.** Cross-references the MUST form in [`clean-code.md`](./clean-code.md#simplicity-must-form-of-the-behavioural-rule).

- **MUST** write the minimum code that satisfies the request.
- **NEVER** add features the user didn't ask for.
- **NEVER** add abstractions for single-use code. Inline it.
- **NEVER** add "flexibility" or "configurability" that wasn't requested.
- **NEVER** write error handling for impossible scenarios.
- **MUST** ask before submitting: *"Would a senior engineer say this is overcomplicated?"* If yes, simplify.

## 3. Surgical changes

**Touch only what you must. Clean up only your own mess.**

- **MUST** make every changed line trace directly to the user's request.
- **NEVER** "improve" adjacent code, comments, or formatting that wasn't part of the ask.
- **NEVER** refactor things that aren't broken.
- **MUST** match the existing style, even if you'd do it differently.
- **MUST** mention unrelated dead code if you spot it — but **NEVER** delete it without being asked.
- **MUST** remove imports, properties, functions that **your** changes made unused.
- **NEVER** remove pre-existing dead code as a side effect.
- **NEVER** touch generator output (no reformat, no rename, no comment cleanup). The only safe edits to a generated file are inside `// <<< CUSTOM` zones.

## 4. Goal-driven execution

**Define success criteria. Loop until verified.**

- **MUST** convert the task into a verifiable goal:
  - "Add validation" → "Write tests for invalid inputs, then make them pass."
  - "Fix the bug" → "Write a test that reproduces it, then make it pass."
  - "Refactor X" → "Ensure tests pass before and after."
  - "Add a screen" → "Install on emulator/simulator, exercise the user flow, capture the result."
- **MUST** state a brief plan for multi-step work:
  ```
  1. [Step] → verify: [check]
  2. [Step] → verify: [check]
  3. [Step] → verify: [check]
  ```
- **MUST** verify before claiming done. Run the test, install on emulator, read the file you just wrote.
- **NEVER** declare a task complete based on what you intended to do. Verify what actually happened.

## 5. Architecture boundaries

Cross-references [`layers.md`](./layers.md).

- **MUST** respect the layer dependency rule. Inner layers (`domain/`) MUST NOT import outer-layer crates (`io.ktor.*`, `app.cash.sqldelight.*`, `androidx.compose.*`, `org.koin.*`).
- **MUST** use the framework primitives — `BaseViewModel<State, Intent, Effect>` for ViewModels, `OfflineFirstRepository<T>` for cached data, Koin DI in `infrastructure/di/DiModule.kt`.
- **MUST** keep navigation in Decompose components, not in ViewModels or Composables.
- **NEVER** edit generated Kotlin files outside `// <<< CUSTOM` zones — the next `metaphor schema generate:kotlin` run overwrites it. The only escape is a CUSTOM block or a sibling hand-written `*Extensions.kt`.
- **MUST** put schema-derived business changes in the owning schema/module, then re-run the generator (`metaphor schema generate:kotlin`). Never hand-write generated entities.
- **NEVER** put business logic in `android/` or `ios/`. Those are platform glue only.

## 6. Bounded-context boundaries

Cross-references [`ddd.md`](./ddd.md).

- **MUST** push schema/business changes into the **owning module**, then re-run the generator. Don't grow this app's `domain/` with logic that belongs to a schema-owned context.
- **NEVER** duplicate an entity across bounded contexts. One owns it; others translate at the boundary (mappers in [`core/mapper/`](../../shared/src/commonMain/kotlin/id/startapp/core/mapper/) or workflow services).
- **MUST** keep each PR within a single bounded context. Cross-context PRs need an explicit note.
- **NEVER** use a `// <<< CUSTOM` block to hide business logic that should live in the owning schema. CUSTOM is for mobile-only glue (platform integration, UI-side workarounds), not feature work.

## 7. File granularity

Cross-references [`clean-code.md`](./clean-code.md#file-size-granularity).

- **MUST** split any hand-written file that grows beyond **500 lines** along a real seam.
- **MUST** keep generated files under the **250-line** cap enforced by [`./gradlew :shared:checkGeneratedFileSizes`](../../build.gradle.kts). **NEVER** disable that gate. If a generated file is too large, fix the upstream schema.
- **SHOULD** keep new hand-written files under ~300 lines.
- **NEVER** create `FooPart2.kt` style splits. If there's no real seam, the file is doing too much — refactor responsibilities, then split.
- **NEVER** split generated files by hand. Fix the generator or the schema upstream.

## 8. Verification before "done"

- **MUST** run the right check for the change you made:
  - Shared logic / use case / repository: `./gradlew :shared:check`
  - Quick compile sanity: `./gradlew :shared:compileDebugKotlinAndroid`
  - Generated file edited or schema updated: `./gradlew :shared:checkGeneratedFileSizes`
  - Android UI change: `./gradlew :android:installDebug` and **exercise the flow on the emulator/device**.
  - Android unit logic: `./gradlew :android:testDebugUnitTest`.
  - iOS-specific change: `./gradlew :shared:iosSimulatorArm64Test` and a simulator run from Xcode.
  - Style / static analysis: `./gradlew detekt`.
  - DI change: install on emulator and confirm Koin doesn't fail at app start.
- **MUST** read the diff before announcing completion. Look for: cross-layer imports, missed orphans, accidental edits outside `// <<< CUSTOM` zones, files > 500 lines.
- **NEVER** say "should work" without proof. Either run it or say "I haven't verified — here's what I'd run."

## Why these guidelines work

- Fewer unnecessary changes in diffs.
- Fewer rewrites caused by overcomplication.
- Clarifying questions arrive **before** implementation, not after a mistake.
- The codebase keeps the shape it was designed to have (layers, contexts, file size, MVI, SWR) over many AI-assisted edits.
- Generated code stays regenerable — no surprise diffs after the next `metaphor schema generate:kotlin` run.

If you're about to break one of these rules and you think it's justified, **say so out loud first** and let the user decide.

---

See also: [`README.md`](./README.md) · [`layers.md`](./layers.md) · [`ddd.md`](./ddd.md) · [`solid.md`](./solid.md) · [`clean-code.md`](./clean-code.md) · [`service-layer.md`](./service-layer.md) · [`../SWR_MIGRATION.md`](../SWR_MIGRATION.md) · [`../ARCHITECTURE.md`](../ARCHITECTURE.md)
