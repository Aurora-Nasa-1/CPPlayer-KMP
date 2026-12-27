package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpPlayPauseButton
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.LazyScrollRow
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.PlaylistCoverCard
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberPressLatch
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpIsCjkScript
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary
import cp.player.core.provider.ProviderCapability

/**
 * 桌面首页的 M3E 表现力版式。
 *
 * ### 为什么单独成文件
 * `HomeScreen.kt` 里那套「问候 → 巨卡 + 并排卡 → 三个等宽快捷条 → 2×4 行网格 →
 * 封面栅格 → 封面栅格 → 封面栅格」的骨架是**五条同构横幅**：每段都是「标题行 + 等分格子」，
 * 层级只能靠字号区分，读起来像一张张表。这里的每个区块换一种**版式族**：
 *
 * | 区块 | 旧版式 | 新版式 |
 * |---|---|---|
 * | 每日推荐 | 左卡 + 右侧「正在播放」卡（两块并排） | 一整块**舞台**：左侧大字报 + 右侧封面/播放翼 |
 * | 快捷入口 | 三个等宽胶囊 | **非对称 bento**（1.7 : 1 : 1，主入口带副标题与波形） |
 * | 最近播放 | 2 行 × 4 列等分行 | **横向轨道**（宽卡，可滚） |
 * | 发现歌单 | 六列等分栅格 | **multi-browse 轮播**（大小交替、可横扫） |
 * | 排行榜 | 3×2 封面卡栅格 | **榜单板**（大号名次 + 行，首列加宽） |
 * | 新碟 / 歌手 | 封面栅格 / 圆形栅格 | 横向轨道（小封面 / 圆头像） |
 *
 * 只动版式与样式：所有回调、状态、数据来源都不变（`HomeActions` 一个都没删）。
 */

// ============================================================ 页头

