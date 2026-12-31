# CPPlayer 安卓 release 的 R8 规则。
#
# 总原则：**只 keep 有真实反射/JNI 绑定的点**。Compose / media3 / Coil / Ktor /
# OkHttp / Voyager 等 AAR 均自带 consumer rules，这里不重复。
# 每条规则都对应一次真实风险盘点（2026-10-04，开 R8 时逐点核实过）。

# ---------------------------------------------------------------------------
# 2. 按方法名的运行时反射
# ---------------------------------------------------------------------------
# MusicBackend.kt / ModuleManager.kt：`provider.javaClass.getMethod("getLoadError")`
# —— 按名字找方法。R8 重命名 getLoadError ⇒ NoSuchMethodException。
# 反射走的是实例的 javaClass（类名无所谓），所以 keepclassmembers 保住方法名即可。
-keepclassmembers class cp.player.** {
    java.lang.String getLoadError();
}

# SyncDiscovery.jvm.kt 的 Class.forName("android.os.Build") 找的是系统类，
# R8 不会重命名 android.**，无需规则。

# ---------------------------------------------------------------------------
# 3. kotlinx.serialization（官方规则，包名替换为本项目 cp.player.**）
# ---------------------------------------------------------------------------
# @Serializable 广布于 sync 协议 / 一起听模型 / 账号存储 / 更新检查等，
# 编译期生成的 `$$serializer` 与 `Companion.serializer()` 是反射入口。
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class cp.player.**$$serializer { *; }
-keepclassmembers class cp.player.** {
    *** Companion;
}
-keepclasseswithmembers class cp.player.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---------------------------------------------------------------------------
# 4. Voyager 返回栈的 Java 序列化
# ---------------------------------------------------------------------------
# Voyager 在安卓上用 Java 序列化保存返回栈（锁屏/切后台触发）。
# proguard-android-optimize.txt 已含 Serializable 通用规则
# （serialVersionUID / writeObject / readObject），这里无需重复；
# core 领域模型实现的 cp.player.core.util.JavaSerializable 沿用默认规则即可。

# ---------------------------------------------------------------------------
# 6. 安卓上不存在的 JDK 类（Ktor）
# ---------------------------------------------------------------------------
# Ktor 的 io.ktor.util.debug.IntellijIdeaDebugDetector 引用 java.lang.management.*
# （JVM 专有，安卓没有）。这只为「IDE 里挂调试器」检测服务，安卓运行时路径
# 根本走不到，-dontwarn 安全。首次开 R8 时由 missing_rules.txt 生成（2026-10-04）。
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean

# core/src/jvmMain 的 WebClientRoutes.jvm.kt（androidMain.dependsOn(jvmMain) ⇒ 也进安卓）
# 用 `ProcessHandle.current().info().command()` 定位「exe 同级 web/」目录。ProcessHandle
# 在 android.jar 里没有 Info 内部类，R8 当成 missing class 直接失败
# （v1.18.3：R8: Missing class java.lang.ProcessHandle$Info）。
# 它只对桌面自托管网页客户端有意义，安卓端调用点包在 runCatching 里、永远走不到该分支，
# -dontwarn 安全。
-dontwarn java.lang.ProcessHandle
-dontwarn java.lang.ProcessHandle$Info

# core/src/jvmMain 的 NativeLibraryLocator（androidMain.dependsOn(jvmMain) ⇒ 也进安卓）
# 用 java.lang.foreign（FFM）调 Win32 `GetModuleFileNameW` 拿 exe 真实路径。FFM 在 JDK 22
# 才转正、android.jar 里**整组都没有**，R8 当 missing class 直接失败
# （v2.0.2：R8: Missing class java.lang.foreign.Arena / MemorySegment / ValueLayout$OfByte …）。
# 它只在 Windows 桌面走：windowsModuleFile() 第一行按 `os.name` 早退，安卓端永远到不了，
# -dontwarn 安全（与上面 ProcessHandle 同一条理由）。
-dontwarn java.lang.foreign.**

# ---------------------------------------------------------------------------
# 5. 崩溃可定位性：保留行号（retrace 可映射回源行）
# ---------------------------------------------------------------------------
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# 7. QuickJS 脚本引擎（Android 与桌面统一的 JS 运行时，替代旧的 Mozilla Rhino）
# ---------------------------------------------------------------------------
-keep class com.dokar.quickjs.** { *; }
-keepclasseswithmembernames class com.dokar.quickjs.** { native <methods>; }

