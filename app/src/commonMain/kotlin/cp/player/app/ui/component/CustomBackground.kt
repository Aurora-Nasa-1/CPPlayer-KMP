package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import cp.player.app.AppModel
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.extractCoverFluidPalette
import cp.player.app.ui.theme.extractSeedColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 当前窗口根节点是否正在渲染「界面自定义背景图片」。
 *
 * 为真时，外壳 chrome（标题栏、侧栏、导航栏）切到半透明以透出壁纸，
 * 常规页面底色退为透明避免遮挡根部壁纸；默认 false 保证所有独立页面测试保持原有不透明层级。
 */
internal val LocalCustomInterfaceBackgroundActive = compositionLocalOf { false }

@Immutable
internal data class ResolvedCustomBackground(
    val bitmap: ImageBitmap,
    val dimAlpha: Float,
    val blurFraction: Float,
)

internal enum class CustomBackgroundTarget {
    PLAYER,
    INTERFACE,
}

/** 纯函数判定：给定开关、范围与路径是否允许在该目标区域启用自定义背景。 */
internal fun shouldEnableCustomBackgroundFor(
    enabled: Boolean,
    scope: CustomBackgroundScope,
    imagePath: String?,
    target: CustomBackgroundTarget,
): Boolean {
    if (!enabled || imagePath.isNullOrBlank()) return false
    return when (target) {
        CustomBackgroundTarget.PLAYER -> scope.appliesToPlayer()
        CustomBackgroundTarget.INTERFACE -> scope.appliesToInterface()
    }
}

/** 从本地路径或 URI 提取用于界面展示的简短文件名。 */
internal fun extractCustomBackgroundFileName(path: String): String {
    val normalized = path.trim()
    if (normalized.isEmpty()) return ""
    val afterSlash = normalized.substringAfterLast('/').substringAfterLast('\\')
    return afterSlash.ifBlank { normalized }
}

internal object CustomBackgroundImageCache {
    private const val MAX_ENTRIES = 2
    private val lock = Mutex()
    private val cache = LinkedHashMap<String, ImageBitmap>()

    @kotlin.concurrent.Volatile
    private var lastLoadedPair: Pair<String, ImageBitmap>? = null

    fun peek(path: String): ImageBitmap? = lastLoadedPair?.takeIf { it.first == path }?.second

    suspend fun load(path: String): ImageBitmap? {
        lock.withLock {
            cache.remove(path)?.let { hit ->
                cache[path] = hit
                lastLoadedPair = path to hit
                return hit
            }
        }
        val decoded = loadCustomBackgroundBitmap(path) ?: return null
        return lock.withLock {
            val existing = cache[path]
            val result = existing ?: decoded.also {
                cache[path] = it
                if (cache.size > MAX_ENTRIES) {
                    cache.remove(cache.keys.first())
                }
            }
            lastLoadedPair = path to result
            result
        }
    }
}

internal object CustomBackgroundSeedCache {
    private const val MAX_ENTRIES = 8
    private val lock = Mutex()
    private val cache = LinkedHashMap<String, Color>()

    suspend fun getOrExtract(path: String): Color? {
        lock.withLock {
            cache.remove(path)?.let { hit ->
                cache[path] = hit
                return hit
            }
        }
        val sampled = loadCustomBackgroundBitmap(path, maxSizePx = CoverSampleSizePx) ?: return null
        currentCoroutineContext().ensureActive()
        val seed = withContext(Dispatchers.Default) {
            runCatching { extractSeedColor(sampled) }.getOrNull()
        } ?: return null
        return lock.withLock {
            cache[path] ?: seed.also {
                cache[path] = it
                if (cache.size > MAX_ENTRIES) {
                    cache.remove(cache.keys.first())
                }
            }
        }
    }
}

/**
 * 自定义背景图的流体色盘缓存（key = `"$path:$dark"`）。
 *
 * 与 [CustomBackgroundSeedCache] 共用同一份降采样位图，只是提取的是「3 个光团色 + 1 个底色」：
 * 流体背景在「不跟随播放器」时需要 4 色色盘，而种子色只有一个色相，撑不起色团层次。
 * 失败不写缓存 —— 下次切回同一张图会重试，避免一次瞬时解码失败把配色永久钉在回退色上。
 */