/**
 * 页头：左大字问候，右动作簇。
 *
 * 与旧版差异只在**对齐与呼吸**：改成底对齐（问候的基线与右侧按钮底边齐平），
 * 按钮从 44dp 提到 48dp，问候与副标题压到 2dp —— 页头更紧、更像报刊刊头，
 * 把视觉重量让给下面那块舞台。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopHomeMasthead(
    subtitle: String,
    posterWallLabel: String,
    onOpenAlbumWall: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val greeting = homeTimeGreeting()
    val chromeActive = LocalWindowChromeActive.current
    // 平板宽轨已有 rail 搜索 FAB + 壳层顶栏搜索，页头再放一颗就是第三个搜索入口；
    // 桌面端没有系统标题栏时的窗口 chrome 仍靠这颗（!chromeActive 分支不变）。
    val isTablet = isTabletLayout()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CpText(
                text = greeting,
                style = CpExpTitle.hero(greeting),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (subtitle.isNotBlank()) {
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onOpenAlbumWall,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
            ) {
                Icon(cp.player.app.ui.wall.PosterWallIcon, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(posterWallLabel)
            }
            if (!chromeActive && !isTablet) {
                FilledTonalIconButton(
                    onClick = onOpenSearch,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null)
                }
            }
        }
    }
}

// ============================================================ 每日推荐舞台

/**
 * 每日推荐**舞台**：左翼大字报（曲名 + 接下来两首 + 播放全部），右翼一张**贴边满高封面**。
 *
 * 旧版是两块并排的卡（左 1.45 : 右 1），各有各的圆角、底色与内边距，中间一道 20dp 缝 ——
 * 读起来是「两个组件」而不是「一个焦点」。
 *
 * ⚠️ 右翼的形状是这一版的关键：封面**宽度 = 舞台高度**（正方）、上下左右全部贴边，
 * 于是左右分割落在 2 : 1 上。上一版把 172dp 的封面摆在右半的留白正中，
 * 四周全是空，1200dp 宽的舞台看上去就是「比例不协调」——留白不是留白，是没排完的版面。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopDailyHero(
    songs: List<TrackSummary>,
    nowPlaying: State<NowPlayingSnapshot>,
    actions: HomeActions,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    if (songs.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val container = scheme.primaryContainer
    val onContainer = scheme.onPrimaryContainer
    val glow = scheme.tertiary
    val lead = songs.firstOrNull()
    val totalMs = songs.sumOf { it.durationMs }
    val heroHeight = if (compact) 336.dp else 400.dp
    // 封面按舞台宽度比例取宽而不是写死：桌面正方形满高贴边（宽=高），
    // 平板窄档封面约占舞台 40%（600dp 窗口约 240dp），避免挤压左翼大字报。
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val coverWidth = if (compact) (maxWidth * 0.40f).coerceIn(200.dp, 260.dp) else heroHeight

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .clip(cp.player.app.ui.theme.rememberCpCornerShape(if (compact) 32.dp else 40.dp))
            .background(container)
            // 右上角一团同族暖光：让整块紫面有光源方向，而不是一片平涂。
            .drawBehind {
                val center = Offset(size.width * 0.82f, size.height * 0.10f)
                val radius = size.maxDimension * 0.86f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to glow.copy(alpha = 0.26f),
                        0.48f to glow.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            },
    ) {
        Row(Modifier.fillMaxSize()) {
            // ── 左翼：大字报 + 「接下来」两首 ──
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = if (compact) 26.dp else 36.dp, end = if (compact) 20.dp else 28.dp, top = 28.dp, bottom = 28.dp),
            ) {
                HeroEyebrow(
                    label = cpStrings().home.dailyTitle,
                    meta = "${songs.size} 首 · ${formatTimeMs(totalMs)}",
                    onContainer = onContainer,
                )
                Spacer(Modifier.height(if (compact) 14.dp else 20.dp))
                CpText(
                    text = lead?.name.orEmpty(),
                    style = heroDisplayStyle(lead?.name.orEmpty(), compact),
                    color = onContainer,
                    maxLines = 2,
                    minLines = 1,
                )
                if (!lead?.artist.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    CpText(
                        text = lead?.artist.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = onContainer.copy(alpha = 0.76f),
                        maxLines = 1,
                    )
                }
                // 「接下来」两首：左翼中段原本是一大片空白（大字报 + 底部按钮，中间什么都没有），
                // 补两条真实可播的曲目，舞台才立得住，也顺手给日推一个「从这里开始听」的入口。
                val upcoming = remember(songs, compact) {
                    songs.drop(1).take(if (compact) 1 else 2)
                }
                if (upcoming.isNotEmpty()) {
                    Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
                    upcoming.forEachIndexed { index, item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { actions.onPlayDailyTrack(item) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CpText(
                                text = "0${index + 2}",
                                style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                                color = onContainer.copy(alpha = 0.44f),
                                maxLines = 1,
                            )
                            CpText(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = onContainer.copy(alpha = 0.84f),
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            CpText(
                                text = formatTimeMs(item.durationMs),
                                style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                                color = onContainer.copy(alpha = 0.44f),
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                CpSplitButton(
                    onLeadingClick = { lead?.let(actions.onPlayDailyTrack) },
                    leadingContent = {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(cpStrings().library.playAll, fontWeight = FontWeight.SemiBold)
                    },
                    onTrailingClick = actions.onOpenDaily,
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.size(20.dp))
                    },
                    modifier = Modifier.width(if (compact) 232.dp else 286.dp).height(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = onContainer,
                        contentColor = container,
                    ),
                )
            }

            // ── 右翼：满高方形封面，贴容器右边缘（不留白）──
            HeroCoverPanel(
                songs = songs,
                snapshot = nowPlaying.value,
                onTogglePlayPause = actions.onTogglePlayPause,
                onOpenPlayer = actions.onOpenPlayer,
                modifier = Modifier.width(coverWidth).fillMaxHeight(),
            )
        }
    }
    }
}

/** 舞台左上角的小标签 + 时长统计。 */
@Composable
private fun HeroEyebrow(label: String, meta: String, onContainer: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(shape = CircleShape, color = onContainer.copy(alpha = 0.12f)) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Equalizer, null, Modifier.size(14.dp), tint = onContainer)
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = onContainer,
                )
            }
        }
        CpText(
            text = meta,
            style = MaterialTheme.typography.labelMedium,
            color = onContainer.copy(alpha = 0.68f),
            maxLines = 1,
        )
    }
}

/** 舞台标题排印：比 `CpExpTitle.hero` 再大一档，CJK 只轻微拉伸。 */
@Composable
private fun heroDisplayStyle(text: String, compact: Boolean): androidx.compose.ui.text.TextStyle {
    val cjk = text.cpIsCjkScript()
    val base = if (compact) 32.sp else 42.sp
    return MaterialTheme.typography.displaySmall.copy(
        fontSize = if (cjk) base else base * 1.06f,
        lineHeight = if (cjk) base * 1.12f else base * 1.16f,
        fontWeight = FontWeight.Black,
        letterSpacing = (-0.6).sp,
        textGeometricTransform = TextGeometricTransform(scaleX = if (cjk) 1.04f else 1.12f),
    )
}

