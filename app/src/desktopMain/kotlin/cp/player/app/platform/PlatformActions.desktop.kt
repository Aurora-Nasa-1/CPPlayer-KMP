package cp.player.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.core.download.defaultDownloadExecutor
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformSupport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

actual fun isAndroidPlatform(): Boolean = false
actual fun desktopPlatform(): String = when {
    System.getProperty("os.name", "").contains("win", ignoreCase = true) -> "windows"
    System.getProperty("os.name", "").contains("mac", ignoreCase = true) -> "macos"
    System.getProperty("os.name", "").contains("linux", ignoreCase = true) -> "linux"
    else -> "desktop"
}

/** 桌面端无「计费网络」概念，恒按非计费（WiFi）处理。 */
actual fun isNetworkMetered(): Boolean = false

/** 桌面端网络不变化，先发一次 false 后不再发射。 */
actual fun networkMeteredChanges(): Flow<Boolean> = flowOf(false)

/** 桌面端默认拥有物理键盘。 */
actual fun isHardwareKeyboardConnected(): Boolean = true

actual fun hardwareKeyboardConnectedChanges(): Flow<Boolean> = flowOf(true)

actual fun dispatchPlatformBack(): Boolean = DesktopBackDispatcher.dispatch()

/** 桌面端没有「系统圆滑度」一说，跟随字体文件自带的默认实例（ROND = 0，方正）。 */
actual fun defaultFontRoundness(): Int = 0

/**
 * 桌面端没有「相册」这个概念，恒返回 false。
 *
 * 返回 false 而不是 Unit 是实打实有用的：登录页「跳转到目标 App 前自动保存二维码」
 * 拿到 false 就不会记账，下次跳转还会再试 —— 桌面端这个动作本来就是空操作，
 * 不该假装「已经存过了」。日后再给桌面补一条「导出到图片文件夹」，调用方无需改。
 */
actual fun saveQrCodeToGallery(base64Image: String, fileName: String): Boolean = false

/**
 * 桌面端保存图片：走系统「另存为」对话框，把字节原样写进用户选定的路径。
 *
 * 不自动塞进某个固定目录：桌面上「保存到本地」的预期是**用户自己选位置**，
 * 而且 Windows 的图片库可能被重定向到 D 盘，猜路径只会让用户找不到文件。
 */
actual fun saveImageToLocal(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    dialogTitle: String,
): ImageSaveResult {
    if (imageBytes.isEmpty()) return ImageSaveResult.Failed
    val safeExtension = extension.removePrefix(".").ifBlank { "png" }
    val safeFileName = fileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .ifBlank { "CPPlayer-image" }
    val chosen = DesktopFileDialog.saveImage(
        title = dialogTitle,
        defaultName = "$safeFileName.$safeExtension",
        extension = safeExtension,
    ) ?: return ImageSaveResult.Cancelled
    // 系统保存框不保证补扩展名；缺了就补，避免落出一个双击打不开的无后缀文件。
    val target = if (chosen.lowercase().endsWith(".$safeExtension")) {
        File(chosen)
    } else {
        File("$chosen.$safeExtension")
    }
    return runCatching {
        target.parentFile?.mkdirs()
        target.writeBytes(imageBytes)
        ImageSaveResult.Saved(target.absolutePath)
    }.getOrDefault(ImageSaveResult.Failed)
}

actual fun openTargetApp(packageName: String) {}

actual fun isPackageInstalled(packageName: String): Boolean = false

actual fun openUrl(url: String) {
    systemOpen(url)
}

/**
 * 用系统默认程序打开 URL 或文件，不经过 `java.awt.Desktop`。
 *
 * Windows 的 `rundll32 url.dll,FileProtocolHandler` 同时认 URL 与本地路径；
 * Linux / macOS 分别是 `xdg-open` / `open`。进程起不来一律返回 false，
 * 调用方按「功能不可用」处理而不是抛异常。
 */
private fun systemOpen(target: String): Boolean = runCatching {
    val os = System.getProperty("os.name").orEmpty()
    val command = when {
        os.startsWith("Windows", ignoreCase = true) ->
            listOf("rundll32", "url.dll,FileProtocolHandler", target)
        os.startsWith("Mac OS", ignoreCase = true) -> listOf("open", target)
        else -> listOf("xdg-open", target)
    }
    ProcessBuilder(command).start()
    true
}.getOrDefault(false)

