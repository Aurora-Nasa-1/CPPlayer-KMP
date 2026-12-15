package cp.player.app.platform;

import dev.nucleusframework.window.tao.ffi.NativeTaoGlBridge;

/**
 * 访问 Nucleus {@code NativeTaoGlBridge} 无窗口 GLES 上下文入口的 Java 桥接。
 *
 * <p>{@code NativeTaoGlBridge} 在 JVM 字节码层为 {@code public final class}，仅 Kotlin
 * 元数据标记为 {@code internal}。通过 Java 直接调用可绕开 Kotlin 编译期可见性限制，
 * 同时无需反射与额外 GraalVM reachability 配置。</p>
 */
final class NucleusHeadlessGlAccess {

    private NucleusHeadlessGlAccess() {}

    static long ensureHeadlessContextAndGetProcFn() {
        if (!NativeTaoGlBridge.INSTANCE.isLoaded()) {
            return 0L;
        }
        if (!NativeTaoGlBridge.nativeEnsureHeadlessContext()) {
            return 0L;
        }
        return NativeTaoGlBridge.nativeEglGetProcFn();
    }
}