internal object CustomBackgroundFluidPaletteCache {
    private const val MAX_ENTRIES = 8
    private val lock = Mutex()
    private val cache = LinkedHashMap<String, List<Color>>()

    suspend fun getOrExtract(path: String, dark: Boolean): List<Color>? {
        val key = "$path:$dark"
        lock.withLock {
            cache.remove(key)?.let { hit ->
                cache[key] = hit
                return hit
            }
        }
        val sampled = loadCustomBackgroundBitmap(path, maxSizePx = CoverSampleSizePx) ?: return null
        currentCoroutineContext().ensureActive()
        val palette = withContext(Dispatchers.Default) {
            runCatching { extractCoverFluidPalette(sampled, dark) }.getOrNull()
        } ?: return null
        return lock.withLock {
            cache[key] ?: palette.also {
                cache[key] = it
                if (cache.size > MAX_ENTRIES) {
                    cache.remove(cache.keys.first())
                }
            }
        }
    }
}

@Composable
internal fun rememberCustomBackgroundBitmap(
    enabled: Boolean,
    imagePath: String?,
): ImageBitmap? {
    val activePath = if (enabled) imagePath?.takeIf { it.isNotBlank() } else null
    var bitmap by remember(activePath) {
        mutableStateOf(activePath?.let(CustomBackgroundImageCache::peek))
    }
    LaunchedEffect(activePath) {
        if (activePath == null) {
            bitmap = null
            return@LaunchedEffect
        }
        val loaded = CustomBackgroundImageCache.load(activePath)
        currentCoroutineContext().ensureActive()
        bitmap = loaded
    }
    return bitmap
}

@Composable
internal fun rememberCustomBackgroundFor(
    target: CustomBackgroundTarget,
): ResolvedCustomBackground? {
    val enabled by AppModel.customBackgroundEnabledFlow.collectAsState()
    val scope by AppModel.customBackgroundScopeFlow.collectAsState()
    val imagePath by when (target) {
        CustomBackgroundTarget.PLAYER -> AppModel.customBackgroundPlayerImagePathFlow
        CustomBackgroundTarget.INTERFACE -> AppModel.customBackgroundInterfaceImagePathFlow
    }.collectAsState()
    val splitTuning by AppModel.customBackgroundSplitTuningFlow.collectAsState()
    val usePlayerTuning = target == CustomBackgroundTarget.PLAYER && splitTuning
    val dim by (if (usePlayerTuning) AppModel.customBackgroundPlayerDimFlow else AppModel.customBackgroundDimFlow)
        .collectAsState()
    val blur by (if (usePlayerTuning) AppModel.customBackgroundPlayerBlurFlow else AppModel.customBackgroundBlurFlow)
        .collectAsState()

    val activeForTarget = shouldEnableCustomBackgroundFor(enabled, scope, imagePath, target)
    val bitmap = rememberCustomBackgroundBitmap(enabled = activeForTarget, imagePath = imagePath)
        ?: return null
    return ResolvedCustomBackground(
        bitmap = bitmap,
        dimAlpha = dim.coerceIn(0f, 1f),
        blurFraction = blur.coerceIn(0f, 1f),
    )
}

@Composable
internal fun Modifier.cpCustomInterfaceBackground(
    resolved: ResolvedCustomBackground?,
    fallbackColor: Color,
): Modifier = if (resolved == null) {
    this
} else {
    this.drawCustomBackgroundLayer(
        bitmap = resolved.bitmap,
        blurFraction = resolved.blurFraction,
        dimAlpha = resolved.dimAlpha,
        fallbackColor = fallbackColor,
    )
}

@Composable
internal fun Modifier.cpCustomPlayerBackground(
    resolved: ResolvedCustomBackground,
    fallbackBrush: Brush,
): Modifier = this.drawCustomBackgroundLayer(
    bitmap = resolved.bitmap,
    blurFraction = resolved.blurFraction,
    dimAlpha = resolved.dimAlpha,
    fallbackBrush = fallbackBrush,
)