/**
 * 舞台右翼：**贴边的满高封面**，在播信息压在封面底部的暗渐变上。
 *
 * 为什么不是「留白里摆一张小封面」：舞台是整页最宽的一块（1200+dp），
 * 中间塞一张 172dp 的图，四周全是空 —— 比例一眼就不对（像海报留白过大）。
 * 现在封面按舞台高度铺满右侧、宽度 = 高度（正方），右边缘直接贴容器圆角，
 * 视觉上成为「舞台的封面墙」，左翼大字报与它形成 2:1 的稳定分割。
 */
@Composable
private fun HeroCoverPanel(
    songs: List<TrackSummary>,
    snapshot: NowPlayingSnapshot,
    onTogglePlayPause: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val lead = songs.firstOrNull()
    val track = snapshot.track
    val progress = if (snapshot.durationMs > 0) {
        snapshot.positionMs.toFloat() / snapshot.durationMs
    } else {
        0f
    }
    Box(modifier) {
        LandingArtwork(track?.coverUrl ?: lead?.coverUrl, Modifier.fillMaxSize())
        if (track != null) {
            // 压暗只在**有字要压**的时候加：没有在播时留一层黑底渐变，
            // 会让封面看起来「下半截脏了」—— 那层渐变没有承载任何信息。
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.46f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.74f),
                    ),
                ),
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPlayer)
                    .padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CpText(
                    text = if (snapshot.isPlaying) s.home.nowPlaying else s.home.paused,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.74f),
                    maxLines = 1,
                )
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
                CpText(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CpWavyProgress(
                        progress = progress,
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.26f),
                        waveFlowing = snapshot.isPlaying,
                        modifier = Modifier.weight(1f),
                    )
                    CpPlayPauseButton(
                        isPlaying = snapshot.isPlaying,
                        onClick = onTogglePlayPause,
                        size = 40.dp,
                        containerColor = Color.White,
                        contentColor = Color.Black,
                    )
                }
                CpText(
                    text = "${formatTimeMs(snapshot.positionMs)} / " +
                        if (snapshot.durationMs > 0) formatTimeMs(snapshot.durationMs) else "--:--",
                    style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                    color = Color.White.copy(alpha = 0.66f),
                    maxLines = 1,
                )
            }
        }
    }
}

// ============================================================ 快捷入口（提级双卡）

/**
 * 桌面端快捷入口：本地曲库 / 私人 FM / 心动模式 / 最近播放四条并排一行、等宽等高。
 * 本地模式下私人 FM 与心动模式整条不出现，只剩两条仍并排在同一行，不留空位。
 *
 * 实现收在 [DesktopHomeQuickEntries]（`MusicLandingParts.kt`），这里只是桌面入口点；
 * 手机端仍是上排彩卡 + 下排次级行的两排版式，不共用这一列。
 */
@Composable
internal fun DesktopQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    DesktopHomeQuickEntries(actions = actions, dailyAvailable = dailyAvailable, modifier = modifier)
}

// ============================================================ 最近播放轨道

/**
 * 「最近播放」从 2×4 等分网格改成**横向轨道**：每张卡更宽（320dp），曲名不再被截成两三个字，
 * 并且只占一行高度 —— 首屏因此能往上提一整段。
 */
