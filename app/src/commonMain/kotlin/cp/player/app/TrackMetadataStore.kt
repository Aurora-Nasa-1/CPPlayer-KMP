package cp.player.app

import cp.player.app.platform.LyricoEditResult
import cp.player.app.platform.setOnLyricoEditResult
import cp.player.app.platform.writeSidecarLyricsFile
import cp.player.app.repository.MusicRepository
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.api.amllPlatformFor
import cp.player.core.media.LocalMediaItem
import cp.player.core.media.LocalTrackMetadata
import cp.player.core.media.TrackMetadataOverride
import cp.player.core.music.CPMediaId
import cp.player.core.music.SearchResult
import cp.player.core.music.TrackSummary
import cp.player.core.util.SettingsStorage
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.defaultJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

/** 网络歌词拉取结果（保留原始 LRC/TTML/YRC 文本以便用户继续编辑或写入边车文件）。 */
data class OnlineLyricsFetchResult(
    val rawText: String,
    val sourceLabel: String,
    val format: String,
)

/**
 * 歌曲元数据编辑覆盖与「一键替换 / 搜索网络 / Lyrico 回刷」统一管理器。
 *
 * 同时兼容在线歌曲（持久化覆盖 + 即时刷新播放页/队列/详情）与本地歌曲
 * （同步更新本地媒体索引 + 可选写入同名 `.lrc` 边车歌词 + Lyrico 外部编辑回刷）。
 */
