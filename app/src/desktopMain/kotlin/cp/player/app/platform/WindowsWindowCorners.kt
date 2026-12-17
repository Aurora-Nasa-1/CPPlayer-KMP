package cp.player.app.platform

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * 通过 FFM 调用 DWM 为无边框 `WS_POPUP` 主窗口启用 Windows 11 圆角（`DWMWCP_ROUND`）。
 * 按进程 ID 遍历顶层窗口而非标题查找（标题会随曲目变化）。
 *
 * ⚠️ 新增或修改 downcall 签名必须同步登记到 `app/graalvm/reachability-metadata.json`
 * 的 `foreign.downcalls`，否则 GraalVM Native Image 中会抛 `MissingForeignRegistrationError`。
 */
internal object WindowsWindowCorners {

    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWCP_ROUND = 2
    private const val GW_HWNDNEXT = 2
    private const val CORNER_PREFERENCE_BYTES = 4

    /**
     * 认定为主窗口的最小边长（物理像素），用于跳过 Tao 创建的 16×16 `Tao Thread Event Target`
     * 顶层窗口，避免重试循环提前退出而主窗口仍停留在直角。
     */
    private const val MIN_APP_WINDOW_SIZE = 96

    /** 启动时成功过就不再重复尝试（`Main.kt` 会带重试调用）。 */
    private var applied = false

    /**
     * 启动时应用一次圆角，返回**是否真的改到了至少一个窗口**。
     *
     * 返回 `false` 通常只有一个原因：窗口此刻还没真正 map 出来（`IsWindowVisible` 为假就
     * 找不到句柄）。调用方据此决定要不要重试。
     *
     * 失败一律**吞掉异常**：圆角是纯外观，拿不到就当直角用，绝不能因此让应用起不来。
     */
    fun applyRoundCorners(force: Boolean = false): Boolean {
        if (applied && !force) return true
        if (!isWindows()) {
            applied = true
            return true
        }
        val changed = runCatching { applyCornerPreference(DWMWCP_ROUND) }
            .onFailure {
                println("[WindowsWindowCorners] 未能应用 DWM 圆角（不影响功能，窗口保持直角）：$it")
            }
            .getOrDefault(0)
        if (changed > 0) applied = true
        return changed > 0
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** 返回成功改到的窗口数。 */
    private fun applyCornerPreference(preference: Int): Int = Arena.ofConfined().use { arena ->
        val linker = Linker.nativeLinker()
        val user32 = SymbolLookup.libraryLookup("user32", arena)
        val dwmapi = SymbolLookup.libraryLookup("dwmapi", arena)

        val getTopWindow = downcall(
            linker, user32, "GetTopWindow", ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG,
        )
        val getWindow = downcall(
            linker, user32, "GetWindow", ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT,
        )
        val isWindowVisible = downcall(
            linker, user32, "IsWindowVisible", ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG,
        )
        val getWindowRect = downcall(
            linker, user32, "GetWindowRect",
            ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS,
        )
        val getWindowThreadProcessId = downcall(
            linker, user32, "GetWindowThreadProcessId",
            ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS,
        )
        val setCornerPreference = downcall(
            linker, dwmapi, "DwmSetWindowAttribute",
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
        )
        val getCornerPreference = downcall(
            linker, dwmapi, "DwmGetWindowAttribute",
            ValueLayout.JAVA_INT,
            ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
        )

        val myPid = ProcessHandle.current().pid().toInt()
        val pidOut = arena.allocate(ValueLayout.JAVA_INT)
        val preferenceValue = arena.allocate(ValueLayout.JAVA_INT)
        preferenceValue.set(ValueLayout.JAVA_INT, 0, preference)
        // RECT = 4 × LONG，按 int 布局（Win32 RECT 的四个字段都是 LONG）。
        val rect = arena.allocate(ValueLayout.JAVA_INT.byteSize() * 4)
        val readBack = arena.allocate(ValueLayout.JAVA_INT)

        var changed = 0
        // ⚠️ HWND 在这些描述符里是 JAVA_LONG（不是 ADDRESS），所以 NULL 必须写成 0L。
        // 传 `MemorySegment.NULL` 会在 invokeWithArguments 的类型转换里抛
        // `ClassCastException: NativeMemorySegmentImpl cannot be cast to Number` —— 而且
        // 外层 runCatching 会把它吞掉，表现成「静默不生效」，很难查。
        var hwnd = getTopWindow.invokeWithArguments(0L) as Long
        while (hwnd != 0L) {
            // 只认领自己的窗口，并且必须是「像窗口的」窗口：不可见的辅助窗口、以及
            // Tao 的 16×16 事件窗口都不需要（也不该）被改。
            val visible = (isWindowVisible.invokeWithArguments(hwnd) as Int) != 0
            val hasRect = (getWindowRect.invokeWithArguments(hwnd, rect) as Int) != 0
            if (visible && hasRect) {
                val width = rect.get(ValueLayout.JAVA_INT, 8) - rect.get(ValueLayout.JAVA_INT, 0)
                val height = rect.get(ValueLayout.JAVA_INT, 12) - rect.get(ValueLayout.JAVA_INT, 4)
                getWindowThreadProcessId.invokeWithArguments(hwnd, pidOut)
                if (pidOut.get(ValueLayout.JAVA_INT, 0) == myPid &&
                    width >= MIN_APP_WINDOW_SIZE && height >= MIN_APP_WINDOW_SIZE
                ) {
                    val hr = setCornerPreference.invokeWithArguments(
                        hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, preferenceValue, CORNER_PREFERENCE_BYTES,
                    ) as Int
                    // S_OK == 0；非 0 说明这个窗口不吃这一套（例如系统还没合成它），跳过即可。
                    //
                    // ⚠️ 光看返回值不够：Tao 会在首帧 / 真正 map 之后把偏好写回 DONOTROUND，
                    // 这时 S_OK 但设置已经被覆盖。必须读回确认，否则重试循环会以为
                    // 「已经生效」而提前退出（圆角照样没有）。
                    if (hr == 0) {
                        readBack.set(ValueLayout.JAVA_INT, 0, -1)
                        getCornerPreference.invokeWithArguments(
                            hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, readBack, CORNER_PREFERENCE_BYTES,
                        )
                        if (readBack.get(ValueLayout.JAVA_INT, 0) == preference) changed++
                    }
                }
            }
            hwnd = getWindow.invokeWithArguments(hwnd, GW_HWNDNEXT) as Long
        }
        changed
    }

    /**
     * Kotlin 用不了 `MethodHandle.invoke` 的签名多态，只能走 `invokeWithArguments`
     * （参数装箱、返回 `Object` 再转型）。这里只调用个位数次，性能无关紧要。
     */
    private fun downcall(
        linker: Linker,
        library: SymbolLookup,
        name: String,
        returns: MemoryLayout,
        vararg parameters: MemoryLayout,
    ): MethodHandle = linker.downcallHandle(
        library.find(name).orElseThrow(),
        FunctionDescriptor.of(returns, *parameters),
    )
}
