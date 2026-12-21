package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AvTimer
import androidx.compose.material.icons.automirrored.rounded.Comment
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
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cp.player.app.ui.theme.cpSheetInnerSurface
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import cp.player.core.MusicBackend
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiFeatureStatus
import cp.player.core.ai.AiLyricsTranslationProgress
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.model.LyricsInfo
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.LyricsState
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
        val effectsFast = cp.player.app.ui.theme.CpMotion.effectsFast<Float>()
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
                            val icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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

@Composable
internal fun SheetBottomPillSwitcher(
    selectedIndex: Int,
    tabs: List<Pair<String, androidx.compose.ui.graphics.vector.ImageVector>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = cpSheetInnerSurface(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEachIndexed { tabIdx, (label, icon) ->
                val active = selectedIndex == tabIdx
                val bg by animateColorAsState(
                    targetValue = if (active) colors.primary else androidx.compose.ui.graphics.Color.Transparent,
                    animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                    label = "sheetPillTabBg$tabIdx",
                )
                val ink by animateColorAsState(
                    targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                    animationSpec = cp.player.app.ui.theme.CpMotion.effectsFast(),
                    label = "sheetPillTabInk$tabIdx",
                )
                Surface(
                    onClick = { onSelect(tabIdx) },
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = CircleShape,
                    color = bg,
                    contentColor = ink,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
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

/**
 * 「信息」页的一行（时长 / 专辑 / 音乐人 / 音频 / 歌词 / 来源 …）。
 *
 * [SongInfoDialog] 与歌曲「更多」弹层的「信息」页走同一份 [buildSongInfoRows] + [SheetInfoRowList]，
 * 两处的字段顺序与行式样因此不会各自漂移。
 */
internal data class SheetInfoRow(
    val label: String,
    val value: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val onClick: (() -> Unit)? = null,
)

/**
 * 「来源」行文案：`提供方 · 资源 id`。
 *
 * 离屏渲染 / 后端未启动时 [AppModel.activeProviderFlow] 会回退到空值，此时按「本地文件 / CPPlayer」兜底。
 */
@Composable
internal fun rememberSongSourceLine(trackId: String): String {
    val isZh = cpStrings().player.songInfo == "歌曲信息"
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    return remember(activeProvider, trackId, isZh) {
        val providerName = activeProvider?.name?.takeIf { it.isNotBlank() }
            ?: if (CPMediaId.isLocal(trackId)) (if (isZh) "本地文件" else "Local") else "CPPlayer"
        val rawId = runCatching { CPMediaId.parse(trackId).resourceId }.getOrDefault(trackId)
        "$providerName · $rawId"
    }
}

/**
 * 「信息」页的标准行集合：时长 → 专辑 → 音乐人 → [音频 → 歌词] → 来源 → [tail]。
 *
 * 缺数据的行直接不出现（本地文件没有专辑、还没播过的曲目拿不到音频格式），[sourceLine] 为 null
 * 时整行跳过；[audioSummary] / [lyricsSummary] 传 null 表示**这一处没有这份数据**，
 * 与「有数据但为空」区分开 —— 免得歌曲「更多」弹层跟着显示「标准音频流」这种假信息。
 */
internal fun buildSongInfoRows(
    isZh: Boolean,
    track: TrackSummary? = null,
    artistName: String = track?.artist.orEmpty(),
    sourceLine: String? = null,
    audioSummary: String? = null,
    lyricsSummary: String? = null,
    onArtistClick: (() -> Unit)? = null,
    /** 歌手为空时的兜底文案（歌曲信息面板用它显示「未知歌手」，弹层的抬头已写过歌手就可不传）。 */
    artistFallback: String? = null,
    tail: List<SheetInfoRow> = emptyList(),
): List<SheetInfoRow> = buildList {
    if (track != null && track.durationMs > 0L) {
        add(
            SheetInfoRow(
                label = if (isZh) "时长" else "Duration",
                value = formatTimeMs(track.durationMs),
                icon = Icons.Rounded.Schedule,
            ),
        )
    }
    track?.album?.takeIf { it.isNotBlank() }?.let { album ->
        add(SheetInfoRow(label = if (isZh) "专辑" else "Album", value = album, icon = Icons.Rounded.Album))
    }
    val artistValue = artistName.ifBlank { artistFallback.orEmpty() }
    if (artistValue.isNotBlank()) {
        add(
            SheetInfoRow(
                label = if (isZh) "音乐人" else "Artist",
                value = artistValue,
                icon = Icons.Rounded.Person,
                onClick = onArtistClick,
            ),
        )
    }
    if (!audioSummary.isNullOrBlank()) {
        add(SheetInfoRow(label = if (isZh) "音频信息" else "Audio", value = audioSummary, icon = Icons.Rounded.Info))
    }
    if (!lyricsSummary.isNullOrBlank()) {
        add(SheetInfoRow(label = if (isZh) "歌词" else "Lyrics", value = lyricsSummary, icon = Icons.Rounded.Lyrics))
    }
    if (!sourceLine.isNullOrBlank()) {
        add(SheetInfoRow(label = if (isZh) "来源" else "Source", value = sourceLine, icon = Icons.Rounded.Cloud))
    }
    addAll(tail)
}

/** 渲染 [SheetInfoRow] 分段列表；[SheetInfoRow.onClick] 非空的行右侧出箭头。 */
@Composable
internal fun SheetInfoRowList(rows: List<SheetInfoRow>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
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

private data class PlayerMoreQuickAction(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    onOpenComments: (() -> Unit)? = null,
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
        val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
        val translationService = remember { runCatching { MusicBackend.instance.aiLyricsTranslation }.getOrNull() }
        val translationProgress = translationService?.statusFlow?.collectAsState()?.value ?: AiLyricsTranslationProgress.Idle
        val isZh = s.player.songInfo == "歌曲信息"
        val translationBadge = when {
            translationProgress is AiLyricsTranslationProgress.Translating &&
                translationProgress.mediaId == track.id -> s.ai.lyricsTranslationBadgeRunning
            state.lyricsInfo?.format?.contains("AI 翻译", ignoreCase = true) == true ||
                (translationProgress is AiLyricsTranslationProgress.Succeeded && translationProgress.mediaId == track.id) ->
                s.ai.lyricsTranslationBadgeDone
            else -> "AI"
        }
        val onTranslateAction = if (aiConfig.isFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION)) {
            { triggerAiLyricsTranslation(s.ai, isZh) }
        } else {
            null
        }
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
                    val src = state.sourceId.orEmpty().lowercase()
                    val scene = when {
                        src.contains("fm") -> "personal_fm"
                        src.contains("daily") || src.contains("-101") || src.contains("每日推荐") -> "daily"
                        else -> "general"
                    }
                    val playedSec = (state.positionMs / 1000L).toInt().coerceAtLeast(0)
                    when (
                        AppModel.musicRepository.dislikeRecommendation(
                            songId = track.id,
                            scene = scene,
                            playedSeconds = playedSec,
                            artist = track.artist,
                        )
                    ) {
                        is cp.player.core.BackendResult.Success -> {
                            UiEvents.notify(s.player.disliked)
                            if (controller.state.value.currentTrack?.id == track.id) controller.skipNext()
                        }
                        else -> UiEvents.notify(s.library.operationFailed)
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
            onOpenAudioEffects = {
                appNavigator.pushRoot(AppRoute.AudioEngineSettings)
            },
            onOpenDjDesk = { sheets.showDjDesk = true },
            onOpenLyricPoster = { sheets.showLyricPoster = true },
            onTranslateLyricsWithAi = onTranslateAction,
            lyricsTranslationBadge = translationBadge,
            onOpenComments = onOpenComments,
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
    val analyzablePath = remember(track.id) { resolveAnalyzableLocalPath(track.id) }
    var showSpectrum by remember(track.id) { mutableStateOf(false) }
    var showRealtimeSpectrum by remember(track.id) { mutableStateOf(false) }

    val sheetBody: @Composable () -> Unit = {
        val colors = MaterialTheme.colorScheme
        val sourceLine = rememberSongSourceLine(track.id)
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
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部曲目摘要头
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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

            // 内容区：可滚动，底部悬浮切换坞保持固定不随内容滚走
            val effectsFast = cp.player.app.ui.theme.CpMotion.effectsFast<Float>()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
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
                        SheetInfoRowList(
                            buildSongInfoRows(
                                isZh = isZh,
                                track = track,
                                sourceLine = sourceLine,
                                audioSummary = audioSummary,
                                lyricsSummary = lyricsSummary,
                                onArtistClick = onArtistClick,
                                artistFallback = s.home.unknownArtist,
                            ) + listOf(
                                SheetInfoRow(
                                    label = if (isZh) "实时频谱分析仪" else "Real-Time Spectrum",
                                    value = if (isZh) "查看真实源与重采样后实时 FFT 频谱对比" else "Live dual-tap FFT spectrum (real vs resampled)",
                                    icon = Icons.Rounded.GraphicEq,
                                    onClick = { showRealtimeSpectrum = true },
                                ),
                            ) + if (!analyzablePath.isNullOrBlank()) {
                                listOf(
                                    SheetInfoRow(
                                        label = if (isZh) "频谱与音质分析" else "Spectrum & Quality",
                                        value = if (isZh) "检测高频截断、真假无损与位深网格" else "Inspect cutoff, lossless validity & bit depth",
                                        icon = Icons.Rounded.GraphicEq,
                                        onClick = { showSpectrum = true },
                                    ),
                                )
                            } else emptyList(),
                        )
                    }
                }
            }

            // 底部固定 M3E 悬浮双胶囊切换坞（音质 | 信息）
            if (canSwitchQuality) {
                SheetBottomPillSwitcher(
                    selectedIndex = selectedTab,
                    tabs = listOf(
                        (if (isZh) "音质" else "Quality") to Icons.Rounded.GraphicEq,
                        (if (isZh) "信息" else "Info") to Icons.Rounded.Info,
                    ),
                    onSelect = { selectedTab = it },
                )
            }
        }
    }

    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 420.dp) {
            Spacer(Modifier.height(6.dp))
            sheetBody()
            Spacer(Modifier.height(14.dp))
        }
    } else {
        LegacyModalBottomSheet(
            onDismissRequest = onDismiss,
            bottomPadding = 12.dp,
            skipPartiallyExpanded = true,
        ) {
            sheetBody()
        }
    }

    if (showSpectrum && !analyzablePath.isNullOrBlank()) {
        AudioSpectrumDialog(
            track = track,
            localPath = analyzablePath,
            formatHint = formatInfo?.codecName.orEmpty(),
            sampleRateHint = formatInfo?.sampleRate ?: 0,
            bitDepthHint = formatInfo?.bitDepth ?: 0,
            onDismiss = { showSpectrum = false },
        )
    }

    if (showRealtimeSpectrum) {
        RealtimeSpectrumDialog(
            track = track,
            onDismiss = { showRealtimeSpectrum = false },
        )
    }
}

