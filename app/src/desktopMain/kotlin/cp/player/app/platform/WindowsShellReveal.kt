package cp.player.app.platform

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets

/**
 * Windows 上「在资源管理器中定位文件」的原生实现。
 *
 * ## 为什么不再用 `explorer.exe /select,<path>`
 *
 * `ProcessBuilder` 在参数含空格时会**给整个参数套上双引号**，实际命令行变成
 * `explorer.exe "/select,C:\...\a b.mp3"`。资源管理器认不出被引号包住的 `/select,`，
 * 于是退回打开默认的「文档」文件夹 —— 本地歌曲路径几乎都带空格（歌名、歌手名、
 * 用户名目录），表现就是点「在文件管理器中打开」永远弹文档界面。不带空格的路径
 * 才碰巧正常。
 *
 * 直接调 shell32 的 `SHOpenFolderAndSelectItems` 不经过命令行解析：路径里的空格、
 * 逗号、Unicode 都原样生效，而且会复用已打开的资源管理器窗口。
 *
 * ## 平台细节
 *
 * - `ILCreateFromPathW` 把文件系统路径转成 PIDL，`SHOpenFolderAndSelectItems(pidl, 0, null, 0)`
 *   会打开父目录并选中该项，`ILFree` 释放 PIDL。
 * - Shell API 要求线程已初始化 COM：这里以 STA（`COINIT_APARTMENTTHREADED`）初始化，
 *   若是 `S_OK` / `S_FALSE` 则配对 `CoUninitialize`；`RPC_E_CHANGED_MODE` 说明线程
 *   已被其他组件按别的套间初始化过，照样可以调用。
 *
 * ⚠️ 新增的 FFM downcall 签名已登记在 `app/graalvm/reachability-metadata.json`：
 * `SHOpenFolderAndSelectItems` → `jint(void*, jint, void*, jint)`（其余
 * `ILCreateFromPathW` / `ILFree` / `CoInitializeEx` / `CoUninitialize` 已有登记）。
 */
internal object WindowsShellReveal {

    private const val COINIT_APARTMENTTHREADED = 2
    private const val S_OK = 0
    private const val S_FALSE = 1

    /**
     * 打开 [path] 所在目录并选中它；失败返回 false（不抛异常）。
     *
     * [path] 需为 Windows 绝对路径（反斜杠），调用方传 `File.absolutePath` 即可。
     */
    fun reveal(path: String): Boolean = runCatching {
        val linker = Linker.nativeLinker()
        Arena.ofConfined().use { arena ->
            val shell32 = SymbolLookup.libraryLookup("shell32", arena)
            val ole32 = SymbolLookup.libraryLookup("ole32", arena)

            val coInitializeEx = down(
                linker, ole32, "CoInitializeEx",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
            )
            val coUninitialize = linker.downcallHandle(
                ole32.find("CoUninitialize").orElseThrow(),
                FunctionDescriptor.ofVoid(),
            )
            val createPidl = down(
                linker, shell32, "ILCreateFromPathW",
                ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )
            val openFolderAndSelect = down(
                linker, shell32, "SHOpenFolderAndSelectItems",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
            )
            val freePidl = linker.downcallHandle(
                shell32.find("ILFree").orElseThrow(),
                FunctionDescriptor.ofVoid(ValueLayout.ADDRESS),
            )

            val coInit = coInitializeEx.invokeWithArguments(MemorySegment.NULL, COINIT_APARTMENTTHREADED) as Int
            val shouldUninitialize = coInit == S_OK || coInit == S_FALSE
            try {
                val widePath = (path + "\u0000").toByteArray(StandardCharsets.UTF_16LE)
                val pathSeg = arena.allocateFrom(ValueLayout.JAVA_BYTE, *widePath)
                val pidl = createPidl.invokeWithArguments(pathSeg) as? MemorySegment ?: return@use false
                if (pidl.address() == 0L) return@use false
                try {
                    val hr = openFolderAndSelect.invokeWithArguments(pidl, 0, MemorySegment.NULL, 0) as Int
                    hr == S_OK
                } finally {
                    freePidl.invokeWithArguments(pidl)
                }
            } finally {
                if (shouldUninitialize) coUninitialize.invokeWithArguments()
            }
        }
    }.getOrDefault(false)

    private fun down(
        linker: Linker,
        library: SymbolLookup,
        name: String,
        returnType: java.lang.foreign.MemoryLayout,
        vararg parameterTypes: java.lang.foreign.MemoryLayout,
    ): MethodHandle = linker.downcallHandle(
        library.find(name).orElseThrow(),
        FunctionDescriptor.of(returnType, *parameterTypes),
    )
}
