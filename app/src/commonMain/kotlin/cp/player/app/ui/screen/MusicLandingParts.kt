package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCoverPolygons
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.provider.ProviderCapability
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf

/** Real artwork with a static, readable failure state, including failed requests. */
@Composable
internal fun LandingArtwork(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.MusicNote, null,
            Modifier.fillMaxSize(0.3f), tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(url, targetPx = 512),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** 根据本地小时数返回问候语（不依赖 kotlinx-datetime，走跨平台 localDateTimeOf）。 */
@Composable
internal fun homeTimeGreeting(): String {
    val isZh = cpStrings().home.dailyTitle == "每日推荐"
    val hour = remember { localDateTimeOf(currentTimeMillis()).hour }
    return if (isZh) {
        when (hour) {
            in 5..10 -> "早上好"
            in 11..13 -> "中午好"
            in 14..17 -> "下午好"
            in 18..22 -> "晚上好"
            else -> "夜深了"
        }
    } else {
        when (hour) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            in 18..22 -> "Good evening"
            else -> "Late night"
        }
    }
}

/**
 * 手机首页首屏：整屏编辑式「为你推荐」封面。
 *
 * 没有卡片容器与全局圆角，标题直接写在页面上，
 * 大留白把版面撑满一屏，只在右中偏上放一张 **M3E 有机多角形封面**（每次日推变化换一个随机轮廓），
 * 右下角一颗「随机」按钮负责「不知道听什么」的主路径。
 *
 * 高度由调用方给（`fillParentMaxHeight`）—— 这个组件只负责把一屏排满：
 * 眉标 + 大标题（顶部）／封面（中部）／曲数·时长 + 随机（底部），三段之间是留白而不是间距。
 *
 * @param songs 日推曲目。为空时（本地模式 / 未登录）仍渲染封面占位与标题，
 *   随机按钮置灰 —— 首屏不会因为没数据塌成一块空白。
 * @param dailyLoaded 日推首轮请求是否已落定；未落定前不显示「0 首」，
 *   避免其他区块先回来时首屏闪现 0 首。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MobileEditorialHero(
    songs: List<TrackSummary>,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    dailyLoaded: Boolean = true,
) {
    val home = cpStrings().home
    val lead = songs.firstOrNull()
    val totalMs = songs.sumOf { it.durationMs }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 随机轮廓按「当前这批日推」稳定：同一天反复进出首页形状不变，换一批歌才换一张封面形态。
    val polygon = remember(lead?.id) { CpCoverPolygons.random() }
    val alternate = remember(polygon) { CpCoverPolygons.filter { it !== polygon }.random() }
    val morph = remember(polygon, alternate) { Morph(polygon, alternate) }
    // 按压时在两个有机轮廓之间做一次空间形变 —— 这是「封面是活的」的唯一表达，
    // 静止态不做任何动画（首页首屏常驻，动一下就变成干扰）。
    val morphFraction by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "heroCoverMorph",
    )
    val coverScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "heroCoverScale",
    )
    val coverShape = remember(morph, morphFraction) { CpMorphShape(polygon, morph, morphFraction) }

    BoxWithConstraints(modifier) {
        val coverSize = minOf(maxWidth * 0.70f, maxHeight * 0.50f).coerceIn(148.dp, 360.dp)
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .width(20.dp)
                            .height(1.5.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                    )
                    CpText(
                        text = home.dailyTitle,
                        style = MaterialTheme.typography.labelMedium,
                        letterSpacing = 2.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                CpText(
                    text = home.forYou,
                    style = MaterialTheme.typography.displaySmall,
                    fontSize = 42.sp,
                    lineHeight = 48.sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = (-0.8).sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .size(coverSize)
                        .graphicsLayer {
                            scaleX = coverScale
                            scaleY = coverScale
                        }
                        .clip(coverShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = androidx.compose.material3.ripple(),
                            enabled = songs.isNotEmpty(),
                            onClick = actions.onOpenDaily,
                        ),
                ) {
                    LandingArtwork(lead?.coverUrl, Modifier.fillMaxSize())
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        text = if (dailyLoaded) home.trackCount(songs.size) else "…",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CpText(
                        text = if (dailyLoaded) formatTimeMs(totalMs) else "--:--",
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = actions.onShuffleDaily,
                    enabled = songs.isNotEmpty(),
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.height(52.dp),
                ) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    CpText(
                        text = home.shuffle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/**
 * 首页「每日推荐」的紧凑列表：序号 + 曲名/歌手 + 时长，无封面、无卡片底。
 *
 * 首屏已经用整屏封面承担了「看」的部分，这里只需要「挑一首点进去」；
 * 再放一遍 52dp 封面行会把同一批歌画两遍，且把首屏下第一段推得很低。
 */
