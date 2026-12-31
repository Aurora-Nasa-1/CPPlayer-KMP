package cp.player.app.platform

/**
 * 桌面文件选择器的统一入口。
 *
 * Windows 走 [Win32CommonItemDialog]（Vista 起就有的现代 Common Item Dialog，
 * Windows 10/11 的资源管理器界面，文件夹用 `FOS_PICKFOLDERS`）；
 * 其它平台用系统自带命令拉起各自的原生选择器。两条路径都不碰
 * `java.awt` / `javax.swing`，也不依赖任何第三方原生库。
 *
 * 这里刻意留成可替换的一层：将来若要接 NFD（nativefiledialog-extended）
 * 统一三平台，只需换掉本文件的实现，调用方无需改动。
 */
internal object DesktopFileDialog {

    private const val ZIP_FILTER_NAME = "音源模块 (*.zip)"
    private const val ZIP_FILTER_SPEC = "*.zip"
    private const val IMAGE_FILTER_NAME = "图片文件 (*.png;*.jpg;*.jpeg;*.webp;*.bmp)"
    private const val IMAGE_FILTER_SPEC = "*.png;*.jpg;*.jpeg;*.webp;*.bmp"
    private const val TEXT_FILTER_NAME = "听歌记录 (*.jsonl;*.json;*.txt)"
    private const val TEXT_FILTER_SPEC = "*.jsonl;*.json;*.txt"
    private const val LYRIC_FILTER_NAME = "歌词文件 (*.lrc;*.ttml;*.elrc;*.srt;*.json;*.txt)"
    private const val LYRIC_FILTER_SPEC = "*.lrc;*.ttml;*.elrc;*.srt;*.json;*.txt"
    private const val IR_FILTER_NAME = "脉冲响应文件 (*.wav;*.irs;*.flac;*.aiff;*.aif;*.ogg;*.mp3;*.m4a)"
    private const val IR_FILTER_SPEC = "*.wav;*.irs;*.flac;*.aiff;*.aif;*.ogg;*.mp3;*.m4a"

    fun openZip(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.openFile(title, ZIP_FILTER_NAME, ZIP_FILTER_SPEC)
        } else {
            external(ExternalKind.OPEN_FILE, title, null, ZIP_FILTER_NAME, ZIP_FILTER_SPEC)
        }

    fun openImage(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.openFile(title, IMAGE_FILTER_NAME, IMAGE_FILTER_SPEC)
        } else {
            external(ExternalKind.OPEN_FILE, title, null, IMAGE_FILTER_NAME, IMAGE_FILTER_SPEC)
        }

    fun openAudioIr(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.openFile(title, IR_FILTER_NAME, IR_FILTER_SPEC)
        } else {
            external(ExternalKind.OPEN_FILE, title, null, IR_FILTER_NAME, IR_FILTER_SPEC)
        }

    fun saveZip(title: String, defaultName: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.saveFile(title, defaultName, ZIP_FILTER_NAME, ZIP_FILTER_SPEC)
        } else {
            external(ExternalKind.SAVE_FILE, title, defaultName, ZIP_FILTER_NAME, ZIP_FILTER_SPEC)
        }

    fun openTextFile(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.openFile(title, TEXT_FILTER_NAME, TEXT_FILTER_SPEC)
        } else {
            external(ExternalKind.OPEN_FILE, title, null, TEXT_FILTER_NAME, TEXT_FILTER_SPEC)
        }

    fun saveTextFile(title: String, defaultName: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.saveFile(title, defaultName, TEXT_FILTER_NAME, TEXT_FILTER_SPEC)
        } else {
            external(ExternalKind.SAVE_FILE, title, defaultName, TEXT_FILTER_NAME, TEXT_FILTER_SPEC)
        }

    fun openLyricFile(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.openFile(title, LYRIC_FILTER_NAME, LYRIC_FILTER_SPEC)
        } else {
            external(ExternalKind.OPEN_FILE, title, null, LYRIC_FILTER_NAME, LYRIC_FILTER_SPEC)
        }

