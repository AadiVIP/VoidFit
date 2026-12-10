import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// ---------------------------------------------------------------------------
// Release signing — resolved from the environment or a gitignored properties
// file, and *never* from anything committed.
//
// A contributor who clones this repo has no key, and that must not be an error:
// absent credentials simply mean `assembleRelease` emits an unsigned APK instead
// of failing at configuration time.
//
// Precedence: environment variable, then keystore.properties. Env wins so a
// one-off build can override a checked-out file without editing it.
// ---------------------------------------------------------------------------

fun loadKeystoreProperties(): Properties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) {
        file.inputStream().use { stream -> load(stream) }
    }
}

val keystoreProperties: Properties by lazy { loadKeystoreProperties() }

/**
 * Reads one credential: environment variable first, then the properties file.
 * Blank values count as absent so an empty `storePassword=` line cannot produce
 * a half-configured signing config.
 */
fun signingValue(envName: String, propertyName: String): String? {
    System.getenv(envName)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return keystoreProperties.getProperty(propertyName)?.trim()?.takeIf { it.isNotEmpty() }
}

val releaseStoreFile = signingValue("VOIDFIT_KEYSTORE_PATH", "storeFile")
val releaseStorePassword = signingValue("VOIDFIT_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("VOIDFIT_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("VOIDFIT_KEY_PASSWORD", "keyPassword")

/**
 * Resolves a keystore path from configuration into a real file.
 *
 * Gradle's `file()` does not expand `~`, and a `~/keys/...` value would silently
 * resolve to `<repo>/~/keys/...` — a path that never exists. Handling it here
 * means the README can document the shell-style form people actually type.
 */
fun resolveKeystore(rawPath: String): File {
    val expanded = when {
        rawPath == "~" -> System.getProperty("user.home")
        rawPath.startsWith("~/") -> System.getProperty("user.home") + rawPath.substring(1)
        else -> rawPath
    }
    return rootProject.file(expanded)
}

val releaseKeystorePath = releaseStoreFile?.let { resolveKeystore(it) }

// A path was supplied but the file is not there: that is a mistake worth
// shouting about, not something to silently downgrade to unsigned.
if (releaseKeystorePath != null && !releaseKeystorePath.isFile) {
    logger.warn(
        "VoidFit: release keystore not found at '${releaseKeystorePath.absolutePath}'. " +
            "The release build will be UNSIGNED.",
    )
}

val signingCredentialCount = listOfNotNull(
    releaseKeystorePath?.takeIf { it.isFile },
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).size
if (signingCredentialCount in 1..3) {
    logger.warn(
        "VoidFit: incomplete release signing credentials ($signingCredentialCount of 4). " +
            "Needed: VOIDFIT_KEYSTORE_PATH/VOIDFIT_STORE_PASSWORD/VOIDFIT_KEY_ALIAS/" +
            "VOIDFIT_KEY_PASSWORD, or storeFile/storePassword/keyAlias/keyPassword in " +
            "keystore.properties. The release build will be UNSIGNED.",
    )
}

val hasReleaseSigning = signingCredentialCount == 4

// ---------------------------------------------------------------------------
// ABI splits
//
// Guarded by `-PabiSplits=true` rather than always-on, because a plain
// `./gradlew assembleDebug` must keep producing one installable `app-debug.apk`.
// `providers.gradleProperty` is the configuration-cache-safe way to read a
// command-line property; `project.hasProperty` is not.
//
// Only the two current Android ABIs are split. x86/x86_64 are deliberately
// excluded: they exist in this app only because a couple of dependencies ship
// emulator slices, no real phone uses them, and shipping them would add tens of
// megabytes to a release download for developer convenience alone. The universal
// APK remains as the fallback for anything unusual.
// ---------------------------------------------------------------------------

val abiSplitsRequested: Boolean = providers.gradleProperty("abiSplits")
    .map { it.trim().toBoolean() }
    .getOrElse(false)

android {
    namespace = "com.voidstack.fitness"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.voidstack.fitness"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        // Only registered when every credential is present, so `assembleRelease`
        // on a fresh clone has no signingConfig at all and Android Gradle Plugin
        // falls through to an unsigned APK rather than a configuration error.
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystorePath
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // v1 (JAR) is still needed by a handful of API 26 devices that
                // predate v2 verification; v3+v4 cover modern Android.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
        }
    }

    // ABI splits, opt-in via `-PabiSplits=true`.
    //
    // `isEnable` reads the graded property, so a debug build (and a release build
    // without the flag) still emits exactly one APK. `isUniversalApk` adds the
    // all-ABI fallback next to the two per-ABI APKs.
    splits {
        abi {
            isEnable = abiSplitsRequested
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:data"))

    // Core AndroidX
    implementation(libs.core.ktx)
    implementation(libs.appcompat)
    implementation(libs.splashscreen)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.material3.window.size)
    debugImplementation(libs.compose.ui.tooling)

    // Coroutines / serialization
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.collections.immutable)

    // DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)

    // Data / paging / work
    implementation(libs.datastore.preferences)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.work.runtime.ktx)

    // Networking
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.logging)

    // Health Connect
    implementation(libs.health.connect.client)

    // Camera + scanning
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.guava.listenablefuture)
    implementation(libs.zxing.core)
    implementation(libs.mlkit.text.recognition)

    // Security
    implementation(libs.security.crypto)

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.espresso.core)
}
