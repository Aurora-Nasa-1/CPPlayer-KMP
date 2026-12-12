package cp.player.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.PI

// Material 3 Expressive 配色。
//
// ⚠️ **这里不再手写色值。**
//
// 历史：本文件曾经手写 32 个角色（primary / surface / 五级容器…），只有真正被读到的
// 那部分是对的。漏掉的 16 个（`surfaceBright` / `surfaceDim` / `inversePrimary` /
// `surfaceTint` / 12 个 fixed 角色）会静默退到 `lightColorScheme()` 的**基线紫**
// （#FEF7FF / #EADDFF / #6750A4），而且手挑的 secondary / tertiary（青绿 #006A68、
// 珊瑚 #9A4529）与种子色 #4F55A5 的调色结果（近中性 #5D5D72、mauve #73547A）
// 根本不是同一套设计 —— 于是「静态回退」和「动态取色」是两种观感。
//
// 现在两条路走同一个函数：`dynamicColorScheme(seed, SPEC_2025, TonalSpot)`。
// 差异只剩「种子色是哪个」，不再有「色板是不是漏填」这一类问题。
//
// ⚠️ **默认 `style` 不要改成 `Expressive`。** 那一档会把色相偏移与容器对比整体拉高，
// 表现就是「取色很怪、和系统对不上」—— 已经踩过一次。M3E 的表达性主要来自形状与动效
// （见 `Motion.kt` / `Shape.kt`），不是配色饱和度。所以现在的策略是：默认仍为
// `TonalSpot`，另把四档风格（TonalSpot / Vibrant / Expressive / FruitSalad，参考
// PixelPlayerOSS 的 `AlbumArtPaletteStyle`）开放为用户可选设置（见 `CpPaletteStyle`），
// 默认不选的人与以前完全一致；Expressive 只出现在用户主动选择时。

/**
 * 内置固定种子色，同时是 [ColorSource.FIXED] 的种子与所有回退路径的兜底种子。
 *
 * 鲜亮紫 `#AB47BC`，取自 PixelPlayerOSS 的签名主色 `PixelPlayerPurplePrimary`：
 * 比旧默认蓝紫 `#4F55A5` 更鲜明，正是那份参考实现「一眼紫」的来源。
 * 调色规格固定 `SPEC_2025`；风格默认 `TonalSpot`（用户可选，见 [CpPaletteStyle]），
 * 与 Android 系统 Monet / Material Theme Builder 同一档 —— 这是
 * 「取色和其他 MD3 应用一致」的基准。
 */
val PrimaryLight = Color(0xFFAB47BC)

/**
 * 从种子展开整套 M3 方案。
 *
 * **为什么可以有静态回退却仍然调用生成函数**：只有「拿不到平台方案 + 拿不到种子」
 * 时才会走到这里（用户选「系统」但读不到 Windows 强调色 / 选「跟随封面」但没封面
 * 也读不到壁纸）。这条路径很冷，一次几十次 HCT 转换可以接受，所以用 `lazy` 挂住。
 *
 * ⚠️ 不要改成在 composition 里现场算 —— 那是每次重组都重算，见 `CpTheme` 第 2 段。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun seedScheme(dark: Boolean): ColorScheme = dynamicColorScheme(
    seedColor = PrimaryLight,
    isDark = dark,
    isAmoled = false,
    style = PaletteStyle.TonalSpot,
    specVersion = ColorSpec.SpecVersion.SPEC_2025,
)

/** 浅色静态回退方案。与动态取色逐角色一致（同函数、同参数）。 */
val LightColors: ColorScheme by lazy { seedScheme(dark = false) }

/** 深色静态回退方案。与动态取色逐角色一致（同函数、同参数）。 */
val DarkColors: ColorScheme by lazy { seedScheme(dark = true) }

