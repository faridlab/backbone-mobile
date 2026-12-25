import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.api.plugins.JavaPluginExtension

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.sqldelight)
    alias(libs.plugins.detekt)
}

kotlin {
    // Configure JVM toolchain for Android tasks
    jvmToolchain(17)

    // Global compiler options for all targets
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
        compilerOptions {
            freeCompilerArgs.addAll(
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            )
        }
    }

    // Android target
    androidTarget {
        compilations.all {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                    freeCompilerArgs.addAll(
                        "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
                        "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
                        "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
                        "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
                        "-opt-in=kotlinx.coroutines.FlowPreview",
                    )
                }
            }
        }
    }

    // iOS targets. The simulator on Intel Macs (iosX64) is left out because Compose
    // Multiplatform stopped publishing for it after 1.10.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "shared"
            // Static, as Compose Multiplatform recommends: nothing to embed or sign, and a
            // faster launch. The app target links SQLite itself.
            isStatic = true
        }
    }

    // Source sets
    sourceSets {
        val commonMain by getting {
            dependencies {
                // Kotlin
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.datetime)

                // Ktor
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.ktor.client.logging)

                // Compose
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.compose.components.resources)

                // Remote images
                implementation(libs.coil.compose)
                implementation(libs.coil.network.ktor3)

                // Decompose
                implementation(libs.decompose)
                implementation(libs.decompose.compose)

                // Koin
                implementation(libs.koin.core)

                // SQLDelight (common extensions)
                implementation(libs.sqldelightCoroutinesExtensions)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
            }
        }

        val androidMain by getting {
            dependsOn(commonMain)
            dependencies {
                // Ktor Android
                implementation(libs.ktor.client.android)

                // Activity result launchers used from composables
                implementation(libs.androidx.activity.compose)

                // Koin Android
                implementation(libs.koin.android)

                // SQLDelight Android driver
                implementation(libs.sqldelightAndroidDriver)

                // AndroidX
                implementation(libs.androidx.core.ktx)

                // Security (EncryptedSharedPreferences)
                implementation(libs.androidx.security.crypto)

                // Biometric authentication (fingerprint/face)
                implementation(libs.androidx.biometric)

                // Web pages over the app (Custom Tabs)
                implementation(libs.androidx.browser)

                // WorkManager for background sync scheduling
                implementation(libs.androidx.work.runtime)

                // Google Maps
                implementation(libs.google.maps.compose)
                implementation(libs.google.play.services.maps)
            }
        }

        val androidUnitTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.mockk) // JVM-only
                implementation(libs.sqldelightJvmDriver) // in-memory database for the sync tests
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting

        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)

            dependencies {
                // Ktor iOS (Darwin)
                implementation(libs.ktor.client.darwin)

                // SQLDelight iOS driver
                implementation(libs.sqldelightNativeDriver)
            }
        }

        val iosArm64Test by getting
        val iosSimulatorArm64Test by getting

        val iosTest by creating {
            dependsOn(commonTest)
            dependencies {
                // Runs composables without a device; on Android this needs one, so only here.
                implementation(libs.compose.ui.test)
            }
            iosArm64Test.dependsOn(this)
            iosSimulatorArm64Test.dependsOn(this)
        }
    }
}

// Android configuration
android {
    namespace = "id.startapp.shared"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    dependencies {
        // Android instrumentation tests
        androidTestImplementation(libs.androidx.test.junit)
        androidTestImplementation(libs.androidx.espresso.core)
        androidTestImplementation(libs.androidx.compose.ui.test)
        debugImplementation(libs.androidx.compose.ui.test.manifest)
    }
}

// SQLDelight configuration
sqldelight {
    databases {
        create("AppDatabase") {
            packageName.set("id.startapp")
        }
    }
    linkSqlite = true
}

// ── Detekt configuration ────────────────────────────────────────────────────

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    // Findings that existed when the gate was switched on. Only new ones fail the build; after
    // fixing old ones, refresh the list with ./gradlew :shared:detektBaseline.
    baseline = rootProject.file("config/detekt/baseline.xml")
    buildUponDefaultConfig = false
    allRules = false
    source.setFrom(
        "src/commonMain/kotlin",
        "src/androidMain/kotlin",
        "src/iosMain/kotlin",
    )
}

// ── Generated file size gate ────────────────────────────────────────────────
//
// Generated Kotlin files are thin delegators to shared base classes (about 40 to 150 lines).
// A much longer one means the generator ran with old templates that inline everything. Only
// files under a generated/ folder count; hand-written files have no such limit. A generated
// file that carries hand-written code in a "// <<< CUSTOM" zone is also left out.
//
// 250 lines leaves room for the module-level files (NavConfig, DeepLinks, SyncHandler).

tasks.register("checkGeneratedFileSizes") {
    description = "Fail if any generated .kt file exceeds the post-composition line threshold."
    group = "verification"

    val maxLines = 250
    val sourceRoot = file("src/commonMain/kotlin")

    inputs.dir(sourceRoot)

    doLast {
        var violations = 0

        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { "generated" in it.relativeTo(sourceRoot).invariantSeparatorsPath.split("/") }
            .filter { !it.readText().contains("// <<< CUSTOM") }
            .forEach { file ->
                val lineCount = file.readLines().size
                if (lineCount > maxLines) {
                    logger.error(
                        "OVERSIZED GENERATED FILE: ${file.relativeTo(projectDir)} " +
                        "has $lineCount lines (max $maxLines). " +
                        "If this file contains custom code, add '// <<< CUSTOM' to preserve it on regeneration. " +
                        "Otherwise re-run the generator with its current templates."
                    )
                    violations++
                }
            }

        if (violations > 0) {
            throw GradleException(
                "$violations generated file(s) exceed the $maxLines-line threshold. " +
                "Run './gradlew :shared:checkGeneratedFileSizes' for the full list."
            )
        } else {
            logger.lifecycle("checkGeneratedFileSizes: all generated files within limit ($maxLines lines).")
        }
    }
}

// Hook into the standard check lifecycle so `./gradlew check` includes the gate
tasks.named("check") {
    dependsOn("checkGeneratedFileSizes")
}
