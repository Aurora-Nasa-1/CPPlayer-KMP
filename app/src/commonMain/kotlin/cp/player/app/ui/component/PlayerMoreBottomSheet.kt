package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AvTimer
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.theme.cpSheetSurface
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.poster.LyricPosterStudioDialog
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.model.LyricsInfo
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.launch

@Composable
fun PlayerMoreBottomSheet(
    track: TrackSummary,
    isDownloaded: Boolean,
    sleepAfterTrack: Boolean,
    sleepTimerRemainingMs: Long?,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onSleepTimer: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenLyricOffset: () -> Unit,
    onDislike: () -> Unit,
    onListenTogether: () -> Unit,
    onHandoff: () -> Unit,
    onOpenDjDesk: () -> Unit = {},
    onOpenLyricPoster: () -> Unit = {},
    /** 当前全局音质档位（落盘 level，不是展示名）—— 由 [PlayerMoreSheets] 从 AppModel 传入。 */
    qualityLevel: String = "",
    onSelectQuality: (String) -> Unit = {},
    immersiveLyrics: Boolean = false,
    onToggleImmersiveLyrics: (() -> Unit)? = null,
    onOpenPlayerSettings: () -> Unit = {},
) {
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        PlayerMoreContent(
            track = track,
            isDownloaded = isDownloaded,
            sleepAfterTrack = sleepAfterTrack,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            onDismiss = onDismiss,
            onAddToPlaylist = onAddToPlaylist,
            onDownload = onDownload,
            onSleepTimer = onSleepTimer,
            onShare = onShare,
            onShowInfo = onShowInfo,
            onOpenSimilar = onOpenSimilar,
            onOpenLyricOffset = onOpenLyricOffset,
            onDislike = onDislike,
            onListenTogether = onListenTogether,
            onHandoff = onHandoff,
            qualityLevel = qualityLevel,
            onSelectQuality = onSelectQuality,
            immersiveLyrics = immersiveLyrics,
            onToggleImmersiveLyrics = onToggleImmersiveLyrics,
            onOpenPlayerSettings = onOpenPlayerSettings,
            onOpenDjDesk = onOpenDjDesk,
            onOpenLyricPoster = onOpenLyricPoster,
            onClose = onDismiss,
        )
    }
}

/**
 * 「更多」操作面板内容本体。
 *
 * 既供移动端 [PlayerMoreBottomSheet] 作为底部抽屉承载，
 * 又供桌面端作为悬浮双栏面板使用。
 */
