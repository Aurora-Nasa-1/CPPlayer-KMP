package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.LYRICO_EXTERNAL_EDIT_GUIDE_URL
import cp.player.app.platform.LYRICO_RELEASE_URL
import cp.player.app.platform.LyricoLaunchResult
import cp.player.app.platform.installedLyricoPackage
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.isLyricoInstalled
import cp.player.app.platform.launchLyricoExternalEdit
import cp.player.app.platform.openUrl
import cp.player.app.platform.shareText
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.util.revealInFileManager
import cp.player.core.media.TrackMetadataOverride
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 歌曲信息编辑、网络搜索一键替换与高级工具抽屉（兼容在线与本地音乐 + 接入 Lyrico 外部编辑）。
 *
 * - 手机端走 [LegacyModalBottomSheet]，桌面端走 [DesktopRightSideDrawer]；
 * - 三个分页：**编辑** | **搜索替换** | **高级**；
 * - 支持保存至持久化覆盖表、同步更新本地媒体索引、可选写出同名 `.lrc` 边车歌词，并即时刷新当前播放页与队列；
 * - Android 端对本地 / 已下载音频文件支持一键调起 **Lyrico** 外部编辑（`RESULT_OK` 后自动重读回刷）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongMetadataEditorDialog(
    track: TrackSummary,
    onDismiss: () -> Unit,
    initialTab: Int = 0,
    onSaved: ((TrackSummary) -> Unit)? = null,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    val isLocalTrack = remember(track.id) { CPMediaId.isLocal(track.id) }
    val localPath = remember(track.id) { resolveAnalyzableLocalPath(track.id) }
    val isWritableLocalFile = remember(localPath) {
        !localPath.isNullOrBlank() &&
            !localPath.startsWith("content://") &&
            !localPath.contains("://")
    }
    val localItem = remember(localPath) {
        localPath?.let { path ->
            runCatching {
                AppModel.localMedia.items().value.firstOrNull { it.path == path }
            }.getOrNull()
        }
    }
    val existingOverride = remember(track.id) {
        AppModel.trackMetadata.overrideOf(track.id)
    }

    var activeTab by remember(track.id, initialTab) { mutableStateOf(initialTab.coerceIn(0, 2)) }

    // ── 编辑表单状态 ──
    var title by remember(track.id) { mutableStateOf(existingOverride?.title ?: track.name) }
    var artist by remember(track.id) { mutableStateOf(existingOverride?.artist ?: track.artist) }
    var album by remember(track.id) { mutableStateOf(existingOverride?.album ?: track.album.orEmpty()) }
    var albumArtist by remember(track.id) {
        mutableStateOf(existingOverride?.albumArtist ?: localItem?.metadata?.albumArtist.orEmpty())
    }
    var genre by remember(track.id) {
        mutableStateOf(existingOverride?.genre ?: localItem?.metadata?.genre.orEmpty())
    }
    var yearText by remember(track.id) {
        mutableStateOf((existingOverride?.year ?: localItem?.metadata?.year)?.toString().orEmpty())
    }
    var trackNoText by remember(track.id) {
        mutableStateOf((existingOverride?.trackNumber ?: localItem?.metadata?.trackNumber)?.toString().orEmpty())
    }
    var discNoText by remember(track.id) {
        mutableStateOf((existingOverride?.discNumber ?: localItem?.metadata?.discNumber)?.toString().orEmpty())
    }
    var coverUrl by remember(track.id) { mutableStateOf(existingOverride?.coverUrl ?: track.coverUrl.orEmpty()) }
    var originalMediaId by remember(track.id) {
        mutableStateOf(existingOverride?.originalMediaId ?: track.originalMediaId.orEmpty())
    }
    var note by remember(track.id) { mutableStateOf(existingOverride?.note.orEmpty()) }
    var lyrics by remember(track.id) {
        mutableStateOf(existingOverride?.lyrics ?: localItem?.metadata?.lyrics.orEmpty())
    }
    var writeSidecarLyrics by remember(track.id, isWritableLocalFile) {
        mutableStateOf(isWritableLocalFile)
    }
    var fetchingLyrics by remember(track.id) { mutableStateOf(false) }

    // ── 网络搜索状态 ──
    var searchQuery by remember(track.id) {
        mutableStateOf(
            listOf(title, artist).filter { it.isNotBlank() && it != s.home.unknownArtist }
                .joinToString(" ")
                .trim(),
        )
    }
    var searching by remember(track.id) { mutableStateOf(false) }
    var searchError by remember(track.id) { mutableStateOf<String?>(null) }
    var searchResults by remember(track.id) { mutableStateOf<List<TrackSummary>>(emptyList()) }
    var hasSearched by remember(track.id) { mutableStateOf(false) }
    var autoFetchLyricsOnReplace by remember(track.id) { mutableStateOf(true) }
    var expandedResultId by remember(track.id) { mutableStateOf<String?>(null) }

    val lyricoPkg = remember { installedLyricoPackage() }
    val lyricoInstalled = remember { isLyricoInstalled() }

    fun performSearch(rawQuery: String = searchQuery) {
        val q = rawQuery.trim()
        if (q.isEmpty()) return
        scope.launch {
            searching = true
            searchError = null
            hasSearched = true
            val res = AppModel.trackMetadata.searchOnlineMatches(q, limit = 20)
            searching = false
            res.fold(
                onSuccess = { list ->
                    searchResults = list
                    if (list.isEmpty()) {
                        searchError = if (isZh) "未找到匹配曲目，请尝试缩短关键词" else "No matches found"
                    }
                },
                onFailure = { err ->
                    searchResults = emptyList()
                    searchError = err.message ?: (if (isZh) "搜索失败，请检查当前音源或网络" else "Search failed")
                },
            )
        }
    }

    // 切到搜索页且尚未搜索过时自动发起一次搜索
    LaunchedEffect(activeTab) {
        if (activeTab == 1 && !hasSearched && searchQuery.isNotBlank()) {
            performSearch(searchQuery)
        }
    }

    fun fetchLyricsFromNetwork(
        targetTitle: String = title,
        targetArtist: String = artist,
        targetAlbum: String = album,
        targetMediaId: String? = originalMediaId.takeIf { it.isNotBlank() } ?: track.id,
        silentIfMissing: Boolean = false,
    ) {
        if (fetchingLyrics) return
        scope.launch {
            fetchingLyrics = true
            val fetched = AppModel.trackMetadata.fetchOnlineLyrics(
                title = targetTitle,
                artist = targetArtist.takeIf { it.isNotBlank() },
                album = targetAlbum.takeIf { it.isNotBlank() },
                durationMs = track.durationMs.takeIf { it > 0L } ?: localItem?.durationMs ?: 0L,
                mediaId = targetMediaId,
            )
            fetchingLyrics = false
            if (fetched != null) {
                lyrics = fetched.rawText
                UiEvents.notify(
                    if (isZh) "已从 ${fetched.sourceLabel} 获取 ${fetched.format} 歌词，保存后生效"
                    else "Fetched ${fetched.format} lyrics from ${fetched.sourceLabel}",
                )
            } else if (!silentIfMissing) {
                UiEvents.notify(if (isZh) "未找到匹配的在线歌词" else "No matching online lyrics found")
            }
        }
    }

    fun applyMatch(
        match: TrackSummary,
        applyTitle: Boolean = true,
        applyArtist: Boolean = true,
        applyAlbum: Boolean = true,
        applyCover: Boolean = true,
        applyLinkId: Boolean = true,
        fetchLyricsAfter: Boolean = autoFetchLyricsOnReplace,
    ) {
        if (applyTitle && match.name.isNotBlank()) title = match.name
        if (applyArtist && match.artist.isNotBlank()) artist = match.artist
        if (applyAlbum && !match.album.isNullOrBlank()) album = match.album.orEmpty()
        if (applyCover && !match.coverUrl.isNullOrBlank()) coverUrl = match.coverUrl.orEmpty()
        if (applyLinkId && match.id.isNotBlank() && !CPMediaId.isLocal(match.id)) {
            originalMediaId = match.id
        }
        UiEvents.notify(if (isZh) "已一键填入匹配信息，检查后点击保存" else "Applied match. Review and tap Save.")
        activeTab = 0
        if (fetchLyricsAfter) {
            fetchLyricsFromNetwork(
                targetTitle = if (applyTitle) match.name else title,
                targetArtist = if (applyArtist) match.artist else artist,
                targetAlbum = if (applyAlbum) match.album.orEmpty() else album,
                targetMediaId = if (applyLinkId && !CPMediaId.isLocal(match.id)) match.id else track.id,
                silentIfMissing = true,
            )
        }
    }

    fun saveChanges() {
        val ov = TrackMetadataOverride(
            mediaId = track.id,
            title = title.trim().takeIf { it.isNotEmpty() },
            artist = artist.trim().takeIf { it.isNotEmpty() },
            album = album.trim().takeIf { it.isNotEmpty() },
            albumArtist = albumArtist.trim().takeIf { it.isNotEmpty() },
            genre = genre.trim().takeIf { it.isNotEmpty() },
            year = yearText.trim().toIntOrNull(),
            trackNumber = trackNoText.trim().toIntOrNull(),
            discNumber = discNoText.trim().toIntOrNull(),
            coverUrl = coverUrl.trim().takeIf { it.isNotEmpty() },
            lyrics = lyrics.takeIf { it.isNotBlank() },
            originalMediaId = originalMediaId.trim().takeIf { it.isNotEmpty() },
            note = note.trim().takeIf { it.isNotEmpty() },
        )
        val sidecarWritten = AppModel.trackMetadata.save(
            override = ov,
            baseTrack = track,
            localPath = localPath,
            writeSidecarLyrics = writeSidecarLyrics && isWritableLocalFile,
        )
        val updatedSummary = ov.applyTo(track)
        onSaved?.invoke(updatedSummary)
        UiEvents.notify(
            when {
                sidecarWritten && isZh -> "已保存歌曲信息，并同步写入 .lrc 边车歌词"
                sidecarWritten -> "Saved metadata and wrote sidecar .lrc lyrics"
                isZh -> "已保存歌曲信息"
                else -> "Saved song info"
            },
        )
        onDismiss()
    }

    fun resetToOriginal() {
        scope.launch {
            AppModel.trackMetadata.reset(
                mediaId = track.id,
                originalTrack = track,
                localPath = localPath,
            )
            UiEvents.notify(if (isZh) "已恢复为原始歌曲信息" else "Reset to original metadata")
            onDismiss()
        }
    }

    fun openInLyrico() {
        val path = localPath ?: return
        when (launchLyricoExternalEdit(path)) {
            LyricoLaunchResult.LAUNCHED -> {
                UiEvents.notify(if (isZh) "已打开 Lyrico 编辑，保存返回后自动刷新" else "Opened in Lyrico")
            }
            LyricoLaunchResult.NOT_INSTALLED -> {
                UiEvents.notify(if (isZh) "未安装 Lyrico，请在下方点击下载" else "Lyrico is not installed")
            }
            LyricoLaunchResult.URI_UNAVAILABLE -> {
                UiEvents.notify(if (isZh) "无法为该文件生成可读写 URI" else "Cannot build writable URI for this file")
            }
            LyricoLaunchResult.UNSUPPORTED_PLATFORM -> {
                UiEvents.notify(if (isZh) "Lyrico 外部编辑仅支持 Android 端" else "Lyrico is Android-only")
            }
            LyricoLaunchResult.FAILED -> {
                UiEvents.notify(if (isZh) "调起 Lyrico 失败" else "Failed to launch Lyrico")
            }
        }
    }

    val sheetBody: @Composable (showClose: Boolean) -> Unit = { showClose ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── 顶部抬头：实时封面预览 + 标题/身份徽标 + 关闭 ──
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
                        request = rememberCoverImageRequest(
                            coverUrl.takeIf { it.isNotBlank() } ?: track.coverUrl,
                            targetPx = 192,
                            placeholderBucketPx = 128,
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 26.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    CpText(
                        text = title.ifBlank { track.name },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EditorBadge(
                            text = if (isLocalTrack) {
                                if (isZh) "本地" else "Local"
                            } else if (!localPath.isNullOrBlank()) {
                                if (isZh) "在线 · 已下载" else "Online · Saved"
                            } else {
                                if (isZh) "在线" else "Online"
                            },
                            container = colors.secondaryContainer,
                            ink = colors.onSecondaryContainer,
                        )
                        if (existingOverride != null && !existingOverride.isEmpty()) {
                            EditorBadge(
                                text = if (isZh) "已编辑" else "Edited",
                                container = colors.primaryContainer,
                                ink = colors.onPrimaryContainer,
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
                            Icon(Icons.Rounded.Close, contentDescription = s.common.close, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // ── 可滚动主体 ──
            val effectsFast = CpMotion.effectsFast<Float>()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { fadeIn(effectsFast) togetherWith fadeOut(effectsFast) },
                    label = "songMetadataEditorTab",
                ) { tab ->
                    when (tab) {
                        0 -> {
                            // ── Tab 0: 编辑 ──
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // 顶部快捷操作条
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = { activeTab = 1 },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Rounded.FindReplace, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        CpText(if (isZh) "搜索一键替换" else "Search & replace", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = { fetchLyricsFromNetwork() },
                                        enabled = !fetchingLyrics,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        if (fetchingLyrics) {
                                            CpLoadingIndicator(Modifier.size(14.dp))
                                        } else {
                                            Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        CpText(if (isZh) "拉取网络歌词" else "Fetch lyrics", maxLines = 1)
                                    }
                                    if (isAndroidPlatform() && !localPath.isNullOrBlank()) {
                                        FilledTonalButton(
                                            onClick = { openInLyrico() },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            CpText(if (isZh) "Lyrico 编辑" else "Lyrico", maxLines = 1)
                                        }
                                    }
                                }

                                EditorTextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    label = if (isZh) "歌名" else "Title",
                                )
                                EditorTextField(
                                    value = artist,
                                    onValueChange = { artist = it },
                                    label = if (isZh) "歌手" else "Artist",
                                )
                                EditorTextField(
                                    value = album,
                                    onValueChange = { album = it },
                                    label = if (isZh) "专辑" else "Album",
                                )
                                EditorTextField(
                                    value = albumArtist,
                                    onValueChange = { albumArtist = it },
                                    label = if (isZh) "专辑艺人" else "Album artist",
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    EditorTextField(
                                        value = genre,
                                        onValueChange = { genre = it },
                                        label = if (isZh) "流派 / 标签" else "Genre",
                                        modifier = Modifier.weight(1f),
                                    )
                                    EditorTextField(
                                        value = yearText,
                                        onValueChange = { yearText = it.filter(Char::isDigit).take(4) },
                                        label = if (isZh) "年份" else "Year",
                                        keyboardType = KeyboardType.Number,
                                        modifier = Modifier.width(108.dp),
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    EditorTextField(
                                        value = trackNoText,
                                        onValueChange = { trackNoText = it.filter(Char::isDigit).take(4) },
                                        label = if (isZh) "音轨号" else "Track #",
                                        keyboardType = KeyboardType.Number,
                                        modifier = Modifier.weight(1f),
                                    )
                                    EditorTextField(
                                        value = discNoText,
                                        onValueChange = { discNoText = it.filter(Char::isDigit).take(3) },
                                        label = if (isZh) "碟号" else "Disc #",
                                        keyboardType = KeyboardType.Number,
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                EditorTextField(
                                    value = coverUrl,
                                    onValueChange = { coverUrl = it },
                                    label = if (isZh) "封面 URL / 本地路径" else "Cover URL / local path",
                                    trailingIcon = if (coverUrl.isNotBlank()) {
                                        {
                                            IconButton(onClick = { coverUrl = "" }) {
                                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    } else null,
                                )

                                EditorTextField(
                                    value = originalMediaId,
                                    onValueChange = { originalMediaId = it },
                                    label = if (isZh) "关联在线 ID（用于精确取词 / MV）" else "Linked online ID",
                                )

                                EditorTextField(
                                    value = note,
                                    onValueChange = { note = it },
                                    label = if (isZh) "备注" else "Note",
                                )

                                // 歌词编辑区
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cpSheetInnerSurface(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CpText(
                                                text = if (isZh) "歌词（LRC / TTML / 纯文本）" else "Lyrics (LRC / TTML / Text)",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (lyrics.isNotBlank()) {
                                                CpText(
                                                    text = if (isZh) "${lyrics.length} 字" else "${lyrics.length} chars",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant,
                                                )
                                            }
                                            val nav = cp.player.app.ui.navigation.LocalAppNavigator.current
                                            androidx.compose.material3.TextButton(
                                                onClick = {
                                                    onDismiss()
                                                    nav.pushRoot(cp.player.app.presentation.navigation.AppRoute.LyricSyncStudio)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp),
                                            ) {
                                                CpText(
                                                    text = s.player.lyricSync,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.primary,
                                                )
                                            }
                                        }
                                        OutlinedTextField(
                                            value = lyrics,
                                            onValueChange = { lyrics = it },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            placeholder = {
                                                CpText(
                                                    if (isZh) "可粘贴歌词或点击上方「拉取网络歌词」"
                                                    else "Paste lyrics or tap Fetch lyrics above",
                                                )
                                            },
                                            maxLines = 12,
                                        )
                                        if (isWritableLocalFile) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    CpText(
                                                        text = if (isZh) "同步写入同名 .lrc 边车文件" else "Write sidecar .lrc file",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.onSurface,
                                                    )
                                                    CpText(
                                                        text = if (isZh) "保存在音频同目录，播放器与外部工具均可读取"
                                                        else "Saved beside the audio file",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.onSurfaceVariant,
                                                    )
                                                }
                                                Switch(
                                                    checked = writeSidecarLyrics,
                                                    onCheckedChange = { writeSidecarLyrics = it },
                                                )
                                            }
                                        }
                                    }
                                }

                                // 保存 / 重置按钮行
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (existingOverride != null && !existingOverride.isEmpty()) {
                                        OutlinedButton(
                                            onClick = { resetToOriginal() },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            CpText(if (isZh) "恢复原始" else "Reset", maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = { saveChanges() },
                                        modifier = Modifier.weight(1.4f),
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        CpText(if (isZh) "保存并应用" else "Save", maxLines = 1)
                                    }
                                }
                            }
                        }

                        1 -> {
                            // ── Tab 1: 搜索网络 & 一键替换 ──
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    label = { CpText(if (isZh) "搜索歌曲 / 歌手 / 专辑" else "Search song / artist / album") },
                                    trailingIcon = {
                                        IconButton(onClick = { performSearch() }) {
                                            Icon(Icons.Rounded.Search, contentDescription = null)
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    FilterChip(
                                        selected = autoFetchLyricsOnReplace,
                                        onClick = { autoFetchLyricsOnReplace = !autoFetchLyricsOnReplace },
                                        label = {
                                            CpText(
                                                if (isZh) "一键替换时自动拉词" else "Auto-fetch lyrics",
                                                maxLines = 1,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            val encoded = encodeSearchQuery(searchQuery.ifBlank { "$title $artist" })
                                            openUrl("https://www.bing.com/search?q=$encoded")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        CpText(if (isZh) "网页搜索" else "Web", maxLines = 1)
                                    }
                                }

                                if (searching) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CpLoadingIndicator(Modifier.size(34.dp))
                                    }
                                } else if (!searchError.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = cpSheetInnerSurface(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        CpText(
                                            text = searchError.orEmpty(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.padding(16.dp),
                                        )
                                    }
                                } else {
                                    val baseDurationMs = track.durationMs.takeIf { it > 0L } ?: localItem?.durationMs ?: 0L
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        searchResults.forEach { candidate ->
                                            val expanded = expandedResultId == candidate.id
                                            SearchMatchCard(
                                                candidate = candidate,
                                                currentDurationMs = baseDurationMs,
                                                isZh = isZh,
                                                expanded = expanded,
                                                onToggleExpand = {
                                                    expandedResultId = if (expanded) null else candidate.id
                                                },
                                                onReplaceAll = { applyMatch(candidate) },
                                                onUseCoverOnly = {
                                                    if (!candidate.coverUrl.isNullOrBlank()) {
                                                        coverUrl = candidate.coverUrl.orEmpty()
                                                        activeTab = 0
                                                        UiEvents.notify(
                                                            if (isZh) "已替换封面地址，点击保存生效"
                                                            else "Replaced cover URL. Tap Save to apply.",
                                                        )
                                                    }
                                                },
                                                onApplySelected = { t, a, al, c, l, f ->
                                                    applyMatch(
                                                        match = candidate,
                                                        applyTitle = t,
                                                        applyArtist = a,
                                                        applyAlbum = al,
                                                        applyCover = c,
                                                        applyLinkId = l,
                                                        fetchLyricsAfter = f,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            // ── Tab 2: 高级功能 & Lyrico 外部编辑 ──
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                // Lyrico 外部编辑卡片
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = cpSheetInnerSurface(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.OpenInNew,
                                                contentDescription = null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            CpText(
                                                text = if (isZh) "Lyrico 外部编辑" else "Lyrico External Edit",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.onSurface,
                                            )
                                            if (lyricoInstalled) {
                                                EditorBadge(
                                                    text = if (lyricoPkg?.endsWith(".debug") == true) "Debug" else {
                                                        if (isZh) "已安装" else "Installed"
                                                    },
                                                    container = colors.primaryContainer,
                                                    ink = colors.onPrimaryContainer,
                                                )
                                            }
                                        }
                                        CpText(
                                            text = when {
                                                !isAndroidPlatform() -> {
                                                    if (isZh) "Lyrico 外部编辑为 Android 应用能力；桌面端可使用内置编辑、搜索一键替换与 .lrc 边车歌词。"
                                                    else "Lyrico external edit is Android-only. Use the built-in editor and sidecar .lrc on desktop."
                                                }
                                                localPath.isNullOrBlank() -> {
                                                    if (isZh) "仅本地或已下载的音频文件支持调用 Lyrico 直接改写文件标签、封面与内嵌歌词。纯在线曲目请先下载或使用内置编辑。"
                                                    else "Only local or downloaded files can be edited in Lyrico. Download first or use the built-in editor."
                                                }
                                                lyricoInstalled -> {
                                                    if (isZh) "直接调起 Lyrico 编辑该音频文件的真实标签、内嵌歌词与封面；保存返回后将自动刷新曲库与播放页。"
                                                    else "Open this audio file in Lyrico to edit embedded tags, lyrics, and cover. Auto-refreshes when saved."
                                                }
                                                else -> {
                                                    if (isZh) "未检测到 Lyrico（com.lonx.lyrico）。安装后可一键将本地或已下载歌曲交给 Lyrico 编辑并自动回刷。"
                                                    else "Lyrico (com.lonx.lyrico) is not installed. Install it to edit audio tags externally."
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (isAndroidPlatform() && !localPath.isNullOrBlank() && lyricoInstalled) {
                                                Button(onClick = { openInLyrico() }) {
                                                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    CpText(if (isZh) "使用 Lyrico 编辑" else "Edit in Lyrico", maxLines = 1)
                                                }
                                            } else if (isAndroidPlatform() && !lyricoInstalled) {
                                                Button(onClick = { openUrl(LYRICO_RELEASE_URL) }) {
                                                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    CpText(if (isZh) "下载 Lyrico" else "Get Lyrico", maxLines = 1)
                                                }
                                            }
                                            OutlinedButton(onClick = { openUrl(LYRICO_EXTERNAL_EDIT_GUIDE_URL) }) {
                                                CpText(if (isZh) "接入说明" else "Guide", maxLines = 1)
                                            }
                                        }
                                    }
                                }

                                // 快捷整理工具
                                data class ToolAction(
                                    val title: String,
                                    val subtitle: String,
                                    val icon: ImageVector,
                                    val onClick: () -> Unit,
                                )

                                val tools = buildList {
                                    if (!localPath.isNullOrBlank()) {
                                        add(
                                            ToolAction(
                                                title = if (isZh) "从文件名解析「歌手 - 歌名」" else "Parse \"Artist - Title\" from filename",
                                                subtitle = localPath.substringAfterLast('/').substringAfterLast('\\'),
                                                icon = Icons.Rounded.AutoFixHigh,
                                                onClick = {
                                                    val parsed = parseArtistAndTitleFromPath(localPath)
                                                    if (parsed != null) {
                                                        artist = parsed.first
                                                        title = parsed.second
                                                        activeTab = 0
                                                        UiEvents.notify(
                                                            if (isZh) "已解析：${parsed.first} - ${parsed.second}"
                                                            else "Parsed: ${parsed.first} - ${parsed.second}",
                                                        )
                                                    } else {
                                                        UiEvents.notify(
                                                            if (isZh) "文件名不含「 - 」分隔符，无法自动拆分"
                                                            else "Filename does not contain \" - \" separator",
                                                        )
                                                    }
                                                },
                                            ),
                                        )
                                    }
                                    add(
                                        ToolAction(
                                            title = if (isZh) "互换歌名与歌手" else "Swap title and artist",
                                            subtitle = if (isZh) "快速修复标签写反的歌曲" else "Fix swapped title/artist tags",
                                            icon = Icons.Rounded.SwapHoriz,
                                            onClick = {
                                                val prev = title
                                                title = artist
                                                artist = prev
                                                activeTab = 0
                                                UiEvents.notify(if (isZh) "已互换歌名与歌手，请保存生效" else "Swapped title and artist")
                                            },
                                        ),
                                    )
                                    add(
                                        ToolAction(
                                            title = if (isZh) "清理标题杂讯后缀" else "Clean title noise",
                                            subtitle = if (isZh) "移除 [FLAC]、(Live)、- Single 等常见后缀" else "Strip common bracket/tag suffixes",
                                            icon = Icons.Rounded.CleaningServices,
                                            onClick = {
                                                val cleaned = cleanTrackTitle(title)
                                                if (cleaned != title) {
                                                    title = cleaned
                                                    activeTab = 0
                                                    UiEvents.notify(if (isZh) "已清理为：$cleaned" else "Cleaned: $cleaned")
                                                } else {
                                                    UiEvents.notify(if (isZh) "标题无需清理" else "Title already clean")
                                                }
                                            },
                                        ),
                                    )
                                    add(
                                        ToolAction(
                                            title = if (isZh) "浏览器搜索歌曲与歌词" else "Search web for song & lyrics",
                                            subtitle = if (isZh) "使用系统浏览器检索专辑、发行年份与歌词" else "Search metadata & lyrics in browser",
                                            icon = Icons.Rounded.Language,
                                            onClick = {
                                                val q = listOf(title, artist, if (isZh) "歌词 专辑" else "lyrics album")
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" ")
                                                openUrl("https://www.bing.com/search?q=${encodeSearchQuery(q)}")
                                            },
                                        ),
                                    )
                                    add(
                                        ToolAction(
                                            title = if (isZh) "复制当前歌曲元数据" else "Copy metadata text",
                                            subtitle = if (isZh) "复制标题、歌手、专辑、ID 与本地路径" else "Copy title, artist, album, ID & path",
                                            icon = Icons.Rounded.ContentCopy,
                                            onClick = {
                                                val summary = buildString {
                                                    appendLine(title)
                                                    if (artist.isNotBlank()) appendLine(artist)
                                                    if (album.isNotBlank()) appendLine(album)
                                                    if (originalMediaId.isNotBlank()) appendLine("ID: $originalMediaId")
                                                    if (!localPath.isNullOrBlank()) appendLine("Path: $localPath")
                                                }.trim()
                                                shareText(summary)
                                            },
                                        ),
                                    )
                                    if (!localPath.isNullOrBlank()) {
                                        add(
                                            ToolAction(
                                                title = s.contextMenu.openInFileManager,
                                                subtitle = localPath,
                                                icon = Icons.Rounded.FolderOpen,
                                                onClick = { revealInFileManager(localPath, s.downloads) },
                                            ),
                                        )
                                    }
                                    if (existingOverride != null && !existingOverride.isEmpty()) {
                                        add(
                                            ToolAction(
                                                title = if (isZh) "恢复原始歌曲信息" else "Restore original metadata",
                                                subtitle = if (isZh) "清除本地编辑覆盖并重读磁盘标签" else "Clear override and reload tags",
                                                icon = Icons.Rounded.Restore,
                                                onClick = { resetToOriginal() },
                                            ),
                                        )
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                                    tools.forEachIndexed { idx, tool ->
                                        LegacyListItem(
                                            index = idx,
                                            total = tools.size,
                                            onClick = tool.onClick,
                                            containerColor = cpSheetInnerSurface(),
                                            leadingContent = {
                                                Icon(
                                                    tool.icon,
                                                    contentDescription = null,
                                                    tint = colors.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            },
                                            headlineContent = {
                                                CpText(
                                                    text = tool.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                )
                                            },
                                            supportingContent = {
                                                CpText(
                                                    text = tool.subtitle,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 2,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── 底部固定三胶囊切换坞：编辑 | 搜索 | 高级 ──
            SheetBottomPillSwitcher(
                selectedIndex = activeTab,
                tabs = listOf(
                    (if (isZh) "编辑" else "Edit") to Icons.Rounded.Edit,
                    (if (isZh) "搜索" else "Search") to Icons.Rounded.FindReplace,
                    (if (isZh) "高级" else "More") to Icons.Rounded.Tune,
                ),
                onSelect = { activeTab = it },
            )
        }
    }

    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onDismiss, width = 460.dp) {
            Spacer(Modifier.height(8.dp))
            sheetBody(true)
            Spacer(Modifier.height(14.dp))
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchMatchCard(
    candidate: TrackSummary,
    currentDurationMs: Long,
    isZh: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onReplaceAll: () -> Unit,
    onUseCoverOnly: () -> Unit,
    onApplySelected: (
        applyTitle: Boolean,
        applyArtist: Boolean,
        applyAlbum: Boolean,
        applyCover: Boolean,
        applyLinkId: Boolean,
        fetchLyricsAfter: Boolean,
    ) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var pickTitle by remember(candidate.id) { mutableStateOf(true) }
    var pickArtist by remember(candidate.id) { mutableStateOf(true) }
    var pickAlbum by remember(candidate.id) { mutableStateOf(true) }
    var pickCover by remember(candidate.id) { mutableStateOf(true) }
    var pickLinkId by remember(candidate.id) { mutableStateOf(true) }
    var pickLyrics by remember(candidate.id) { mutableStateOf(true) }

    val diffSec = if (currentDurationMs > 0L && candidate.durationMs > 0L) {
        (candidate.durationMs - currentDurationMs) / 1000L
    } else null

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cpSheetInnerSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceContainerHighest),
                ) {
                    CpArtworkImage(
                        request = rememberCoverImageRequest(candidate.coverUrl, targetPx = 144, placeholderBucketPx = 96),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholderCorner = 10.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        text = candidate.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                    CpText(
                        text = buildString {
                            append(candidate.artist)
                            candidate.album?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (candidate.durationMs > 0L) {
                            CpText(
                                text = formatTimeMs(candidate.durationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (diffSec != null) {
                            val absSec = abs(diffSec)
                            val close = absSec <= 3L
                            EditorBadge(
                                text = when {
                                    absSec == 0L -> if (isZh) "时长一致" else "Exact"
                                    diffSec > 0 -> "+${diffSec}s"
                                    else -> "${diffSec}s"
                                },
                                container = if (close) colors.primaryContainer else colors.surfaceContainerHighest,
                                ink = if (close) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onReplaceAll,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.FindReplace, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    CpText(if (isZh) "一键替换" else "Replace all", maxLines = 1)
                }
                if (!candidate.coverUrl.isNullOrBlank()) {
                    FilledTonalButton(
                        onClick = onUseCoverOnly,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        CpText(if (isZh) "仅封面" else "Cover", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onToggleExpand,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    CpText(
                        if (expanded) (if (isZh) "收起" else "Hide") else (if (isZh) "自选字段" else "Pick fields"),
                        maxLines = 1,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        FieldCheck(if (isZh) "歌名" else "Title", pickTitle) { pickTitle = it }
                        FieldCheck(if (isZh) "歌手" else "Artist", pickArtist) { pickArtist = it }
                        FieldCheck(if (isZh) "专辑" else "Album", pickAlbum) { pickAlbum = it }
                        FieldCheck(if (isZh) "封面" else "Cover", pickCover) { pickCover = it }
                        FieldCheck(if (isZh) "关联ID" else "ID", pickLinkId) { pickLinkId = it }
                        FieldCheck(if (isZh) "拉歌词" else "Lyrics", pickLyrics) { pickLyrics = it }
                    }
                    FilledTonalButton(
                        onClick = {
                            onApplySelected(pickTitle, pickArtist, pickAlbum, pickCover, pickLinkId, pickLyrics)
                        },
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(if (isZh) "应用所选字段" else "Apply selected", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun FieldCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        CpText(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun EditorTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardType: KeyboardType = KeyboardType.Text,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        label = { CpText(label, maxLines = 1) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        trailingIcon = trailingIcon,
    )
}

@Composable
private fun EditorBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    ink: androidx.compose.ui.graphics.Color,
) {
    Surface(shape = CircleShape, color = container) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

private fun parseArtistAndTitleFromPath(path: String): Pair<String, String>? {
    val fileName = path.substringAfterLast('/').substringAfterLast('\\')
    val base = fileName.substringBeforeLast('.').trim()
    val idx = base.indexOf(" - ")
    if (idx <= 0 || idx + 3 >= base.length) return null
    val artist = base.substring(0, idx).trim()
    val title = base.substring(idx + 3).trim()
    if (artist.isBlank() || title.isBlank()) return null
    return artist to title
}

private val TITLE_NOISE_REGEX = Regex(
    """\s*([\[【(（](?:flac|mp3|wav|aac|ogg|opus|hi-?res|lossless|sq|hq|320k|live|single|remaster(?:ed)?|伴奏|无损)[\]】)）]|\s-\s(?:single|ep|live|remaster(?:ed)?))+$""",
    RegexOption.IGNORE_CASE,
)

private fun cleanTrackTitle(raw: String): String =
    raw.trim().replace(TITLE_NOISE_REGEX, "").trim().ifBlank { raw.trim() }

private fun encodeSearchQuery(raw: String): String = buildString {
    for (ch in raw.trim()) {
        when {
            ch.isLetterOrDigit() && ch.code < 128 -> append(ch)
            ch == ' ' -> append('+')
            ch == '-' || ch == '_' || ch == '.' || ch == '~' -> append(ch)
            else -> {
                for (b in ch.toString().encodeToByteArray()) {
                    append('%')
                    val v = b.toInt() and 0xFF
                    append("0123456789ABCDEF"[v ushr 4])
                    append("0123456789ABCDEF"[v and 0x0F])
                }
            }
        }
    }
}
