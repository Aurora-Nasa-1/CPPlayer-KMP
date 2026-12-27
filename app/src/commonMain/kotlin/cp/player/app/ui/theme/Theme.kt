package cp.player.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.animateColorScheme
import com.materialkolor.rememberDynamicColorScheme
import cp.player.app.i18n.CpStrings

/**
 * 主题模式：跟随系统 / 浅色 / 深色。
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 设置页用的短标签。
 *
 * ⚠️ 接收 [CpStrings]：枚举扩展函数在非 Composable 上下文中需显式传入多语言实例。
 */
fun ThemeMode.displayName(strings: CpStrings): String = when (this) {
    ThemeMode.SYSTEM -> strings.appearance.themeModeSystem
    ThemeMode.LIGHT -> strings.appearance.themeModeLight
    ThemeMode.DARK -> strings.appearance.themeModeDark
}

/**
 * 换色过渡时长。
 *
 * 600 ms 是权衡结果：再短会显得「跳」，再长则整棵 UI 树要在更久的时间里逐帧重组
 * —— 过渡期间 `MaterialTheme` 的 colorScheme 每帧都变，读色的 composable 会跟着重组。
 * **这个值不能随手调大。**
 */
internal const val ColorTransitionMillis = 600

/**
 * 应用主题入口。
 *
 * 管线分三段，成本差别极大，改动时务必分清：
 *
 * 1. **取种子色** —— 按 [colorSource] 从平台 / 封面 / 常量拿到一个 `Color`。
 * 2. **生成方案** —— 种子 → 完整 M3 `ColorScheme`。**这一步很贵**（几十次 HCT 转换），
 *    靠 `remember` 钉在「种子或明暗变化」时才重算。
 * 3. **逐角色插值** —— 旧方案 → 新方案，每帧只有约 40 次 `Color` lerp。这一步便宜，
 *    正是「过渡不掉帧」的关键。
 *
 * ⚠️ **不要把第 2 段搬进动画循环**（例如把 `Animatable<Color>` 的种子直接喂给
 * `dynamicColorScheme`）：那样每帧都要重算整套方案，必然掉帧。
 *
 * @param themeMode 跟随系统 / 浅色 / 深色
 * @param colorSource 种子色来源（系统 / 封面 / 固定）
 * @param paletteStyle 调色风格（见 [CpPaletteStyle]）；仅影响 materialkolor 生成的方案，
 * 平台 Monet 与静态回退不受影响。默认 [CpPaletteStyle.TONAL_SPOT]。
 * @param pureBlack 深色时把 surface 系列压成纯黑
 * @param coverSeed [ColorSource.COVER] 的当前封面种子色；null 表示当前没有曲目封面
 * @param wallpaperSeed [ColorSource.COVER] 且没有曲目封面时的**系统壁纸**回退种子色；
 *   Android 恒为 null（那边由 Monet 直接给整套方案）
 *
 * 种子 → 方案的调色规格固定为 `SPEC_2025`；风格默认 `TonalSpot`，用户可选
 * （见 [CpPaletteStyle]，参考 PixelPlayerOSS 的四档调色风格后开放）。平台 Monet
 * 路径带不了风格参数，这一点在设置页文案里也写明了。
 */
private val defaultFontFaceEnabledMap: Map<AppFontFace, Boolean> =
    AppFontFace.entries.associateWith { true }