# ---------------------------------------------------------------------------
# 8. 歌词对外投放的第三方 SDK
# ---------------------------------------------------------------------------
# 这三个 AAR 都是**跨进程 / 被外部进程按名字找**的契约类，混淆掉任何一个都会
# 变成「编译能过、运行时对方收不到」——最难查的一类问题。
#
#  - 词幕（Lyricon）：AIDL 生成的 Stub/Proxy 类名与 Parcelable 字段名参与跨进程封送；
#    另外它的 Provider 模型（Song / RichLyricLine / LyricWord）会被词幕侧反序列化。
#  - SuperLyric：`com.hchen.superlyricapi.**` 是发布者/接收方共用的契约，且
#    SuperLyricHelper 通过隐藏的 `android.os.ServiceManager` 找系统服务。
#  - Lyric Getter：`cn.lyric.getter.api.**` 会被 Xposed 模块按**类名+成员名** hook，
#    改名等于把 hook 点弄丢。
#
# ⚠️ 这三条是「协议名字」而不是「实现细节」，改动它们前先确认对方进程也能跟着改。
-keep class io.github.proify.lyricon.** { *; }
-dontwarn io.github.proify.lyricon.**
-keep class com.hchen.superlyricapi.** { *; }
-dontwarn com.hchen.superlyricapi.**
-keep class cn.lyric.getter.api.** { *; }
-dontwarn cn.lyric.getter.api.**
# SuperLyricApi 引用了隐藏框架类（见 LyriconBridge 的注释）；缺失只是该路径不可用，
# 不是必需依赖。
-dontwarn android.os.ServiceManager

# HyperOS 焦点通知：载荷由 focus-api 生成 JSON（`miui.focus.*` 键），
# 模型类参与 kotlinx.serialization 的序列化 ⇒ 保留其 serializer 与字段名。
-keep class com.xzakota.hyper.notification.** { *; }
-keepclassmembers class com.xzakota.hyper.notification.** {
    *** Companion;
    *** serializer(...);
}
-dontwarn com.xzakota.hyper.notification.**

# 超级岛前台服务由 AndroidManifest 按全限定名实例化，必须保留。
-keep class cp.player.app.platform.lyricpush.XiaomiSuperIslandLyricService { *; }

# ---------------------------------------------------------------------------
# 9. Shizuku（超级岛歌词的 XMSF 断网隔离）
# ---------------------------------------------------------------------------
# - UserService 类由 **Shizuku 服务器在另一个进程里按全限定名反射实例化**
#   （构造签名必须是 `(Context)`），类名一混淆就永远绑不上 keepalive。
# - `ShizukuProvider` 由清单按全限定名引用。
# - Shizuku / HiddenApiBypass 内部大量走反射（`ServiceManager.getService`、
#   `Class.getDeclaredField("TRANSACTION_…")`、`MethodHandle`），逐类 keep 最省心。
-keep class cp.player.app.platform.lyricpush.ShizukuKeepAliveService { *; }
-keep class rikka.shizuku.ShizukuProvider { *; }
-keep class rikka.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
# Shizuku api 引用了若干只在 Shizuku 运行时存在的服务端类；缺失只是对应路径不可用，
# 不是必需依赖。不 -dontwarn 的话 R8 会当**硬错误**直接失败。
-dontwarn moe.shizuku.**
-dontwarn rikka.shizuku.**
-dontwarn org.lsposed.hiddenapibypass.**
# XmsfFirewall references compile-only boot-classpath firewall stubs directly so Android 16
# reflection omissions cannot break HyperOS Super Island XMSF isolation.
-dontwarn android.net.IConnectivityManager
-dontwarn android.net.IConnectivityManager$Stub
-dontwarn android.os.INetworkManagementService
-dontwarn android.os.INetworkManagementService$Stub

# ---------------------------------------------------------------------------
# 11. Sentry NDK (libsentry 原生崩溃监控)
# ---------------------------------------------------------------------------
-keep class io.sentry.android.ndk.** { *; }
-dontwarn io.sentry.android.ndk.**



# FlickEngine：JNI 名称在 Rust 导出符号中写死，不能混淆或删除。
-keep class cp.player.engine.RustEngine {
    native <methods>;
}

# Glance AppWidget 回调与接收器由系统 / Glance 反射实例化。
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { <init>(); }
-keep class cp.player.app.widget.** { *; }

