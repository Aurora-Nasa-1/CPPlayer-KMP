package cp.player.app.widget

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import cp.player.app.AppModel
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CpPaletteStyle
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.materialPaletteStyle
import cp.player.app.ui.theme.resolveFixedSeedColor
import cp.player.app.ui.theme.withAppSurfaceTokens
import cp.player.app.ui.theme.withPureBlackSurfaces
import cp.player.app.ui.util.next
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.launch

/**
 * 跨平台小组件尺寸预设（桌面悬浮小组件与 Android 桌面小组件共用语义）。
 */
enum class WidgetSizePreset(val storageKey: String) {
    /** 4×1 紧凑悬浮播控条：封面 + 曲名/歌词 + 上/播/下 + 波形进度条。 */
    COMPACT_BAR("compact_bar"),

    /** 4×2 M3E 完整播控卡片：大封面 + 曲名/歌手/歌词 + 波形进度条 + 雕塑感三键走带 + 随机/循环/收藏。 */
    CONTROL_CARD("control_card"),

    /** 2×2 M3E 封面方格：2×2 拼图方格布局（大封面 + 形变播放键 + 切歌钮 + 细进度条）。 */
    SQUARE_TILE("square_tile");

    fun next(): WidgetSizePreset = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromStorageKey(key: String?): WidgetSizePreset =
            entries.firstOrNull { it.storageKey == key } ?: CONTROL_CARD
    }
}

/** 队列预览条目（用于较大尺寸小组件的下一首预览）。 */
data class WidgetQueueEntry(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
)

/** 单套明暗模式下的 M3E 小组件色彩令牌（ARGB Int，便于跨 Compose Desktop 与 Android Glance/RemoteViews 共享）。 */
data class WidgetM3eColors(
    val surface: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val tertiaryFixedDim: Int,
    val onTertiaryFixed: Int,
    val outlineVariant: Int,
)

/** 成对的浅色 / 深色 M3E 小组件配色方案。 */
data class WidgetM3eThemePair(
    val seedArgb: Int,
    val light: WidgetM3eColors,
    val dark: WidgetM3eColors,
)

/**
 * 跨平台小组件的不可变渲染快照。
 */