@Composable
fun PlayerMoreContent(
    track: TrackSummary,
    isDownloaded: Boolean,
    sleepAfterTrack: Boolean,
    sleepTimerRemainingMs: Long?,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onSleepTimer: () -> Unit,
    onShare: () -> Unit,
    onShowInfo: () -> Unit,
    onOpenSimilar: () -> Unit,
    onOpenLyricOffset: () -> Unit,
    onDislike: () -> Unit,
    onListenTogether: () -> Unit,
    onHandoff: () -> Unit,
    onOpenDjDesk: () -> Unit = {},
    onOpenLyricPoster: () -> Unit = {},
    qualityLevel: String = "",
    onSelectQuality: (String) -> Unit = {},
    immersiveLyrics: Boolean = false,
    onToggleImmersiveLyrics: (() -> Unit)? = null,
    onOpenPlayerSettings: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val colors = MaterialTheme.colorScheme
    val feedback = rememberSheetFeedback(onDismiss)
    val canSwitchQuality = qualityLevel.isNotBlank()
    var activeTab by remember { mutableStateOf(0) } // 0 = 更多操作, 1 = 音质切换
    val lyricOffset = LyricOffsetManager.getOffset(track.id)
    val lyricOffsetSummary = if (lyricOffset == 0L) null else {
        val sign = if (lyricOffset > 0L) "+" else ""
        "$sign${lyricOffset / 1000f}s"
    }
    val sleepTimerSummary = when {
        sleepAfterTrack -> s.player.sleepTimerAfterTrack()
        sleepTimerRemainingMs != null -> s.player.sleepTimerRemaining((sleepTimerRemainingMs / 60_000L) + 1)
        else -> null
    }
    val gen by AppModel.sourceGeneration.collectAsState()
    val qualityOptions = remember(gen) { AppModel.currentQualityOptions() }
    val activeQualityLabel = remember(qualityOptions, qualityLevel, s) {
        if (qualityLevel.isBlank()) null
        else qualityOptions.firstOrNull { it.targetQuality == qualityLevel }?.customLabel
            ?: s.quality.labelOf(qualityLevel)
    }

    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── 顶部曲目抬头：圆形封面 + 标题/歌手 + 圆形分享/关闭钮 ──
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(cpSheetInnerSurface()),
                contentAlignment = Alignment.Center,
            ) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(track.coverUrl, targetPx = 192, placeholderBucketPx = 128),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = 27.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1,
                )
                CpText(
                    text = track.artist + (track.album?.takeIf(String::isNotBlank)?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Surface(
                onClick = { feedback.run(s.player.share, { onShare() }, true) },
                shape = CircleShape,
                color = cpSheetInnerSurface(),
                contentColor = colors.onSurfaceVariant,
                modifier = Modifier.size(42.dp).cpPressScale(pressedScale = 0.90f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = s.player.share,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            if (onClose != null) {
                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = cpSheetInnerSurface(),
                    contentColor = colors.onSurfaceVariant,
                    modifier = Modifier.size(42.dp).cpPressScale(pressedScale = 0.90f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = s.common.close,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        // ── 主体区：操作（连通快捷条 + M3E 分段列表）↔ 音质切换 ──
        val effectsFast = cp.player.app.ui.theme.CpMotion.effectsFast<Float>()
        AnimatedContent(
            targetState = if (canSwitchQuality) activeTab else 0,
            transitionSpec = { fadeIn(effectsFast) togetherWith fadeOut(effectsFast) },
            label = "playerMoreTabContent",
        ) { tab ->
            if (tab == 1 && canSwitchQuality) {
                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    qualityOptions.forEachIndexed { idx, candidate ->
                        val selected = candidate.targetQuality == qualityLevel
                        val optionLabel = candidate.customLabel ?: s.quality.labelOf(candidate.targetQuality)
                        LegacyListItem(
                            index = idx,
                            total = qualityOptions.size,
                            onClick = {
                                if (!selected) onSelectQuality(candidate.targetQuality)
                            },
                            emphasized = selected,
                            containerColor = if (selected) colors.primaryContainer else cpSheetInnerSurface(),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            headlineContent = {
                                CpText(
                                    text = optionLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                    maxLines = 1,
                                )
                            },
                            supportingContent = if (selected) {
                                {
                                    CpText(
                                        text = s.player.qualityGlobalNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                                        maxLines = 1,
                                    )
                                }
                            } else null,
                            trailingContent = if (selected) {
                                {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.primary,
                                        modifier = Modifier.size(24.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = colors.onPrimary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            } else null,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // 1. M3E 顶部连通快捷条（外圆内紧缝，高频三项一触直达）
                    PlayerMoreConnectedQuickBar(
                        items = listOf(
                            PlayerMoreQuickAction(
                                label = s.player.addToPlaylist,
                                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                                emphasized = false,
                                onClick = { feedback.run(s.player.addToPlaylist, { onAddToPlaylist() }, true) },
                            ),
                            PlayerMoreQuickAction(
                                label = if (isDownloaded) s.player.downloaded else s.player.download,
                                icon = if (isDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                                emphasized = isDownloaded,
                                onClick = {
                                    feedback.run(
                                        if (isDownloaded) s.player.downloaded else s.player.download,
                                        { if (!isDownloaded) onDownload() },
                                        true,
                                    )
                                },
                            ),
                            PlayerMoreQuickAction(
                                label = s.player.similarSongs,
                                icon = Icons.Filled.AutoAwesome,
                                emphasized = false,
                                onClick = { feedback.run(s.player.similarSongs, { onOpenSimilar() }, true) },
                            ),
                        ),
                    )

                    // 2. A2UI 私人 DJ 台（若开启特性，作为柔和强调卡独立呈现）
                    if (rememberA2uiEntryEnabled()) {
                        LegacyListItem(
                            index = 0,
                            total = 1,
                            onClick = { feedback.run(s.ai.djDeskTitle, { onOpenDjDesk() }, true) },
                            containerColor = colors.tertiaryContainer,
                            leadingContent = {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.tertiary,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = colors.onTertiary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            headlineContent = {
                                CpText(
                                    text = s.ai.djDeskTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onTertiaryContainer,
                                    maxLines = 1,
                                )
                            },
                            supportingContent = {
                                CpText(
                                    text = s.ai.djDeskEntryNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onTertiaryContainer.copy(alpha = 0.8f),
                                    maxLines = 1,
                                )
                            },
                            trailingContent = {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.onTertiaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                        )
                    }

                    // 3. 播放、歌词与互动分段列表（外圆 20dp / 内角 4dp / 2dp 缝，按压弹性撑圆）
                    data class MoreListEntry(
                        val label: String,
                        val subtitle: String? = null,
                        val icon: androidx.compose.ui.graphics.vector.ImageVector,
                        val highlighted: Boolean = false,
                        val danger: Boolean = false,
                        val showChevron: Boolean = true,
                        val onClick: () -> Unit,
                    )
                    val playbackRows = buildList {
                        add(
                            MoreListEntry(
                                label = s.player.sleepTimer,
                                subtitle = sleepTimerSummary,
                                icon = Icons.Filled.Timer,
                                highlighted = sleepTimerSummary != null,
                                onClick = {
                                    feedback.run(sleepTimerSummary ?: s.player.sleepTimer, { onSleepTimer() }, true)
                                },
                            ),
                        )
                        add(
                            MoreListEntry(
                                label = s.player.lyricOffset,
                                subtitle = lyricOffsetSummary,
                                icon = Icons.Filled.AvTimer,
                                highlighted = lyricOffset != 0L,
                                onClick = {
                                    feedback.run(s.player.lyricOffset, { onOpenLyricOffset() }, true)
                                },
                            ),
                        )
                        add(
                            MoreListEntry(
                                label = s.player.lyricPoster,
                                icon = Icons.Filled.Palette,
                                onClick = { feedback.run(s.player.lyricPoster, { onOpenLyricPoster() }, true) },
                            ),
                        )
                        add(
                            MoreListEntry(
                                label = s.player.listenTogether,
                                icon = Icons.Filled.Headphones,
                                onClick = { feedback.run(s.player.listenTogether, { onListenTogether() }, true) },
                            ),
                        )
                        add(
                            MoreListEntry(
                                label = s.player.transferDevice,
                                icon = Icons.Filled.Cast,
                                onClick = { feedback.run(s.player.transferDevice, { onHandoff() }, true) },
                            ),
                        )
                        if (onToggleImmersiveLyrics != null) {
                            add(
                                MoreListEntry(
                                    label = if (immersiveLyrics) s.player.immersiveLyricsOn else s.player.immersiveLyricsOff,
                                    icon = Icons.Filled.Fullscreen,
                                    highlighted = immersiveLyrics,
                                    showChevron = false,
                                    onClick = {
                                        val label = if (immersiveLyrics) {
                                            s.player.immersiveLyricsOn
                                        } else {
                                            s.player.immersiveLyricsOff
                                        }
                                        feedback.run(label, { onToggleImmersiveLyrics() }, false)
                                    },
                                ),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                        playbackRows.forEachIndexed { idx, entry ->
                            LegacyListItem(
                                index = idx,
                                total = playbackRows.size,
                                onClick = entry.onClick,
                                containerColor = if (entry.highlighted) {
                                    colors.secondaryContainer
                                } else {
                                    cpSheetInnerSurface()
                                },
                                leadingContent = {
                                    Icon(
                                        imageVector = entry.icon,
                                        contentDescription = null,
                                        tint = if (entry.highlighted) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                        modifier = Modifier.size(21.dp),
                                    )
                                },
                                headlineContent = {
                                    CpText(
                                        text = entry.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (entry.highlighted) colors.onSecondaryContainer else colors.onSurface,
                                        maxLines = 1,
                                    )
                                },
                                supportingContent = entry.subtitle?.let { sub ->
                                    {
                                        CpText(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (entry.highlighted) {
                                                colors.onSecondaryContainer.copy(alpha = 0.82f)
                                            } else {
                                                colors.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                },
                                trailingContent = if (entry.showChevron) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = if (entry.highlighted) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                } else if (entry.highlighted) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.onSecondaryContainer,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                } else null,
                            )
                        }
                    }

                    // 4. 曲目详情、设置与负向动作分段组
                    val utilityRows = listOf(
                        MoreListEntry(
                            label = s.player.songInfo,
                            subtitle = activeQualityLabel,
                            icon = Icons.Rounded.Info,
                            onClick = { feedback.run(s.player.songInfo, { onShowInfo() }, true) },
                        ),
                        MoreListEntry(
                            label = s.player.playerSettings,
                            icon = Icons.Filled.Tune,
                            onClick = { feedback.run(s.player.playerSettings, { onOpenPlayerSettings() }, true) },
                        ),
                        MoreListEntry(
                            label = s.player.dislike,
                            icon = Icons.Filled.Block,
                            danger = true,
                            showChevron = false,
                            onClick = { feedback.run(s.player.dislike, { onDislike() }, true) },
                        ),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                        utilityRows.forEachIndexed { idx, entry ->
                            LegacyListItem(
                                index = idx,
                                total = utilityRows.size,
                                onClick = entry.onClick,
                                containerColor = cpSheetInnerSurface(),
                                leadingContent = {
                                    Icon(
                                        imageVector = entry.icon,
                                        contentDescription = null,
                                        tint = if (entry.danger) colors.error else colors.onSurfaceVariant,
                                        modifier = Modifier.size(21.dp),
                                    )
                                },
                                headlineContent = {
                                    CpText(
                                        text = entry.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (entry.danger) colors.error else colors.onSurface,
                                        maxLines = 1,
                                    )
                                },
                                supportingContent = entry.subtitle?.let { sub ->
                                    {
                                        CpText(
                                            text = sub,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                },
                                trailingContent = if (entry.showChevron) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                } else null,
                            )
                        }
                    }
                }
            }
        }

        // ── 底部 M3E 悬浮双胶囊切换坞（操作 | 音质）──
        if (canSwitchQuality) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = cpSheetInnerSurface(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val tabs = listOf(
                        Triple(0, if (isZh) "更多操作" else "Actions", Icons.Rounded.MoreHoriz),
                        Triple(1, if (isZh) "音质" else "Quality", Icons.Rounded.GraphicEq),
                    )
                    tabs.forEach { (tabIdx, label, icon) ->
                        val active = activeTab == tabIdx
                        val bg by animateColorAsState(
                            targetValue = if (active) colors.primary else androidx.compose.ui.graphics.Color.Transparent,
                            animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                            label = "playerMoreDockBg$tabIdx",
                        )
                        val ink by animateColorAsState(
                            targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                            animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                            label = "playerMoreDockInk$tabIdx",
                        )
                        Surface(
                            onClick = { activeTab = tabIdx },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = CircleShape,
                            color = bg,
                            contentColor = ink,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp))
                                CpText(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PlayerMoreQuickAction(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val emphasized: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * M3E 连通快捷操作栏：外侧全圆角、相邻内侧 6dp 紧缝，按压时内角随空间弹簧弹性舒张。
 */
@Composable
private fun PlayerMoreConnectedQuickBar(
    items: List<PlayerMoreQuickAction>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val outerR = 24.dp
    val innerRest = 6.dp
    val innerPress = 14.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items.forEachIndexed { idx, item ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val innerCorner by animateDpAsState(
                targetValue = if (pressed) innerPress else innerRest,
                animationSpec = cp.player.app.ui.theme.CpMotion.spatialFast(),
                label = "playerMoreQuickCorner$idx",
            )
            val startR = if (idx == 0) outerR else innerCorner
            val endR = if (idx == items.lastIndex) outerR else innerCorner
            val shape = RoundedCornerShape(
                topStart = startR,
                bottomStart = startR,
                topEnd = endR,
                bottomEnd = endR,
            )
            val bg = if (item.emphasized) colors.primaryContainer else cpSheetInnerSurface()
            val ink = if (item.emphasized) colors.onPrimaryContainer else colors.onSurface
            Surface(
                onClick = item.onClick,
                modifier = Modifier
                    .weight(1f)
                    .height(64.dp)
                    .cpPressScale(interaction, pressedScale = 0.96f),
                shape = shape,
                color = bg,
                contentColor = ink,
                interactionSource = interaction,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                ) {
                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                    CpText(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// =====================================================================
// 「更多」弹层的共享宿主（窄屏播放页 / 桌面宽屏播放页两处挂载）
// =====================================================================

/**
 * 「更多」弹层及其全部二级弹窗的开关状态。
 *
 * 由**调用方**实例化并持有：窄屏（`PlayerScreenContent`）与桌面宽屏
 * （`DesktopPlayerScreen`）是互斥切换的两套布局，各持一份与 `showQueueSheet` 同理，
 * 不做跨布局持久 —— 切换布局时未完成的弹层自然关闭，符合直觉。
 */
@Stable
class PlayerMoreSheetState {
    var showMoreMenu by mutableStateOf(false)
    var showAddToPlaylist by mutableStateOf(false)
    var showSleepTimer by mutableStateOf(false)
    var showSongInfo by mutableStateOf(false)
    var showDevicePicker by mutableStateOf(false)
    var showSimilarSongs by mutableStateOf(false)
    var showLyricOffset by mutableStateOf(false)
    var showDjDesk by mutableStateOf(false)
    var showLyricPoster by mutableStateOf(false)
}

@Composable
fun rememberPlayerMoreSheetState(): PlayerMoreSheetState = remember { PlayerMoreSheetState() }

/**
 * 「更多」弹层 + 四个二级弹窗（加入歌单 / 睡眠定时 / 歌曲信息 / 相似歌曲）的宿主，
 * 以及**全部动作实现**（下载 / 分享 / 不感兴趣）的唯一一份。
 *
 * 背景：这套东西原先内联在 `PlayerScreenContent` 的 `PlayerPage` 调用点里，
 * 桌面宽屏（`DesktopPlayerScreen`）作为**桌面默认形态**反而完全够不到这组功能
 * —— 详见 docs/history/PLAYER_MORE_MENU_PORT.md 缺口 A。收进共享宿主后两套布局
 * 复用同一实现，不会再各自长出一份然后漂移。
 *
 * 注意：`PlayerMoreBottomSheet` 内部每个动作按钮都会先回调动作、再自行 `onDismiss`，
 * 所以这里「开二级弹窗」的回调不需要先关菜单。
 */
@Composable
fun PlayerMoreSheets(
    state: PlaybackUiState,
    sheets: PlayerMoreSheetState,
) {
    val track = state.currentTrack ?: return
    val scope = rememberCoroutineScope()
    val s = cpStrings()
    // 音质是**全局设置**（落盘 + 同步给控制器），与迷你播放器那个 chip 读写同一份。
    // 订阅放在顶层而不是弹层分支里：它是纯设置流，不碰后端，随时可读。
    val qualityLevel by AppModel.playbackQualityFlow.collectAsState()

    // ⚠️ controller 只在弹层 / 弹窗真正打开的分支里解析，**不要**提到函数顶层：
    // AppModel.playback → MusicBackend.instance 在后端未 init 的环境（desktopTest 的
    // 离屏渲染、未来可能的 preview）会直接抛错 —— 那些环境同样会组合本组件
    // （showMoreMenu=false），急切求值等于让整个宿主变成「不可组合」。

    if (sheets.showMoreMenu) {
        val controller = AppModel.playback
        // CompositionLocal 只能在 @Composable 上下文里读，而 onClick 回调不是组合上下文。
        // 所以在这里（组合期）取出根 Navigator，回调里用捕获的引用。
        val appNavigator = LocalAppNavigator.current
        val mobileConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
        PlayerMoreBottomSheet(
            track = track,
            isDownloaded = AppModel.isDownloaded(track.id),
            sleepAfterTrack = state.sleepAfterTrack,
            sleepTimerRemainingMs = state.sleepTimerRemainingMs,
            onDismiss = { sheets.showMoreMenu = false },
            onAddToPlaylist = { sheets.showAddToPlaylist = true },
            onDownload = { AppModel.downloadTrack(track) },
            onSleepTimer = { sheets.showSleepTimer = true },
            onShare = {
                shareText("${track.name} - ${track.artist}\nhttps://music.163.com/song?id=${runCatching { CPMediaId.parse(track.id).resourceId }.getOrDefault(track.id)}")
            },
            onShowInfo = { sheets.showSongInfo = true },
            onOpenSimilar = { sheets.showSimilarSongs = true },
            onOpenLyricOffset = { sheets.showLyricOffset = true },
            // 一起听是**整页**体验（要盖住窗口含侧栏），所以走 pushRoot。
            onListenTogether = {
                appNavigator.pushRoot(AppRoute.ListenTogether)
            },
            onHandoff = { sheets.showDevicePicker = true },
            onDislike = {
                scope.launch {
                    if (AppModel.musicRepository.dislikeSong(track.id)) {
                        UiEvents.notify(s.player.disliked)
                        if (controller.state.value.currentTrack?.id == track.id) controller.skipNext()
                    } else {
                        UiEvents.notify(s.library.operationFailed)
                    }
                }
            },
            qualityLevel = qualityLevel,
            onSelectQuality = AppModel::setPlaybackQuality,
            immersiveLyrics = mobileConfig.lyricsImmersiveEnabled,
            onToggleImmersiveLyrics = if (isAndroidPlatform()) {
                { AppModel.updateMobilePlayerCustomConfig { it.copy(lyricsImmersiveEnabled = !it.lyricsImmersiveEnabled) } }
            } else null,
            onOpenPlayerSettings = {
                appNavigator.pushRoot(AppRoute.MobilePlayerSettings())
            },
            onOpenDjDesk = { sheets.showDjDesk = true },
            onOpenLyricPoster = { sheets.showLyricPoster = true },
        )
    }

    if (rememberA2uiEntryEnabled() && sheets.showDjDesk) {
        LivingDjDeskSheet(
            onDismiss = { sheets.showDjDesk = false },
        )
    }

    if (sheets.showSimilarSongs) {
        LegacyModalBottomSheet(
            onDismissRequest = { sheets.showSimilarSongs = false },
            skipPartiallyExpanded = true,
        ) {
            SimilarSongsPanel(
                seedTrackId = track.id,
                onBack = { sheets.showSimilarSongs = false },
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.85f),
            )
        }
    }

    if (sheets.showAddToPlaylist) {
        AddToPlaylistSheet(
            trackId = track.id,
            onDismiss = { sheets.showAddToPlaylist = false },
        )
    }

    if (sheets.showDevicePicker) {
        DevicePickerSheet(
            onDismiss = { sheets.showDevicePicker = false },
        )
    }

    if (sheets.showSleepTimer) {
        val controller = AppModel.playback
        SleepTimerDialog(
            activeRemainingMs = state.sleepTimerRemainingMs,
            afterTrackActive = state.sleepAfterTrack,
            onSelect = controller::setSleepTimer,
            onCancelTimer = controller::cancelSleepTimer,
            onDismiss = { sheets.showSleepTimer = false },
        )
    }

    if (sheets.showSongInfo) {
        val appNavigator = LocalAppNavigator.current
        SongInfoDialog(
            track = track,
            formatInfo = state.formatInfo,
            lyricsInfo = state.lyricsInfo,
            sourceQualityLabel = state.sourceQualityLabel,
            qualityLevel = qualityLevel,
            onSelectQuality = AppModel::setPlaybackQuality,
            onArtistClick = track.artists.firstOrNull { it.id > 0L || it.resourceId.isNotBlank() }?.let { artist ->
                {
                    sheets.showSongInfo = false
                    appNavigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId))
                }
            },
            onDismiss = { sheets.showSongInfo = false },
        )
    }

    if (sheets.showLyricOffset) {
        LyricOffsetDialog(
            track = track,
            onDismiss = { sheets.showLyricOffset = false },
        )
    }

    if (sheets.showLyricPoster) {
        LyricPosterStudioDialog(
            track = track,
            lyricsState = state.lyrics,
            activeLyricIndex = state.activeLyricIndex,
            formatInfo = state.formatInfo,
            sourceQualityLabel = state.sourceQualityLabel,
            onDismiss = { sheets.showLyricPoster = false },
        )
    }
}

/**
 * M3E 歌曲信息与音质双标签底部抽屉。
 *
 * 将「曲目信息（分段列表卡）」与「音质档位切换」收口在同一个底部抽屉里，
 * 底部通过悬浮双胶囊切换器在两页间丝滑切换。
 */
@Composable
fun SongInfoDialog(
    track: TrackSummary,
    formatInfo: AudioFormatInfo?,
    lyricsInfo: LyricsInfo?,
    onDismiss: () -> Unit,
    sourceQualityLabel: String? = null,
    qualityLevel: String = "",
    onSelectQuality: ((String) -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val canSwitchQuality = qualityLevel.isNotBlank() && onSelectQuality != null
    var selectedTab by remember { mutableStateOf(1) } // 0 = 音质, 1 = 信息

    val sheetBody: @Composable () -> Unit = {
        val colors = MaterialTheme.colorScheme
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val rawResourceId = remember(track.id) {
            runCatching { CPMediaId.parse(track.id).resourceId }.getOrDefault(track.id)
        }
        val sourceLine = remember(activeProvider, rawResourceId, track.id) {
            val providerName = activeProvider?.name?.takeIf { it.isNotBlank() }
                ?: if (CPMediaId.isLocal(track.id)) (if (isZh) "本地文件" else "Local") else "CPPlayer"
            "$providerName · $rawResourceId"
        }
        val audioSummary = remember(formatInfo, sourceQualityLabel, isZh) {
            buildList {
                sourceQualityLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                formatInfo?.codecName?.takeIf { it.isNotBlank() }?.uppercase()?.let { add(it) }
                formatInfo?.bitrate?.takeIf { it > 0 }?.let { add("${it / 1000} kbps") }
                val sr = formatInfo?.sampleRate?.takeIf { it > 0 }
                val bd = formatInfo?.bitDepth?.takeIf { it > 0 }
                if (sr != null && bd != null) {
                    add("${sr / 1000.0} kHz / ${bd}-bit")
                } else if (sr != null) {
                    add("${sr / 1000.0} kHz")
                }
            }.distinct().joinToString(" · ").ifBlank { if (isZh) "标准音频流" else "Standard stream" }
        }
        val lyricsSummary = remember(lyricsInfo, isZh) {
            lyricsInfo?.let { lyric ->
                buildList {
                    if (lyric.source.isNotBlank()) add(lyric.source)
                    if (lyric.format.isNotBlank()) add(lyric.format.uppercase())
                    if (lyric.hasWordLevel) add(if (isZh) "逐字" else "Word-synced")
                    if (lyric.hasTranslation) add(if (isZh) "含翻译" else "Translated")
                }.joinToString(" · ")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 顶部曲目摘要头
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(cpSheetInnerSurface()),
                    contentAlignment = Alignment.Center,
                ) {
                    CpArtworkImage(
                        request = rememberCoverImageRequest(track.coverUrl, targetPx = 192, placeholderBucketPx = 128),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 27.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f)) {
                    CpText(
                        text = track.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    if (track.artist.isNotBlank()) {
                        CpText(
                            text = track.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            // 内容区：音质切换 或 分段元数据列表
            val effectsFast = cp.player.app.ui.theme.CpMotion.effectsFast<Float>()
            AnimatedContent(
                targetState = if (canSwitchQuality) selectedTab else 1,
                transitionSpec = { fadeIn(effectsFast) togetherWith fadeOut(effectsFast) },
                label = "songInfoQualityTab",
            ) { tab ->
                if (tab == 0 && onSelectQuality != null) {
                    val gen by AppModel.sourceGeneration.collectAsState()
                    val options = remember(gen) { AppModel.currentQualityOptions() }
                    Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                        options.forEachIndexed { idx, candidate ->
                            val selected = candidate.targetQuality == qualityLevel
                            val optionLabel = candidate.customLabel ?: s.quality.labelOf(candidate.targetQuality)
                            LegacyListItem(
                                index = idx,
                                total = options.size,
                                onClick = {
                                    if (!selected) onSelectQuality(candidate.targetQuality)
                                },
                                emphasized = selected,
                                containerColor = if (selected) colors.primaryContainer else cpSheetInnerSurface(),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                headlineContent = {
                                    CpText(
                                        text = optionLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                        maxLines = 1,
                                    )
                                },
                                supportingContent = if (selected) {
                                    {
                                        CpText(
                                            text = s.player.qualityGlobalNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                                            maxLines = 1,
                                        )
                                    }
                                } else null,
                                trailingContent = if (selected) {
                                    {
                                        Surface(
                                            shape = CircleShape,
                                            color = colors.primary,
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.onPrimary,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                    }
                                } else null,
                            )
                        }
                    }
                } else {
                    data class InfoRowData(
                        val label: String,
                        val value: String,
                        val icon: androidx.compose.ui.graphics.vector.ImageVector,
                        val onClick: (() -> Unit)? = null,
                    )
                    val rows = buildList {
                        add(
                            InfoRowData(
                                label = if (isZh) "时长" else "Duration",
                                value = formatTimeMs(track.durationMs),
                                icon = Icons.Rounded.Schedule,
                            ),
                        )
                        track.album?.takeIf { it.isNotBlank() }?.let { album ->
                            add(
                                InfoRowData(
                                    label = if (isZh) "专辑" else "Album",
                                    value = album,
                                    icon = Icons.Rounded.Album,
                                ),
                            )
                        }
                        add(
                            InfoRowData(
                                label = if (isZh) "音乐人" else "Artist",
                                value = track.artist.ifBlank { s.home.unknownArtist },
                                icon = Icons.Rounded.Person,
                                onClick = onArtistClick,
                            ),
                        )
                        add(
                            InfoRowData(
                                label = if (isZh) "音频信息" else "Audio",
                                value = audioSummary,
                                icon = Icons.Rounded.Info,
                            ),
                        )
                        if (!lyricsSummary.isNullOrBlank()) {
                            add(
                                InfoRowData(
                                    label = if (isZh) "歌词" else "Lyrics",
                                    value = lyricsSummary,
                                    icon = Icons.Rounded.Lyrics,
                                ),
                            )
                        }
                        add(
                            InfoRowData(
                                label = if (isZh) "来源" else "Source",
                                value = sourceLine,
                                icon = Icons.Rounded.Cloud,
                            ),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                        rows.forEachIndexed { idx, row ->
                            LegacyListItem(
                                index = idx,
                                total = rows.size,
                                onClick = row.onClick,
                                containerColor = cpSheetInnerSurface(),
                                leadingContent = {
                                    Icon(
                                        imageVector = row.icon,
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                headlineContent = {
                                    CpText(
                                        text = row.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                    )
                                },
                                supportingContent = {
                                    CpText(
                                        text = row.value,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                    )
                                },
                                trailingContent = if (row.onClick != null) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                } else null,
                            )
                        }
                    }
                }
            }

            // 底部 M3E 悬浮双胶囊切换坞（音质 | 信息）
            if (canSwitchQuality) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    color = cpSheetInnerSurface(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val tabs = listOf(
                            Triple(0, if (isZh) "音质" else "Quality", Icons.Rounded.GraphicEq),
                            Triple(1, if (isZh) "信息" else "Info", Icons.Rounded.Info),
                        )
                        tabs.forEach { (tabIdx, label, icon) ->
                            val active = selectedTab == tabIdx
                            val bg by animateColorAsState(
                                targetValue = if (active) colors.primary else androidx.compose.ui.graphics.Color.Transparent,
                                animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                                label = "songInfoTabBg$tabIdx",
                            )
                            val ink by animateColorAsState(
                                targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                                label = "songInfoTabInk$tabIdx",
                            )
                            Surface(
                                onClick = { selectedTab = tabIdx },
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = CircleShape,
                                color = bg,
                                contentColor = ink,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(7.dp))
                                    CpText(
                                        text = label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 420.dp) {
            Spacer(Modifier.height(8.dp))
            sheetBody()
        }
    } else {
        LegacyModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
            sheetBody()
        }
    }
}
