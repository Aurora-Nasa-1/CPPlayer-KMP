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
 * 全局主题仍然由 [ColorSource] 决定，这里只覆盖迷你播放器读到的 `ColorScheme`。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MiniPlayerCoverThemeHost(content: @Composable () -> Unit) {
    val scope by AppModel.playerCoverScopeFlow.collectAsState()
    val coverSeed by AppModel.coverSeedFlow.collectAsState()
    val dark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val parentScheme = MaterialTheme.colorScheme
    val seed = coverSeedForMini(scope, coverSeed)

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
    val animated = animateColorScheme(
        colorScheme = target,
        animationSpec = { tween(ColorTransitionMillis, easing = FastOutSlowInEasing) },
    )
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
