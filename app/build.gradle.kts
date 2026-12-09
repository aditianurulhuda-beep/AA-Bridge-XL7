import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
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

detekt {
    buildUponDefaultConfig = true
    allRules = false
}

android {
    namespace = "dev.aditixl7"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aditianurulhuda.aaxl7"
        minSdk = 29
        targetSdk = 34
        versionCode = 24
        versionName = "1.4.0"
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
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

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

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

    // Unique APK name per commit so downloaded debug builds never overwrite each other,
    // e.g. AA-Bridge-a46ec9eb.apk (matches the name testers send back).
    // Release keeps the generic AGP name (app-release.apk) and is published to GitHub
    // Releases as AA-Bridge-XL7.apk for a stable download URL.
    applicationVariants.configureEach {
        val isDebug = buildType.name == "debug"
        outputs.configureEach {
            val output = this as? com.android.build.gradle.internal.api.ApkVariantOutputImpl
            if (isDebug) {
                output?.outputFileName = "AA-Bridge-${gitSha(8)}.apk"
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
    implementation(project(":protocol"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.11.0")

    // Compose UI smoke tests + Robolectric (JVM, no emulator) — Lapisan B
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.12.2")
}