actual fun openWebview(url: String, title: String?) {
    openUrl(url)
}

actual suspend fun launchWebViewLogin(request: WebViewLoginRequest): WebViewLoginResult =
    DesktopWebViewLogin.launch(request)

actual val supportsCameraQrScan: Boolean = false

actual suspend fun scanQrCodeWithCamera(): QrScanCaptureResult =
    QrScanCaptureResult.Unavailable("桌面端不支持摄像头实时扫码，请选择图片或粘贴链接")

actual suspend fun decodeQrCodeFromImageFile(): QrScanCaptureResult = withContext(Dispatchers.IO) {
    val selectedPath = DesktopFileDialog.openImage("选择包含二维码的图片")
        ?: return@withContext QrScanCaptureResult.Cancelled
    val file = File(selectedPath)
    if (!file.isFile) {
        return@withContext QrScanCaptureResult.Unavailable("所选文件不存在或无法读取")
    }
    try {
        val image = javax.imageio.ImageIO.read(file)
            ?: return@withContext QrScanCaptureResult.Unavailable("不支持的图片格式")
        val luminance = com.google.zxing.client.j2se.BufferedImageLuminanceSource(image)
        val bitmap = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(luminance))
        val hints = mapOf(
            com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE),
            com.google.zxing.DecodeHintType.TRY_HARDER to true,
        )
        val decoded = com.google.zxing.MultiFormatReader().decode(bitmap, hints).text?.trim()
        if (!decoded.isNullOrEmpty()) {
            QrScanCaptureResult.Scanned(decoded)
        } else {
            QrScanCaptureResult.Unavailable("未在图片中识别到有效二维码")
        }
    } catch (_: com.google.zxing.NotFoundException) {
        QrScanCaptureResult.Unavailable("未在图片中识别到有效二维码")
    } catch (e: Exception) {
        QrScanCaptureResult.Unavailable(e.message ?: "二维码图片解析失败")
    }
}

actual suspend fun launchAuthorizedWebWait(request: AuthorizedWebWaitRequest): AuthorizedWebWaitResult =
    DesktopWebViewLogin.launchAuthorizedWait(request)

actual suspend fun downloadUpdate(url: String, fileName: String): Boolean =
    downloadAndInstallUpdate(
        url, fileName, expectedSha256 = null, expectedSize = null,
        beforeInstall = { true },
    )

actual suspend fun downloadAndInstallUpdate(
    url: String,
    fileName: String,
    expectedSha256: String?,
    expectedSize: Long?,
    beforeInstall: suspend () -> Boolean,
): Boolean = withContext(Dispatchers.IO) {
    val safeFileName = fileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .ifBlank { "CPPlayer-update" }
    val directory = File(PlatformSupport.defaultDownloadsDir(PlatformContext()))
    val target = File(directory, safeFileName)
    val part = File("${target.absolutePath}.part")

    runCatching {
        directory.mkdirs()
        if (!isVerifiedUpdateFile(target, expectedSha256, expectedSize)) {
            if (target.exists() && !target.delete()) error("无法替换已有更新包")
            val resumeBytes = part.length().takeIf { part.isFile } ?: 0L
            defaultDownloadExecutor().download(
                url = url,
                headers = emptyMap(),
                targetPartPath = part.absolutePath,
                resumeBytes = resumeBytes,
            ) { _, _ -> }
            if (target.exists() && !target.delete()) error("无法替换已有更新包")
            if (!part.renameTo(target)) error("无法保存更新包")
        }
        check(isVerifiedUpdateFile(target, expectedSha256, expectedSize)) { "更新包完整性校验失败，已阻止启动安装器" }
        check(beforeInstall()) { "更新前清理任务未能保存，已阻止启动安装器；现有模块未删除" }
        check(openDownloadedInstaller(target)) { "已下载更新包，但无法打开平台安装器" }
        true
    }.getOrDefault(false)
}