data class WidgetPlaybackSnapshot(
    val trackId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val coverUrl: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val isFavorite: Boolean = false,
    val currentLyric: String? = null,
    val queuePreview: List<WidgetQueueEntry> = emptyList(),
    val themePair: WidgetM3eThemePair? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
) {
    val hasTrack: Boolean get() = !trackId.isNullOrBlank() || title.isNotBlank()

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/** 跨平台小组件动作枚举。 */
enum class WidgetAction {
    TOGGLE_PLAY_PAUSE,
    SKIP_NEXT,
    SKIP_PREVIOUS,
    TOGGLE_SHUFFLE,
    CYCLE_REPEAT,
    TOGGLE_FAVORITE,
    PLAY_QUEUE_ITEM,
}

/**
 * 统一的小组件交互分发器，直接作用于 [AppModel.playback] 与收藏状态。
 */
object WidgetActionDispatcher {

    fun dispatch(action: WidgetAction, queueIndex: Int = -1) {
        val playback = runCatching { AppModel.playback }.getOrNull() ?: return
        when (action) {
            WidgetAction.TOGGLE_PLAY_PAUSE -> runCatching { playback.togglePlayPause() }
            WidgetAction.SKIP_NEXT -> runCatching { playback.skipNext() }
            WidgetAction.SKIP_PREVIOUS -> runCatching { playback.skipPrevious() }
            WidgetAction.TOGGLE_SHUFFLE -> runCatching { playback.toggleShuffle() }
            WidgetAction.CYCLE_REPEAT -> runCatching {
                val current = playback.state.value.repeatMode
                playback.setRepeatMode(current.next())
            }
            WidgetAction.TOGGLE_FAVORITE -> {
                val mediaId = playback.state.value.currentTrack?.id
                if (!mediaId.isNullOrBlank()) {
                    AppModel.toggleFavoriteOf(mediaId)
                }
            }
            WidgetAction.PLAY_QUEUE_ITEM -> {
                if (queueIndex >= 0) {
                    AppModel.modelScope.launch {
                        runCatching { playback.playAt(queueIndex) }
                    }
                }
            }
        }
    }
}

/**
 * 基于 `material-kolor` (`SPEC_2025` + `withAppSurfaceTokens`) 构建 M3E 小组件明暗配色。
 * 使用单条缓存避免进度刷新时重复做 HCT 量化计算。
 */
internal object WidgetM3ePaletteBuilder {
    private data class CacheKey(
        val seedArgb: Int,
        val style: CpPaletteStyle,
        val pureBlack: Boolean,
    )

    private var lastKey: CacheKey? = null
    private var lastPair: WidgetM3eThemePair? = null

    fun resolve(
        colorSource: ColorSource,
        coverSeed: Color?,
        fixedPresetId: String,
        paletteStyle: CpPaletteStyle,
        pureBlack: Boolean,
    ): WidgetM3eThemePair? {
        val seedColor = when (colorSource) {
            ColorSource.COVER -> coverSeed ?: return null
            ColorSource.FIXED -> resolveFixedSeedColor(fixedPresetId)
            ColorSource.PLATFORM -> return null
        }
        val seedArgb = seedColor.toArgb()
        val key = CacheKey(seedArgb, paletteStyle, pureBlack)
        val cached = lastPair
        if (lastKey == key && cached != null) return cached

        val lightScheme = dynamicColorScheme(
            seedColor = seedColor,
            isDark = false,
            isAmoled = false,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = paletteStyle.materialPaletteStyle,
        ).withAppSurfaceTokens(dark = false, pureBlack = false)

        val darkBase = dynamicColorScheme(
            seedColor = seedColor,
            isDark = true,
            isAmoled = pureBlack,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = paletteStyle.materialPaletteStyle,
        ).withAppSurfaceTokens(dark = true, pureBlack = pureBlack)
        val darkScheme = if (pureBlack) darkBase.withPureBlackSurfaces() else darkBase

        return WidgetM3eThemePair(
            seedArgb = seedArgb,
            light = lightScheme.toWidgetColors(isDark = false),
            dark = darkScheme.toWidgetColors(isDark = true),
        ).also {
            lastKey = key
            lastPair = it
        }
    }

    private fun ColorScheme.toWidgetColors(isDark: Boolean): WidgetM3eColors = WidgetM3eColors(
        surface = surface.toArgb(),
        surfaceContainer = (if (isDark) surfaceContainerHigh else surfaceContainerLowest).toArgb(),
        surfaceContainerHigh = (if (isDark) surfaceContainerHighest else surfaceContainer).toArgb(),
        onSurface = onSurface.toArgb(),
        onSurfaceVariant = onSurfaceVariant.toArgb(),
        primary = primary.toArgb(),
        onPrimary = onPrimary.toArgb(),
        primaryContainer = primaryContainer.toArgb(),
        onPrimaryContainer = onPrimaryContainer.toArgb(),
        secondaryContainer = secondaryContainer.toArgb(),
        onSecondaryContainer = onSecondaryContainer.toArgb(),
        tertiaryContainer = tertiaryContainer.toArgb(),
        onTertiaryContainer = onTertiaryContainer.toArgb(),
        tertiaryFixedDim = tertiaryFixedDim.toArgb(),
        onTertiaryFixed = onTertiaryFixed.toArgb(),
        outlineVariant = outlineVariant.toArgb(),
    )
}

internal fun resolveActiveLyricLine(state: PlaybackUiState): String? {
    val success = state.lyrics as? LyricsState.Success ?: return null
    if (success.lines.isEmpty()) return null
    val idx = state.activeLyricIndex
    val line = if (idx in success.lines.indices) {
        success.lines[idx]
    } else {
        success.lines.lastOrNull { state.positionMs >= it.time } ?: success.lines.first()
    }
    return line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }.takeIf { it.isNotEmpty() }
}
