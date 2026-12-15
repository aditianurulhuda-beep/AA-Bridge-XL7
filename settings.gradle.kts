pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AA-Bridge XL7"
include(":app")

// Build cache: local always on (org.gradle.caching=true in gradle.properties).
// A remote HTTP build cache joins only when configured, so plain local and CI
// builds keep working with no cache server provisioned:
//   BUILD_CACHE_URL=https://cache.example.com/ ./gradlew assembleDebug
//   ./gradlew assembleDebug -PbuildCacheRemoteUrl=https://cache.example.com/ -PbuildCacheRemotePush=true
// Credentials come from BUILD_CACHE_USERNAME / BUILD_CACHE_PASSWORD. Push
// stays off unless BUILD_CACHE_PUSH=true (or -PbuildCacheRemotePush=true), so
// contributor/fork builds can read but never write the shared cache. In CI the
// URL/credentials are fed from repository variables/secrets (see
// .github/workflows/android-ci.yml).
buildCache {
    local {
        isEnabled = true
    }
    val remoteUrl = providers.environmentVariable("BUILD_CACHE_URL").orNull?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty("buildCacheRemoteUrl").orNull?.takeIf { it.isNotBlank() }
    if (remoteUrl != null) {
        remote<HttpBuildCache> {
            url = uri(remoteUrl)
            isPush = providers.environmentVariable("BUILD_CACHE_PUSH").orNull == "true" ||
                providers.gradleProperty("buildCacheRemotePush").orNull == "true"
            credentials {
                username = providers.environmentVariable("BUILD_CACHE_USERNAME").orNull
                password = providers.environmentVariable("BUILD_CACHE_PASSWORD").orNull
            }
        }
    }
}
