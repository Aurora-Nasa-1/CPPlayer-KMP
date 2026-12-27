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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.AppModel
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.BackendResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 弹层内的歌单行，复用封面和曲目数的展示。
 *
 * 56dp 封面（12dp 圆角）+ 歌单名 + "创建者 · N 首" 副标题，整行可点击。
 */
@Composable
fun PlaylistPickerRow(
    playlist: PlaylistSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: ImageVector? = null,
) {
    val s = cpStrings()
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = cpSheetInnerSurface(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(56.dp).clip(MaterialTheme.shapes.medium)
                    .background(cpCardSurface()),
                contentAlignment = Alignment.Center,
            ) {
                if (!playlist.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(playlist.coverUrl, targetSizeDp = 56.dp),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    CpCoverPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        corner = 12.dp,
                        animated = false,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    playlist.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    if (!playlist.creatorName.isNullOrBlank()) append(playlist.creatorName)
                    if (playlist.trackCount > 0) {
                        if (isNotEmpty()) append(" · ")
                        append(s.playlistSheet.trackCount(playlist.trackCount))
                    }
                }
                CpText(
                    subtitle.ifEmpty { s.playlistSheet.playlistFallbackTitle },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailingIcon != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Icon(trailingIcon, null, Modifier.padding(8.dp).size(18.dp))
                }
            }
        }
    }
}

/** 拉取当前用户"自己创建"的歌单（对应旧项目 `!subscribed` 过滤）。 */
internal suspend fun fetchOwnedPlaylists(): List<PlaylistSummary> {
    val result = runCatching { AppModel.musicRepository.getCurrentUserPlaylists() }.getOrNull()
    if (result is BackendResult.Error) {
        withContext(Dispatchers.Main) { UiEvents.notify(result.message) }
    }
    val all = (result as? BackendResult.Success)?.data.orEmpty()
    var nickname = AppModel.userProfileFlow.value?.nickname
    if (nickname.isNullOrBlank()) {
        nickname = runCatching { AppModel.refreshUserProfileAwait()?.nickname }.getOrNull()
    }
    return if (!nickname.isNullOrBlank()) {
        val filtered = all.filter { it.creatorName == nickname }
        filtered.ifEmpty { all }
    } else {
        all
    }
}

/**
 * 歌单选择器弹层（移植旧项目 `AddToPlaylistBottomSheet`）。
 *
 * 展示当前账号创建的歌单列表供点选；[excludePlaylistId] 用于排除当前歌单
 * （"从歌单导入"场景），[title] 自定义标题（"添加到歌单" / "从歌单导入"）。
 */