private fun isVerifiedUpdateFile(file: File, expectedSha256: String?, expectedSize: Long?): Boolean {
    if (!file.isFile || file.length() <= 0L) return false
    if (expectedSize != null && file.length() != expectedSize) return false
    val expectedHash = expectedSha256?.removePrefix("sha256:")?.takeIf { it.isNotBlank() } ?: return true
    val actualHash = runCatching { PlatformSupport.sha256Hex(file.absolutePath) }.getOrNull() ?: return false
    return actualHash.equals(expectedHash, ignoreCase = true)
}

/** Launches the OS installer/UI only; Windows UAC and Linux package-manager confirmation remain in control. */
private fun openDownloadedInstaller(file: File): Boolean = runCatching {
    when {
        desktopPlatform() == "windows" && file.name.endsWith("-Setup.exe", ignoreCase = true) -> {
            ProcessBuilder(file.absolutePath).directory(file.parentFile).start()
            true
        }
        desktopPlatform() == "linux" && file.name.endsWith(".deb", ignoreCase = true) -> {
            ProcessBuilder("xdg-open", file.absolutePath).start()
            true
        }
        else -> systemOpen(file.absolutePath)
    }
}.getOrDefault(false)


/**
 * 清空 Coil 的内存 / 磁盘缓存。
 *
 * 原先这里是 `= true` 的空实现 —— 设置页点了「清除图片缓存」会显示成功，
 * 实际什么都没清。加了封面取色之后这个谎言更明显：封面换不掉，主题就跟着换不掉。
 *
 * 同时清掉 [cp.player.app.ui.theme.CoverSeedCache]：它按封面 URL 缓存种子色，
 * 不清的话「清完缓存重新取色」的预期不成立。
 */
actual fun clearImageCache(): Boolean {
    cp.player.app.ui.theme.CoverSeedCache.clear()
    cp.player.app.ui.theme.CoverFluidPaletteCache.clear()
    clearDesktopCroppedImageCache()
    return runCatching {
        val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
        true
    }.getOrDefault(false)
}

actual fun imageCacheSizeBytes(): Long = runCatching {
    val orig = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE).diskCache?.size ?: 0L
    orig + desktopCroppedImageCacheSizeBytes()
}.getOrDefault(-1L)

/**
 * 在系统文件管理器中定位 [path]。
 *
 * 入参既可能是**目录**（设置页的下载 / 缓存目录），也可能是**文件**（歌曲行的
 * 「在文件管理器中打开」）。此前这里先 `if (!dir.isDirectory) return false`，
 * 于是所有歌曲行传进来的文件路径恒为 false —— 按钮点了没反应，且调用方没有
 * 失败提示。现在按目标类型分流：
 *
 * - Windows：目录用 `explorer.exe <dir>`；文件走 [WindowsShellReveal] 的
 *   `SHOpenFolderAndSelectItems` 打开父目录并选中该文件。**不用**
 *   `explorer.exe /select,<file>`：`ProcessBuilder` 会给含空格的参数整体加引号，
 *   资源管理器认不出被引号包住的 `/select,`，会退回打开「文档」文件夹。
 * - macOS：文件用 `open -R`（Reveal in Finder），目录用 `open`。
 * - Linux：`xdg-open <dir>`（没有「选中文件」的统一协议）。
 */
actual fun openInFileManager(path: String): Boolean = runCatching {
    val target = File(path)
    if (!target.exists()) return@runCatching false
    val isDirectory = target.isDirectory
    val dir = if (isDirectory) target else target.parentFile ?: return@runCatching false
    if (!dir.isDirectory) return@runCatching false
    val os = System.getProperty("os.name").orEmpty()
    when {
        os.startsWith("Windows", ignoreCase = true) -> {
            if (isDirectory) {
                ProcessBuilder("explorer.exe", dir.absolutePath).start()
            } else if (!WindowsShellReveal.reveal(target.absolutePath)) {
                // Shell API 失败时退回打开所在目录（仍不用 /select,：带空格路径会被
                // ProcessBuilder 整体加引号而退回「文档」）。路径本身有效，打开目录总有反馈。
                ProcessBuilder("explorer.exe", dir.absolutePath).start()
            }
            true
        }
        os.startsWith("Mac OS", ignoreCase = true) -> {
            val command = if (isDirectory) {
                listOf("open", target.absolutePath)
            } else {
                listOf("open", "-R", target.absolutePath)
            }
            ProcessBuilder(command).start()
            true
        }
        else -> systemOpen(dir.absolutePath)
    }
}.getOrDefault(false)