class TrackMetadataStore(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val repositoryProvider: () -> MusicRepository,
    private val scope: CoroutineScope,
) {
    private val _overrides = MutableStateFlow<Map<String, TrackMetadataOverride>>(emptyMap())
    val overridesFlow: StateFlow<Map<String, TrackMetadataOverride>> = _overrides.asStateFlow()

    @Volatile
    private var loaded = false

    @Volatile
    private var lyricoListenerAttached = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = runCatching { settingsProvider().getString(KEY_OVERRIDES) }.getOrNull()
            _overrides.value = if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    defaultJson.decodeFromString<Map<String, TrackMetadataOverride>>(raw)
                }.getOrDefault(emptyMap())
            }
            loaded = true
        }
    }

    private fun persist(next: Map<String, TrackMetadataOverride>) {
        _overrides.value = next
        runCatching {
            settingsProvider().putString(KEY_OVERRIDES, defaultJson.encodeToString(next))
        }
    }

    /** 将任意 mediaId 归一为覆盖表主键。 */
    fun canonicalKey(mediaId: String): String {
        if (mediaId.isBlank()) return mediaId
        return if (mediaId.startsWith("local://")) mediaId else CPMediaId.toCanonicalMediaId(mediaId)
    }

    /** 查询指定曲目的用户覆盖记录。 */
    fun overrideOf(mediaId: String): TrackMetadataOverride? {
        ensureLoaded()
        val map = _overrides.value
        if (map.isEmpty()) return null
        return map[mediaId] ?: map[canonicalKey(mediaId)]
    }

    /** 应用覆盖记录到 [TrackSummary]。 */
    fun applyTo(track: TrackSummary): TrackSummary {
        val ov = overrideOf(track.id) ?: return track
        return ov.applyTo(track)
    }

    /** 应用覆盖记录到 [LocalMediaItem]。 */
    fun applyTo(item: LocalMediaItem): LocalMediaItem {
        val prefix = if (item.mediaType == cp.player.core.media.MediaType.VIDEO) "local://video/" else "local://audio/"
        val ov = overrideOf(prefix + item.path) ?: overrideOf(item.path) ?: return item
        return ov.applyTo(item)
    }

    /**
     * 保存歌曲编辑信息并同步到：持久化覆盖表、本地曲库索引（若为本地文件）、
     * 同名 `.lrc` 边车文件（可选且本地可写时），以及当前播放控制器 / 队列。
     *
     * @return 是否成功写入了 `.lrc` 边车文件
     */
    fun save(
        override: TrackMetadataOverride,
        baseTrack: TrackSummary,
        localPath: String? = null,
        writeSidecarLyrics: Boolean = false,
    ): Boolean {
        ensureLoaded()
        val key = canonicalKey(override.mediaId.ifBlank { baseTrack.id })
        val normalized = override.copy(
            mediaId = key,
            title = override.title?.trim()?.takeIf { it.isNotEmpty() },
            artist = override.artist?.trim()?.takeIf { it.isNotEmpty() },
            album = override.album?.trim()?.takeIf { it.isNotEmpty() },
            albumArtist = override.albumArtist?.trim()?.takeIf { it.isNotEmpty() },
            genre = override.genre?.trim()?.takeIf { it.isNotEmpty() },
            coverUrl = override.coverUrl?.trim()?.takeIf { it.isNotEmpty() },
            lyrics = override.lyrics?.takeIf { it.isNotBlank() },
            originalMediaId = override.originalMediaId?.trim()?.takeIf { it.isNotEmpty() },
            note = override.note?.trim()?.takeIf { it.isNotEmpty() },
            updatedAtMs = currentTimeMillis(),
        )

        val next = _overrides.value.toMutableMap()
        if (normalized.isEmpty()) {
            next.remove(key)
        } else {
            next[key] = normalized
        }
        persist(next)

        // 若是本地文件，同步更新本地媒体索引，使列表/专辑/艺术家/搜索立即可见。
        if (!localPath.isNullOrBlank()) {
            val localMedia = runCatching { backendProvider().localMedia }.getOrNull()
            val existing = localMedia?.items()?.value?.firstOrNull { it.path == localPath }
            if (existing != null) {
                val baseMeta = existing.metadata ?: LocalTrackMetadata()
                val updatedItem = existing.copy(
                    title = normalized.title ?: existing.title,
                    artist = normalized.artist ?: existing.artist,
                    album = normalized.album ?: existing.album,
                    coverUri = normalized.coverUrl ?: existing.coverUri,
                    originalMediaId = normalized.originalMediaId ?: existing.originalMediaId,
                    metadata = baseMeta.copy(
                        albumArtist = normalized.albumArtist ?: baseMeta.albumArtist,
                        genre = normalized.genre ?: baseMeta.genre,
                        year = normalized.year ?: baseMeta.year,
                        trackNumber = normalized.trackNumber ?: baseMeta.trackNumber,
                        discNumber = normalized.discNumber ?: baseMeta.discNumber,
                        lyrics = normalized.lyrics ?: baseMeta.lyrics,
                    ),
                )
                localMedia.updateItem(localPath, updatedItem)
            }
        }

        val sidecarSaved = if (
            writeSidecarLyrics &&
            !localPath.isNullOrBlank() &&
            !normalized.lyrics.isNullOrBlank()
        ) {
            writeSidecarLyricsFile(localPath, normalized.lyrics!!)
        } else {
            false
        }

        val updatedSummary = normalized.applyTo(baseTrack)
        runCatching {
            backendProvider().playbackController.updateTrackMetadata(
                mediaId = baseTrack.id,
                updated = updatedSummary,
                overrideLyrics = normalized.lyrics,
            )
        }
        return sidecarSaved
    }

    /** 清除指定曲目的自定义覆盖，并在本地文件场景重新从磁盘/MediaStore 读取原始标签。 */
    suspend fun reset(
        mediaId: String,
        originalTrack: TrackSummary,
        localPath: String? = null,
    ) {
        ensureLoaded()
        val key = canonicalKey(mediaId)
        val next = _overrides.value.toMutableMap()
        next.remove(mediaId)
        next.remove(key)
        persist(next)

        var restored = originalTrack
        if (!localPath.isNullOrBlank()) {
            val fresh = runCatching { backendProvider().localMedia.refreshItem(localPath) }.getOrNull()
            if (fresh != null) {
                restored = originalTrack.copy(
                    name = fresh.title,
                    artist = fresh.artist.orEmpty(),
                    album = fresh.album,
                    coverUrl = fresh.coverUri,
                    durationMs = fresh.durationMs.takeIf { it > 0L } ?: originalTrack.durationMs,
                    originalMediaId = fresh.originalMediaId,
                )
            }
        }
        runCatching {
            backendProvider().playbackController.updateTrackMetadata(
                mediaId = mediaId,
                updated = restored,
                overrideLyrics = null,
            )
        }
    }

    /** 调用当前音源搜索在线曲目，供「搜索网络 / 一键替换」使用。 */
    suspend fun searchOnlineMatches(
        query: String,
        limit: Int = 20,
    ): Result<List<TrackSummary>> = withContext(PlatformDispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
        val result: BackendResult<SearchResult> = try {
            repositoryProvider().search(keyword = trimmed, type = 1, limit = limit, offset = 0)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }
        when (result) {
            is BackendResult.Success -> Result.success(result.data.songs)
            is BackendResult.Error -> Result.failure(RuntimeException(result.message))
            is BackendResult.Unsupported -> Result.failure(UnsupportedOperationException(result.message))
        }
    }

    /** 按优先级拉取原始可编辑歌词：指定在线音源 → AMLL TTML → LrcLib。 */
    suspend fun fetchOnlineLyrics(
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long,
        mediaId: String?,
    ): OnlineLyricsFetchResult? = withContext(PlatformDispatchers.IO) {
        val backend = runCatching { backendProvider() }.getOrNull() ?: return@withContext null
        val parsedId = mediaId?.takeIf { it.isNotBlank() && !CPMediaId.isLocal(it) }
            ?.let { CPMediaId.parseOrNull(it) }

        // 1. 若有在线媒体 ID，优先尝试音源自带歌词
        if (parsedId != null) {
            val res = runCatching { backend.unifiedSource.getLyrics(parsedId.toString()) }.getOrNull()
            val data = (res as? BackendResult.Success)?.data
            if (data != null) {
                val raw = when {
                    !data.ttml.isNullOrBlank() -> data.ttml!! to "TTML"
                    !data.yrc.isNullOrBlank() -> data.yrc!! to "YRC"
                    !data.lrc.isNullOrBlank() -> data.lrc!! to "LRC"
                    else -> null
                }
                if (raw != null) {
                    return@withContext OnlineLyricsFetchResult(
                        rawText = raw.first,
                        sourceLabel = "Provider",
                        format = raw.second,
                    )
                }
            }
        }

        // 2. AMLL 官方 TTML 逐字词库
        val allowAmllId = parsedId != null && amllPlatformFor(parsedId.providerId) != null
        val ttml = runCatching {
            backend.amllClient.fetchLyricsTtml(
                providerId = parsedId?.providerId?.takeIf { allowAmllId },
                songId = parsedId?.resourceId?.takeIf { allowAmllId },
                name = title.takeIf { it.isNotBlank() },
                artist = artist?.takeIf { it.isNotBlank() },
                album = album?.takeIf { it.isNotBlank() },
                durationMs = durationMs,
            )
        }.getOrNull()
        if (!ttml.isNullOrBlank()) {
            return@withContext OnlineLyricsFetchResult(
                rawText = ttml,
                sourceLabel = "AMLL",
                format = "TTML",
            )
        }

        // 3. LrcLib 兼容行级 LRC
        val lrc = runCatching {
            backend.lrclibClient.fetchSyncedLyrics(
                title = title,
                artist = artist?.takeIf { it.isNotBlank() },
                album = album?.takeIf { it.isNotBlank() },
                durationMs = durationMs,
            )
        }.getOrNull()
        if (!lrc.isNullOrBlank()) {
            return@withContext OnlineLyricsFetchResult(
                rawText = lrc,
                sourceLabel = "LrcLib",
                format = "LRC",
            )
        }
        null
    }

    /** 注册全局 Lyrico 外部编辑返回监听（保存成功时自动重读磁盘/MediaStore 并刷新播放态）。 */
    fun attachLyricoListener() {
        if (lyricoListenerAttached) return
        lyricoListenerAttached = true
        setOnLyricoEditResult { result: LyricoEditResult ->
            if (!result.success) return@setOnLyricoEditResult
            val target = result.targetPath?.takeIf { it.isNotBlank() }
                ?: result.returnedUri?.takeIf { it.isNotBlank() }
                ?: return@setOnLyricoEditResult
            scope.launch {
                handleLyricoSaved(target, result.returnedUri)
            }
        }
    }

    private suspend fun handleLyricoSaved(targetPath: String, returnedUri: String?) {
        val backend = runCatching { backendProvider() }.getOrNull() ?: return
        val refreshed = runCatching {
            backend.localMedia.refreshItem(targetPath)
                ?: returnedUri?.takeIf { it != targetPath }?.let { backend.localMedia.refreshItem(it) }
        }.getOrNull()

        // 外部编辑器已直接写回音频文件，清理旧的应用内覆盖记录，避免遮蔽最新标签。
        ensureLoaded()
        val keysToClear = listOfNotNull(
            targetPath,
            "local://audio/$targetPath",
            returnedUri,
            returnedUri?.let { "local://audio/$it" },
        ).toSet()
        val next = _overrides.value.filterKeys { it !in keysToClear }
        if (next.size != _overrides.value.size) {
            persist(next)
        }

        if (refreshed != null) {
            val mediaId = if (refreshed.mediaType == cp.player.core.media.MediaType.VIDEO) {
                "local://video/${refreshed.path}"
            } else {
                "local://audio/${refreshed.path}"
            }
            val currentTrack = runCatching { backend.playbackController.state.value.currentTrack }.getOrNull()
            val updatedSummary = TrackSummary(
                id = currentTrack?.id?.takeIf {
                    it == mediaId || it == refreshed.originalMediaId || it.endsWith(refreshed.path)
                } ?: mediaId,
                name = refreshed.title,
                artist = refreshed.artist.orEmpty(),
                album = refreshed.album,
                coverUrl = refreshed.coverUri,
                durationMs = refreshed.durationMs,
                originalMediaId = refreshed.originalMediaId,
            )
            runCatching {
                backend.playbackController.updateTrackMetadata(
                    mediaId = updatedSummary.id,
                    updated = updatedSummary,
                    overrideLyrics = null,
                )
            }
        }
        UiEvents.notify("Lyrico 已保存，歌曲标签与歌词已刷新")
    }

    private companion object {
        const val KEY_OVERRIDES = "track_metadata_overrides_v1"
    }
}
