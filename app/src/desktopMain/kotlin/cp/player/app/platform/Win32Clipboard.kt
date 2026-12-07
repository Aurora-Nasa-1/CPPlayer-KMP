package cp.player.app.platform

import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * 用 Win32 剪贴板 API 写 Unicode 文本与位图，替代 `java.awt.Toolkit`。
 *
 * AWT 剪贴板必须在 EDT 上调用（原实现为此挂了 `SwingUtilities.invokeLater`），
 * 而且会把整个 `java.desktop` / AWT 工具包拉进原生镜像。这里只调
 * `user32` / `kernel32` 的 C 函数，Win32 剪贴板本身与线程无关。
 *
 * ⚠️ 新增的 `jlong(jint, jlong)`（`GlobalAlloc` / `SetClipboardData`）与
 * `jint(void*)`（`RegisterClipboardFormatW`）签名均已登记在
 * `app/graalvm/reachability-metadata.json`。
 */
internal object Win32Clipboard {

    private const val GMEM_MOVEABLE = 0x2
    private const val CF_DIB = 8
    private const val CF_UNICODETEXT = 13

    fun isSupported(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    fun copy(text: String): Boolean {
        if (!isSupported()) return false
        val bytes = text.toByteArray(StandardCharsets.UTF_16LE)
        val nulTerminated = ByteArray(bytes.size + 2).also { bytes.copyInto(it) }
        return writeFormats { arena, user32, alloc ->
            val handle = alloc(nulTerminated)
            if (handle == 0L) return@writeFormats false
            listOf(CF_UNICODETEXT to handle)
        }
    }

    /**
     * 将 PNG 字节同时以 `CF_DIB`（24bpp 自底向上位图，兼容全部 Windows 应用）与
     * 注册格式 `"PNG"` 写入系统剪贴板。
     */
    fun copyPng(pngBytes: ByteArray): Boolean {
        if (!isSupported() || pngBytes.isEmpty()) return false
        val dibBytes = encodePngToDib24(pngBytes) ?: return false
        return writeFormats { arena, user32, alloc ->
            val registerFormat = down(
                user32, "RegisterClipboardFormatW",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val pngFormatName = "PNG\u0000".toByteArray(StandardCharsets.UTF_16LE)
            val formatNameSeg = arena.allocateFrom(ValueLayout.JAVA_BYTE, *pngFormatName)
            val cfPng = registerFormat.invokeWithArguments(formatNameSeg) as Int

            val entries = mutableListOf<Pair<Int, Long>>()
            val dibHandle = alloc(dibBytes)
            if (dibHandle != 0L) entries += CF_DIB to dibHandle
            if (cfPng != 0) {
                val pngHandle = alloc(pngBytes)
                if (pngHandle != 0L) entries += cfPng to pngHandle
            }
            entries
        }
    }

    private fun writeFormats(
        buildHandles: (
            arena: Arena,
            user32: SymbolLookup,
            alloc: (ByteArray) -> Long,
        ) -> Any,
    ): Boolean = runCatching {
        Arena.ofConfined().use { arena ->
            val user32 = SymbolLookup.libraryLookup("user32", arena)
            val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)

            val openClipboard = down(user32, "OpenClipboard", ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG)
            val emptyClipboard = down(user32, "EmptyClipboard", ValueLayout.JAVA_INT)
            val setClipboardData = down(
                user32, "SetClipboardData", ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG,
            )
            val closeClipboard = down(user32, "CloseClipboard", ValueLayout.JAVA_INT)
            val globalAlloc = down(
                kernel32, "GlobalAlloc", ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG,
            )
            val globalLock = down(kernel32, "GlobalLock", ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG)
            val globalUnlock = down(kernel32, "GlobalUnlock", ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG)
            val globalFree = down(kernel32, "GlobalFree", ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG)

            fun allocGlobal(data: ByteArray): Long {
                val size = data.size.toLong()
                val handle = globalAlloc.invokeWithArguments(GMEM_MOVEABLE, size) as Long
                if (handle == 0L) return 0L
                val locked = globalLock.invokeWithArguments(handle) as Long
                if (locked == 0L) {
                    globalFree.invokeWithArguments(handle)
                    return 0L
                }
                MemorySegment.ofAddress(locked).reinterpret(size).asByteBuffer().put(data)
                globalUnlock.invokeWithArguments(handle)
                return handle
            }

            @Suppress("UNCHECKED_CAST")
            val entries = (buildHandles(arena, user32, ::allocGlobal) as? List<Pair<Int, Long>>)
                ?.takeIf { it.isNotEmpty() }
                ?: return@use false

            val transferred = BooleanArray(entries.size)
            try {
                if (openClipboard.invokeWithArguments(0L) as Int == 0) return@use false
                try {
                    emptyClipboard.invokeWithArguments()
                    entries.forEachIndexed { idx, (format, handle) ->
                        val placed = setClipboardData.invokeWithArguments(format, handle) as Long
                        // 成功后内存所有权归系统，不能再 GlobalFree。
                        transferred[idx] = placed != 0L
                    }
                } finally {
                    closeClipboard.invokeWithArguments()
                }
                transferred.any { it }
            } finally {
                entries.forEachIndexed { idx, (_, handle) ->
                    if (!transferred[idx] && handle != 0L) {
                        globalFree.invokeWithArguments(handle)
                    }
                }
            }
        }
    }.getOrDefault(false)

    private fun encodePngToDib24(pngBytes: ByteArray): ByteArray? = runCatching {
        val composeBitmap = Image.makeFromEncoded(pngBytes).use { it.toComposeImageBitmap() }
        val width = composeBitmap.width
        val height = composeBitmap.height
        if (width <= 0 || height <= 0) return@runCatching null
        val pixels = IntArray(width * height)
        composeBitmap.readPixels(pixels)

        val stride = ((width * 3 + 3) / 4) * 4
        val imageSize = stride * height
        val headerSize = 40
        val buffer = ByteBuffer.allocate(headerSize + imageSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(headerSize)
        buffer.putInt(width)
        buffer.putInt(height)
        buffer.putShort(1)
        buffer.putShort(24)
        buffer.putInt(0) // BI_RGB
        buffer.putInt(imageSize)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)

        val out = buffer.array()
        for (y in (height - 1) downTo 0) {
            val rowOffset = headerSize + (height - 1 - y) * stride
            val srcRow = y * width
            for (x in 0 until width) {
                val argb = pixels[srcRow + x]
                val dst = rowOffset + x * 3
                out[dst] = (argb and 0xFF).toByte()
                out[dst + 1] = ((argb ushr 8) and 0xFF).toByte()
                out[dst + 2] = ((argb ushr 16) and 0xFF).toByte()
            }
        }
        out
    }.getOrNull()

    private fun down(
        library: SymbolLookup,
        name: String,
        returns: java.lang.foreign.MemoryLayout,
        vararg parameters: java.lang.foreign.MemoryLayout,
    ): MethodHandle = Linker.nativeLinker().downcallHandle(
        library.find(name).orElseThrow(),
        FunctionDescriptor.of(returns, *parameters),
    )
}
