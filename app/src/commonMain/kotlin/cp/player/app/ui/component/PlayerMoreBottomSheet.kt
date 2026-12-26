package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AvTimer
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary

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
    onTranslateLyricsWithAi: (() -> Unit)? = null,
    lyricsTranslationBadge: String? = null,
    onOpenComments: (() -> Unit)? = null,
    /** 当前全局音质档位（落盘 level，不是展示名）—— 由 [PlayerMoreSheets] 从 AppModel 传入。 */
    qualityLevel: String = "",
    onSelectQuality: (String) -> Unit = {},
    immersiveLyrics: Boolean = false,
    onToggleImmersiveLyrics: (() -> Unit)? = null,
    onOpenPlayerSettings: () -> Unit = {},
    onOpenAudioEffects: (() -> Unit)? = null,
    onOpenPlaybackSpeed: (() -> Unit)? = null,
    playbackSpeedBadge: String? = null,
) {
    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 420.dp) {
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
                onOpenAudioEffects = onOpenAudioEffects,
                onOpenPlaybackSpeed = onOpenPlaybackSpeed,
                playbackSpeedBadge = playbackSpeedBadge,
                onOpenDjDesk = onOpenDjDesk,
                onOpenLyricPoster = onOpenLyricPoster,
                onTranslateLyricsWithAi = onTranslateLyricsWithAi,
                lyricsTranslationBadge = lyricsTranslationBadge,
                onOpenComments = onOpenComments,
                onClose = onDismiss,
            )
        }
    } else {
        LegacyModalBottomSheet(
            onDismissRequest = onDismiss,
            bottomPadding = 12.dp,
            skipPartiallyExpanded = true,
        ) {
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
                onOpenAudioEffects = onOpenAudioEffects,
                onOpenPlaybackSpeed = onOpenPlaybackSpeed,
                playbackSpeedBadge = playbackSpeedBadge,
                onOpenDjDesk = onOpenDjDesk,
                onOpenLyricPoster = onOpenLyricPoster,
                onTranslateLyricsWithAi = onTranslateLyricsWithAi,
                lyricsTranslationBadge = lyricsTranslationBadge,
                onOpenComments = onOpenComments,
                onClose = null,
            )
        }
    }
}

