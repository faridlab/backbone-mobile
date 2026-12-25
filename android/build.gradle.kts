import com.android.build.api.variant.BuildConfigField
import org.gradle.jvm.toolchain.JavaLanguageVersion
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.kotlin.android)
}

kotlin {
    jvmToolchain(17)
}

// Configure Java toolchain explicitly for Android tasks
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

// Per-developer settings. Gradle does not read local.properties by itself.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// A Gradle property (-P on the command line, or ORG_GRADLE_PROJECT_<name> on a build server)
// wins over local.properties, so one build can override a developer's own settings.
fun setting(name: String): String? =
    (project.findProperty(name) as String? ?: localProperties.getProperty(name))?.takeIf { it.isNotBlank() }

// What a product calls itself, in a file this skeleton does not have, so its clones take updates without conflicts.
val product = Properties().apply {
    val file = rootProject.file("product.properties")
    if (file.exists()) file.reader().use { load(it) }
}

android {
    namespace = "id.startapp"
    compileSdk = 37

    defaultConfig {
        // The app's identity in the store: it can never change once published.
        applicationId = product.getProperty("APP_ID") ?: "id.startapp"
        minSdk = 24
        targetSdk = 36
        // The store refuses an upload whose code is not higher than the last one.
        versionCode = product.getProperty("APP_VERSION_CODE")?.toInt() ?: 1
        versionName = product.getProperty("APP_VERSION_NAME") ?: "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "GRPC_WEB_URL", "\"${setting("GRPC_WEB_URL") ?: "http://10.0.2.2:50051"}\"")

        // Google Maps API key: set GOOGLE_MAPS_API_KEY in local.properties.
        // Get your API key from: https://console.cloud.google.com/apis/credentials
        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] = setting("GOOGLE_MAPS_API_KEY") ?: ""

        // The name under the icon, and the scheme of the addresses that open the app.
        manifestPlaceholders["APP_NAME"] = product.getProperty("APP_NAME") ?: "@string/app_name"
        manifestPlaceholders["APP_URL_SCHEME"] = product.getProperty("APP_URL_SCHEME") ?: "mobileapp"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
            applicationIdSuffix = ".debug"
            // Default: 10.0.2.2 = host machine from Android emulator
            // For physical devices, set API_BASE_URL in local.properties
            buildConfigField("String", "API_BASE_URL", "\"${setting("API_BASE_URL") ?: "http://10.0.2.2:3000"}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // composeOptions not needed with Kotlin 2.0+ and Compose Compiler plugin

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    dependencies {
        // Project dependency
        implementation(project(":shared"))

        // Compose
        implementation(libs.compose.material3)
        implementation(libs.androidx.activity.compose)

        // AndroidX
        implementation(libs.androidx.core.ktx)

        // Koin
        implementation(libs.koin.android)

        // Decompose (navigation)
        implementation(libs.decompose)
        implementation(libs.decompose.compose)

        // Testing
        testImplementation(libs.kotlin.test)
        androidTestImplementation(libs.androidx.test.junit)
        androidTestImplementation(libs.androidx.espresso.core)
    }
}

// A release without its own API address would ship pointing at a server that is not yours, so
// it must be given one. The check runs only when a release is built; debug builds never see it.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.buildConfigFields?.put(
            "API_BASE_URL",
            provider {
                val url = setting("API_BASE_URL")
                if (url == null || !url.startsWith("https://")) {
                    throw GradleException(
                        "A release build needs API_BASE_URL set to an https:// address, but it is " +
                            "${url ?: "not set"}. Pass -PAPI_BASE_URL=https://... or set it in local.properties."
                    )
                }
                BuildConfigField("String", "\"$url\"", null)
            }
        )
    }
}
