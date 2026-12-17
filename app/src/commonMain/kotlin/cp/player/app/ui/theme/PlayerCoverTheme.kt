package cp.player.app.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import cp.player.app.AppModel

/**
 * 迷你播放器的局部封面配色宿主。
 *
 * 只包住迷你播放器这一小块子树：状态订阅放在这里，避免把 200ms 一次的播放状态
 * 或换色状态传播到 [App] 的 Navigator（`AppTheme` 刻意做了同样的隔离）。
 * 全局主题仍然由 [ColorSource] 决定，这里只在允许迷你播放器取色时覆盖它读到的 `ColorScheme`。
 */
@Composable
internal fun MiniPlayerCoverThemeHost(content: @Composable () -> Unit) {
    val customBgPlayerSeed by AppModel.customBackgroundPlayerSeedFlow.collectAsState()
    PlayerCoverThemeHost(
        customBgSeed = customBgPlayerSeed,
        selectSeed = ::coverSeedForMini,
        content = content,
    )
}

/**
 * 大播放器的局部封面配色宿主。
 *
 * 与 [MiniPlayerCoverThemeHost] 对称：当「播放器取色范围」包含大播放器时，
 * 不仅背景与光晕跟随封面，播放键、进度条、音量条、收藏/模式图标等整屏控件也一起跟随封面色；
 * 关闭或仅迷你播放器时直接复用全局 `ColorScheme`，确保大播放器完全受该设置控制。
 */
@Composable
internal fun FullPlayerCoverThemeHost(content: @Composable () -> Unit) {
    val customBgPlayerSeed by AppModel.customBackgroundPlayerSeedFlow.collectAsState()
    PlayerCoverThemeHost(
        customBgSeed = customBgPlayerSeed,
        selectSeed = ::coverSeedForFull,
        animate = true,
        content = content,
    )
}

