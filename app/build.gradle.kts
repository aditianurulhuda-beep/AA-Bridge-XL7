import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.gitlab.arturbosch.detekt")
}

/** Release signing comes from the gitignored keystore.properties. Without it, release builds come out unsigned. */
val releaseKeys = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

/** Short commit this build was made from, written to the diagnostic log and the APK name. */
fun gitSha(short: Int = 10): String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short=$short", "HEAD") }.standardOutput.asText.get().trim()
}.getOrDefault("unknown")

/** Computed once per build invocation instead of once per variant/output. */
val buildGitSha = gitSha()
val apkGitSha = gitSha(8)

detekt {
    buildUponDefaultConfig = true
    allRules = false
    // Dead-code rules (UnusedPrivateMember/Property/Parameter/Class) only run
    // with type resolution, so CI must use detektMain/detektDebug rather than
    // the plain detekt task. Baseline keeps the pre-existing debt (magic
    // numbers, long methods...) from blocking the build; anything NEW fails.
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    baseline = rootProject.file("config/detekt/baseline.xml")
}

// The plugin's plain `detekt` task has no type resolution: the unused-* rules
// can't run there, and it only repeats the style debt already in the baseline.
// It is replaced by `detektDebug` / `detektMain` (see .github/workflows/android-ci.yml).
tasks.named("detekt") { enabled = false }

android {
    namespace = "dev.aditixl7"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aditianurulhuda.aaxl7"
        minSdk = 29
        targetSdk = 34
        versionCode = 38
        versionName = "1.7.2"
        buildConfigField("String", "GIT_SHA", "\"$buildGitSha\"")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    // No composeOptions.kotlinCompilerExtensionVersion: Kotlin 2.0.21's
    // built-in Compose compiler (org.jetbrains.kotlin.plugin.compose above)
    // replaces the separately pinned extension compiler.

    signingConfigs {
        // Committed on purpose (see .gitignore) so every debug build --
        // local, CI, anyone's machine -- signs with the same key. Without
        // this, each environment's auto-generated ~/.android/debug.keystore
        // differs, so swapping a locally-built APK for a CI-built one (or
        // vice versa) fails to install with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeys != null) create("release") {
            // storeFile is relative to project root (keystore lives at root, not in app/)
            storeFile = rootProject.file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            // Differentiate the debug install from the release one so both can
            // coexist on the same device (release keeps com.aditianurulhuda.aaxl7).
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "AA XL7 (Debug)")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // NOTE: migrating this to androidComponents.onVariants is still deferred —
    // kept as-is through the AGP 8.7.3 upgrade (verified working there) so the
    // byte-identical debug APK name cannot regress; revisit on a future AGP bump.
    // Unique APK name per commit so downloaded debug builds never overwrite each other,
    // e.g. AA-Bridge-a46ec9eb.apk (matches the name testers send back).
    // Release keeps the generic AGP name (app-release.apk) and is published to GitHub
    // Releases as AA-Bridge-XL7.apk for a stable download URL.
    applicationVariants.configureEach {
        val isDebug = buildType.name == "debug"
        outputs.configureEach {
            val output = this as? com.android.build.gradle.internal.api.ApkVariantOutputImpl
            if (isDebug) {
                output?.outputFileName = "AA-Bridge-$apkGitSha.apk"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}


dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
    // Google Play Services Location for FusedLocationProviderClient (speedometer GPS)
    implementation("com.google.android.gms:play-services-location:21.2.0")
    // BOM 2024.09.x (Compose 1.7.3) is the line paired with Kotlin 2.0.20+'s
    // built-in Compose compiler; BOM 2024.06 predates it.
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.11.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")

    // Compose UI smoke tests + Robolectric (JVM, no emulator) — Lapisan B
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.12.2")
}
