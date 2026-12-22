# ---------------------------------------------------------------------------
# Lumen 1.6.2 - R8 rules
#
# Three categories must be kept verbatim, otherwise the release build installs
# but crashes on the first call:
#   1. JNI classes: native method symbols are Java_com_lumen_network_core_GoEngine_nativeXxx;
#      if class or method names are obfuscated, the first call after System.loadLibrary
#      throws UnsatisfiedLinkError.
#   2. Components instantiated by name by the system: VpnService / TileService / Receiver / Activity.
#   3. Data layer: JSON is read by field names.
# ---------------------------------------------------------------------------

-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# JNI: Go engine facade
-keep class com.lumen.network.core.GoEngine {
    native <methods>;
    *;
}
-keepnames class com.lumen.network.core.GoEngine

# Application subclass referenced as android:name=".LumenApp" in the manifest
-keep class com.lumen.network.LumenApp { *; }

# System components started by class name from the manifest
-keep class com.lumen.network.MainActivity { *; }
-keep class com.lumen.network.core.LumenVpnService { *; }
-keep class com.lumen.network.core.LumenTileService { *; }
-keep class com.lumen.network.core.BootReceiver { *; }

# Data layer: JSON reflection and DataStore serialization use field names
-keep class com.lumen.network.data.** { *; }
-keepclassmembers class com.lumen.network.data.** { *; }

# Standard exemptions for coroutines / DataStore / Compose
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.datastore.**
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# Strip verbose logging from release builds (keep ERROR/WARN context)
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}