/**
 * 修正 materialkolor 5.0.1 在 `SPEC_2025` 下的一个真实缺陷：
 * 深色方案里 `tertiaryContainer` / `onTertiaryContainer` **取反了**。
 *
 * 实测（种子 #4F55A5，深色）：`tertiaryContainer` = #F7D0FD（L\*=90，浅粉），
 * `onTertiaryContainer` = #614468（L\*=34，深紫）—— 等于在深色主题里放了一块浅色容器。
 * primary / secondary 两组的容器都是正常的深色（#4D4F74 / #393A4D），只有 tertiary 反了。
 *
 * 后果不只是「不好看」：`SettingsKit` 的图标块、`HomeScreen` 的强调卡等 15 处都用
 * `tertiaryContainer`，深色下会出现「深色页面上的浅粉块」，层级读起来是错的。
 *
 * 做法是**只在不变量被破坏时交换**，不猜色值：
 * - 浅色：容器必须比它的 on 色**亮**
 * - 深色：容器必须比它的 on 色**暗**
 *
 * 上游修好后这里会自然变成无操作，不用删。
 */
internal fun ColorScheme.withConsistentContainerPairs(dark: Boolean): ColorScheme {
    fun pair(container: Color, onContainer: Color): Pair<Color, Color> {
        val containerIsLighter = container.luminance() > onContainer.luminance()
        val expectedLighter = !dark
        return if (containerIsLighter == expectedLighter) {
            container to onContainer
        } else {
            onContainer to container
        }
    }

    val (primaryC, primaryOnC) = pair(primaryContainer, onPrimaryContainer)
    val (secondaryC, secondaryOnC) = pair(secondaryContainer, onSecondaryContainer)
    val (tertiaryC, tertiaryOnC) = pair(tertiaryContainer, onTertiaryContainer)
    val (errorC, errorOnC) = pair(errorContainer, onErrorContainer)
    return copy(
        primaryContainer = primaryC,
        onPrimaryContainer = primaryOnC,
        secondaryContainer = secondaryC,
        onSecondaryContainer = secondaryOnC,
        tertiaryContainer = tertiaryC,
        onTertiaryContainer = tertiaryOnC,
        errorContainer = errorC,
        onErrorContainer = errorOnC,
    )
}

/**
 * 底色 / 文字的**分别**去染色强度。`0` = 保持种子原色，`1` = 完全中性灰。
 *
 * 两者必须分开：M3E 的 surface 本来就是「带一点主题色相的中性色」，背景完全去色
 * 会丢掉分组模型的味道；而文字带色相压在同色相底色上才是「脏 + 发糊」的真正来源。
 *
 * - 背景 [SurfaceNeutralization]：0.18 —— 保留更明显的主题色调，但不至于整屏染色；
 * - 文字 [ContentNeutralization]：0.92 —— 近乎中性，保证任何种子色下都可读。
 */
private const val SurfaceNeutralization = 0.18f
private const val ContentNeutralization = 0.92f

/**
 * 把颜色往同明度的中性灰拉 [amount]。
 *
 * ⚠️ 用的是 sRGB 上的 luma 加权（0.2126 / 0.7152 / 0.0722），不是 HCT 的 chroma。
 * 对「低彩度的表面色」来说两者差别可以忽略，而这条不需要引入 HCT 依赖、可读性好。
 */
private fun Color.neutralized(amount: Float): Color {
    val luma = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    return Color(
        red = red + (luma - red) * amount,
        green = green + (luma - green) * amount,
        blue = blue + (luma - blue) * amount,
        alpha = alpha,
    )
}

/** 背景系：轻度去染色，保留主题色调。 */
private fun Color.neutralizedSurface(): Color = neutralized(SurfaceNeutralization)

/** 文字 / 图标系：强去染色，保证对比度与可读性。 */
private fun Color.neutralizedContent(): Color = neutralized(ContentNeutralization)

/**
 * 45°..105°（褐 / 琥珀 / 黄 / 橄榄绿）在高或极低明度的大面积表面上最容易发黄、显脏，
 * 两侧各留 20° 余弦缓冲带（25°..45° 与 105°..125°）平滑过渡，既保留冷/粉/红系主题的
 * 通透染色，又彻底压住褐黄脏色。
 */