@OptIn(ExperimentalMaterial3Api::class)
private val DesktopRippleConfiguration = RippleConfiguration(
    rippleAlpha = RippleAlpha(
        draggedAlpha = 0.08f,
        focusedAlpha = 0.08f,
        hoveredAlpha = 0.06f,
        pressedAlpha = 0.04f,
    ),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CpTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    colorSource: ColorSource = ColorSource.FIXED,
    fixedSeedColor: Color = DefaultSeedColor,
    paletteStyle: CpPaletteStyle = CpPaletteStyle.TONAL_SPOT,
    pureBlack: Boolean = false,
    coverSeed: Color? = null,
    wallpaperSeed: Color? = null,
    /** 自定义界面背景图片提取的种子色；非 null 时优先于 [colorSource] 生效。 */
    customBackgroundSeed: Color? = null,
    /**
     * Google Sans Flex 的自定义圆滑度（0–100）；null = 未自定义，跟随平台默认
     * （[cp.player.app.platform.defaultFontRoundness]，Android 16+ 为 100，其余为 0）。
     */
    fontRoundness: Int? = null,
    /**
     * 各款字体的单独开关状态（对应 [AppFontFace]），未显式指定时默认全部开启。
     */
    fontFaceEnabled: Map<AppFontFace, Boolean> = defaultFontFaceEnabledMap,
    /** 是否启用连续曲率平滑圆角（同时控制 `MaterialTheme.shapes` 与 [LocalSmoothCornersEnabled]）。 */
    smoothCorners: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    // 第 1 段：拿到目标方案。两条路 —— 平台给整套方案，或我们自己从种子色生成。
    //
    // 「跟随封面」但当前没有曲目封面（未播放 / 该曲目无封面）时回退到**系统壁纸**：
    // - Android 12+：Monet 本身就是壁纸色，直接取平台方案
    // - 桌面：没有 Monet，改取壁纸图的种子色（[platformWallpaperSeed]）
    // 两条都取不到才退到静态回退色板（Android 12 以下 / 非 Windows / 壁纸是动态壁纸）。
    //
    // ⚠️ 这个回退只在**真的没有封面**时触发。切歌时 `coverSeed` 不会先置 null
    // （见 AppModel.startCoverColorTracking），所以不会出现「每切一首歌闪一下壁纸色」。
    val coverMissing = customBackgroundSeed == null && colorSource == ColorSource.COVER && coverSeed == null
    val platformScheme =
        if (customBackgroundSeed == null && (colorSource == ColorSource.PLATFORM || coverMissing)) {
            platformDynamicScheme(dark)
        } else null

    val seed = when {
        customBackgroundSeed != null -> customBackgroundSeed
        // 平台已给出完整方案，没有「种子色」这一说。
        platformScheme != null -> null
        colorSource == ColorSource.PLATFORM -> platformAccentSeed()
        colorSource == ColorSource.COVER -> coverSeed ?: wallpaperSeed
        else -> fixedSeedColor
    }

    // 第 2 段：生成方案。只有拿不到平台 Monet 时才需要 materialkolor 展开。
    val generated = if (platformScheme == null && seed != null) {
        rememberDynamicColorScheme(
            seedColor = seed,
            isDark = dark,
            isAmoled = pureBlack,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            style = paletteStyle.materialPaletteStyle,
        )
    } else {
        null
    }

    // 表面色族去染色必须排在动画之前：平台 Monet、materialkolor、静态回退三条路都过这一关。
    // 顺序：先中性化表面（只动 surface 系），再修容器 / on 容器配对。
    // 理由见 `withNeutralSurfaces` —— 大面积底色和文字被种子色染色是「脏 + 文字糊」的根因。
    // ColorScheme 按实例比较。每帧 copy 即使颜色完全相同，也会让 Transition
    // 收到新目标，持续驱动主题及其下游页面重组。
    val baseScheme = platformScheme ?: generated ?: if (dark) DarkColors else LightColors
    val target = remember(baseScheme, dark, pureBlack) {
        baseScheme.withAppSurfaceTokens(dark = dark, pureBlack = pureBlack)
    }

    // 第 3 段：逐角色插值。
    val animated = animateColorScheme(
        colorScheme = target,
        animationSpec = { tween(ColorTransitionMillis, easing = FastOutSlowInEasing) },
    )

    // 纯黑覆盖必须排在动画**之后**：若放在动画之前，`#000` 会被插值成深灰，
    // 切换纯黑时整屏会先亮一下再变黑。
    val colorScheme = if (dark && pureBlack) {
        remember(animated) { animated.withPureBlackSurfaces() }
    } else {
        animated
    }

    // Expressive 动效方案（单例稳定引用，见 CpMotion.motionScheme）：
    // 相对默认 MotionScheme.expressive() 提高刚度并收敛阻尼，避免点击与转场发钝拖尾。
    val motionScheme = remember { CpMotion.motionScheme() }

    // 字阶 + 字体。字体要从 Compose 资源读（`Font(Res.font.*)` 是 @Composable），
    // 所以只能在主题里装配，不能放进顶层的 `val AppTypography`（见 Type.kt 的说明）。
    // remember 的 key 是 FontFamily：字体异步加载完成后它会换身份，届时字阶重建一次，
    // 之后就稳定了 —— 不会跟着上面的配色动画每帧重建。
    // 圆滑度变化会让五个字重实例全部换身份 ⇒ 字阶重建一次，这是可变字体换轴的固有代价，
    // 只发生在用户拖设置页滑杆松手的那一次。
    val googleSansFlexEnabled = fontFaceEnabled[AppFontFace.GOOGLE_SANS_FLEX] ?: true
    val effectiveRoundness = fontRoundness ?: cp.player.app.platform.defaultFontRoundness()
    val fontFamily = googleSansFlexFamily(effectiveRoundness)
    val typography: Typography = remember(fontFamily, googleSansFlexEnabled) {
        if (googleSansFlexEnabled) {
            AppTypography.withFontFamily(fontFamily)
        } else {
            AppTypography
        }
    }

    // 中日文字体（日文 = Noto Sans JP，中文 = MiSans）。
    // ⚠️ 它们不进 [typography]：字阶是全局共享的，分不清这一段内容是中文还是日文。
    // 按脚本切换发生在文本层（`buildAppStyledText`，见 FontStack.kt），
    // 这里只负责把「当前可用的字体家族」装进 CompositionLocal。
    // 桌面端随安装包内置、同步加载；Android 端由用户下载，下载完成后这里会因为
    // 状态变化重新组合，文本随之换字体 —— 不需要重启。
    val rawFontFamilies = rememberAppFontFamilies()
    val notoEnabled = fontFaceEnabled[AppFontFace.NOTO_SANS_JP] ?: true
    val misansEnabled = fontFaceEnabled[AppFontFace.MISANS] ?: true
    val appFontFamilies = remember(rawFontFamilies, notoEnabled, misansEnabled) {
        AppFontFamilies(
            japanese = if (notoEnabled) rawFontFamilies.japanese else null,
            misans = if (misansEnabled) rawFontFamilies.misans else null,
        )
    }

    cp.player.app.platform.SyncSystemBarsEffect(dark)

    CompositionLocalProvider(
        LocalThemeMode provides themeMode,
        LocalIsDarkTheme provides dark,
        LocalPureBlack provides (dark && pureBlack),
        LocalSmoothCornersEnabled provides smoothCorners,
        LocalAppFontFamilies provides appFontFamilies,
    ) {
        // Expressive 主题：相对普通 `MaterialTheme` 的差别就是注入 `MotionScheme`，
        // 让所有 material3 组件的默认动画从「匀速 tween」变成带回弹的 spring。
        // 这是「一眼看上去像 M3 Expressive」成本最低的一步。
        val isMobileInteraction = cp.player.app.platform.isAndroidPlatform() ||
            cp.player.app.ui.util.DesktopShell.isMobileMode
        val rippleConfig = if (isMobileInteraction) null else DesktopRippleConfiguration
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            typography = typography,
            shapes = if (smoothCorners) SmoothAppShapes else AppShapes,
        ) {
            // 移动端/移动预览全局关闭水波纹，把按压反馈交给形状变形、缩放与挤让；
            // 桌面端保留极轻的 hover/focus 反馈同时淡化点击波纹。
            CompositionLocalProvider(LocalRippleConfiguration provides rippleConfig, content = content)
        }
    }
}

