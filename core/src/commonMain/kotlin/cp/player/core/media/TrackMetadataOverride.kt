package cp.player.core.media

import cp.player.core.music.TrackSummary
import kotlinx.serialization.Serializable

/**
 * 歌曲元数据用户覆盖记录（同时兼容在线曲目与本地文件）。
 *
 * 按规范化 `mediaId`（如 `netease://song/123` 或 `local://audio/<path>`）持久化。
 * 非空字段覆盖原始展示值；为 null 的字段保持原始值不变。
 */
@Serializable
data class TrackMetadataOverride(
    val mediaId: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val coverUrl: String? = null,
    val lyrics: String? = null,
    /** 绑定的原始在线媒体 ID（本地曲目「一键替换 / 搜索匹配」后用于精确取词与收藏）。 */
    val originalMediaId: String? = null,
    val note: String? = null,
    val updatedAtMs: Long = 0L,
) {
    /** 是否没有任何有效覆盖字段。 */
    fun isEmpty(): Boolean =
        title == null &&
            artist == null &&
            album == null &&
            albumArtist == null &&
            genre == null &&
            year == null &&
            trackNumber == null &&
            discNumber == null &&
            coverUrl == null &&
            lyrics == null &&
            originalMediaId == null &&
            note == null

    /** 将非空覆盖字段应用到 [TrackSummary]。 */
    fun applyTo(track: TrackSummary): TrackSummary = track.copy(
        name = title?.takeIf { it.isNotBlank() } ?: track.name,
        artist = artist?.takeIf { it.isNotBlank() } ?: track.artist,
        album = album?.takeIf { it.isNotBlank() } ?: track.album,
        coverUrl = coverUrl?.takeIf { it.isNotBlank() } ?: track.coverUrl,
        originalMediaId = originalMediaId?.takeIf { it.isNotBlank() } ?: track.originalMediaId,
    )

    /** 将非空覆盖字段应用到 [LocalMediaItem]。 */
    fun applyTo(item: LocalMediaItem): LocalMediaItem {
        val baseMeta = item.metadata ?: LocalTrackMetadata()
        val hasMetaChange = albumArtist != null ||
            genre != null ||
            year != null ||
            trackNumber != null ||
            discNumber != null ||
            lyrics != null
        val updatedMeta = if (hasMetaChange) {
            baseMeta.copy(
                albumArtist = albumArtist ?: baseMeta.albumArtist,
                genre = genre ?: baseMeta.genre,
                year = year ?: baseMeta.year,
                trackNumber = trackNumber ?: baseMeta.trackNumber,
                discNumber = discNumber ?: baseMeta.discNumber,
                lyrics = lyrics ?: baseMeta.lyrics,
            )
        } else {
            item.metadata
        }
        return item.copy(
            title = title?.takeIf { it.isNotBlank() } ?: item.title,
            artist = artist?.takeIf { it.isNotBlank() } ?: item.artist,
            album = album?.takeIf { it.isNotBlank() } ?: item.album,
            coverUri = coverUrl?.takeIf { it.isNotBlank() } ?: item.coverUri,
            originalMediaId = originalMediaId?.takeIf { it.isNotBlank() } ?: item.originalMediaId,
            metadata = updatedMeta,
        )
    }
}