private fun muddyHueFactor(hue: Double): Double = when {
    hue in 45.0..105.0 -> 1.0
    hue in 25.0..45.0 -> 0.5 * (1.0 - cos(PI * (hue - 25.0) / 20.0))
    hue in 105.0..125.0 -> 0.5 * (1.0 + cos(PI * (hue - 105.0) / 20.0))
    else -> 0.0
}

private fun Color.hctAt(targetTone: Double, maxChroma: Double): Color {
    val hct = Hct.fromInt(toArgb())
    return Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(maxChroma), targetTone).toInt())
}

private fun Color.hctCapped(
    targetTone: Double,
    cleanMaxChroma: Double,
    muddyMaxChroma: Double,
    chromaScale: Double = 1.0,
): Color {
    val hct = Hct.fromInt(toArgb())
    val cap = (cleanMaxChroma - (cleanMaxChroma - muddyMaxChroma) * muddyHueFactor(hct.hue)) * chromaScale
    return Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(cap), targetTone).toInt())
}

private fun Color.hctOutlineCapped(cleanMaxChroma: Double, muddyMaxChroma: Double): Color {
    val hct = Hct.fromInt(toArgb())
    val cap = cleanMaxChroma - (cleanMaxChroma - muddyMaxChroma) * muddyHueFactor(hct.hue)
    return Color(Hct.from(hct.hue, hct.chroma.coerceAtMost(cap), hct.tone).toInt())
}

/**
 * 把**普通深色**阶梯在 HCT 空间校准成丝绒质感的宽阶梯：
 *
 * - 既避开 SPEC_2025 默认 L\*4.1 过黑导致卡片与页面贴死的问题，也避免线性 RGB 调亮时的暗部偏色；
 * - 保留 3.5~4.5 个 Tone 的清晰级差：`page(T7)` → `Low(T10.5)` → `Container(T13.5)` →
 *   `High 卡片(T17.5)` → `Highest 浮层(T22.0)` → `Bright(T25.5)`；
 * - 对黄/褐/橄榄区间做与浅色同源的污色抑制，深色封面下底色深邃洁净；
 * - `onSurface` 落在 Tone 92 的柔白墨色，夜间阅读不刺眼且对比度充足。
 *
 * ⚠️ **普通深色不需要为 OLED 熄屏让步** —— 那是独立开关 `pureBlack` 的事。
 */
internal fun ColorScheme.withReadableDarkSurfaces(): ColorScheme {
    fun Color.darkSurface(targetTone: Double, chromaScale: Double = 1.0): Color =
        hctCapped(targetTone = targetTone, cleanMaxChroma = 9.5, muddyMaxChroma = 3.2, chromaScale = chromaScale)

    val page = surface.darkSurface(targetTone = 7.0, chromaScale = 0.75)
    val highest = surfaceContainerHighest.darkSurface(targetTone = 22.0, chromaScale = 1.08)
    return copy(
        background = page,
        onBackground = onBackground.hctAt(targetTone = 92.0, maxChroma = 2.0),
        surface = page,
        onSurface = onSurface.hctAt(targetTone = 92.0, maxChroma = 2.0),
        surfaceDim = surfaceDim.darkSurface(targetTone = 6.0, chromaScale = 0.7),
        surfaceBright = surfaceBright.darkSurface(targetTone = 25.5, chromaScale = 1.1),
        surfaceContainerLowest = surfaceContainerLowest.darkSurface(targetTone = 4.5, chromaScale = 0.65),
        surfaceContainerLow = surfaceContainerLow.darkSurface(targetTone = 10.5, chromaScale = 0.85),
        surfaceContainer = surfaceContainer.darkSurface(targetTone = 13.5, chromaScale = 0.95),
        surfaceContainerHigh = surfaceContainerHigh.darkSurface(targetTone = 17.5, chromaScale = 1.0),
        surfaceContainerHighest = highest,
        surfaceVariant = highest, // M3: surfaceVariant 是 Highest 的别名
        onSurfaceVariant = onSurfaceVariant.hctAt(targetTone = 74.0, maxChroma = 5.5),
        outline = outline.hctOutlineCapped(cleanMaxChroma = 10.0, muddyMaxChroma = 4.5),
        outlineVariant = outlineVariant.hctOutlineCapped(cleanMaxChroma = 10.0, muddyMaxChroma = 4.5),
        inverseSurface = inverseSurface.hctCapped(targetTone = 92.0, cleanMaxChroma = 6.5, muddyMaxChroma = 3.0),
        inverseOnSurface = inverseOnSurface.hctAt(targetTone = 15.0, maxChroma = 2.0),
    )
}

