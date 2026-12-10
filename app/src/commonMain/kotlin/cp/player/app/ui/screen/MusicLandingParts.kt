package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpActionGroupItem
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpCookie12Shape
import cp.player.app.ui.component.CpExpressiveArtwork
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpSmoothCornerShape
import cp.player.app.ui.component.CpPlayPauseButton
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.LegacyListItem
import cp.player.app.ui.component.bentoOutline
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberPressLatch
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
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
 * 移动端「听点别的」分组入口卡：利用 [LegacyListItem] 构成 M3E 外圆内方的分段卡片组。
 */
@Composable
internal fun MobileExploreQuickList(
    actions: HomeActions,
    dailyAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val isZh = cpStrings().home.dailyTitle == "每日推荐"
    val local = AppModel.activeProvider() == null
    val recommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    data class QuickEntry(
        val title: String,
        val subtitle: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector,
        val onClick: () -> Unit,
    )
    val entries = buildList {
        add(
            QuickEntry(
                title = if (isZh) "本地音乐" else "Local Music",
                subtitle = if (isZh) "设备里的音乐，离线也能听" else "Listen offline from your device",
                icon = Icons.Rounded.FolderOpen,
                onClick = actions.onOpenLocalLibrary,
            ),
        )
        if (!local && recommend) {
            add(
                QuickEntry(
                    title = if (isZh) "私人 FM" else "Personal FM",
                    subtitle = if (isZh) "随心漫游，持续推送贴合口味的歌" else "Endless radio tuned to your taste",
                    icon = Icons.Rounded.Radio,
                    onClick = actions.onPlayPersonalFm,
                ),
            )
        }
        if (!local && dailyAvailable) {
            add(
                QuickEntry(
                    title = if (isZh) "心动模式" else "Heartbeat Mode",
                    subtitle = if (isZh) "围绕红心曲目展开的延伸歌单" else "Dynamic mix built from your favorites",
                    icon = Icons.Rounded.Favorite,
                    onClick = actions.onOpenIntelligence,
                ),
            )
        }
        add(
            QuickEntry(
                title = if (isZh) "最近播放" else "Recently Played",
                subtitle = if (isZh) "续听刚听过的旋律与足迹" else "Pick up right where you left off",
                icon = Icons.Rounded.History,
                onClick = actions.onOpenRecentPlays,
            ),
        )
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
        entries.forEachIndexed { idx, entry ->
            LegacyListItem(
                index = idx,
                total = entries.size,
                onClick = entry.onClick,
                containerColor = cpCardSurface(),
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(MaterialTheme.shapes.medium)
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
                },
                headlineContent = {
                    CpText(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                },
                supportingContent = {
                    CpText(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                },
                trailingContent = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DailySelectionFocus(
    songs: List<TrackSummary>,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isDark = LocalIsDarkTheme.current
    val isZh = cpStrings().home.dailyTitle == "每日推荐"
    val interactionSource = remember { MutableInteractionSource() }
    val glowTint = MaterialTheme.colorScheme.tertiary
    val leadTrack = songs.firstOrNull()
    // 背面那张封面：日选是一整组歌，底层叠第二首的专辑图（没有就退回主封面），
    // 与前景九瓣封面错开角度，做出「一叠唱片」的层次。
    val backingCoverUrl = songs.asSequence().drop(1)
        .mapNotNull { track -> track.coverUrl?.takeIf { it.isNotBlank() } }
        .firstOrNull()
        ?: leadTrack?.coverUrl

    BoxWithConstraints(modifier) {
        val isCompact = compact || maxWidth < 420.dp
        val extraCompact = maxWidth < 280.dp

        if (isCompact) {
            val boundedHeight = maxHeight != Dp.Infinity
            val cardTop = if (boundedHeight) 14.dp else 18.dp
            val coverSize = if (boundedHeight) {
                minOf(maxWidth * 0.40f, maxHeight * 0.56f).coerceIn(108.dp, 144.dp)
            } else {
                (maxWidth * 0.41f).coerceIn(124.dp, 162.dp)
            }
            val coverInteraction = remember { MutableInteractionSource() }
            val coverPressed by coverInteraction.collectIsPressedAsState()
            val coverHovered by coverInteraction.collectIsHoveredAsState()
            val cardPressed by interactionSource.collectIsPressedAsState()
            val cardHovered by interactionSource.collectIsHoveredAsState()
            val coverEngaged = coverPressed || coverHovered || cardPressed || cardHovered
            val textMinHeight = (coverSize - cardTop - 18.dp).coerceAtLeast(88.dp)

            Surface(
                onClick = actions.onOpenDaily,
                modifier = Modifier
                    .padding(top = cardTop)
                    .fillMaxWidth()
                    .cpPressScale(interactionSource, pressedScale = 0.985f),
                shape = CpSmoothCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                interactionSource = interactionSource,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val center = Offset(size.width * 0.80f, size.height * 0.36f)
                            val radius = size.maxDimension * 0.68f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to glowTint.copy(alpha = if (isDark) 0.24f else 0.17f),
                                    0.55f to glowTint.copy(alpha = if (isDark) 0.08f else 0.05f),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = radius,
                                ),
                                radius = radius,
                                center = center,
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = if (boundedHeight) 16.dp else 18.dp),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(end = coverSize + 8.dp)
                            .heightIn(min = textMinHeight),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CpText(
                            if (isZh) "每日推荐" else "Daily Mix",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.86f),
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CpText(
                                text = "${songs.size}",
                                style = CpTypography.timecode(
                                    if (extraCompact) MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Black)
                                    else CpTextStyles.displayMetric,
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                            )
                            CpText(
                                text = if (isZh) "首" else "tracks",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                modifier = Modifier.padding(bottom = 8.dp),
                                maxLines = 1,
                            )
                        }
                        if (leadTrack != null && !extraCompact) {
                            Spacer(Modifier.height(2.dp))
                            CpText(
                                text = leadTrack.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.74f),
                                maxLines = 1,
                            )
                        }
                    }

                    Spacer(Modifier.height(if (boundedHeight) 12.dp else 16.dp))

                    DailyActionButtonGroup(
                        isZh = isZh,
                        playEnabled = leadTrack != null,
                        onPlay = { leadTrack?.let(actions.onPlayDailyTrack) },
                        onOpenDaily = actions.onOpenDaily,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 移动端封面采用 M3E 有机多角形，轻探出卡片顶缘营造层次感，互动时同步形变。
            DailyPolygonCover(
                coverUrl = leadTrack?.coverUrl,
                backingCoverUrl = backingCoverUrl,
                engaged = coverEngaged,
                pressed = coverPressed || cardPressed,
                size = coverSize,
                isDark = isDark,
                onClick = actions.onOpenDaily,
                interactionSource = coverInteraction,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp),
            )
        } else {
            val coverSize = (maxHeight - 36.dp).coerceIn(136.dp, 180.dp)
            val cardPressed by interactionSource.collectIsPressedAsState()
            val cardHovered by interactionSource.collectIsHoveredAsState()
            val coverEngaged = cardPressed || cardHovered
            Surface(
                onClick = actions.onOpenDaily,
                modifier = Modifier
                    .fillMaxSize()
                    .cpPressScale(interactionSource, pressedScale = 0.985f),
                shape = CpSmoothCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                interactionSource = interactionSource,
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val center = Offset(size.width * 0.80f, size.height * 0.44f)
                            val radius = size.maxDimension * 0.68f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to glowTint.copy(alpha = if (isDark) 0.22f else 0.16f),
                                    0.55f to glowTint.copy(alpha = if (isDark) 0.07f else 0.05f),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = radius,
                                ),
                                radius = radius,
                                center = center,
                            )
                        }
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CpText(
                                if (isZh) "每日推荐" else "Daily Mix",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.86f),
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CpText(
                                    text = "${songs.size}",
                                    style = CpTypography.timecode(
                                        if (extraCompact) MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Black)
                                        else CpTextStyles.displayMetric,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                )
                                CpText(
                                    text = if (isZh) "首" else "tracks",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(bottom = 8.dp),
                                    maxLines = 1,
                                )
                            }
                            if (leadTrack != null && !extraCompact) {
                                Spacer(Modifier.height(2.dp))
                                CpText(
                                    text = leadTrack.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.74f),
                                    maxLines = 1,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }

                        DailyActionButtonGroup(
                            isZh = isZh,
                            playEnabled = leadTrack != null,
                            onPlay = { leadTrack?.let(actions.onPlayDailyTrack) },
                            onOpenDaily = actions.onOpenDaily,
                            modifier = Modifier.widthIn(max = 276.dp).fillMaxWidth(),
                        )
                    }

                    DailyPolygonCover(
                        coverUrl = leadTrack?.coverUrl,
                        backingCoverUrl = backingCoverUrl,
                        engaged = coverEngaged,
                        pressed = cardPressed,
                        size = coverSize,
                        isDark = isDark,
                    )
                }
            }
        }
    }
}

