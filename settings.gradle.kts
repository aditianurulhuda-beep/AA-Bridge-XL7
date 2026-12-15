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
    val remoteUrl = providers.environmentVariable("BUILD_CACHE_URL").getOrNull()?.takeIf { it.isNotBlank() }
        ?: providers.gradleProperty("buildCacheRemoteUrl").getOrNull()?.takeIf { it.isNotBlank() }
    if (remoteUrl != null) {
        remote<HttpBuildCache> {
            url = uri(remoteUrl)
            // Push is enabled by EITHER source (env var or gradle property)
            // set to "true" (case-insensitive); unset/false means read-only.
            isPush = providers.environmentVariable("BUILD_CACHE_PUSH").getOrNull().equals("true", ignoreCase = true) ||
                providers.gradleProperty("buildCacheRemotePush").getOrNull().equals("true", ignoreCase = true)
            // Only configure credentials when both are present: setting null
            // credentials would be captured by the configuration cache and
            // could go stale if the env vars are set on a later build.
            val cacheUsername = providers.environmentVariable("BUILD_CACHE_USERNAME").getOrNull()
            val cachePassword = providers.environmentVariable("BUILD_CACHE_PASSWORD").getOrNull()
            if (cacheUsername != null && cachePassword != null) {
                credentials {
                    username = cacheUsername
                    password = cachePassword
                }
            }
        }
    }
}
