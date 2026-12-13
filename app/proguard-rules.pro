# Preserve generic signatures, annotations and inner classes for Gson & kotlinx.serialization
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,*Annotation*

# ZeroTier native JNI bridge (ZT_jnicache.cpp looks up classes/methods/enums by exact name)
-keep class com.zerotier.sdk.** { *; }

# ZeroTier persisted JSON data models (Gson reflection)
-keep class io.legado.app.feature.zerotier.data.** { *; }

# Template persisted configuration & theme package JSON models (Gson reflection)
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class io.legado.app.domain.model.** { *; }
-keep class io.legado.app.help.config.SavedTheme { *; }
-keep class io.legado.app.help.config.ThemePackageManifest { *; }
-keep class io.legado.app.help.config.ThemePackageAssets { *; }

# Bytecode-rewritten Mochi Backdrop compatibility shim (see app/mochi-compat.gradle)
-keep class io.legado.app.ui.widget.components.mochi.MochiBackdropCompat { *; }

# Navigation 3 @Serializable NavKeys
-keepclassmembers class * implements androidx.navigation3.runtime.NavKey {
    public static final ** Companion;
}
-keep,includedescriptorclasses class io.legado.app.ui.main.**$$serializer { *; }

# Quick Settings TileService slots
-keep class io.legado.app.feature.zerotier.tiles.ZeroTierTileService$* { *; }

# Aggressive R8 size & DEX string-pool optimizations
-allowaccessmodification
-repackageclasses 'o'

# Strip verbose/debug logs and Kotlin null-check parameter-name strings in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
}

# Prevent R8 warnings from optional desktop/JVM references in KMP UI libraries
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.jetbrains.skiko.**
-dontwarn org.slf4j.**
-dontwarn sun.misc.Unsafe
