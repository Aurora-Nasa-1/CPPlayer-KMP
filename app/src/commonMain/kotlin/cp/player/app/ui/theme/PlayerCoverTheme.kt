package cp.player.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.animateColorScheme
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
        animate = false,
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
            style = PaletteStyle.TonalSpot,
        )
    } else null

    // 没种子时直接复用父级实例，避免二次 withAppSurfaceTokens 把表面色再中性化一遍。
    val target = remember(generated, parentScheme, dark, pureBlack) {
        if (generated != null) generated.withAppSurfaceTokens(dark, pureBlack) else parentScheme
    }
    // 大播放器整棵子树都读 ColorScheme：逐帧插值会让整屏每帧重组（换歌时帧率狂掉），
    // 所以大播放器直接取目标色，背景/光晕自身已有平滑过渡；迷你播放器子树小，保留动画。
    val animated = if (animate) {
        animateColorScheme(
            colorScheme = target,
            animationSpec = { tween(ColorTransitionMillis, easing = FastOutSlowInEasing) },
        )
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

/** 纯函数便于单测：范围不含迷你播放器时，即便已有封面种子也不使用。 */
internal fun coverSeedForMini(scope: PlayerCoverScope, seed: Color?): Color? =
    if (scope.appliesToMini()) seed else null

/** 纯函数便于单测：范围不含大播放器时，即便已有封面种子也不使用。 */
internal fun coverSeedForFull(scope: PlayerCoverScope, seed: Color?): Color? =
    if (scope.appliesToFull()) seed else null
