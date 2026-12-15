package cp.player.app.platform

import androidx.compose.runtime.Composable
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CoverSeedCache
import kotlinx.browser.window
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

actual fun isAndroidPlatform(): Boolean = false

actual fun desktopPlatform(): String = "wasm"

actual fun isHardwareKeyboardConnected(): Boolean = true

actual fun hardwareKeyboardConnectedChanges(): Flow<Boolean> = flowOf(true)

actual fun dispatchPlatformBack(): Boolean = false

actual fun defaultFontRoundness(): Int = 0

actual fun saveQrCodeToGallery(base64Image: String, fileName: String): Boolean = false

actual fun saveImageToLocal(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    dialogTitle: String,
): ImageSaveResult = ImageSaveResult.Failed

actual fun openTargetApp(packageName: String) {}

actual fun isPackageInstalled(packageName: String): Boolean = false

actual fun openUrl(url: String) {
    runCatching { window.open(url, "_blank") }
}

actual fun openWebview(url: String, title: String?) {
    openUrl(url)
}

actual suspend fun downloadUpdate(url: String, fileName: String): Boolean {
    openUrl(url)
    return true
}

actual suspend fun downloadAndInstallUpdate(
    url: String,
    fileName: String,
    expectedSha256: String?,
    expectedSize: Long?,
    beforeInstall: suspend () -> Boolean,
): Boolean {
    openUrl(url)
    return true
}

actual fun clearImageCache(): Boolean {
    CoverSeedCache.clear()
    CoverFluidPaletteCache.clear()
    return runCatching {
        val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
        loader.memoryCache?.clear()
        true
    }.getOrDefault(false)
}

actual fun imageCacheSizeBytes(): Long = -1L

actual fun openInFileManager(path: String): Boolean = false

actual fun requestMediaScanPermission() {}

actual fun setOnMediaPermissionGranted(callback: (() -> Unit)?) {}

actual fun isIgnoringBatteryOptimizations(): Boolean = true

actual fun requestIgnoreBatteryOptimizations() {}

actual fun applyAggressiveStandby(enabled: Boolean) {}

actual fun isAggressiveStandbyActive(): Boolean = false

actual fun isNetworkMetered(): Boolean = false

actual fun networkMeteredChanges(): Flow<Boolean> = flowOf(false)

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

actual fun isPredictiveBackSupported(): Boolean = false

@Composable
actual fun PlatformRenderTuningContent() = Unit

@Composable
actual fun PlatformCloseBehaviorSetting(index: Int, total: Int) = Unit

actual fun shizukuState(): ShizukuState = ShizukuState.NOT_INSTALLED

actual fun requestShizukuPermission(onResult: (ShizukuState) -> Unit) {
    onResult(ShizukuState.NOT_INSTALLED)
}

actual fun platformMemoryInfo(): PlatformMemoryInfo = PlatformMemoryInfo(
    usedBytes = 0L,
    maxBytes = 0L,
    totalBytes = 0L,
    freeBytes = 0L,
)

@Composable
actual fun SyncSystemBarsEffect(darkTheme: Boolean) = Unit

actual fun onExitingHeavyVisualScene() = Unit
