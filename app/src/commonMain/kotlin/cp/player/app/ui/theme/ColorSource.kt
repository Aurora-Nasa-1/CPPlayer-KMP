package cp.player.app.ui.theme

import androidx.compose.ui.graphics.Color
import cp.player.app.i18n.CpStrings

import com.materialkolor.PaletteStyle

/**
 * 种子色来源。
 *
 * 取代原先的 `dynamic_color` 布尔开关 —— 拆成「来源」而不是「是否动态」，是因为
 * 桌面端没有壁纸 Monet，但它同样需要一个动态来源（Windows 系统强调色 / 歌曲封面）。
 * 两者的差别只是**种子从哪来**；「种子 → 完整 M3 方案」这一段两端共用 materialkolor。
 */
enum class ColorSource {
    /**
     * 跟随系统。
     * - Android 12+：壁纸 Monet，走平台原生 `dynamicLight/DarkColorScheme`
     * - 桌面：Windows 的 DWM 强调色，作为种子交给 materialkolor
     * - 取不到时回退到 [DefaultSeedColor]
     */
    PLATFORM,

    /**
     * 跟随当前曲目的封面主色。
     *
     * 没有曲目封面时（未播放 / 该曲目无封面）回退到**系统壁纸**：
     * Android 12+ 走壁纸 Monet，桌面取壁纸图主色；两者都取不到才回退到 [DefaultSeedColor]。
     */
    COVER,

    /** 内置固定种子色（默认 [DefaultSeedColor]，可在固定配色预设中切换）。 */
    FIXED,
}

/**
 * [ColorSource.FIXED] 的默认种子色，也是各来源取不到值时的兜底。
 *
 * 刻意复用静态回退色板的蓝紫主色：这样「主题取不到色」与「根本没有主题功能」
 * 在观感上是一致的，不会出现「同一个 App 两套默认配色」。
 */
val DefaultSeedColor: Color = PrimaryLight

/**
 * 固定配色预设色卡，用于 [ColorSource.FIXED] 下的多色搭配选择。
 */
data class FixedThemeColorPreset(
    val id: String,
    val color: Color,
    val label: (CpStrings) -> String,
)

val FixedThemeColorPresets: List<FixedThemeColorPreset> = listOf(
    FixedThemeColorPreset("pixelPurple", DefaultSeedColor) { it.appearance.fixedColorPixelPurple },
    FixedThemeColorPreset("indigo", Color(0xFF4F55A5)) { it.appearance.fixedColorIndigo },
    FixedThemeColorPreset("sky", Color(0xFF2B6CB0)) { it.appearance.fixedColorSky },
    FixedThemeColorPreset("teal", Color(0xFF0F766E)) { it.appearance.fixedColorTeal },
    FixedThemeColorPreset("emerald", Color(0xFF2F855A)) { it.appearance.fixedColorEmerald },
    FixedThemeColorPreset("amber", Color(0xFFB45309)) { it.appearance.fixedColorAmber },
    FixedThemeColorPreset("coral", Color(0xFFC2415E)) { it.appearance.fixedColorCoral },
    FixedThemeColorPreset("crimson", Color(0xFFB91C1C)) { it.appearance.fixedColorCrimson },
    FixedThemeColorPreset("plum", Color(0xFF7E22CE)) { it.appearance.fixedColorPlum },
)

fun findFixedThemeColorPreset(id: String?): FixedThemeColorPreset =
    FixedThemeColorPresets.firstOrNull { it.id == id } ?: FixedThemeColorPresets.first()

fun resolveFixedSeedColor(id: String?): Color = findFixedThemeColorPreset(id).color

/**
 * 设置页用的短标签。放这里而不是 UI 层，避免两个设置页各写一份文案。
 */
fun ColorSource.displayName(strings: CpStrings): String = when (this) {
    ColorSource.PLATFORM -> strings.appearance.colorSourcePlatform
    ColorSource.COVER -> strings.appearance.colorSourceCover
    ColorSource.FIXED -> strings.appearance.colorSourceFixed
}

/**
 * 来源说明文案。
 *
 * 刻意写明**回退行为**：这三个来源都可能取不到色（平台不支持 / 无封面），
 * 用户看到配色变了却不知道为什么，是最容易误报成 bug 的一类反馈。
 */
fun ColorSource.description(strings: CpStrings, platformAvailable: Boolean): String = when (this) {
    ColorSource.PLATFORM -> if (platformAvailable) {
        strings.appearance.colorSourcePlatformOn
    } else {
        strings.appearance.colorSourcePlatformOff
    }
    ColorSource.COVER -> strings.appearance.colorSourceCoverNote
    ColorSource.FIXED -> strings.appearance.colorSourceFixedNote
}

/**
 * 调色风格：种子色展开成完整方案时的色板算法，参考 PixelPlayerOSS 的
 * `AlbumArtPaletteStyle`（Tonal Spot / Vibrant / Expressive / Fruit Salad）。
 *
 * ⚠️ 默认仍是 [TONAL_SPOT]。本仓库以前踩过「Expressive 把色相偏移与容器对比整体拉高、
 * 取色和系统对不上」的坑（见 `Color.kt` 头注），所以风格是**用户可选**而非默认切换：
 * 不选的人和以前完全一致，喜欢 PixelPlayerOSS 那种鲜明观感的人自己打开。
 *
 * ⚠️Android 平台 Monet（跟随系统 / 跟随封面无封面回退）不走这条生成管线，
 * 本设置只影响 materialkolor 生成的方案（固定配色 / 跟随封面 / 桌面端系统强调色）。
 */
enum class CpPaletteStyle {
    /** 标准 tonal spot：柔和克制，与 Android 系统 Monet / Material Theme Builder 同档。 */
    TONAL_SPOT,

    /** 鲜明：拉高彩度，接近 PixelPlayerOSS 的 Vibrant 档。 */
    VIBRANT,

    /** 表现力：色相偏移与容器对比最激进，接近 PixelPlayerOSS 的 Expressive 档。 */
    EXPRESSIVE,

    /** 果缤纷：多色相并行，接近 PixelPlayerOSS 的 Fruit Salad 档。 */
    FRUIT_SALAD,
}

/** [CpPaletteStyle] 在 materialkolor 生成管线里的对应档位。 */
val CpPaletteStyle.materialPaletteStyle: PaletteStyle
    get() = when (this) {
        CpPaletteStyle.TONAL_SPOT -> PaletteStyle.TonalSpot
        CpPaletteStyle.VIBRANT -> PaletteStyle.Vibrant
        CpPaletteStyle.EXPRESSIVE -> PaletteStyle.Expressive
        CpPaletteStyle.FRUIT_SALAD -> PaletteStyle.FruitSalad
    }

/** 设置页用的短标签，与 [ColorSource.displayName] 同例。 */
fun CpPaletteStyle.displayName(strings: CpStrings): String = when (this) {
    CpPaletteStyle.TONAL_SPOT -> strings.appearance.paletteStyleTonalSpot
    CpPaletteStyle.VIBRANT -> strings.appearance.paletteStyleVibrant
    CpPaletteStyle.EXPRESSIVE -> strings.appearance.paletteStyleExpressive
    CpPaletteStyle.FRUIT_SALAD -> strings.appearance.paletteStyleFruitSalad
}

