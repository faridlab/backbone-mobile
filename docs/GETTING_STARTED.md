# Getting Started

## Prerequisites

| Tool                    | Version    | Notes                                                    |
|-------------------------|------------|----------------------------------------------------------|
| JDK                     | 17         | Temurin/Adoptium recommended. Kotlin 2.x targets 17.     |
| Android Studio          | Hedgehog+  | Bundles the SDK; Ladybug+ if you want Compose previews.  |
| Android SDK             | API 35     | `compileSdk = 35`, `minSdk = 24`.                        |
| Xcode                   | 26.4       | Only if you target iOS.                                  |
| Kotlin                  | handled by Gradle | Don't install globally — wrapper pins the version. |

macOS with Apple Silicon is the reference environment; Linux and Intel Macs work for Android-only builds.

## First-time setup

```bash
git clone <your-fork>/backbone
cd backbone

# 1. Point Gradle at your JDK 17 (only if auto-detection fails):
#    edit gradle.properties and uncomment org.gradle.java.home

# 2. Create local.properties for device/emulator API endpoints.
#    This file is gitignored.
cat > local.properties <<'EOF'
sdk.dir=/Users/you/Library/Android/sdk
API_BASE_URL=http://10.0.2.2:3000
GRPC_WEB_URL=http://10.0.2.2:50051
# GOOGLE_MAPS_API_KEY=...  (optional)
EOF

# 3. Sync Gradle (downloads deps — first run takes a few minutes).
./gradlew --no-daemon help
```

## Run on Android

```bash
# Build the debug APK
./gradlew :android:assembleDebug

# Install on a connected device/emulator
./gradlew :android:installDebug

# Or let Android Studio's Run button do both (faster incremental builds)
```

The APK output is `android/build/outputs/apk/debug/android-debug.apk`. The debug variant has `applicationId = id.startapp.debug` so it coexists with a release build.

### Emulator host loopback

- Android emulator → the host machine is `10.0.2.2`, so `API_BASE_URL=http://10.0.2.2:3000` reaches a backend running on `localhost:3000`.
- Physical Android device → use your machine's LAN IP (`192.168.x.y`) and add it to `android/src/main/res/xml/network_security_config.xml` under `<domain-config>`.

## Run on iOS

Needs a Mac with Apple silicon, Xcode 26.4 and JDK 17. Intel simulators are not supported, and the app runs on iOS 16 or newer.

### From Xcode

Open `ios/iosApp.xcodeproj`, choose the `iosApp` scheme and an iPhone simulator, and press Run. A build phase runs Gradle to produce the shared framework, so there is nothing to build beforehand. Simulator builds need no signing team. To run on a device, pick your team under *Signing & Capabilities*.

If the Gradle phase cannot find Java, install a JDK that `/usr/libexec/java_home -v 17` lists, or set `org.gradle.java.home`.

### From the command line

```bash
xcrun simctl list devices available            # pick a simulator name
xcrun simctl boot "iPhone 17"

xcodebuild -project ios/iosApp.xcodeproj -scheme iosApp -configuration Debug \
  -destination 'platform=iOS Simulator,name=iPhone 17' -derivedDataPath build/ios build

xcrun simctl install booted build/ios/Build/Products/Debug-iphonesimulator/iosApp.app
xcrun simctl launch --console-pty booted id.startapp
open -a Simulator
```

Set the `GRADLE_FLAGS` build setting or environment variable to pass extra arguments to the Gradle run inside the build.

`CODE_SIGNING_ALLOWED=NO` is fine for checking that the app compiles, as CI does. Do not run such a build: leave signing at its default so that the simulator gives the app its Keychain.

### API address

Debug builds call `http://localhost:3000`, which from the simulator is your Mac. To use another address, create `ios/Configuration/Local.xcconfig` (ignored by git):

```
// "//" starts a comment in this file format, hence the /$()/ in the URL.
API_BASE_URL = http:/$()/192.168.1.50:3000
```

or pass it to one build: `xcodebuild ... API_BASE_URL=http://192.168.1.50:3000`. Plain HTTP is allowed to the local network only; any other server needs HTTPS.

A Release build has no default: it stops until `API_BASE_URL` is an `https://` address. `Local.xcconfig` applies to both configurations, so write `API_BASE_URL[config=Debug] = ...` there if the address is only for Debug.

## Override configuration

On Android, values are resolved in this order, later ones winning. iOS reads `ios/Configuration` instead, see [API address](#api-address).

1. Defaults in `android/build.gradle.kts` (debug builds only)
2. `local.properties` (developer overrides, gitignored)
3. Gradle properties: `-PAPI_BASE_URL=...` or the environment variable `ORG_GRADLE_PROJECT_API_BASE_URL`

A release build has no default API address. It stops with an error until `API_BASE_URL` is an `https://` address:

```bash
./gradlew :android:assembleRelease -PAPI_BASE_URL=https://api.example.com
```

Exposed to Kotlin via `BuildConfig`:

- `API_BASE_URL` — REST base
- `GRPC_WEB_URL` — gRPC-Web endpoint
- `GOOGLE_MAPS_API_KEY` — surfaced as a manifest placeholder, consumed by `AndroidManifest.xml` `<meta-data>`
- `IS_DEBUG` — true in debug builds, false in release

## Quality gates

```bash
./gradlew detekt                 # static analysis (config/detekt/detekt.yml)
./gradlew :shared:allTests       # commonTest + androidUnitTest + iosTest
./gradlew :android:lint          # Android lint
```

`detekt` fails only on new findings; the ones that already existed are listed in `config/detekt/baseline.xml`. After fixing some of them, refresh the list with `./gradlew :shared:detektBaseline`. `.github/workflows/ci.yml` runs detekt, the unit tests and both platform builds on every pull request.

## Troubleshooting

**`org.gradle.java.home must point to a JDK`** — comment out the `org.gradle.java.home` line in `gradle.properties`, or update its path. Gradle auto-detects JDKs on standard paths.

**`Unresolved reference 'Volatile'`** — you're on an older Kotlin. The skeleton targets Kotlin 2.x where `@Volatile` moved to `kotlin.concurrent.Volatile`.

**Out-of-memory during build** — bump `gradle.properties`:
```properties
org.gradle.jvmargs=-Xmx8g -XX:MaxMetaspaceSize=1536m
kotlin.daemon.jvmargs=-Xmx8g -XX:MaxMetaspaceSize=1536m
```

**`sqlite database is locked`** on the emulator — kill the app and wipe app data; SQLDelight doesn't like a half-finished migration.
