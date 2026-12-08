package cp.player.app.ui.model

/**
 * 手机端播放页风格：
 * - [ThreePane]：三段式播放器（经典多页 HorizontalPager）。
 * - [Minimal]：标准播放器（保留原仿 Apple Music 极简单页排版）。
 * - [Expressive]：M3E 表现力播放器（经典封面 + 花型大字海报双模式）。
 */
enum class MobilePlayerStyle(val storageKey: String) {
    ThreePane("three_pane"),
    Minimal("minimal"),
    Expressive("expressive"),
    ;

    companion object {
        fun fromStorageKey(key: String?, fallbackEnabled: Boolean): MobilePlayerStyle = when (key) {
            ThreePane.storageKey -> ThreePane
            Minimal.storageKey -> Minimal
            Expressive.storageKey -> Expressive
            else -> if (fallbackEnabled) Expressive else ThreePane
        }
    }
}

/**
 * 表现力播放页花型封面的取形策略：
 * - [PerSong]：每首歌映射到稳定的 7 种 `MaterialShapes` 之一；
 * - [Fixed]：固定选用用户指定的一种花型（[MobilePlayerCustomConfig.coverFixedShapeIndex]）；
 * - [Cycle]：每次切歌顺次轮换下一种花型。
 */
enum class CoverShapeMode(val storageKey: String) {
    PerSong("per_song"),
    Fixed("fixed"),
    Cycle("cycle"),
    ;

    companion object {
        fun fromStorageKey(key: String?): CoverShapeMode = entries.firstOrNull { it.storageKey == key } ?: PerSong
    }
}

/**
 * 手机端单页播放器偏好。
 *
 * 封面比例、圆角、光晕、波形、对齐与按键缩放等旧字段仅为持久化兼容保留；
 * 新版由版式统一决定视觉，使用手势、歌词字号、逐字高亮和翻译偏好。
 */
data class MobilePlayerCustomConfig(
    /** true = 单页宿主（标准仿 AM / M3E 表现力）；false = 三段式播放器（经典多页 HorizontalPager）。 */
    val enabled: Boolean = true,

    /** 手机端播放页风格。与 [enabled] 保持同步（ThreePane 对应 enabled = false）。 */
    val style: MobilePlayerStyle = if (enabled) MobilePlayerStyle.Expressive else MobilePlayerStyle.ThreePane,

    /** 封面宽度占屏幕宽度的比例 (0.55f ~ 0.95f，默认 0.72f)。 */
    val coverScale: Float = 0.72f,

    /** 封面圆角大小（dp，范围 8 ~ 40，默认 24）。 */
    val coverCornerDp: Int = 24,

    /** 封面阴影海拔（dp，范围 0 ~ 32，默认 16）。 */
    val coverElevationDp: Int = 16,

    /** 封面背后弥散环境光晕（营造浮动沉浸景深）。 */
    val ambientGlow: Boolean = true,

    /** 进度条样式：true = M3 Expressive 波形进度条，false = 经典平直进度条。 */
    val useWavySeekBar: Boolean = true,

    /** 歌词显示行数空间（默认 2 行，即 0.5 + 1 + 0.5 经典排版）。 */
    val lyricsLines: Int = 2,

    /** 歌词预览字体字号（sp，范围 14 ~ 22，默认 17）。旧版预览保留字段。 */
    val lyricsFontSizeSp: Int = 17,

    /** 歌词预览对齐方式：false = 居中对齐，true = 靠左对齐。 */
    val lyricsAlignStart: Boolean = false,

    /** 是否在歌词预览中启用逐字卡拉OK动效。旧版预览保留字段。 */
    val karaokeEnabled: Boolean = true,

    /** 是否在歌词预览中显示歌词翻译（若有）。 */
    val showTranslation: Boolean = true,

    /** 走带控制按键整体缩放比例 (0.85f ~ 1.15f，默认 1.0f)。 */
    val controlsScale: Float = 1.0f,

    /** 是否在完整歌词界面启用无操作自动沉浸（等待数秒后隐藏顶部和底部控制栏）。 */
    val lyricsImmersiveEnabled: Boolean = true,

    /** 歌词沉浸等待时间（秒，范围 2 ~ 15 秒，默认 4 秒）。 */
    val lyricsImmersiveTimeoutSeconds: Int = 4,

    /** 是否开启 M3E 表现力大字海报模式（false = 经典大封面 + 双行歌词预览，true = 大字排版 + 有机星芒封面）。 */
    val posterMode: Boolean = true,

    /** 表现力封面的花型变化策略。 */
    val coverShapeMode: CoverShapeMode = CoverShapeMode.PerSong,

    /** [CoverShapeMode.Fixed] 模式下选用的花型索引（0..6，对应 `CpCoverPolygons`）。 */
    val coverFixedShapeIndex: Int = 1,
)