@Composable
internal fun DesktopRecentRail(
    tracks: List<TrackSummary>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (TrackSummary, Int) -> Unit,
    onOptions: (TrackSummary) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tracks.isEmpty()) return
    val s = cpStrings()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 平板（600dp）一张 320dp 卡占大半屏；卡宽取可用宽度的 72% 并夹在 260..320dp，桌面仍是 320dp。
        val cardWidth = (maxWidth * 0.72f).coerceIn(260.dp, 320.dp)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(
                title = s.home.recentTitle,
                compact = true,
                action = {
                    TextButton(onClick = onOpenAll) { CpText(s.library.seeAll) }
                },
            )
            LazyScrollRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                itemsIndexed(tracks, key = { index, track -> "${track.id}-$index" }) { index, track ->
                    RecentRailCard(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlay(track, index) },
                        onOptions = { onOptions(track) },
                        modifier = Modifier.width(cardWidth),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecentRailCard(
    track: TrackSummary,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    val rawPressed by interactionSource.collectIsPressedAsState()
    val latchedPressed = rememberPressLatch(rawPressed, holdMillis = 110L)
    val cardCorner by animateDpAsState(
        targetValue = when {
            latchedPressed -> 14.dp
            isCurrent -> 34.dp
            else -> 20.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "recentRailCardCorner",
    )
    val coverCorner by animateDpAsState(
        targetValue = if (isCurrent) 24.dp else 14.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "recentRailCoverCorner",
    )
    val subtitleColor = if (isCurrent) scheme.onSecondaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .height(68.dp)
            .cpPressScale(interactionSource, pressedScale = 0.98f),
        shape = rememberCpCornerShape(cardCorner),
        color = if (isCurrent) scheme.secondaryContainer else cpCardSurface(),
        contentColor = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(48.dp).clip(rememberCpCornerShape(coverCorner))) {
                CpCoverPlaceholder(Modifier.fillMaxSize(), corner = coverCorner, animated = false)
                if (!track.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(track.coverUrl, targetPx = 192),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (isCurrent) {
                    CpPlayingEqualizer(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp),
                        isPlaying = isPlaying,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                CpText(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onOptions,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = subtitleColor,
                ),
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = s.contextMenu.moreActions,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// ============================================================ 发现歌单轮播

/**
 * 「发现歌单」：横向大卡轨道（卡宽随可用宽度走，600dp 约 176dp、宽屏 212dp，都是正方形）。
 *
 * ⚠️ 这里**不能**用 `HorizontalMultiBrowseCarousel`：它的滚轮只做 Final 兜底，
 * 而首页这层 ScrollColumn 几乎永远还能继续纵向滚，滚轮永远轮不到轮播上，
 * 用户看到的就是「没有横向滚动机制」；页面不够宽时它还会把 preferredItemWidth
 * 挤进单屏，右边缘那张卡被压成一条竖边。`LazyScrollRow` 有原生横向拖拽、
 * 滚轮到页尾才接管的接力语义，以及底部桌面滚动条，桌面/窄窗口共用同一条路。
 */
@Composable
internal fun DesktopPlaylistStage(
    playlists: List<PlaylistSummary>,
    loading: Boolean,
    onOpen: (PlaylistSummary) -> Unit,
    onPlay: (PlaylistSummary) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = s.home.discoveryTitle,
            compact = true,
            action = if (trailing != null) {
                { trailing() }
            } else {
                null
            },
        )
        if (loading && playlists.isEmpty()) {
            // 占位走等分 weight，不写死宽度：窄窗口下四张 196dp 的空卡会横向溢出页面。
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(260.dp)
                            .clip(cp.player.app.ui.theme.rememberCpCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
            }
            return@Column
        }
        if (playlists.isEmpty()) return@Column
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 卡宽随可用宽度走（600dp 约 176dp、宽屏 212dp），高度与卡片正方形保持 1:1，无底部空带。
            val itemWidth = (maxWidth / 3.4f).coerceIn(172.dp, 212.dp)
            LazyScrollRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                val playlistKeys = uniqueLazyKeys(playlists) { "playlist:${it.resourceId}:${it.id}" }
                itemsIndexed(
                    playlists,
                    // 与 LibraryScreen 一致：resourceId 可能为空/重复，拼上 id 才唯一。
                    key = { index, _ -> playlistKeys[index] },
                ) { _, playlist ->
                    PlaylistCoverCard(
                        playlist = playlist,
                        onClick = { onOpen(playlist) },
                        onPlayClick = { onPlay(playlist) },
                        fillWidth = true,
                        fillHeight = true,
                        modifier = Modifier
                            .width(itemWidth)
                            .aspectRatio(1f),
                    )
                }
            }
        }
    }
}

// ============================================================ 排行榜板

/**
 * 「排行榜」从 3×2 封面卡栅格改成**一块榜单板**：一行四列，每列是「大号名次 + 封面 + 榜名」，
 * 首列加宽（1.35 : 1 : 1 : 1）做出主次；整块只占一行高度，比六张封面卡省一半竖向空间。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopChartBoard(
    rankings: List<RankingSummary>,
    onOpenRanking: (RankingSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (rankings.isEmpty()) return
    val s = cpStrings()
    // 按实际宽度分列：桌面一行四列，600dp 平板一行两列（每列至少约 280dp 才放得下名次+封面+榜名）。
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 840.dp) 2 else 4
        val items = rankings.take(columns * 2)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(title = s.home.rankingTitle, compact = true)
            items.chunked(columns).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth().height(112.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    rowItems.forEach { ranking ->
                        val index = rankings.indexOf(ranking)
                        ChartBoardTile(
                            ranking = ranking,
                            index = index,
                            featured = index == 0,
                            onClick = { onOpenRanking(ranking) },
                            modifier = Modifier
                                .weight(if (index == 0) 1.25f else 1f)
                                .fillMaxHeight(),
                        )
                    }
                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ChartBoardTile(
    ranking: RankingSummary,
    index: Int,
    featured: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    val rawPressed by interactionSource.collectIsPressedAsState()
    val latchedPressed = rememberPressLatch(rawPressed, holdMillis = 110L)
    val tileCorner by animateDpAsState(
        targetValue = if (latchedPressed) 18.dp else 28.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "chartBoardTileCorner",
    )
    Surface(
        onClick = {
            CoverFlight.openPlaylist(ranking.resourceId, ranking.coverUrl)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier.cpPressScale(interactionSource, pressedScale = 0.98f),
        shape = rememberCpCornerShape(tileCorner),
        color = if (featured) scheme.surfaceContainerHigh else cpCardSurface(),
        contentColor = scheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = if (featured) 18.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (featured) 16.dp else 12.dp),
        ) {
            CpText(
                text = "${index + 1}",
                style = CpTypography.timecode(
                    if (featured) {
                        MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Black)
                    } else {
                        MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black)
                    },
                ),
                color = scheme.primary.copy(alpha = if (featured) 0.9f else 0.55f),
                maxLines = 1,
            )
            Box(Modifier.size(if (featured) 56.dp else 48.dp).clip(RoundedCornerShape(16.dp))) {
                CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 16.dp, animated = false)
                if (!ranking.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(ranking.coverUrl, targetPx = 192),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = ranking.name,
                    style = if (featured) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                val meta = listOfNotNull(
                    ranking.updateFrequency,
                    s.contextMenu.trackCount(ranking.trackCount),
                ).joinToString(" · ")
                CpText(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (featured) {
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ============================================================ 新碟 / 歌手轨道

/** 新碟上架：横向轨道（150dp 小封面），与排行榜板一起构成「编辑推荐」的两条视线。 */
@Composable
internal fun DesktopNewAlbumRail(
    albums: List<AlbumSummary>,
    onOpen: (AlbumSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (albums.isEmpty()) return
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = s.home.newAlbumsTitle, compact = true)
        LazyScrollRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            val albumKeys = uniqueLazyKeys(albums) { it.resourceId }
            itemsIndexed(albums, key = { index, _ -> albumKeys[index] }) { _, album ->
                Column(
                    Modifier
                        .width(150.dp)
                        .cpBounceClickable(onClick = { onOpen(album) }),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(cp.player.app.ui.theme.rememberCpCornerShape(20.dp)),
                    ) {
                        CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 20.dp, animated = false)
                        if (!album.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rememberCoverImageRequest(album.coverUrl, targetPx = 384),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    CpText(
                        text = album.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    CpText(
                        text = album.artistName ?: s.home.unknownArtist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 热门歌手：横向轨道 + 圆形头像，比等分圆形栅格更松，也更容易一眼扫过。 */
@Composable
internal fun DesktopArtistRail(
    artists: List<ArtistSummary>,
    onOpen: (ArtistSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (artists.isEmpty()) return
    val s = cpStrings()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = s.home.hotArtistsTitle, compact = true)
        LazyScrollRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            val artistKeys = uniqueLazyKeys(artists) { it.resourceId }
            itemsIndexed(artists, key = { index, _ -> artistKeys[index] }) { _, artist ->
                Column(
                    Modifier
                        .width(104.dp)
                        .cpBounceClickable(onClick = { onOpen(artist) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(92.dp)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), CircleShape),
                        ) {
                            CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 92.dp, animated = false)
                        }
                        if (!artist.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rememberCoverImageRequest(artist.avatarUrl, targetPx = 256),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        }
                    }
                    CpText(
                        text = artist.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