/**
 * 播放器内手动触发 AI 歌词翻译的共享动作（供「更多」抽屉与桌面播放页菜单复用）。
 */
internal fun triggerAiLyricsTranslation(
    aiStrings: cp.player.app.i18n.AiStrings,
    isZh: Boolean,
) {
    val config = AiConfigManager.instance.currentConfig
    when (config.featureStatus(AiFeatureId.LYRICS_TRANSLATION)) {
        AiFeatureStatus.DISABLED_BY_MASTER,
        AiFeatureStatus.DISABLED_BY_FEATURE,
        -> {
            UiEvents.notify(aiStrings.lyricsTranslationDisabled)
            return
        }
        AiFeatureStatus.NOT_CONFIGURED -> {
            UiEvents.notify(aiStrings.lyricsTranslationNeedConfig)
            return
        }
        AiFeatureStatus.READY -> Unit
    }

    val controller = AppModel.playback
    val uiState = controller.state.value
    val lines = (uiState.lyrics as? LyricsState.Success)?.lines
    if (uiState.currentTrack == null || lines.isNullOrEmpty()) {
        UiEvents.notify(aiStrings.lyricsTranslationNoLyrics)
        return
    }

    val targetOverride = if (config.lyricsTranslationTargetLanguage.equals("auto", ignoreCase = true)) {
        if (isZh) "zh-Hans" else "en"
    } else {
        null
    }

    UiEvents.notify(aiStrings.lyricsTranslationStarting)
    AppModel.modelScope.launch {
        val result = controller.translateCurrentLyricsWithAi(
            force = true,
            targetLanguageOverride = targetOverride,
        )
        result.fold(
            onSuccess = { count ->
                if (count > 0) {
                    AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = true) }
                    UiEvents.notify(aiStrings.lyricsTranslationSuccessToast(count))
                } else {
                    UiEvents.notify(aiStrings.lyricsTranslationNoNewLinesToast)
                }
            },
            onFailure = { err ->
                UiEvents.notify(err.message ?: aiStrings.lyricsTranslationFailedToast)
            },
        )
    }
}
