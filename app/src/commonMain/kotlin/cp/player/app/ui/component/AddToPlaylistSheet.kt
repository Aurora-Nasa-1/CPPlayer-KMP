package cp.player.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.AppModel
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.music.PlaylistSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「添加到歌单」底部弹层。
 *
 * 展示当前账号创建的歌单列表（封面行样式），点击即把 [trackIds] 加入对应歌单；
 * 顶部支持输入名称一键新建歌单并加入。结果通过 [UiEvents] 全局提示反馈。
 */
@Composable
fun AddToPlaylistSheet(
    trackIds: List<String>,
    onDismiss: () -> Unit,
    /** 覆盖标题（队列「另存为歌单」用它区分「添加到歌单」）。 */
    title: String? = null,
) {
    val s = cpStrings()
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistSummary>?>(null) }
    var newName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val playlistGen by AppModel.playlistGeneration.collectAsState()
    LaunchedEffect(playlistGen) {
        playlists = withContext(cp.player.core.util.PlatformDispatchers.IO) {
            runCatching { fetchOwnedPlaylists() }.getOrDefault(emptyList())
        }
    }

    fun extractRawId(fullId: String): String? {
        val trimmed = fullId.trim()
        if (trimmed.isBlank()) return null
        // 裸曲目 id（搜索 / 推荐 / 专辑等路径可能直接给裸 id）
        if (!trimmed.contains("://")) {
            return trimmed
        }
        // 带 scheme 的媒体 id：排除本地媒体（local://audio/...），仅保留音源侧歌曲 id
        return cp.player.core.music.CPMediaId.parseOrNull(trimmed)
            ?.takeIf { it.providerId != "local" }
            ?.resourceId
            ?.takeIf { it.isNotBlank() }
    }

    fun addTo(playlistId: String) {
        if (busy) return
        val ids = trackIds.mapNotNull(::extractRawId).distinct()
        if (ids.isEmpty()) {
            UiEvents.notify(s.playlistSheet.addToPlaylistFailed)
            return
        }
        busy = true
        scope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            val chunks = ids.chunked(100)
            var allOk = true
            for (chunk in chunks) {
                val ok = runCatching {
                    AppModel.musicRepository.addTracksToPlaylist(playlistId, chunk)
                }.getOrDefault(false)
                if (!ok) {
                    allOk = false
                    break
                }
            }
            withContext(Dispatchers.Main) {
                busy = false
                if (allOk) {
                    UiEvents.notify(s.playlistSheet.addedTracks(ids.size))
                    onDismiss()
                } else {
                    UiEvents.notify(s.playlistSheet.addToPlaylistFailed)
                }
            }
        }
    }

    fun createAndAdd() {
        val name = newName.trim()
        if (name.isEmpty() || busy) return
        val ids = trackIds.mapNotNull(::extractRawId).distinct()
        if (ids.isEmpty()) {
            UiEvents.notify(s.playlistSheet.addToPlaylistFailed)
            return
        }
        busy = true
        scope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            val newId = (runCatching {
                AppModel.musicRepository.createPlaylistResource(name)
            }.getOrNull() as? BackendResult.Success)?.data
            withContext(Dispatchers.Main) {
                busy = false
                if (newId != null) {
                    addTo(newId)
                } else {
                    UiEvents.notify(s.playlistSheet.createPlaylistFailed)
                }
            }
        }
    }

    LegacyModalBottomSheet(onDismissRequest = onDismiss, bottomPadding = 16.dp) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.padding(12.dp).size(24.dp))
                }
                CpText(
                    title ?: s.playlistSheet.addToPlaylistTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        placeholder = { CpText(s.playlistSheet.newPlaylistNamePlaceholder, maxLines = 1) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    FilledTonalButton(onClick = { createAndAdd() }, enabled = newName.isNotBlank() && !busy) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            CpText(s.playlistSheet.createShort)
                        }
                    }
                }
            }

            when {
                playlists == null -> Row(
                    Modifier.fillMaxWidth().height(96.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) { CpLoadingIndicator(Modifier.size(40.dp)) }
                playlists!!.isEmpty() -> CpText(
                    s.playlistSheet.noPlaylistsHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyScrollColumn(
                    Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    val targetPlaylists = playlists!!
                    val playlistKeys = uniqueLazyKeys(targetPlaylists) { it.resourceId }
                    items(targetPlaylists.size, key = { playlistKeys[it] }) { index ->
                        val playlist = targetPlaylists[index]
                        PlaylistPickerRow(
                            playlist = playlist,
                            onClick = { addTo(playlist.resourceId) },
                            enabled = !busy,
                            trailingIcon = Icons.Filled.Add,
                        )
                    }
                }
            }
        }
    }
}

/** 单歌曲便捷重载，保持既有调用点兼容。 */
@Composable
fun AddToPlaylistSheet(
    trackId: String,
    onDismiss: () -> Unit,
) {
    AddToPlaylistSheet(trackIds = listOf(trackId), onDismiss = onDismiss)
}
