# ---------------------------------------------------------------------------
# Lumen 1.4.4 · R8 规则
#
# 三类东西必须原样保留，否则 release 包会「装得上、一连就崩」：
#   1. JNI 类：native 方法的符号名是 Java_com_lumen_network_core_GoEngine_nativeXxx，
#      类名或方法名被混淆，System.loadLibrary 之后一次调用就 UnsatisfiedLinkError。
#   2. 系统按名字实例化的组件：VpnService / TileService / Receiver / Activity。
#   3. WireGuard 的 GoBackend：它通过 JNI 回调 Kotlin，类名与成员都按反射查找。
# ---------------------------------------------------------------------------

-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# JNI：Go 引擎门面
-keep class com.lumen.network.core.GoEngine {
    native <methods>;
    *;
}
-keepnames class com.lumen.network.core.GoEngine

# JNI：WireGuard userspace 后端 + 配置解析
-keep class com.wireguard.** { *; }
-keepnames class com.wireguard.**
-dontwarn com.wireguard.**

# Application 子类：Manifest 里 android:name=".LumenApp"
-keep class com.lumen.network.LumenApp { *; }

# 系统组件（Manifest 里按类名启动）
-keep class com.lumen.network.MainActivity { *; }
-keep class com.lumen.network.core.LumenVpnService { *; }
-keep class com.lumen.network.core.LumenTileService { *; }
-keep class com.lumen.network.core.BootReceiver { *; }

# 数据层：JSON 反射与 DataStore 序列化按字段名取值
-keep class com.lumen.network.data.** { *; }
-keepclassmembers class com.lumen.network.data.** { *; }

# 协程 / DataStore / Compose 的常规豁免
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.datastore.**
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# 去掉 release 包里不该出现的日志（保留 ERROR/WARN 级别的现场信息）
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