/**
 * 表面色族去染色的统一入口，供全局 [CpTheme] 与迷你播放器局部封面配色共用。
 *
 * 顺序与原本内联在 [CpTheme] 里的代码逐字一致：先中性化表面（只动 surface 系），
 * 再修容器 / on 容器配对；纯黑例外额外抬一层可读性。纯黑覆盖仍由调用方在动画**之后**
 * 单独调用 [withPureBlackSurfaces]，这里不动。
 */
internal fun ColorScheme.withAppSurfaceTokens(dark: Boolean, pureBlack: Boolean): ColorScheme {
    val adapted = if (dark) {
        withNeutralSurfaces().withConsistentContainerPairs(dark = true)
    } else {
        withStandardLightM3ESurfaces().withConsistentContainerPairs(dark = false)
    }
    return if (dark && !pureBlack) adapted.withReadableDarkSurfaces() else adapted
}

/**
 * 把 surface 系列压到 OLED 友好的极暗色阶，**同时保住均匀的层级步长**。
 *
 * ### 为什么不是「把最小那几级压成 #000」
 *
 * 上一版只把 `surface` / `background` / `surfaceContainerLowest` 压成 `#000`，
 * 保留其余几级的**绝对值**不变（`Low`=#0A0A0D / `Container`=#0E0E12 /
 * `High`=#16161C / `Highest`=#22222A）。问题是页面掉到了 L\*=0 而卡片还停在 L\*=7.5，
 * 第一步比正常深色（L\*4.1 → 6.1，一步 2.0）**大三倍多** —— 表现就是「纯黑底上贴了一块灰板」。
 * 同时 `surfaceVariant` 被写成 `#16161C`（=High），而 M3 要求它等于
 * `surfaceContainerHighest`，于是同一个「容器色」在两种写法下差 6 个明度点。
 *
 * ### 现在的做法：以页面为 0 重新排一条**等步长**阶梯
 *
 * | 角色 | 深色 | 纯黑 |
 * |---|---|---|
 * | `surface` 页面 | L\*4.1 | **L\*0** |
 * | `surfaceContainerLow` | L\*6.1 | L\*1.8 (#070709) |
 * | `surfaceContainer` 卡片 | L\*9.0 | L\*3.0 (#0A0A0D) |
 * | `surfaceContainerHigh` 内嵌槽 | L\*12.0 | L\*6.1 (#131318) |
 * | `surfaceContainerHighest` 浮层 | L\*15.0 | L\*9.0 (#191920) |
 *
 * 整条阶梯相对正常深色**下移一档**（步长仍是 3 / 3.1 / 3 / 3，与正常深色的
 * 2 / 2.9 / 3 / 3 同量级），而不是「页面单独掉到 0、其余不动」。
 * 纯黑下的卡片比页面亮 3 个明度点 —— 黑底上才看得出卡片边界。
 *
 * ⚠️ **纯黑模式下页面就是 `#000`，这是刻意的。** 用户点这个开关的唯一目的就是让
 * 大面积像素熄灭；「页面不许是纯黑、要靠页面留一点灰来维持层级」那个思路，
 * 等于把开关的意义抵消掉一半。层级靠**卡片色阶**表达（卡片在纯黑上仍比页面亮 3 个明度点），
 * 不靠页面本身不是黑。
 *
 * ⚠️ 只覆盖 surface / background 系角色，**不动** primary / secondary / tertiary
 * —— 纯黑模式的目的是让 OLED 大面积像素熄灭，把强调色也压黑会让界面彻底失去层级。
 *
 * ⚠️ 必须在配色动画**之后**调用：若放在动画之前，`#000` 会被插值成深灰，
 * 切换纯黑时整屏会先亮一下再变黑。
 */