actual fun requestMediaScanPermission() {
    // 桌面无需运行时媒体读取权限，空实现
}

actual fun setOnMediaPermissionGranted(callback: (() -> Unit)?) {
    // 桌面无授权流程，无需保存回调
}

/** 桌面无电池优化策略，按「已忽略」处理，设置页不引导。 */
actual fun isIgnoringBatteryOptimizations(): Boolean = true

actual fun requestIgnoreBatteryOptimizations() {
    // 桌面空操作
}

/**
 * 桌面端的「激进保活」是空操作。
 *
 * 桌面没有 Wi-Fi 省电丢组播包、也没有 LMK 按 `oomAdj` 杀后台进程这两件事 ——
 * 「待机」在桌面上是托盘常驻的问题（进程本来就活着），不需要持锁。
 * 恒返回 false 让设置页如实显示「本平台不适用」，而不是假装已生效。
 */
actual fun applyAggressiveStandby(enabled: Boolean) {
    // 桌面空操作
}

actual fun isAggressiveStandbyActive(): Boolean = false

/**
 * 桌面端没有 Shizuku（它是 Android 上的 shell/root 提权工具），恒为未安装。
 *
 * 「歌词投放」整页在桌面上本来就不可达（`SettingsRegistry` 里标了 `androidOnly`），
 * 这两个 actual 只是为了让 expect 声明在桌面端也能编译。
 */
actual fun shizukuState(): ShizukuState = ShizukuState.NOT_INSTALLED

actual fun requestShizukuPermission(onResult: (ShizukuState) -> Unit) {
    onResult(ShizukuState.NOT_INSTALLED)
}

/**
 * 桌面端用 Esc 承担安卓返回键的角色。
 *
 * 这里只负责「注册/注销」，真正的派发在窗口级按键回调里（见 `Main.kt`）——
 * 因为 Compose 的按键回调只能挂在 Window 上，组件内部拿不到全局按键流。
 */
@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    val latest by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val token = DesktopBackDispatcher.register { latest() }
        onDispose { DesktopBackDispatcher.unregister(token) }
    }
}

actual fun isPredictiveBackSupported(): Boolean = false

/**
 * 桌面端「关闭窗口时的行为」。
 *
 * 为什么要给用户一个改的地方：关窗确认框里勾了「不再提示」之后，选择就被记死了 ——
 * 没有这个入口，用户想把「直接退出」改回「最小化到托盘」只能去手改 prefs 文件。
 *
 * ⚠️ 选中项直接复用 [DesktopCloseBehavior] 的 `ordinal` 作为下标，
 * 所以选项列表的顺序**必须**与枚举声明顺序一致（ASK / TRAY / EXIT）。
 */
@Composable
actual fun PlatformCloseBehaviorSetting(index: Int, total: Int) {
    val strings = cpStrings().messageNotify
    var current by remember { mutableStateOf(DesktopCloseBehavior.load()) }
    SettingsSection(strings.closeBehaviorLabel) {
        SettingsSegmentedItem(
            title = strings.closeBehaviorLabel,
            subtitle = strings.closeBehaviorHint,
            options = listOf(
                strings.closeBehaviorAsk,
                strings.closeDialogMinimize,
                strings.closeDialogExit,
            ),
            selectedIndex = current.ordinal,
            onSelect = { selected ->
                val value = DesktopCloseBehavior.values().getOrElse(selected) { DesktopCloseBehavior.ASK }
                DesktopCloseBehavior.save(value)
                current = value
            },
            index = index,
            total = total,
        )
    }
}

actual fun platformMemoryInfo(): PlatformMemoryInfo {
    val rt = Runtime.getRuntime()
    val total = rt.totalMemory()
    val free = rt.freeMemory()
    val max = rt.maxMemory()
    return PlatformMemoryInfo(
        usedBytes = total - free,
        maxBytes = max,
        totalBytes = total,
        freeBytes = free,
    )
}

@Composable
actual fun SyncSystemBarsEffect(darkTheme: Boolean) = Unit

actual fun onExitingHeavyVisualScene() {
    DesktopSkiaLifecycle.onExitingHeavyVisualScene()
}
