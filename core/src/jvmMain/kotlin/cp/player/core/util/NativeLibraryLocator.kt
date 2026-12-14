package cp.player.core.util

import java.io.File

/**
 * 原生库 / 伴生可执行文件的统一搜索路径。
 *
 * 桌面端有好几处要「在安装目录、开发工作区、持久化目录里找一个 .dll/.so/.dylib」：
 * 音频引擎（`DesktopHiResEngine`）、Sentry（`DesktopMonitoring`）、Crashpad handler。
 * 每处各写一遍曾导致同一份布局知识分散在三处、修一处漏两处（例如 macOS bundle 路径
 * 只在其中一处补齐）。这里只负责**列出候选**，具体加载 / 校验由调用方决定。
 */
object NativeLibraryLocator {

    /** 当前代码包（JAR / classes 目录）所在的目录，通常是 `<install>/app`。 */
    fun codeSourceDir(owner: Class<*>): File? = try {
        owner.protectionDomain?.codeSource?.location?.let { File(it.toURI()) }
    } catch (_: Throwable) {
        null
    }

    /**
     * 当前运行的可执行文件所在目录（`<install>` / `<App>.app/Contents/MacOS`）。
     *
     * Windows 上优先用 Win32 `GetModuleFileNameW`：`ProcessHandle` 在某些启动方式下
     * （快捷方式、被别的进程拉起）拿不到可信路径。取不到再退回 `ProcessHandle`。
     */
    fun executableDir(): File? {
        windowsModuleFile()?.let { return it.parentFile }
        return try {
            var dir: File? = null
            ProcessHandle.current().info().command().ifPresent { exePath ->
                dir = File(exePath).parentFile
            }
            dir
        } catch (_: Throwable) {
            null
        }
    }

    private fun windowsModuleFile(): File? {
        if (!System.getProperty("os.name", "").lowercase().contains("win")) return null
        return try {
            java.lang.foreign.Arena.ofConfined().use { arena ->
                val kernel32 = java.lang.foreign.SymbolLookup.libraryLookup("kernel32", arena)
                val getModuleFileName = java.lang.foreign.Linker.nativeLinker().downcallHandle(
                    kernel32.find("GetModuleFileNameW").orElseThrow(),
                    java.lang.foreign.FunctionDescriptor.of(
                        java.lang.foreign.ValueLayout.JAVA_INT,
                        java.lang.foreign.ValueLayout.ADDRESS,
                        java.lang.foreign.ValueLayout.ADDRESS,
                        java.lang.foreign.ValueLayout.JAVA_INT,
                    ),
                )
                val pathBuf = arena.allocate(1024L)
                val len = getModuleFileName.invokeWithArguments(
                    java.lang.foreign.MemorySegment.NULL, pathBuf, 512,
                ) as Int
                if (len > 0) {
                    File(pathBuf.readUtf16(0, len))
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 从 [offset] 起按 UTF-16LE 读 [chars] 个字符。
     *
     * 不用 `MemorySegment.getString(offset, Charset)`：那个重载是 **JDK 22** 才加的，而本文件在
     * `jvmMain`，android 目标也会编译它（`core` 的 `androidMain` dependsOn `jvmMain`），
     * AGP 的 KMP 库插件解析 `java.lang.foreign` 时用的是**构建机 JDK 的 java.base**——
     * CI 用 JDK 21 编译时直接 `UNRESOLVED_REFERENCE`，本机 JDK 25 却看不出来。
     * 这里只用 `get(OfByte, long)`（JDK 21 就有），逻辑上等价。
     */
    private fun java.lang.foreign.MemorySegment.readUtf16(offset: Long, chars: Int): String {
        val bytes = ByteArray(chars * 2)
        for (i in bytes.indices) {
            bytes[i] = get(java.lang.foreign.ValueLayout.JAVA_BYTE, offset + i)
        }
        return String(bytes, java.nio.charset.StandardCharsets.UTF_16LE)
    }

    /**
     * 按优先级收集候选路径（去重）。
     *
     * @param owner 用于从 codeSource 反推安装根的类
     * @param names 同一目录下要尝试的文件名（如 `["sentry.dll", "libsentry.dll"]`）
     * @param includeMacBundle 是否加入 macOS `.app` bundle 的 Contents 布局
     * @param extra 调用方特有的候选：接收已收集的列表并自行 `+=`，顺序即优先级
     *   （需要「某目录必须最后」时，调用方在这里控制追加顺序）
     */
    fun candidates(
        owner: Class<*>,
        names: List<String>,
        includeMacBundle: Boolean = false,
        extra: (MutableSet<File>) -> Unit = {},
    ): List<File> {
        val out = linkedSetOf<File>()

        // (a) 可执行程序所在目录
        val exeDir = executableDir()
        if (exeDir != null && exeDir.exists()) {
            for (name in names) {
                out += File(exeDir, name)
                out += File(exeDir, "native/$name")
                out += File(exeDir, "runtime/bin/$name")
                out += File(exeDir, "app/$name")
                out += File(exeDir, "lib/$name")
                out += File(exeDir, "lib/app/$name")
                out += File(exeDir, "lib/runtime/lib/$name")
            }
            if (includeMacBundle) {
                for (name in names) {
                    out += File(exeDir, "../app/$name")
                    out += File(exeDir, "../app/resources/$name")
                    out += File(exeDir, "../Resources/$name")
                    out += File(exeDir, "../Resources/app/$name")
                    out += File(exeDir, "../Frameworks/$name")
                }
            }
        }

        // (b) 从当前代码包位置反推安装根
        val jarDir = codeSourceDir(owner)
        if (jarDir != null && jarDir.exists()) {
            val appRoot = jarDir.parentFile
            for (name in names) {
                out += File(jarDir, name)
                if (appRoot != null && appRoot.exists()) {
                    out += File(appRoot, name)
                    out += File(appRoot, "runtime/bin/$name")
                }
            }
        }

        // (c) Compose 应用资源目录
        System.getProperty("compose.application.resources.dir")?.let { resDir ->
            for (name in names) {
                out += File(resDir, name)
                out += File(resDir, "../$name")
            }
        }

        // (d) 开发工作区
        val userDir = File(System.getProperty("user.dir"))
        for (name in names) {
            out += File(userDir, name)
            out += File(userDir, "native/$name")
            out += File(userDir, "../native/$name")
            out += File(userDir, "app/native/$name")
            out += File(userDir, "../app/native/$name")
        }

        // (e) 调用方特有路径（自行决定追加顺序）
        extra(out)

        return out.toList()
    }
}