/**
 * 通用局部种子色主题宿主（供年度总结等按章节动态换色的沉浸页复用，与播放器共用同一套平滑插值引擎）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DynamicSeedThemeHost(
    seedColor: Color?,
    style: CpPaletteStyle = CpPaletteStyle.EXPRESSIVE,
    animate: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val parentScheme = MaterialTheme.colorScheme

    val generated = if (seedColor != null) {
        rememberDynamicColorScheme(
            seedColor = seedColor,
            isDark = dark,
            isAmoled = pureBlack,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = style.materialPaletteStyle,
        )
    } else {
        null
    }

    val target = remember(generated, parentScheme, dark, pureBlack) {
        if (generated != null) generated.withAppSurfaceTokens(dark, pureBlack) else parentScheme
    }
    val animated = if (animate) rememberAnimatedCoverScheme(target) else target
    val colorScheme = remember(animated, dark, pureBlack) {
        if (dark && pureBlack) animated.withPureBlackSurfaces() else animated
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MaterialTheme.motionScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerCoverThemeHost(
    customBgSeed: Color?,
    selectSeed: (PlayerCoverScope, Color?) -> Color?,
    animate: Boolean = true,
    content: @Composable () -> Unit,
) {
    val scope by AppModel.playerCoverScopeFlow.collectAsState()
    val coverSeed by AppModel.coverSeedFlow.collectAsState()
    val paletteStyle by AppModel.paletteStyleFlow.collectAsState()
    val dark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val parentScheme = MaterialTheme.colorScheme
    val seed = customBgSeed ?: selectSeed(scope, coverSeed)

    val generated = if (seed != null) {
        rememberDynamicColorScheme(
            seedColor = seed,
            isDark = dark,
            isAmoled = pureBlack,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = paletteStyle.materialPaletteStyle,
        )
    } else null

    // 没种子时直接复用父级实例，避免二次 withAppSurfaceTokens 把表面色再中性化一遍。
    val target = remember(generated, parentScheme, dark, pureBlack) {
        if (generated != null) generated.withAppSurfaceTokens(dark, pureBlack) else parentScheme
    }
    // 采用单 Animatable 驱动全方案插值（替代 40+ 个独立动画协程），
    // 让大播放器与迷你播放器换歌时都能丝滑 600ms 渐进换色而不掉帧。
    val animated = if (animate) {
        rememberAnimatedCoverScheme(target)
    } else target
    // 纯黑覆盖必须在动画之后（与 CpTheme 同理，否则 #000 会被插值成深灰）。
    val colorScheme = remember(animated, dark, pureBlack) {
        if (dark && pureBlack) animated.withPureBlackSurfaces() else animated
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MaterialTheme.motionScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

@Composable
private fun rememberAnimatedCoverScheme(
    target: ColorScheme,
    fadeMillis: Int = ColorTransitionMillis,
): ColorScheme {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    val spec = remember(fadeMillis) { tween<Float>(fadeMillis, easing = FastOutSlowInEasing) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = lerpColorScheme(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
    }
    return if (progress.value >= 1f) to else lerpColorScheme(from, to, progress.value)
}

private fun lerpColorScheme(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme {
    fun l(x: Color, y: Color) = lerp(x, y, t)
    return b.copy(
        primary = l(a.primary, b.primary),
        onPrimary = l(a.onPrimary, b.onPrimary),
        primaryContainer = l(a.primaryContainer, b.primaryContainer),
        onPrimaryContainer = l(a.onPrimaryContainer, b.onPrimaryContainer),
        inversePrimary = l(a.inversePrimary, b.inversePrimary),
        secondary = l(a.secondary, b.secondary),
        onSecondary = l(a.onSecondary, b.onSecondary),
        secondaryContainer = l(a.secondaryContainer, b.secondaryContainer),
        onSecondaryContainer = l(a.onSecondaryContainer, b.onSecondaryContainer),
        tertiary = l(a.tertiary, b.tertiary),
        onTertiary = l(a.onTertiary, b.onTertiary),
        tertiaryContainer = l(a.tertiaryContainer, b.tertiaryContainer),
        onTertiaryContainer = l(a.onTertiaryContainer, b.onTertiaryContainer),
        background = l(a.background, b.background),
        onBackground = l(a.onBackground, b.onBackground),
        surface = l(a.surface, b.surface),
        onSurface = l(a.onSurface, b.onSurface),
        surfaceVariant = l(a.surfaceVariant, b.surfaceVariant),
        onSurfaceVariant = l(a.onSurfaceVariant, b.onSurfaceVariant),
        surfaceTint = l(a.surfaceTint, b.surfaceTint),
        inverseSurface = l(a.inverseSurface, b.inverseSurface),
        inverseOnSurface = l(a.inverseOnSurface, b.inverseOnSurface),
        error = l(a.error, b.error),
        onError = l(a.onError, b.onError),
        errorContainer = l(a.errorContainer, b.errorContainer),
        onErrorContainer = l(a.onErrorContainer, b.onErrorContainer),
        outline = l(a.outline, b.outline),
        outlineVariant = l(a.outlineVariant, b.outlineVariant),
        scrim = l(a.scrim, b.scrim),
        surfaceBright = l(a.surfaceBright, b.surfaceBright),
        surfaceDim = l(a.surfaceDim, b.surfaceDim),
        surfaceContainer = l(a.surfaceContainer, b.surfaceContainer),
        surfaceContainerHigh = l(a.surfaceContainerHigh, b.surfaceContainerHigh),
        surfaceContainerHighest = l(a.surfaceContainerHighest, b.surfaceContainerHighest),
        surfaceContainerLow = l(a.surfaceContainerLow, b.surfaceContainerLow),
        surfaceContainerLowest = l(a.surfaceContainerLowest, b.surfaceContainerLowest),
        primaryFixed = l(a.primaryFixed, b.primaryFixed),
        primaryFixedDim = l(a.primaryFixedDim, b.primaryFixedDim),
        onPrimaryFixed = l(a.onPrimaryFixed, b.onPrimaryFixed),
        onPrimaryFixedVariant = l(a.onPrimaryFixedVariant, b.onPrimaryFixedVariant),
        secondaryFixed = l(a.secondaryFixed, b.secondaryFixed),
        secondaryFixedDim = l(a.secondaryFixedDim, b.secondaryFixedDim),
        onSecondaryFixed = l(a.onSecondaryFixed, b.onSecondaryFixed),
        onSecondaryFixedVariant = l(a.onSecondaryFixedVariant, b.onSecondaryFixedVariant),
        tertiaryFixed = l(a.tertiaryFixed, b.tertiaryFixed),
        tertiaryFixedDim = l(a.tertiaryFixedDim, b.tertiaryFixedDim),
        onTertiaryFixed = l(a.onTertiaryFixed, b.onTertiaryFixed),
        onTertiaryFixedVariant = l(a.onTertiaryFixedVariant, b.onTertiaryFixedVariant),
    )
}

/** 纯函数便于单测：范围不含迷你播放器时，即便已有封面种子也不使用。 */
internal fun coverSeedForMini(scope: PlayerCoverScope, seed: Color?): Color? =
    if (scope.appliesToMini()) seed else null

/** 纯函数便于单测：范围不含大播放器时，即便已有封面种子也不使用。 */
internal fun coverSeedForFull(scope: PlayerCoverScope, seed: Color?): Color? =
    if (scope.appliesToFull()) seed else null