    fun saveLyricFile(title: String, defaultName: String, extension: String): String? {
        val safeExt = extension.removePrefix(".").ifBlank { "lrc" }
        val filterName = "歌词文件 (*.$safeExt)"
        val filterSpec = "*.$safeExt"
        return if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.saveFile(title, defaultName, filterName, filterSpec)
        } else {
            external(ExternalKind.SAVE_FILE, title, defaultName, filterName, filterSpec)
        }
    }

    fun saveImage(title: String, defaultName: String, extension: String): String? {
        val safeExtension = extension.removePrefix(".").ifBlank { "png" }
        val filterName = "图片 (*.$safeExtension)"
        val filterSpec = "*.$safeExtension"
        return if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.saveFile(
                title = title,
                defaultName = defaultName,
                filterName = filterName,
                filterSpec = filterSpec,
            )
        } else {
            external(ExternalKind.SAVE_FILE, title, defaultName, filterName, filterSpec)
        }
    }

    fun pickDirectory(title: String): String? =
        if (Win32CommonItemDialog.isSupported()) {
            Win32CommonItemDialog.pickFolder(title)
        } else {
            external(ExternalKind.PICK_FOLDER, title, null, null, null)
        }

    internal enum class ExternalKind { OPEN_FILE, SAVE_FILE, PICK_FOLDER }

    /** Linux 用 zenity，macOS 用 osascript 的 AppleScript 选择器。 */
    private fun external(
        kind: ExternalKind,
        title: String,
        defaultName: String?,
        filterName: String?,
        filterSpec: String?,
    ): String? {
        val isMac = System.getProperty("os.name").orEmpty().startsWith("Mac OS")
        val command = if (isMac) {
            macCommand(kind, title, defaultName, filterSpec)
        } else {
            linuxCommand(kind, title, defaultName, filterName, filterSpec)
        }
        return runCommand(command)
    }

    internal fun linuxCommand(
        kind: ExternalKind,
        title: String,
        defaultName: String?,
        filterName: String? = ZIP_FILTER_NAME,
        filterSpec: String? = ZIP_FILTER_SPEC,
    ): List<String> {
        val args = mutableListOf("zenity", "--file-selection", "--title=$title")
        when (kind) {
            ExternalKind.OPEN_FILE -> {
                val name = filterName ?: ZIP_FILTER_NAME
                val spec = (filterSpec ?: ZIP_FILTER_SPEC).replace(';', ' ')
                args += "--file-filter=$name|$spec"
            }
            ExternalKind.SAVE_FILE -> {
                args += "--save"
                args += "--confirm-overwrite"
                if (defaultName != null) args += "--filename=$defaultName"
            }
            ExternalKind.PICK_FOLDER -> args += "--directory"
        }
        return args
    }

    internal fun macCommand(
        kind: ExternalKind,
        title: String,
        defaultName: String?,
        filterSpec: String? = ZIP_FILTER_SPEC,
    ): List<String> {
        val prompt = appleScriptString(title)
        val extensions = (filterSpec ?: ZIP_FILTER_SPEC)
            .split(';', ' ')
            .mapNotNull { it.trim().removePrefix("*.").takeIf(String::isNotEmpty) }
            .ifEmpty { listOf("zip") }
        val typeList = extensions.joinToString(", ") { appleScriptString(it) }
        val script = when (kind) {
            ExternalKind.OPEN_FILE ->
                "POSIX path of (choose file with prompt $prompt of type {$typeList})"
            ExternalKind.SAVE_FILE ->
                "POSIX path of (choose file name with prompt $prompt" +
                    (defaultName?.let { " default name ${appleScriptString(it)}" } ?: "") + ")"
            ExternalKind.PICK_FOLDER ->
                "POSIX path of (choose folder with prompt $prompt)"
        }
        return listOf("osascript", "-e", script)
    }

    private fun appleScriptString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun runCommand(command: List<String>): String? = runCatching {
        val process = ProcessBuilder(command)
            .redirectErrorStream(false)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        val exitCode = process.waitFor()
        output.takeIf { exitCode == 0 && it.isNotEmpty() }
    }.getOrNull()
}