/**
 * 浅色模式下按 HCT 空间校准成**通透协调的 M3E 表面阶梯**。
 *
 * - **回归标准 M3E Tone 间距**：`Lowest` 纯白 `T100` / `Bright` `T99` / `surface` `T98` /
 *   `Low` `T96` / `Container` `T94` / `High` `T92` / `Highest` `T90` / `Dim` `T87`，
 *   与卡片模型（`T94` 分组底 + `T96` 栏位/Chrome + `T100` 白卡）拉开充足呼吸感；
 * - **适度保留主题染色**：蓝/紫/青/粉/红允许 `Chroma ≤ 10.5`，让页面底色与强调容器色属于同一套调色板；
 *   褐/琥珀/黄/橄榄区间（45°..105°，含两侧 20° 缓冲）平滑收紧到 `2.2`，消除纸面发黄发脏；
 * - **描边与字色**：`outline` / `outlineVariant` 保留 `NeutralVariant` 色调（上限 `10.0`，黄褐 `4.0`），
 *   不再压到比表面还灰；`onSurface` 回到标准 `T10`、`onSurfaceVariant` 回到 `T30`。
 *
 * ⚠️ **不动** `primary*` / `secondary*` / `tertiary*` / `error*`。
 */
internal fun ColorScheme.withStandardLightM3ESurfaces(): ColorScheme {
    fun Color.lightSurface(targetTone: Double, chromaScale: Double = 1.0): Color =
        hctCapped(targetTone = targetTone, cleanMaxChroma = 10.5, muddyMaxChroma = 2.2, chromaScale = chromaScale)

    val page = surfaceContainer.lightSurface(targetTone = 94.0, chromaScale = 1.0)
    val base = surface.lightSurface(targetTone = 98.0, chromaScale = 0.72)
    val highest = surfaceContainerHighest.lightSurface(targetTone = 90.0, chromaScale = 1.15)
    return copy(
        background = base,
        onBackground = onBackground.hctAt(targetTone = 10.0, maxChroma = 2.0),
        surface = base,
        onSurface = onSurface.hctAt(targetTone = 10.0, maxChroma = 2.0),
        surfaceBright = surfaceBright.lightSurface(targetTone = 99.0, chromaScale = 0.5),
        surfaceDim = surfaceDim.lightSurface(targetTone = 87.0, chromaScale = 1.15),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = surfaceContainerLow.lightSurface(targetTone = 96.0, chromaScale = 0.9),
        surfaceContainer = page,
        surfaceContainerHigh = surfaceContainerHigh.lightSurface(targetTone = 92.0, chromaScale = 1.08),
        surfaceContainerHighest = highest,
        surfaceVariant = highest,
        onSurfaceVariant = onSurfaceVariant.hctAt(targetTone = 30.0, maxChroma = 6.0),
        outline = outline.hctOutlineCapped(cleanMaxChroma = 10.0, muddyMaxChroma = 4.0),
        outlineVariant = outlineVariant.hctOutlineCapped(cleanMaxChroma = 10.0, muddyMaxChroma = 4.0),
        inverseSurface = inverseSurface.hctCapped(targetTone = 20.0, cleanMaxChroma = 7.0, muddyMaxChroma = 2.8),
        inverseOnSurface = inverseOnSurface.hctAt(targetTone = 95.0, maxChroma = 2.0),
    )
}

