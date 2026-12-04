# Keep Android components (manifest-referenced)
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

# Compose
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# MediaCodec / graphics (avoid stripping)
-keep class android.media.** { *; }

# Keep BuildConfig
-keep class dev.aditixl7.BuildConfig { *; }

# Keep enum values (protobuf-style)
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }

# General safety
-dontobfuscate
-keepattributes *Annotation*, Signature, Exceptions, InnerClasses, EnclosingMethod