internal fun ColorScheme.withPureBlackSurfaces(): ColorScheme {
    fun oledStep(gray: Int, tint: Float): Color =
        lerp(Color(gray, gray, gray), primary, tint)

    val highest = oledStep(0x1C, 0.028f)
    return copy(
        surface = Color.Black,
        background = Color.Black,
        surfaceDim = Color.Black,
        surfaceBright = oledStep(0x24, 0.032f),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = oledStep(0x08, 0.012f),
        surfaceContainer = oledStep(0x0E, 0.018f),
        surfaceContainerHigh = oledStep(0x15, 0.024f),
        surfaceContainerHighest = highest,
        // M3 要求 surfaceVariant 与 surfaceContainerHighest 等值（前者已弃用，只是别名）。
        // 不等值会让仍在读 surfaceVariant 的旧代码比同页其它容器暗一档。
        surfaceVariant = highest,
    )
}

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.SYSTEM }

/**
 * **已解析的**明暗状态（把 `ThemeMode.SYSTEM` 换算成实际的 true/false 之后）。
 *
 * ⚠️ 需要「当前是不是深色」时**必须读它，不要读 `isSystemInDarkTheme()`**。
 *
 * 两者在「主题模式 = 跟随系统」时恰好相等，但本应用允许用户**显式指定**浅色 / 深色
 * （`ThemeMode.LIGHT` / `DARK`）。用户选了深色而系统是浅色时：
 * - `isSystemInDarkTheme()` → false
 * - [LocalIsDarkTheme] → true（这才是对的）
 *
 * 读错的那个会去取**另一套**色板的角色色，典型症状是「卡片与页面背景同色、整块糊住」。
 * 本仓库踩过：`SettingsKit.settingsRowContainer()` / `SongItem` / `PlayerScreen`
 * 都曾用 `isSystemInDarkTheme()` 当代理，导致「设置页的分组卡片在浅色下不可见」。
 */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

/**
 * 是否启用了纯黑 (OLED Pure Black) 模式。
 */
val LocalPureBlack = staticCompositionLocalOf { false }
