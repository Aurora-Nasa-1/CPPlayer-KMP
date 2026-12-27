package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.model.LyricsInfo
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.AudioFormatInfo

@Composable
internal fun SheetBottomPillSwitcher(
    selectedIndex: Int,
    tabs: List<Pair<String, ImageVector>>,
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
                    targetValue = if (active) colors.primary else Color.Transparent,
                    animationSpec = CpMotion.effectsFast(),
                    label = "sheetPillTabBg$tabIdx",
                )
                val ink by animateColorAsState(
                    targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                    animationSpec = CpMotion.effectsFast(),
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
    val icon: ImageVector,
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
    val overrides by AppModel.trackMetadata.overridesFlow.collectAsState()
    val effectiveTrack = remember(track, overrides) { AppModel.trackMetadata.applyTo(track) }
    var showSpectrum by remember(track.id) { mutableStateOf(false) }
    var showRealtimeSpectrum by remember(track.id) { mutableStateOf(false) }
    var showEditor by remember(track.id) { mutableStateOf(false) }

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
                        request = rememberCoverImageRequest(effectiveTrack.coverUrl, targetPx = 192, placeholderBucketPx = 128),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 26.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        text = effectiveTrack.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    if (effectiveTrack.artist.isNotBlank()) {
                        CpText(
                            text = effectiveTrack.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            // 内容区：可滚动，底部悬浮切换坞保持固定不随内容滚走
            val effectsFast = CpMotion.effectsFast<Float>()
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
                                track = effectiveTrack,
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
                            ) + (if (!analyzablePath.isNullOrBlank()) {
                                listOf(
                                    SheetInfoRow(
                                        label = if (isZh) "频谱与音质分析" else "Spectrum & Quality",
                                        value = if (isZh) "检测高频截断、真假无损与位深网格" else "Inspect cutoff, lossless validity & bit depth",
                                        icon = Icons.Rounded.GraphicEq,
                                        onClick = { showSpectrum = true },
                                    ),
                                )
                            } else emptyList()) + listOf(
                                SheetInfoRow(
                                    label = if (isZh) "编辑歌曲信息" else "Edit Song Info",
                                    value = if (isZh) "修改标签、搜索网络一键替换、歌词与高级工具" else "Edit tags, search & replace, lyrics & tools",
                                    icon = Icons.Rounded.Edit,
                                    onClick = { showEditor = true },
                                ),
                            ) + if (cp.player.app.platform.isAndroidPlatform() && !analyzablePath.isNullOrBlank()) {
                                listOf(
                                    SheetInfoRow(
                                        label = if (isZh) "使用 Lyrico 外部编辑" else "Edit in Lyrico",
                                        value = if (cp.player.app.platform.isLyricoInstalled()) {
                                            if (isZh) "直接修改音频文件标签、内嵌歌词与封面" else "Edit embedded tags, lyrics & cover in Lyrico"
                                        } else {
                                            if (isZh) "未安装 Lyrico，点击查看下载与接入说明" else "Lyrico not installed; tap to get it"
                                        },
                                        icon = Icons.Rounded.OpenInNew,
                                        onClick = {
                                            when (cp.player.app.platform.launchLyricoExternalEdit(analyzablePath)) {
                                                cp.player.app.platform.LyricoLaunchResult.LAUNCHED ->
                                                    cp.player.app.ui.util.UiEvents.notify(
                                                        if (isZh) "已打开 Lyrico，保存返回后自动刷新" else "Opened in Lyrico",
                                                    )
                                                cp.player.app.platform.LyricoLaunchResult.NOT_INSTALLED ->
                                                    cp.player.app.platform.openUrl(cp.player.app.platform.LYRICO_RELEASE_URL)
                                                else ->
                                                    cp.player.app.ui.util.UiEvents.notify(
                                                        if (isZh) "调起 Lyrico 失败" else "Failed to launch Lyrico",
                                                    )
                                            }
                                        },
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

    if (showEditor) {
        SongMetadataEditorDialog(
            track = effectiveTrack,
            onDismiss = { showEditor = false },
        )
    }
}
