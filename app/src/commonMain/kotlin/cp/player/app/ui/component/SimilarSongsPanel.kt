@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.BackendResult
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 相似歌曲面板 —— 播放页共享组件，桌面播放页（`DesktopPlayerScreen` 的「相似」页签）
 * 与窄屏播放页（`PlayerScreen` 的第 4 个 pager 页）用同一份实现。
 *
 * ### 数据
 * 种子是**当前正在播放的这首歌**（不是首页那种「今日推荐第一首」）。队列里的曲目 id
 * 是完整 mediaId（如 `netease://song/123`），接口要裸数字 id，这里统一经
 * [CPMediaId.parse] 解析。走 `AppModel.musicRepository.getSimilarSongs`，缓存层已就绪；
 * 切歌（种子变化）自动重新拉取，同一种子不重复请求。
 *
 * 音源不支持时（`BackendResult.Unsupported`，如咪咕）给出「不支持」说明，
 * 不当作故障弹错误。
 *
 * ### 播放行为
 * 与旧版播放页一致：点任何一首 = **整个相似列表替换当前队列**，从被点的那首开始放。
 */
@Composable
fun SimilarSongsPanel(
    seedTrackId: String?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val seed = remember(seedTrackId) {
        runCatching { CPMediaId.parse(seedTrackId.orEmpty()).resourceId }
            .getOrDefault(seedTrackId.orEmpty())
    }

    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var unsupported by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<List<TrackSummary>>(emptyList()) }
    var fetchedFor by remember { mutableStateOf<String?>(null) }
    var activeSeed by remember { mutableStateOf(seed) }
    var refreshToken by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val visibleTracks = tracks.takeIf { fetchedFor == seed }.orEmpty()
    val visibleError = errorMessage.takeIf { fetchedFor == seed }
    val visibleUnsupported = unsupported && fetchedFor == seed
    val s = cpStrings()
    val toMediaId = { id: String -> AppModel.toMediaId(id) }

    LaunchedEffect(seed, refreshToken) {
        activeSeed = seed
        if (seed.isBlank()) return@LaunchedEffect
        val alreadyFetched = fetchedFor == seed &&
            (tracks.isNotEmpty() || errorMessage != null || unsupported)
        if (alreadyFetched) return@LaunchedEffect
        loading = true
        errorMessage = null
        unsupported = false
        val result = try {
            AppModel.musicRepository.getSimilarSongs(seed, onRefresh = { refreshed ->
                val updated = (refreshed as? BackendResult.Success)?.data
                if (updated != null) {
                    scope.launch {
                        if (activeSeed == seed) {
                            tracks = updated
                            fetchedFor = seed
                            errorMessage = null
                            unsupported = false
                        }
                    }
                }
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            BackendResult.Error(e.message ?: s.player.similarLoadFailed, cause = e)
        }
        when (result) {
            is BackendResult.Success -> {
                tracks = result.data
                unsupported = false
                errorMessage = null
            }
            is BackendResult.Unsupported -> {
                tracks = emptyList()
                unsupported = true
            }
            is BackendResult.Error -> {
                tracks = emptyList()
                errorMessage = result.message
            }
        }
        fetchedFor = seed
        loading = false
    }


    Column(modifier.fillMaxSize()) {
        // M3E 头部：大标题 + 副标题，右侧「播放全部」为带形变的主按钮。
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                CpText(
                    s.player.similarSongs,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                CpText(
                    if (visibleTracks.isNotEmpty()) {
                        s.player.similarCount(visibleTracks.size)
                    } else {
                        s.player.similarEmptyNote
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (visibleTracks.isNotEmpty()) {
                Button(
                    onClick = {
                        scope.launch {
                            AppModel.playback.playQueue(
                                visibleTracks.map { toMediaId(it.id) },
                                startIndex = 0,
                            )
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.ContentPadding,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    CpText(s.library.playAll, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            if (onBack != null) {
                FilledTonalIconButton(
                    onClick = onBack,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = s.common.back,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        when {
            // 拉取中且还没有旧数据：整页 loading。
            loading && visibleTracks.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CpLoadingIndicator(Modifier.size(40.dp))
                }
            }
            visibleUnsupported -> {
                PanelMessage(
                    title = s.player.similarUnsupported,
                    message = s.player.similarUnsupportedNote,
                )
            }
            visibleError != null && visibleTracks.isEmpty() -> {
                PanelMessage(
                    title = s.player.similarLoadFailed,
                    message = visibleError,
                ) {
                    FilledTonalButton(
                        onClick = { refreshToken++ },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        CpText(s.player.retry)
                    }
                }
            }
            visibleTracks.isEmpty() && (fetchedFor == seed || seed.isBlank()) -> {
                PanelMessage(
                    title = if (seed.isBlank()) s.player.similarNothingPlaying else s.player.similarNoMatch,
                    message = if (seed.isBlank()) {
                        s.player.similarNothingPlayingNote
                    } else {
                        s.player.similarNoMatchNote
                    },
                )
            }
            else -> {
                LazyScrollColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val trackKeys = uniqueLazyKeys(visibleTracks) { it.id }
                    itemsIndexed(visibleTracks, key = { index, _ -> trackKeys[index] }) { index, item ->
                        val playingSeed = item.id == seed
                        // 容器分组：首尾大圆角、中间小圆角，形成连贯的分组卡片。
                        val outer = 24.dp
                        val inner = 6.dp
                        val last = visibleTracks.lastIndex
                        val shape = RoundedCornerShape(
                            topStart = if (index == 0) outer else inner,
                            topEnd = if (index == 0) outer else inner,
                            bottomStart = if (index == last) outer else inner,
                            bottomEnd = if (index == last) outer else inner,
                        )
                        Surface(
                            onClick = {
                                CoverFlight.play(item.id, item.coverUrl)
                                AppModel.playTrackClicked(toMediaId(item.id)) {
                                    AppModel.playback.playQueue(
                                        visibleTracks.map { toMediaId(it.id) },
                                        startIndex = index,
                                    )
                                }
                            },
                            shape = shape,
                            color = if (playingSeed) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(SimilarArtworkSize)) {
                                    SimilarArtwork(item.coverUrl)
                                    if (playingSeed) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .clip(MaterialTheme.shapes.large)
                                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.GraphicEq,
                                                contentDescription = s.player.nowPlaying,
                                                tint = androidx.compose.ui.graphics.Color.White,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.width(16.dp))

                                Column(Modifier.weight(1f)) {
                                    CpText(
                                        item.name,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (playingSeed) FontWeight.Bold else FontWeight.Medium,
                                        color = if (playingSeed) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    CpText(
                                        item.artist,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                FilledTonalIconButton(
                                    onClick = {
                                        scope.launch {
                                            AppModel.playback.addNextToQueue(toMediaId(item.id))
                                        }
                                    },
                                    shapes = IconButtonDefaults.shapes(),
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = s.contextMenu.playNext,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val SimilarArtworkSize = 56.dp

@Composable
private fun SimilarArtwork(url: String?) {
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(url, targetSizeDp = SimilarArtworkSize),
            contentDescription = null,
            modifier = Modifier.size(SimilarArtworkSize).clip(MaterialTheme.shapes.large),
            contentScale = ContentScale.Crop,
        )
    } else {
        CpCoverPlaceholder(
            modifier = Modifier.size(SimilarArtworkSize),
            corner = 16.dp,
            animated = false,
        )
    }
}

/** 面板内的空态 / 错误态：形变图标容器 + 标题 + 说明 + 可选动作（如重试）。 */
@Composable
private fun PanelMessage(
    title: String,
    message: String?,
    content: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = MaterialShapes.Sunny.toShape(),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(80.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(36.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        CpText(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            CpText(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 3,
            )
        }
        content()
    }
}