@Composable
fun PlaylistPickerSheet(
    title: String,
    onDismiss: () -> Unit,
    onSelected: (PlaylistSummary) -> Unit,
    excludePlaylistId: String? = null,
) {
    val s = cpStrings()
    var playlists by remember { mutableStateOf<List<PlaylistSummary>?>(null) }

    val playlistGen by AppModel.playlistGeneration.collectAsState()
    LaunchedEffect(playlistGen) {
        playlists = withContext(cp.player.core.util.PlatformDispatchers.IO) {
            runCatching { fetchOwnedPlaylists() }.getOrDefault(emptyList())
        }
    }

    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
            CpText(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
            when {
                playlists == null -> Box(
                    Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center,
                ) { CpLoadingIndicator(Modifier.size(40.dp)) }
                playlists!!.isEmpty() -> Box(
                    Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CpText(
                        s.playlistSheet.noPlaylists,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyScrollColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                ) {
                    val filteredPlaylists = playlists!!.filter { it.resourceId != excludePlaylistId }
                    val playlistKeys = uniqueLazyKeys(filteredPlaylists) { it.resourceId }
                    itemsIndexed(
                        filteredPlaylists,
                        key = { index, _ -> playlistKeys[index] },
                    ) { _, playlist ->
                        PlaylistPickerRow(
                            playlist = playlist,
                            onClick = { onSelected(playlist) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * "添加歌曲"来源选项弹层（移植旧项目歌单详情页的添加来源选择）。
 *
 * 两个大按钮：从歌单导入（primaryContainer）/ 从播放队列添加（secondaryContainer）。
 */
@Composable
fun AddSongsOptionsSheet(
    onDismiss: () -> Unit,
    onImportFromPlaylist: () -> Unit,
    onAddFromQueue: () -> Unit,
) {
    val s = cpStrings()
    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CpText(
                text = s.playlistSheet.addTracksTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            // 从其他歌单导入
            Surface(
                onClick = onImportFromPlaylist,
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.PlaylistAdd, null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    CpText(
                        s.playlistSheet.importFrom,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            // 从当前播放队列添加
            Surface(
                onClick = onAddFromQueue,
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.QueueMusic, null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    CpText(
                        s.playlistSheet.addFromQueue,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * 来源歌曲多选弹层（移植旧项目 `SourceSongsSelectionBottomSheet`）。
 *
 * 标题"选择歌曲 · 来自 {sourceName}"，支持全选/取消全选；
 * 歌曲由 [initialSongs] 直接提供（如播放队列）或通过 [fetchSongs] 异步拉取（如歌单）。
 * 选中后底部出现"添加 N 首歌曲"按钮，回调 [onAddSelected] 返回所选曲目。
 */
@Composable
fun SourceSongsSelectionSheet(
    sourceName: String,
    onDismiss: () -> Unit,
    onAddSelected: (List<TrackSummary>) -> Unit,
    initialSongs: List<TrackSummary>? = null,
    fetchSongs: (suspend () -> List<TrackSummary>)? = null,
) {
    val s = cpStrings()
    var songs by remember { mutableStateOf<List<TrackSummary>?>(initialSongs) }
    var isLoading by remember { mutableStateOf(initialSongs == null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        if (initialSongs == null && fetchSongs != null) {
            isLoading = true
            try {
                songs = fetchSongs()
            } catch (_: Exception) {
                songs = emptyList()
            } finally {
                isLoading = false
            }
        }
    }

    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    CpText(
                        s.playlistSheet.selectTracks,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CpText(
                        s.playlistSheet.fromSource(sourceName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (songs?.isNotEmpty() == true) {
                    val allSelected = selectedIds.size == songs!!.size
                    TextButton(onClick = {
                        selectedIds = if (allSelected) emptySet()
                        else songs!!.mapTo(LinkedHashSet()) { it.id }
                    }) {
                        CpText(if (allSelected) s.playlistSheet.deselectAll else s.playlistSheet.selectAll)
                    }
                }
            }

            when {
                isLoading -> Box(
                    Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) { CpLoadingIndicator(Modifier.size(40.dp)) }
                songs.isNullOrEmpty() -> Box(
                    Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CpText(
                        s.playlistSheet.noTracksFound,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyScrollColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                ) {
                    val songList = songs!!
                    val songKeys = uniqueLazyKeys(songList) { it.id }
                    itemsIndexed(songList, key = { index, _ -> songKeys[index] }) { index, track ->
                        val isSelected = track.id in selectedIds
                        SongItem(
                            track = track,
                            index = index,
                            total = songs!!.size,
                            selectionMode = true,
                            isSelected = isSelected,
                            onClick = {
                                selectedIds = if (isSelected) selectedIds - track.id
                                else selectedIds + track.id
                            },
                        )
                    }
                }
            }

            if (selectedIds.isNotEmpty()) {
                Surface(
                    onClick = {
                        val picked = songs.orEmpty().filter { it.id in selectedIds }
                        onAddSelected(picked)
                    },
                    shape = MaterialTheme.shapes.largeIncreased,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).height(52.dp),
                ) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        CpText(
                            s.playlistSheet.addCount(selectedIds.size),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