/**
 * 分离底色与文字的色相：**背景保留主题色调、文字保持中性**。
 *
 * ### 为什么不是「全部去染色」
 *
 * 跟随封面取色时，整套 surface 会被同一个色相染色。褐色种子的深色方案实测：
 *
 * | 角色 | 实测 | 问题 |
 * |---|---|---|
 * | `surface` 页面 | #130C0C | 大面积暖色 |
 * | `surfaceContainer` 卡片 | #211717 | 与页面同色相，只靠明度差 |
 * | `onSurface` 正文 | #FFDAD9（粉调） | **文字染色才是「脏」的根源** |
 * | `onSurfaceVariant` 次要文字 | #BCA6A5（粉调） | 同上 |
 *
 * 「脏」是**底色与文字同色相 + 层级差太小**的叠加，不是染色本身。M3E 的分组模型要求
 * 背景是「带主题色调的中性色」，全部去色会丢掉这个味道。所以分开处理：
 *
 * - 背景系（surface / 各级容器 / outline）：`neutralizedSurface()` —— 轻度去色，
 *   保留可见的封面色调；卡片是白/亮灰，与染色背景明度差足够大，堆不出「脏」。
 * - 文字系（on* / inverseOnSurface）：`neutralizedContent()` —— 近乎中性，
 *   任何种子色下都可读。
 *
 * ⚠️ 只动 surface / onSurface / outline / inverse 系。`primary*` / `secondary*` /
 * `tertiary*` / `error*` 一律不动 —— 那是强调色，是种子色唯一的出口。
 *
 * ⚠️ 顺序：必须在 `withConsistentContainerPairs` **之前**，否则配对判据用的还是
 * 去染色前的亮度关系（虽然去染色不改明度，但两者都是 copy，别赌）。
 */
internal fun ColorScheme.withNeutralSurfaces(): ColorScheme = copy(
    background = background.neutralizedSurface(),
    onBackground = onBackground.neutralizedContent(),
    surface = surface.neutralizedSurface(),
    onSurface = onSurface.neutralizedContent(),
    surfaceVariant = surfaceVariant.neutralizedSurface(),
    onSurfaceVariant = onSurfaceVariant.neutralizedContent(),
    surfaceDim = surfaceDim.neutralizedSurface(),
    surfaceBright = surfaceBright.neutralizedSurface(),
    surfaceContainerLowest = surfaceContainerLowest.neutralizedSurface(),
    surfaceContainerLow = surfaceContainerLow.neutralizedSurface(),
    surfaceContainer = surfaceContainer.neutralizedSurface(),
    surfaceContainerHigh = surfaceContainerHigh.neutralizedSurface(),
    surfaceContainerHighest = surfaceContainerHighest.neutralizedSurface(),
    outline = outline.neutralizedSurface(),
    outlineVariant = outlineVariant.neutralizedSurface(),
    inverseSurface = inverseSurface.neutralizedSurface(),
    inverseOnSurface = inverseOnSurface.neutralizedContent(),
)

/**
 * M3 扩展语义状态色板（Success / Warning）。
 *
 * 浅/深色分别按 Tonal 算法与 WCAG AA（≥ 4.5:1）校准，避免页面直接硬编码
 * `Color(0xFF4CAF50)` / `Color(0xFFFF9800)` 导致浅色模式下对比度跌破 3:1。
 */
@Immutable
data class CpSemanticColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

private val LightSemanticColors = CpSemanticColors(
    success = Color(0xFF1B6E2D),
    onSuccess = Color(0xFFFFFFFF),
    successContainer = Color(0xFFD2F5D7),
    onSuccessContainer = Color(0xFF002107),
    warning = Color(0xFF8A5000),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0xFFFFDFB8),
    onWarningContainer = Color(0xFF2C1600),
)

private val DarkSemanticColors = CpSemanticColors(
    success = Color(0xFF81D88B),
    onSuccess = Color(0xFF00390F),
    successContainer = Color(0xFF00531A),
    onSuccessContainer = Color(0xFFB8F5BE),
    warning = Color(0xFFFFB95D),
    onWarning = Color(0xFF492900),
    warningContainer = Color(0xFF693C00),
    onWarningContainer = Color(0xFFFFDFB8),
)

/** 根据当前已解析的明暗主题返回合规的语义状态色板。 */
@Composable
fun cpSemanticColors(): CpSemanticColors =
    if (LocalIsDarkTheme.current) DarkSemanticColors else LightSemanticColors