@Composable
internal fun MobileDailyCompactList(
    songs: List<TrackSummary>,
    onPlayIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    limit: Int = 6,
) {
    Column(modifier.fillMaxWidth()) {
        songs.take(limit).forEachIndexed { index, track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onPlayIndex(index) }
                    .padding(horizontal = 6.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CpText(
                    text = (index + 1).toString().padStart(2, '0'),
                    style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.width(22.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        text = track.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    CpText(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                CpText(
                    text = formatTimeMs(track.durationMs),
                    style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/**
 * 首页快捷入口的一条数据：手机与桌面共用同一份清单。
 *
 * 分两级呈现：私人 FM 与心动模式是「听什么」的决策入口，单独提级为双色大卡；
 * 本地曲库与最近播放是导航入口，收在下方次级行。无音源或能力不支持时对应
 * 条目直接不出现，不留置灰占位。
 */
internal data class HomeQuickEntry(
    val title: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val onClick: () -> Unit,
    /** 提级大卡（私人 FM / 心动模式）；false 为次级行（本地曲库 / 最近播放）。 */
    val featured: Boolean = false,
)

/**
 * 构造首页快捷入口清单（手机与桌面共用）。
 *
 * 桌面端不再把「本地随机 / 私人 FM」合成主格、也不再把「本地曲库 / 心动模式」
 * 二选一：四条按同一条件出现，与手机端完全一致；需要置灰的条目由清单里的
 * `enabled` 表达（当前只有心动模式在无日推时置灰，其余条目恒可用）。
 */
@Composable
internal fun rememberHomeQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
): List<HomeQuickEntry> {
    val home = cpStrings().home
    val local = AppModel.activeProvider() == null
    val recommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    // 本地模式下没有在线能力：私人 FM 与心动模式整条不出现（桌面端旧版式会把
    // 本地随机顶成主格，那是版式差异不是数据差异，这里一并去掉）。
    return buildList {
        add(
            HomeQuickEntry(
                title = home.localLibrary,
                subtitle = home.localLibraryNote,
                icon = Icons.Rounded.FolderOpen,
                onClick = actions.onOpenLocalLibrary,
            ),
        )
        if (!local && recommend) {
            add(
                HomeQuickEntry(
                    title = home.personalFm,
                    subtitle = home.personalFmNote,
                    icon = Icons.Rounded.Radio,
                    onClick = actions.onPlayPersonalFm,
                    featured = true,
                ),
            )
        }
        if (!local) {
            add(
                HomeQuickEntry(
                    title = home.intelligenceTitle,
                    subtitle = if (dailyAvailable) home.intelligenceNote else home.intelligenceNeedsDaily,
                    icon = Icons.Rounded.Favorite,
                    onClick = actions.onOpenIntelligence,
                    featured = true,
                ),
            )
        }
        add(
            HomeQuickEntry(
                title = home.recentTitle,
                subtitle = home.recentNote,
                icon = Icons.Rounded.History,
                onClick = actions.onOpenRecentPlays,
            ),
        )
    }
}

/**
 * 首页快捷入口「提级双卡」：私人 FM 与心动模式各一张彩色容器卡（见 [HomeSpotlightCard]），
 * 下方本地曲库 / 最近播放收成次级行（见 [HomeSecondaryEntry]）。
 *
 * 提级依据：这两项是「不知道听什么时点哪个」的决策入口，与其余导航入口不是一个层级；
 * 四条平铺时视觉重量被摊薄，点哪个要逐个读小字。无音源 / 不支持推荐时对应卡整张不出现，
 * 本地模式只剩次级行。
 *
 * 手机端用这一套；桌面端走 [DesktopHomeQuickEntries]（四条并排同高），见
 * `HomeDesktopExpressive.kt` 的 `DesktopQuickEntries`。
 */
@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun HomeQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val entries = rememberHomeQuickEntries(actions, dailyAvailable)
    val featured = entries.filter { it.featured }
    val secondary = entries.filter { !it.featured }
    val scheme = MaterialTheme.colorScheme
    // 私人 FM 走主色、心动走第三色：与首屏舞台的 primaryContainer + tertiary 光晕同族，
    // 读起来是「每日推荐」之外的两个听法，而不是两个设置入口。
    val featuredPalettes = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val featuredPolygons = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Sunny)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (featured.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                featured.forEachIndexed { index, entry ->
                    val (bg, fg) = featuredPalettes[index % featuredPalettes.size]
                    HomeSpotlightCard(
                        entry = entry,
                        containerColor = bg,
                        contentColor = fg,
                        polygon = featuredPolygons[index % featuredPolygons.size],
                        modifier = Modifier.weight(1f),
                        height = if (compact) 132.dp else 148.dp,
                    )
                }
            }
        }
        if (secondary.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                secondary.forEach { entry ->
                    HomeSecondaryEntry(entry = entry, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 提级大卡：彩色容器（同族角落辉光）+ 有机形状徽章 + 大标题 + 说明 + 播放圆钮。
 *
 * 按卡片实际宽度分三档，而不是按端硬分：宽卡保持横排三段的大标题；中卡收紧
 * 内边距与徽章／播放钮，把省出的宽度还给文案；窄卡改竖排（图标与播放钮同置
 * 顶行，标题＋说明在底部满宽），标题降一档并自动缩字兜底，避免「私人 FM」
 * 被图标与播放钮挤掉字。
 * 整卡可点，播放钮只是视觉锚点（不单独拦截点击，避免小热区）。说明允许两行，
 * 窄屏下截断不撑高卡片。`compact` 只决定卡高，不再决定字号——字号跟实测宽走。
 */
@Composable
private fun HomeSpotlightCard(
    entry: HomeQuickEntry,
    containerColor: Color,
    contentColor: Color,
    polygon: androidx.graphics.shapes.RoundedPolygon,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 148.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = cp.player.app.ui.theme.rememberCpCornerShape(28.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .height(height)
            .cpPressScale(interaction, pressedScale = 0.97f),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    // 右上角同族辉光（辉光色 = 卡面内容色低透明），与首屏舞台的暖光同源：
                    // 让平涂容器有光源方向，而不是一块纯色板。
                    val center = Offset(size.width * 0.86f, size.height * 0.06f)
                    val radius = size.maxDimension * 0.9f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to contentColor.copy(alpha = 0.20f),
                            0.5f to contentColor.copy(alpha = 0.07f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                },
        ) {
            val titleStyle: TextStyle =
                if (maxWidth >= 240.dp) MaterialTheme.typography.titleLarge
                else MaterialTheme.typography.titleMedium
            // 22sp 标题 + 52dp 徽章 + 44dp 播放钮在窄卡里只剩约 50dp 给文字：
            // 必须先降档（间距／徽章／播放钮），降完仍放不下再靠自动缩字，
            // 保证「私人 FM ／ Personal FM ／ Heartbeat mode」完整显示而不是省略号。
            @Composable
            fun SpotlightTitle(textModifier: Modifier = Modifier) {
                CpAutoSizeText(
                    text = entry.title,
                    modifier = textModifier,
                    style = titleStyle,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    minFontSize = 14.sp,
                )
            }
            @Composable
            fun SpotlightPlayButton(size: androidx.compose.ui.unit.Dp) {
                Box(
                    Modifier
                        .size(size)
                        .clip(CircleShape)
                        .background(contentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = containerColor,
                        modifier = Modifier.size(size * 0.5f),
                    )
                }
            }
            if (maxWidth >= 300.dp) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CpShapeBadge(
                        icon = entry.icon,
                        polygon = polygon,
                        size = 52.dp,
                        containerColor = contentColor,
                        contentColor = containerColor,
                    )
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SpotlightTitle()
                        CpText(
                            text = entry.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor.copy(alpha = 0.72f),
                            maxLines = 2,
                        )
                    }
                    SpotlightPlayButton(size = 44.dp)
                }
            } else if (maxWidth >= 200.dp) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CpShapeBadge(
                        icon = entry.icon,
                        polygon = polygon,
                        size = 44.dp,
                        containerColor = contentColor,
                        contentColor = containerColor,
                    )
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SpotlightTitle()
                        CpText(
                            text = entry.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = contentColor.copy(alpha = 0.72f),
                            maxLines = 2,
                        )
                    }
                    SpotlightPlayButton(size = 36.dp)
                }
            } else {
                // 窄卡竖排：图标与播放钮同置顶行（左右各一），标题＋说明沉到卡底满宽排布，
                // 说明降一档字号——132dp 紧凑卡高要同时装下顶行、标题与两行说明，
                // 任一项按横排档位都会溢高被切。播放钮不再悬在右下角，避免压住说明尾行。
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CpShapeBadge(
                            icon = entry.icon,
                            polygon = polygon,
                            size = 40.dp,
                            containerColor = contentColor,
                            contentColor = containerColor,
                        )
                        Spacer(Modifier.weight(1f))
                        SpotlightPlayButton(size = 36.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    SpotlightTitle(textModifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    CpText(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.72f),
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * 桌面端快捷入口：四条并排一行、等宽等高，不分上下两排。
 *
 * 桌面宽度够四列（内容宽 600dp 以上每列约 140dp 起），手机那套「上排彩卡 + 下排中性行」
 * 在桌面上只需滚动一屏就能看完，分两排只会多占一屏高度。这里四条统一走竖排卡：
 * 图标徽章在顶、标题与五字说明在底，与手机窄卡的竖排档位同形，只是拉到桌面卡高。
 * 条目缺失时（本地模式只剩本地曲库 / 最近播放）仍并排在同一行，不留空位、不置灰。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopHomeQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val entries = rememberHomeQuickEntries(actions, dailyAvailable)
    val scheme = MaterialTheme.colorScheme
    val featuredPalettes = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val featuredPolygons = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Sunny)
    val secondaryPolygons = listOf(MaterialShapes.Pentagon, MaterialShapes.Pill)
    var featuredIndex = 0
    var secondaryIndex = 0
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        entries.forEach { entry ->
            val palette = if (entry.featured) {
                featuredPalettes[featuredIndex++ % featuredPalettes.size]
            } else {
                null
            }
            val polygon = if (entry.featured) {
                featuredPolygons[(featuredIndex - 1) % featuredPolygons.size]
            } else {
                secondaryPolygons[secondaryIndex++ % secondaryPolygons.size]
            }
            DesktopQuickEntryCard(
                entry = entry,
                featuredPalette = palette,
                polygon = polygon,
                modifier = Modifier.weight(if (entry.featured) 1.28f else 1f),
            )
        }
    }
}

/** 桌面并排快捷卡：有机多边形徽章在上、标题与说明满宽在下，非对称 Bento 比例。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopQuickEntryCard(
    entry: HomeQuickEntry,
    featuredPalette: Pair<Color, Color>?,
    polygon: androidx.graphics.shapes.RoundedPolygon,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val containerColor = featuredPalette?.first ?: cpCardSurface()
    val contentColor = featuredPalette?.second ?: scheme.onSurface
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = cp.player.app.ui.theme.rememberCpCornerShape(26.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .height(136.dp)
            .cpPressScale(interaction, pressedScale = 0.975f),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (entry.featured) {
                        Modifier.drawBehind {
                            val center = Offset(size.width * 0.88f, size.height * 0.10f)
                            val radius = size.maxDimension * 0.85f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to contentColor.copy(alpha = 0.16f),
                                    0.55f to contentColor.copy(alpha = 0.05f),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = radius,
                                ),
                                radius = radius,
                                center = center,
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CpShapeBadge(
                        icon = entry.icon,
                        polygon = polygon,
                        size = 44.dp,
                        containerColor = if (entry.featured) contentColor else scheme.secondaryContainer,
                        contentColor = if (entry.featured) containerColor else scheme.onSecondaryContainer,
                    )
                    if (entry.featured) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(contentColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = contentColor.copy(alpha = 0.56f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                CpText(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                CpText(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.74f),
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 次级入口：中性卡面小行（圆形徽章 + 标题 + 说明 + 箭头），不抢提级卡的色块重量。
 */
@Composable
private fun HomeSecondaryEntry(
    entry: HomeQuickEntry,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = cp.player.app.ui.theme.rememberCpCornerShape(24.dp),
        color = cpCardSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .height(72.dp)
            .cpPressScale(interaction, pressedScale = 0.98f),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                CpText(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 手机端快捷入口：与桌面同一组合（提级双卡在上、次级行在下），卡高收一档。
 *
 * 首屏是一整屏编辑式封面，入口组排在日推列表之后，滚动后自然露出。
 */
@Composable
internal fun MobileQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    HomeQuickEntries(actions = actions, dailyAvailable = dailyAvailable, modifier = modifier, compact = true)
}

private data class HomeGenrePreset(
    val titleZh: String,
    val titleEn: String,
    val queryZh: String,
    val queryEn: String,
)

private val HomeGenrePresets = listOf(
    HomeGenrePreset("华语精选", "Mandopop", "华语流行", "Mandopop"),
    HomeGenrePreset("深夜Lo-Fi", "Chill & Lo-Fi", "轻音乐", "Lo-Fi"),
    HomeGenrePreset("独立摇滚", "Indie & Rock", "独立摇滚", "Indie Rock"),
    HomeGenrePreset("爵士民谣", "Jazz & Folk", "爵士", "Jazz"),
)

/**
 * M3E 曲风探索卡片组：
 * - 移动端为 2×2 双列彩色容器卡
 * - 桌面端为 4 等分单行陈列
 * 复用 `CpShapeBadge` 形成高辨识度发现入口。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeGenreExploreCards(
    onSelectGenre: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isZh = cpStrings().home.dailyTitle == "每日推荐"
    val colorScheme = MaterialTheme.colorScheme
    val columns = if (compact) 2 else 4
    val polygons = remember {
        listOf(
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Burst,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Sunny,
        )
    }
    val icons = remember {
        listOf(
            Icons.Rounded.Album,
            Icons.Rounded.GraphicEq,
            Icons.Rounded.Radio,
            Icons.Rounded.Favorite,
        )
    }
    val containers = listOf(
        colorScheme.primaryContainer to colorScheme.onPrimaryContainer,
        colorScheme.secondaryContainer to colorScheme.onSecondaryContainer,
        colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer,
        colorScheme.surfaceContainerHighest to colorScheme.onSurface,
    )
    val badgeContainers = listOf(
        colorScheme.primary to colorScheme.onPrimary,
        colorScheme.secondary to colorScheme.onSecondary,
        colorScheme.tertiary to colorScheme.onTertiary,
        colorScheme.primaryContainer to colorScheme.onPrimaryContainer,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HomeGenrePresets.chunked(columns).forEachIndexed { rowIdx, rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowItems.forEachIndexed { colIdx, preset ->
                    val index = rowIdx * columns + colIdx
                    val (bg, fg) = containers[index % containers.size]
                    val (badgeBg, badgeFg) = badgeContainers[index % badgeContainers.size]
                    val title = if (isZh) preset.titleZh else preset.titleEn
                    val query = if (isZh) preset.queryZh else preset.queryEn
                    val interaction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = { onSelectGenre(query) },
                        shape = cp.player.app.ui.theme.rememberCpCornerShape(24.dp),
                        color = bg,
                        contentColor = fg,
                        interactionSource = interaction,
                        modifier = Modifier
                            .weight(1f)
                            .height(if (compact) 76.dp else 82.dp)
                            .cpPressScale(interaction, pressedScale = 0.96f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CpShapeBadge(
                                icon = icons[index % icons.size],
                                polygon = polygons[index % polygons.size],
                                size = 44.dp,
                                containerColor = badgeBg,
                                contentColor = badgeFg,
                            )
                            CpText(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = fg,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