/**
 * 「更多」操作面板内容本体。
 *
 * 既供移动端 [PlayerMoreBottomSheet] 作为底部抽屉承载，
 * 又供桌面端作为右侧悬浮抽屉承载；底部悬浮双胶囊坞固定锚定，滚动列表不顶飞切换栏。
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
    onTranslateLyricsWithAi: (() -> Unit)? = null,
    lyricsTranslationBadge: String? = null,
    onOpenComments: (() -> Unit)? = null,
    qualityLevel: String = "",
    onSelectQuality: (String) -> Unit = {},
    immersiveLyrics: Boolean = false,
    onToggleImmersiveLyrics: (() -> Unit)? = null,
    onOpenPlayerSettings: () -> Unit = {},
    onOpenAudioEffects: (() -> Unit)? = null,
    onOpenPlaybackSpeed: (() -> Unit)? = null,
    playbackSpeedBadge: String? = null,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val colors = MaterialTheme.colorScheme
    val feedback = rememberSheetFeedback(onDismiss)
    val canSwitchQuality = qualityLevel.isNotBlank()
    var activeTab by remember { mutableStateOf(0) } // 0 = 更多操作, 1 = 音质切换
    var showRealtimeSpectrum by remember(track.id) { mutableStateOf(false) }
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
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ── 顶部曲目抬头：52dp 圆形封面 + 标题/歌手 + 圆形分享（桌面端带关闭）──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(cpSheetInnerSurface()),
                contentAlignment = Alignment.Center,
            ) {
                CpArtworkImage(
                    request = rememberCoverImageRequest(track.coverUrl, targetPx = 192, placeholderBucketPx = 128),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = 26.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = track.name,
                    style = MaterialTheme.typography.titleMedium,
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
                modifier = Modifier.size(40.dp).cpPressScale(pressedScale = 0.90f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = s.player.share,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (onClose != null) {
                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = cpSheetInnerSurface(),
                    contentColor = colors.onSurfaceVariant,
                    modifier = Modifier.size(40.dp).cpPressScale(pressedScale = 0.90f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = s.common.close,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // ── 可滚动主体：操作 ↔ 音质，不遮挡底部固定切换坞 ──
        val effectsFast = CpMotion.effectsFast<Float>()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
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
                                        style = MaterialTheme.typography.titleSmall,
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
                                            modifier = Modifier.size(22.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.onPrimary,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        }
                                    }
                                } else null,
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // 1. 等宽三键连通快捷栏（外圆 20dp 与下方分段卡严丝合缝对齐）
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

                        // 2. 分段功能列表 A：播放与歌词工具
                        data class MoreListEntry(
                            val label: String,
                            val badge: String? = null,
                            val icon: ImageVector,
                            val highlighted: Boolean = false,
                            val danger: Boolean = false,
                            val showChevron: Boolean = false,
                            val onClick: () -> Unit,
                        )

                        val actionRows = buildList {
                            if (rememberA2uiEntryEnabled()) {
                                add(
                                    MoreListEntry(
                                        label = s.ai.djDeskTitle,
                                        badge = "AI",
                                        icon = Icons.Filled.AutoAwesome,
                                        highlighted = true,
                                        showChevron = true,
                                        onClick = { feedback.run(s.ai.djDeskTitle, { onOpenDjDesk() }, true) },
                                    ),
                                )
                            }
                            if (onTranslateLyricsWithAi != null) {
                                add(
                                    MoreListEntry(
                                        label = s.ai.lyricsTranslationAction,
                                        badge = lyricsTranslationBadge ?: "AI",
                                        icon = Icons.Rounded.Translate,
                                        highlighted = lyricsTranslationBadge != null && lyricsTranslationBadge != "AI",
                                        onClick = {
                                            feedback.run(
                                                s.ai.lyricsTranslationAction,
                                                { onTranslateLyricsWithAi() },
                                                true,
                                            )
                                        },
                                    ),
                                )
                            }
                            add(
                                MoreListEntry(
                                    label = s.player.sleepTimer,
                                    badge = sleepTimerSummary,
                                    icon = Icons.Filled.Timer,
                                    highlighted = sleepTimerSummary != null,
                                    onClick = {
                                        feedback.run(sleepTimerSummary ?: s.player.sleepTimer, { onSleepTimer() }, true)
                                    },
                                ),
                            )
                            if (onOpenPlaybackSpeed != null) {
                                add(
                                    MoreListEntry(
                                        label = s.player.playbackSpeed,
                                        badge = playbackSpeedBadge,
                                        icon = Icons.Rounded.Speed,
                                        highlighted = playbackSpeedBadge != null,
                                        showChevron = true,
                                        onClick = {
                                            feedback.run(
                                                playbackSpeedBadge ?: s.player.playbackSpeed,
                                                { onOpenPlaybackSpeed() },
                                                true,
                                            )
                                        },
                                    ),
                                )
                            }
                            add(
                                MoreListEntry(
                                    label = s.player.lyricOffset,
                                    badge = lyricOffsetSummary,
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
                            if (onToggleImmersiveLyrics != null) {
                                add(
                                    MoreListEntry(
                                        label = if (immersiveLyrics) s.player.immersiveLyricsOn else s.player.immersiveLyricsOff,
                                        badge = if (immersiveLyrics) (if (isZh) "已开启" else "On") else null,
                                        icon = Icons.Filled.Fullscreen,
                                        highlighted = immersiveLyrics,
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
                            if (onOpenComments != null) {
                                add(
                                    MoreListEntry(
                                        label = s.player.songComments,
                                        icon = Icons.AutoMirrored.Rounded.Comment,
                                        showChevron = true,
                                        onClick = { feedback.run(s.player.songComments, { onOpenComments() }, true) },
                                    ),
                                )
                            }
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
                            add(
                                MoreListEntry(
                                    label = if (isZh) "实时频谱分析仪" else "Real-Time Spectrum",
                                    badge = "LIVE",
                                    icon = Icons.Rounded.GraphicEq,
                                    showChevron = true,
                                    onClick = { showRealtimeSpectrum = true },
                                ),
                            )
                            if (onOpenAudioEffects != null) {
                                add(
                                    MoreListEntry(
                                        label = if (isZh) "音效与音频引擎" else "Audio Effects & Engine",
                                        icon = Icons.Filled.Tune,
                                        showChevron = true,
                                        onClick = {
                                            feedback.run(
                                                if (isZh) "音效与音频引擎" else "Audio Effects & Engine",
                                                { onOpenAudioEffects() },
                                                true,
                                            )
                                        },
                                    ),
                                )
                            }
                            add(
                                MoreListEntry(
                                    label = s.player.songInfo,
                                    badge = activeQualityLabel,
                                    icon = Icons.Rounded.Info,
                                    showChevron = true,
                                    onClick = { feedback.run(s.player.songInfo, { onShowInfo() }, true) },
                                ),
                            )
                            add(
                                MoreListEntry(
                                    label = s.player.playerSettings,
                                    icon = Icons.Filled.Tune,
                                    showChevron = true,
                                    onClick = { feedback.run(s.player.playerSettings, { onOpenPlayerSettings() }, true) },
                                ),
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                            actionRows.forEachIndexed { idx, entry ->
                                PlayerMoreSheetRow(
                                    index = idx,
                                    total = actionRows.size,
                                    label = entry.label,
                                    badge = entry.badge,
                                    icon = entry.icon,
                                    highlighted = entry.highlighted,
                                    danger = entry.danger,
                                    showChevron = entry.showChevron,
                                    onClick = entry.onClick,
                                )
                            }
                        }

                        PlayerMoreSheetRow(
                            index = 0,
                            total = 1,
                            label = s.player.dislike,
                            badge = null,
                            icon = Icons.Filled.Block,
                            highlighted = false,
                            danger = true,
                            showChevron = false,
                            onClick = { feedback.run(s.player.dislike, { onDislike() }, true) },
                        )
                    }
                }
            }
        }

        // ── 底部固定 M3E 悬浮双胶囊切换坞（更多操作 | 音质）──
        if (canSwitchQuality) {
            SheetBottomPillSwitcher(
                selectedIndex = activeTab,
                tabs = listOf(
                    (if (isZh) "更多" else "Actions") to Icons.Rounded.MoreHoriz,
                    (if (isZh) "音质" else "Quality") to Icons.Rounded.GraphicEq,
                ),
                onSelect = { activeTab = it },
            )
        }
    }

    if (showRealtimeSpectrum) {
        RealtimeSpectrumDialog(
            track = track,
            onDismiss = { showRealtimeSpectrum = false },
        )
    }
}

@Composable
private fun PlayerMoreSheetRow(
    index: Int,
    total: Int,
    label: String,
    badge: String?,
    icon: ImageVector,
    highlighted: Boolean,
    danger: Boolean,
    showChevron: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container = if (highlighted) colors.secondaryContainer else cpSheetInnerSurface()
    val ink = when {
        danger -> colors.error
        highlighted -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val iconTint = when {
        danger -> colors.error
        highlighted -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    LegacyListItem(
        index = index,
        total = total,
        onClick = onClick,
        containerColor = container,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
        },
        headlineContent = {
            CpText(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
            )
        },
        trailingContent = if (!badge.isNullOrBlank() || showChevron) {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!badge.isNullOrBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = if (highlighted) {
                                colors.onSecondaryContainer.copy(alpha = 0.14f)
                            } else {
                                colors.surfaceContainerHighest
                            },
                        ) {
                            CpText(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (highlighted) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    if (showChevron) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        } else null,
    )
}

private data class PlayerMoreQuickAction(
    val label: String,
    val icon: ImageVector,
    val emphasized: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * M3E 连通快捷操作栏：外角 20dp 与下方分段卡片外缘对齐、内缝 6dp，按压时内角弹性舒张。
 */
@Composable
private fun PlayerMoreConnectedQuickBar(
    items: List<PlayerMoreQuickAction>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val outerR = 20.dp
    val innerRest = 6.dp
    val innerPress = 14.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
    ) {
        items.forEachIndexed { idx, item ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val innerCorner by animateDpAsState(
                targetValue = if (pressed) innerPress else innerRest,
                animationSpec = CpMotion.spatialFast(),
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
                    .height(58.dp)
                    .cpPressScale(interaction, pressedScale = 0.96f),
                shape = shape,
                color = bg,
                contentColor = ink,
                interactionSource = interaction,
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(19.dp))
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
