package cp.player.app.ui.component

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
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatBytes
import cp.player.app.ui.util.formatPublishDate
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.BackendResult
import cp.player.core.media.LocalMediaItem
import cp.player.core.music.CPMediaId
import cp.player.core.music.SongDetailInfo
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.withContext

/**
 * M3E 曲库「歌曲详情」抽屉 —— 全应用**唯一**一份实现（供首页 / 歌单 / 专辑 / 搜索 / 最近播放等歌曲更多入口共用）。
 *
 * 与播放页的 [SongInfoDialog] 保持同一套 M3E 分段列表卡片视觉语言：
 * - 手机端走 [LegacyModalBottomSheet]（紧致边距、零双重底垫），桌面端走 [DesktopRightSideDrawer]；
 * - 本地曲目不发网络请求，直接按分段卡片展示文件大小 / 格式 / 路径 / 来源；
 * - 在线曲目拉取 `song/detail` 元数据并支持点「音乐人」直达歌手主页。
 */
@Composable
fun SongDetailInfoDialog(
    track: TrackSummary,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val navigator = LocalAppNavigator.current
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val localPath = remember(track.id) { resolveAnalyzableLocalPath(track.id) }
    val isLocal = remember(track.id) { localTrackPath(track.id) != null }
    val overrides by AppModel.trackMetadata.overridesFlow.collectAsState()
    val effectiveTrack = remember(track, overrides) { AppModel.trackMetadata.applyTo(track) }
    var showSpectrum by remember(track.id) { mutableStateOf(false) }
    var showRealtimeSpectrum by remember(track.id) { mutableStateOf(false) }
    var showEditor by remember(track.id) { mutableStateOf(false) }
    val localItem = remember(track.id) {
        localPath?.let { path ->
            runCatching {
                AppModel.localMedia.items().value.firstOrNull { it.path == path }
            }.getOrNull()
        }
    }
    var info by remember(track.id) { mutableStateOf<SongDetailInfo?>(null) }
    LaunchedEffect(track.id) {
        if (isLocal) return@LaunchedEffect
        info = withContext(cp.player.core.util.PlatformDispatchers.IO) {
            val fallback = SongDetailInfo(
                songId = track.id,
                name = track.name,
                artist = track.artist,
                album = track.album ?: "",
                durationMs = track.durationMs,
                mvId = track.mvId,
            )
            (runCatching { AppModel.musicRepository.getSongDetailInfo(track.id, fallback) }.getOrNull()
                as? BackendResult.Success)?.data
        }
        if (info == null) {
            UiEvents.notify(s.library.loadTrackInfoFailed)
            onDismiss()
        }
    }

    val artistClick: (() -> Unit)? = remember(track.artists, navigator) {
        track.artists.firstOrNull { it.id > 0L || it.resourceId.isNotBlank() }?.let { artist ->
            {
                onDismiss()
                navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId))
            }
        }
    }

    val sheetBody: @Composable (showClose: Boolean) -> Unit = { showClose ->
        val colors = MaterialTheme.colorScheme
        val current = info
        val copyText = if (isLocal) {
            buildLocalTrackInfoText(track, localItem, localPath.orEmpty())
        } else if (current != null) {
            buildOnlineTrackInfoText(current)
        } else null

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部精致抬头：52dp 圆形封面 + 标题/歌手 + 复制/关闭圆钮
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
                        text = AppModel.trackMetadata.overrideOf(track.id)?.title
                            ?: current?.name?.takeIf { it.isNotBlank() }
                            ?: effectiveTrack.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    CpText(
                        text = AppModel.trackMetadata.overrideOf(track.id)?.artist
                            ?: current?.artist?.takeIf { it.isNotBlank() }
                            ?: effectiveTrack.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (copyText != null) {
                    Surface(
                        onClick = { shareText(copyText) },
                        shape = CircleShape,
                        color = cpSheetInnerSurface(),
                        contentColor = colors.onSurfaceVariant,
                        modifier = Modifier.size(40.dp).cpPressScale(pressedScale = 0.90f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = s.player.share,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (showClose) {
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = cpSheetInnerSurface(),
                        contentColor = colors.onSurfaceVariant,
                        modifier = Modifier.size(40.dp).cpPressScale(pressedScale = 0.90f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = s.common.close,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (!isLocal && current == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CpLoadingIndicator(Modifier.size(34.dp))
                }
            } else {
                data class DetailRow(
                    val label: String,
                    val value: String,
                    val icon: ImageVector,
                    val maxLines: Int = 2,
                    val onClick: (() -> Unit)? = null,
                )

                val rows = buildList {
                    if (isLocal) {
                        val duration = track.durationMs.takeIf { it > 0L } ?: localItem?.durationMs ?: 0L
                        add(
                            DetailRow(
                                label = if (isZh) "时长" else "Duration",
                                value = formatTimeMs(duration),
                                icon = Icons.Rounded.Schedule,
                            ),
                        )
                        track.album?.takeIf { it.isNotBlank() }?.let { album ->
                            add(
                                DetailRow(
                                    label = if (isZh) "专辑" else "Album",
                                    value = album,
                                    icon = Icons.Rounded.Album,
                                ),
                            )
                        }
                        add(
                            DetailRow(
                                label = if (isZh) "音乐人" else "Artist",
                                value = track.artist.ifBlank { s.home.unknownArtist },
                                icon = Icons.Rounded.Person,
                                onClick = artistClick,
                            ),
                        )
                        localItem?.metadata?.genre?.takeIf { it.isNotBlank() }?.let { genre ->
                            add(
                                DetailRow(
                                    label = s.player.infoTags,
                                    value = genre,
                                    icon = Icons.Rounded.Sell,
                                ),
                            )
                        }
                        val quality = localItem?.metadata?.qualityLabel
                            ?: localPath.orEmpty().substringAfterLast('.', "").takeIf { it.isNotBlank() }?.uppercase()
                        if (!quality.isNullOrBlank()) {
                            add(
                                DetailRow(
                                    label = s.player.infoFormat,
                                    value = quality,
                                    icon = Icons.Rounded.GraphicEq,
                                ),
                            )
                        }
                        localItem?.sizeBytes?.takeIf { it > 0L }?.let { bytes ->
                            add(
                                DetailRow(
                                    label = s.player.infoSize,
                                    value = formatBytes(bytes),
                                    icon = Icons.Rounded.Storage,
                                ),
                            )
                        }
                        localItem?.let { media ->
                            add(
                                DetailRow(
                                    label = s.player.infoSource,
                                    value = if (media.source == cp.player.core.media.LocalMediaOrigin.DOWNLOADED) {
                                        s.player.downloaded
                                    } else {
                                        s.downloads.localImported
                                    },
                                    icon = Icons.Rounded.Cloud,
                                ),
                            )
                        }
                        add(
                            DetailRow(
                                label = s.player.infoPath,
                                value = localPath.orEmpty(),
                                icon = Icons.Rounded.FolderOpen,
                                maxLines = 4,
                            ),
                        )
                    } else if (current != null) {
                        add(
                            DetailRow(
                                label = if (isZh) "时长" else "Duration",
                                value = formatTimeMs(current.durationMs),
                                icon = Icons.Rounded.Schedule,
                            ),
                        )
                        current.album.takeIf { it.isNotBlank() }?.let { album ->
                            add(
                                DetailRow(
                                    label = if (isZh) "专辑" else "Album",
                                    value = album,
                                    icon = Icons.Rounded.Album,
                                ),
                            )
                        }
                        add(
                            DetailRow(
                                label = if (isZh) "音乐人" else "Artist",
                                value = current.artist.ifBlank { s.home.unknownArtist },
                                icon = Icons.Rounded.Person,
                                onClick = artistClick,
                            ),
                        )
                        current.tags.takeIf { it.isNotEmpty() }?.let { tags ->
                            add(
                                DetailRow(
                                    label = s.player.infoTags,
                                    value = tags.joinToString(" / ") { it.name },
                                    icon = Icons.Rounded.Sell,
                                    maxLines = 4,
                                ),
                            )
                        }
                        current.maxBitrate?.takeIf { it > 0 }?.let { br ->
                            add(
                                DetailRow(
                                    label = s.library.maxBitrate,
                                    value = "${br / 1000} kbps",
                                    icon = Icons.Rounded.GraphicEq,
                                ),
                            )
                        }
                        current.publishTimeMs?.takeIf { it > 0L }?.let { ts ->
                            add(
                                DetailRow(
                                    label = s.library.publishDate,
                                    value = formatPublishDate(ts),
                                    icon = Icons.Rounded.CalendarMonth,
                                ),
                            )
                        }
                        current.commentCount?.takeIf { it >= 0 }?.let { count ->
                            add(
                                DetailRow(
                                    label = s.library.commentCount,
                                    value = "$count",
                                    icon = Icons.Rounded.Forum,
                                ),
                            )
                        }
                        current.fee?.let { fee ->
                            val feeLabel = when (fee) {
                                0 -> s.library.paidFree
                                1 -> "VIP"
                                4 -> s.library.paidPurchased
                                8 -> s.library.paidLowQualityFree
                                else -> s.library.paidUnknown
                            }
                            add(
                                DetailRow(
                                    label = s.library.paidType,
                                    value = feeLabel,
                                    icon = Icons.Rounded.WorkspacePremium,
                                ),
                            )
                        }
                        current.mvId?.takeIf { it > 0L }?.let { mvId ->
                            add(
                                DetailRow(
                                    label = "MV ID",
                                    value = "$mvId",
                                    icon = Icons.Rounded.SmartDisplay,
                                    onClick = {
                                        onDismiss()
                                        navigator.push(
                                            AppRoute.VideoPlayer(
                                                AppModel.toMvMediaId(mvId, trackId = track.id),
                                                title = "${track.name} - MV",
                                            ),
                                        )
                                    },
                                ),
                            )
                        }
                        val rawId = runCatching { CPMediaId.parse(current.songId).resourceId }.getOrDefault(current.songId)
                        val providerLabel = activeProvider?.name?.takeIf { it.isNotBlank() } ?: "CPPlayer"
                        add(
                            DetailRow(
                                label = if (isZh) "来源" else "Source",
                                value = "$providerLabel · $rawId",
                                icon = Icons.Rounded.Info,
                            ),
                        )
                    }
                    add(
                        DetailRow(
                            label = if (isZh) "实时频谱分析仪" else "Real-Time Spectrum",
                            value = if (isZh) "查看真实源与重采样后实时 FFT 频谱对比" else "Live dual-tap FFT spectrum (real vs resampled)",
                            icon = Icons.Rounded.GraphicEq,
                            onClick = { showRealtimeSpectrum = true },
                        ),
                    )
                    if (!localPath.isNullOrBlank()) {
                        add(
                            DetailRow(
                                label = if (isZh) "频谱与音质分析" else "Spectrum & Quality Analysis",
                                value = if (isZh) "检测高频截断、真假无损与位深网格" else "Inspect cutoff, lossless validity & bit depth",
                                icon = Icons.Rounded.GraphicEq,
                                onClick = { showSpectrum = true },
                            ),
                        )
                    }
                    add(
                        DetailRow(
                            label = if (isZh) "编辑歌曲信息" else "Edit Song Info",
                            value = if (isZh) "修改标签、搜索网络一键替换、歌词与高级工具" else "Edit tags, search & replace, lyrics & tools",
                            icon = Icons.Rounded.Edit,
                            onClick = { showEditor = true },
                        ),
                    )
                    if (cp.player.app.platform.isAndroidPlatform() && !localPath.isNullOrBlank()) {
                        add(
                            DetailRow(
                                label = if (isZh) "使用 Lyrico 外部编辑" else "Edit in Lyrico",
                                value = if (cp.player.app.platform.isLyricoInstalled()) {
                                    if (isZh) "直接修改音频文件标签、内嵌歌词与封面" else "Edit embedded tags, lyrics & cover in Lyrico"
                                } else {
                                    if (isZh) "未安装 Lyrico，点击查看下载与接入说明" else "Lyrico not installed; tap to get it"
                                },
                                icon = Icons.Rounded.OpenInNew,
                                onClick = {
                                    when (cp.player.app.platform.launchLyricoExternalEdit(localPath)) {
                                        cp.player.app.platform.LyricoLaunchResult.LAUNCHED ->
                                            UiEvents.notify(if (isZh) "已打开 Lyrico，保存返回后自动刷新" else "Opened in Lyrico")
                                        cp.player.app.platform.LyricoLaunchResult.NOT_INSTALLED ->
                                            cp.player.app.platform.openUrl(cp.player.app.platform.LYRICO_RELEASE_URL)
                                        else ->
                                            UiEvents.notify(if (isZh) "调起 Lyrico 失败" else "Failed to launch Lyrico")
                                    }
                                },
                            ),
                        )
                    }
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
                                    maxLines = row.maxLines,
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
    }

    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 420.dp) {
            Spacer(Modifier.height(8.dp))
            sheetBody(true)
            Spacer(Modifier.height(16.dp))
        }
    } else {
        LegacyModalBottomSheet(
            onDismissRequest = onDismiss,
            bottomPadding = 12.dp,
            skipPartiallyExpanded = true,
        ) {
            sheetBody(false)
        }
    }

    if (showSpectrum && !localPath.isNullOrBlank()) {
        AudioSpectrumDialog(
            track = track,
            localPath = localPath,
            formatHint = localItem?.metadata?.codec.orEmpty(),
            sampleRateHint = localItem?.metadata?.sampleRateHz ?: 0,
            bitDepthHint = localItem?.metadata?.bitDepth ?: 0,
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

/** `local://audio/<path>` / `local://video/<path>` → 文件路径；非本地返回 null。 */
private fun localTrackPath(mediaId: String): String? {
    if (!mediaId.startsWith("local://")) return null
    return mediaId.removePrefix("local://audio/").removePrefix("local://video/")
        .takeIf { it.isNotBlank() }
}

@Composable
private fun buildOnlineTrackInfoText(current: SongDetailInfo): String {
    val s = cpStrings()
    return buildString {
        append(
            s.library.shareTrack(
                name = current.name,
                artist = current.artist,
                album = current.album.ifBlank { s.player.unknownAlbum },
                duration = formatTimeMs(current.durationMs),
                extra = buildString {
                    current.publishTimeMs?.let {
                        append(s.library.songShareLine(s.library.publishDate, formatPublishDate(it)))
                    }
                    current.commentCount?.let {
                        append(s.library.songShareLine(s.library.commentCount, "$it"))
                    }
                    current.mvId?.let { append(s.library.songShareLine("MV ID", "$it")) }
                    current.maxBitrate?.let {
                        append(s.library.songShareLine(s.library.maxBitrate, "${it / 1000}kbps"))
                    }
                    current.fee?.let { fee ->
                        append(
                            s.library.songShareLine(
                                s.library.paidType,
                                when (fee) {
                                    0 -> s.library.paidFree
                                    1 -> "VIP"
                                    4 -> s.library.paidPurchased
                                    8 -> s.library.paidLowQualityFree
                                    else -> s.library.paidUnknown
                                },
                            ),
                        )
                    }
                    if (current.tags.isNotEmpty()) {
                        append(
                            s.library.songShareLine(
                                s.player.infoTags,
                                current.tags.joinToString(" / ") { it.name },
                            ),
                        )
                    }
                },
            ),
        )
        append(s.library.songShareLine("ID", current.songId))
    }
}

@Composable
private fun buildLocalTrackInfoText(
    track: TrackSummary,
    item: LocalMediaItem?,
    path: String,
): String {
    val s = cpStrings()
    val metadata = item?.metadata
    return buildString {
        append(
            s.library.shareTrack(
                name = track.name,
                artist = track.artist,
                album = track.album?.takeIf { it.isNotBlank() } ?: s.player.unknownAlbum,
                duration = formatTimeMs(track.durationMs.takeIf { it > 0 } ?: item?.durationMs ?: 0L),
                extra = buildString {
                    item?.let { media ->
                        append(
                            s.library.songShareLine(
                                s.player.infoSource,
                                if (media.source == cp.player.core.media.LocalMediaOrigin.DOWNLOADED) {
                                    s.player.downloaded
                                } else {
                                    s.downloads.localImported
                                },
                            ),
                        )
                        if (media.sizeBytes > 0L) {
                            append(s.library.songShareLine(s.player.infoSize, formatBytes(media.sizeBytes)))
                        }
                    }
                    metadata?.genre?.takeIf { it.isNotBlank() }?.let {
                        append(s.library.songShareLine(s.player.infoTags, it))
                    }
                    val quality = metadata?.qualityLabel
                        ?: path.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.uppercase()
                    quality?.let { append(s.library.songShareLine(s.player.infoFormat, it)) }
                },
            ),
        )
        append(s.library.songShareLine(s.player.infoPath, path))
    }
}
