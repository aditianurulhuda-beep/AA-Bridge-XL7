plugins {
    id("com.android.application") version "8.7.3" apply false
    id("com.android.library") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Kotlin 2.0+: the Compose compiler ships inside the Kotlin plugin, so it
    // is applied alongside kotlin-android instead of pinning
    // kotlinCompilerExtensionVersion in the app module.
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("io.gitlab.arturbosch.detekt") version "1.23.8" apply false
}