/**
 * 每日推荐卡底部的 M3E 连通分组按钮（播放 / 进入歌单）：
 * 外端完整胶囊、相邻内角紧缝 6dp，按压时触发 140ms 锁存与空间弹簧——
 * 被按按钮横向扩张、内角舒张至 18dp，邻键顺势让位，配合图标微缩放与触感反馈。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DailyActionButtonGroup(
    isZh: Boolean,
    playEnabled: Boolean,
    onPlay: () -> Unit,
    onOpenDaily: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalCpHaptics.current
    val buttonHeight = CpSpacing.touchTarget
    val outerRadius = buttonHeight / 2
    val innerRest = 6.dp
    val innerHover = 12.dp
    val innerPressed = 18.dp

    val playInteraction = remember { MutableInteractionSource() }
    val openInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    val openPressed by openInteraction.collectIsPressedAsState()
    val playHovered by playInteraction.collectIsHoveredAsState()
    val openHovered by openInteraction.collectIsHoveredAsState()
    val playLatched = rememberPressLatch(playPressed)
    val openLatched = rememberPressLatch(openPressed)

    val playBaseWeight = 1f
    val openBaseWeight = 1.24f
    val weightSpec = CpMotion.spatialFast<Float>()
    val playWeight by animateFloatAsState(
        targetValue = when {
            playLatched -> playBaseWeight * 1.15f
            openLatched -> playBaseWeight * 0.86f
            playHovered -> playBaseWeight * 1.05f
            openHovered -> playBaseWeight * 0.96f
            else -> playBaseWeight
        },
        animationSpec = weightSpec,
        label = "dailyGroupPlayWeight",
    )
    val openWeight by animateFloatAsState(
        targetValue = when {
            openLatched -> openBaseWeight * 1.14f
            playLatched -> openBaseWeight * 0.86f
            openHovered -> openBaseWeight * 1.05f
            playHovered -> openBaseWeight * 0.96f
            else -> openBaseWeight
        },
        animationSpec = weightSpec,
        label = "dailyGroupOpenWeight",
    )

    val cornerSpec = CpMotion.spatialFast<Dp>()
    val playInnerCorner by animateDpAsState(
        targetValue = when {
            !playEnabled -> innerRest
            playLatched -> innerPressed
            playHovered -> innerHover
            else -> innerRest
        },
        animationSpec = cornerSpec,
        label = "dailyGroupPlayCorner",
    )
    val openInnerCorner by animateDpAsState(
        targetValue = when {
            openLatched -> innerPressed
            openHovered -> innerHover
            else -> innerRest
        },
        animationSpec = cornerSpec,
        label = "dailyGroupOpenCorner",
    )

    val playIconScale by animateFloatAsState(
        targetValue = when {
            !playEnabled -> 1f
            playLatched -> 0.90f
            playHovered -> 1.12f
            else -> 1f
        },
        animationSpec = CpMotion.spatialFast(),
        label = "dailyGroupPlayIconScale",
    )
    val openIconScale by animateFloatAsState(
        targetValue = when {
            openLatched -> 0.92f
            openHovered -> 1.08f
            else -> 1f
        },
        animationSpec = CpMotion.spatialFast(),
        label = "dailyGroupOpenIconScale",
    )

    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val openBg by animateColorAsState(
        targetValue = when {
            openLatched -> onContainer.copy(alpha = 0.24f)
            openHovered -> onContainer.copy(alpha = 0.18f)
            else -> onContainer.copy(alpha = 0.13f)
        },
        animationSpec = CpMotion.effectsFast(),
        label = "dailyGroupOpenBg",
    )
    val playBg = if (playEnabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = {
                haptics.perform(CpHaptic.Confirm)
                onPlay()
            },
            enabled = playEnabled,
            interactionSource = playInteraction,
            modifier = Modifier
                .weight(playWeight)
                .height(buttonHeight)
                .cpPressScale(playInteraction, pressedScale = 0.97f),
            shape = RoundedCornerShape(
                topStart = outerRadius,
                bottomStart = outerRadius,
                topEnd = playInnerCorner,
                bottomEnd = playInnerCorner,
            ),
            color = playBg,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = playIconScale
                            scaleY = playIconScale
                        },
                )
                Spacer(Modifier.width(5.dp))
                CpText(
                    text = if (isZh) "播放" else "Play",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Surface(
            onClick = {
                haptics.perform(CpHaptic.Tick)
                onOpenDaily()
            },
            interactionSource = openInteraction,
            modifier = Modifier
                .weight(openWeight)
                .height(buttonHeight)
                .cpPressScale(openInteraction, pressedScale = 0.97f),
            shape = RoundedCornerShape(
                topStart = openInnerCorner,
                bottomStart = openInnerCorner,
                topEnd = outerRadius,
                bottomEnd = outerRadius,
            ),
            color = openBg,
            contentColor = onContainer,
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer {
                            scaleX = openIconScale
                            scaleY = openIconScale
                        },
                )
                Spacer(Modifier.width(6.dp))
                CpText(
                    text = if (isZh) "进入歌单" else "Open Mix",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 每日推荐卡的 M3E 多角形封面：静置为九瓣波浪饼干（`Cookie9Sided`），悬停/按压时弹性形变为
 * 十二瓣轮廓（`Cookie12Sided`）。底层错开角度叠一张**第二首的封面**（[backingCoverUrl]，
 * 缺图时退回纯色块），用卡片容器色压淡，读起来是「一叠唱片」而不是一块留白；
 * 静止零动画开销。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DailyPolygonCover(
    coverUrl: String?,
    engaged: Boolean,
    pressed: Boolean,
    size: Dp,
    isDark: Boolean,
    backingCoverUrl: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val morph = remember { Morph(MaterialShapes.Cookie9Sided, MaterialShapes.Cookie12Sided) }
    val morphFraction by animateFloatAsState(
        targetValue = if (engaged) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "dailyCoverMorph",
    )
    val coverScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.97f
            engaged -> 1.03f
            else -> 1f
        },
        animationSpec = CpMotion.spatialFast(),
        label = "dailyCoverScale",
    )
    val coverRotation by animateFloatAsState(
        targetValue = if (engaged) -3f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "dailyCoverRotation",
    )
    val backingRotation by animateFloatAsState(
        targetValue = if (engaged) 24f else 15f,
        animationSpec = CpMotion.spatialFast(),
        label = "dailyCoverBackingRotation",
    )
    val coverShape = remember(morph, morphFraction) {
        CpMorphShape(MaterialShapes.Cookie9Sided, morph, morphFraction)
    }
    val backingColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.24f else 0.14f)
    // 背面封面的"压淡"蒙层：向卡片容器色靠拢，让它退到前景之后但仍看得出是一张专辑图。
    val backingScrim = MaterialTheme.colorScheme.primaryContainer
        .copy(alpha = if (isDark) 0.58f else 0.52f)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = backingRotation
                    scaleX = 1.04f
                    scaleY = 1.04f
                }
                .clip(CpCookie12Shape)
                .background(backingColor),
        ) {
            if (!backingCoverUrl.isNullOrBlank()) {
                LandingArtwork(backingCoverUrl, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(backingScrim))
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = coverScale
                    scaleY = coverScale
                    rotationZ = coverRotation
                }
                .clip(coverShape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = androidx.compose.material3.ripple(),
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            LandingArtwork(coverUrl, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun LandingNowPlaying(
    snapshotState: androidx.compose.runtime.State<NowPlayingSnapshot>,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val snapshot = snapshotState.value
    val track = snapshot.track ?: return
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = actions.onOpenPlayer,
        modifier = modifier.cpPressScale(interactionSource, pressedScale = 0.985f),
        shape = CpSmoothCornerShape(28.dp),
        color = cpCardSurface(),
        interactionSource = interactionSource,
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = CpSpacing.pageHorizontal, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Equalizer, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                CpText(
                    if (snapshot.isPlaying) "正在播放" else "继续收听",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Row(
                Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpExpressiveArtwork(
                    Modifier.size(72.dp),
                    active = snapshot.isPlaying,
                ) { LandingArtwork(track.coverUrl, Modifier.fillMaxSize()) }
                Column(Modifier.weight(1f)) {
                    CpText(track.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    CpText(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // 暂停键与波形播放条同排居中对齐；时间行另起一行并预留按钮宽度，
            // 避免「进度 + 时间」整体把按钮拽到播放条中心之下。
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpWavyProgress(
                        if (snapshot.durationMs > 0) snapshot.positionMs.toFloat() / snapshot.durationMs else 0f,
                        waveFlowing = snapshot.isPlaying,
                        modifier = Modifier.weight(1f),
                    )
                    CpPlayPauseButton(
                        snapshot.isPlaying, actions.onTogglePlayPause,
                        size = CpSpacing.touchTarget,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CpText(
                        "${formatTimeMs(snapshot.positionMs)} / ${if (snapshot.durationMs > 0) formatTimeMs(snapshot.durationMs) else "--:--"}",
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(CpSpacing.touchTarget))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LandingRadioActions(actions: HomeActions, compact: Boolean = false, dailyAvailable: Boolean = true) {
    val local = AppModel.activeProvider() == null
    val recommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    val items = buildList {
        if (local || recommend) add(CpActionGroupItem(
            if (local) "本地随机" else "私人 FM",
            if (local) Icons.Rounded.Shuffle else Icons.Rounded.Radio,
            actions.onPlayPersonalFm,
        ))
        add(CpActionGroupItem(
            if (local) "本地曲库" else "心动模式",
            if (local) Icons.Rounded.FolderOpen else Icons.Rounded.Favorite,
            actions.onOpenIntelligence,
            enabled = local || dailyAvailable,
        ))
        add(CpActionGroupItem("最近播放", Icons.Rounded.History, actions.onOpenRecentPlays))
    }
    val outerRadius = 26.dp
    val innerRadius = 6.dp
    val hoverRadius = 12.dp
    val pressedRadius = 16.dp
    val cardColor = cpCardSurface()
    val outline = bentoOutline()
    val iconBadgeColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.56f)
    val iconTintBase = MaterialTheme.colorScheme.onSecondaryContainer

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { index, item ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val hovered by interaction.collectIsHoveredAsState()
            val targetInner = when {
                !item.enabled -> innerRadius
                pressed -> pressedRadius
                hovered -> hoverRadius
                else -> innerRadius
            }
            val animatedInner by animateDpAsState(
                targetValue = targetInner,
                animationSpec = CpMotion.spatialFast(),
                label = "landingActionInnerCorner$index",
            )
            val startRadius = if (index == 0) outerRadius else animatedInner
            val endRadius = if (index == items.lastIndex) outerRadius else animatedInner
            val shape = RoundedCornerShape(
                topStart = startRadius,
                bottomStart = startRadius,
                topEnd = endRadius,
                bottomEnd = endRadius,
            )
            val contentAlpha = if (item.enabled) 1f else 0.38f
            val iconTint = iconTintBase.copy(alpha = contentAlpha)
            Surface(
                onClick = item.onClick,
                enabled = item.enabled,
                interactionSource = interaction,
                modifier = Modifier.weight(1f).cpPressScale(interaction, pressedScale = 0.98f),
                shape = shape,
                color = cardColor,
                border = outline,
            ) {
                if (compact) {
                    Column(
                        Modifier.height(CpSpacing.musicConnectedActionHeight).padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(iconBadgeColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(item.icon, null, Modifier.size(16.dp), tint = iconTint)
                        }
                        CpText(
                            item.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        Modifier.height(52.dp).padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(iconBadgeColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(item.icon, null, Modifier.size(17.dp), tint = iconTint)
                        }
                        CpText(
                            item.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LandingTrackRow(
    track: TrackSummary,
    onPlay: () -> Unit,
    onOptions: () -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    artworkSize: Dp = 52.dp,
) {
    val current = currentTrackId == track.id
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val cardSurface = cpCardSurface()
    // 开放最近播放列表：行默认不铺常驻卡片，避免一屏等宽卡；hover 才浮出卡片层，
    // 当前播放固定用 secondaryContainer 表达选中。
    val targetContainer = when {
        current -> MaterialTheme.colorScheme.secondaryContainer
        hovered -> cardSurface
        else -> Color.Transparent
    }
    val container by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = CpMotion.effects(),
        label = "landingTrackContainer",
    )
    val rowContentColor = if (current) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    CpContextMenu(
        items = listOf(
            CpContextMenuItem("播放", Icons.Rounded.PlayArrow, onClick = onPlay),
            CpContextMenuItem("更多", Icons.Rounded.MoreHoriz, onClick = onOptions),
        ),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().cpPressScale(interactionSource, pressedScale = 0.98f),
            onClick = onPlay,
            color = container,
            contentColor = rowContentColor,
            shape = MaterialTheme.shapes.large,
            interactionSource = interactionSource,
        ) {
            Row(
                Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LandingArtwork(track.coverUrl, Modifier.size(artworkSize).clip(MaterialTheme.shapes.medium))
                Column(Modifier.weight(1f)) {
                    CpText(track.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    CpText(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (current) CpPlayingEqualizer(
                    isPlaying = isPlaying, modifier = Modifier.size(18.dp),
                    barColor = MaterialTheme.colorScheme.primary,
                    scrimColor = Color.Transparent,
                )
                IconButton(onClick = onOptions, modifier = Modifier.size(CpSpacing.touchTarget)) {
                    Icon(Icons.Rounded.MoreHoriz, "更多", Modifier.size(20.dp))
                }
            }
        }
    }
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
                        shape = CpSmoothCornerShape(24.dp),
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
