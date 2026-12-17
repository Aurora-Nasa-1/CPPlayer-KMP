package cp.player.core.insights

import cp.player.core.util.localDateTimeOf
import kotlin.math.roundToInt

/**
 * 年度听歌总结的纯函数领域模型与聚合引擎。
 *
 * 与 [Insights] 保持同一条架构纪律：**零 IO、零时钟读取、完全确定性**。
 */

const val ANNUAL_MIN_PLAYS = 10
const val ANNUAL_MIN_MS = 30 * 60_000L
const val ANNUAL_WINDOW_START_MONTH = 12
const val ANNUAL_WINDOW_START_DAY = 15
const val ANNUAL_WINDOW_END_MONTH = 1
const val ANNUAL_WINDOW_END_DAY = 15

/** 年度总结弹出/横幅提示时机策略。 */
enum class AnnualPromptMode(val storageKey: String) {
    /** 仅在年末/新年黄金窗口（12月15日–次年1月15日）展示首页横幅并温和提示一次。 */
    YEAR_END_WINDOW("year_end_window"),

    /** 全年任意时刻只要数据达标均在首页展示年度横幅。 */
    ALWAYS_BANNER("always_banner"),

    /** 仅允许用户手动从「听歌报告」进入，关闭一切主动横幅与弹窗提示。 */
    MANUAL_ONLY("manual_only");

    companion object {
        fun fromStorage(raw: String?): AnnualPromptMode =
            entries.firstOrNull { it.storageKey == raw } ?: YEAR_END_WINDOW
    }
}

/** 年度听歌人格标识（文案本地化放在 app 层的 `InsightStrings`）。 */
enum class ListeningPersonaId {
    MIDNIGHT_WANDERER,
    DAWN_CHORUS,
    LOOP_ROMANTIC,
    TRACK_EXPLORER,
    LOSSLESS_AUDIOPHILE,
    ALL_DAY_COMPANION,
}

data class PersonaRadar(
    /** 夜行深度（22:00–04:59 占比归一）。 */
    val nocturnal: Float,
    /** 探索广度（新歌发现与曲库多样性）。 */
    val exploration: Float,
    /** 专一执念（单曲循环与 Top3 歌手集中度）。 */
    val loyalty: Float,
    /** 沉浸完整度（完播率与日均时长）。 */
    val immersion: Float,
)

data class AnnualPersona(
    val id: ListeningPersonaId,
    val radar: PersonaRadar,
)

data class AnnualMoment(
    val mediaId: String,
    val name: String,
    val artist: String,
    val coverUrl: String?,
    val startedAt: Long,
    val dateKey: String,
    val hour: Int,
    val minute: Int,
)

data class AnnualTrackHighlight(
    val mediaId: String,
    val name: String,
    val artist: String,
    val album: String?,
    val coverUrl: String?,
    val playedMs: Long,
    val playCount: Int,
    val completedCount: Int,
    val maxConsecutivePlays: Int,
    val peakDayKey: String?,
    val peakDayCount: Int,
)

data class AnnualArtistHighlight(
    val name: String,
    val playedMs: Long,
    val playCount: Int,
    val uniqueTrackCount: Int,
    val sharePercent: Int,
    val coverUrl: String?,
    val topTrackName: String?,
)

data class AnnualAlbumHighlight(
    val key: String,
    val name: String,
    val artist: String,
    val coverUrl: String?,
    val playedMs: Long,
    val playCount: Int,
)

data class AnnualPeakDay(
    val dateKey: String,
    val playedMs: Long,
    val playCount: Int,
    val topTrackName: String?,
    val topTrackCoverUrl: String?,
    val topTrackCount: Int,
)

data class AnnualStreakWindow(
    val days: Int,
    val startDateKey: String?,
    val endDateKey: String?,
)

data class AnnualMonthPoint(
    val month: Int,
    val playedMs: Long,
    val playCount: Int,
    val topTrackName: String?,
    val topTrackCoverUrl: String?,
)

data class AnnualSourceShare(
    val sourceType: String,
    val playedMs: Long,
    val playCount: Int,
)

data class AnnualReportData(
    val year: Int,
    val hasEnoughData: Boolean = false,
    val totalMs: Long = 0L,
    val playCount: Int = 0,
    val uniqueTrackCount: Int = 0,
    val uniqueArtistCount: Int = 0,
    val uniqueAlbumCount: Int = 0,
    val newDiscoveryCount: Int = 0,
    val activeDays: Int = 0,
    val completedCount: Int = 0,
    val skippedCount: Int = 0,
    val losslessPlayCount: Int = 0,
    val losslessMs: Long = 0L,
    val firstPlay: AnnualMoment? = null,
    val latestPlay: AnnualMoment? = null,
    val latestNightPlay: AnnualMoment? = null,
    val topTracks: List<AnnualTrackHighlight> = emptyList(),
    val topArtists: List<AnnualArtistHighlight> = emptyList(),
    val topAlbums: List<AnnualAlbumHighlight> = emptyList(),
    val monthly: List<AnnualMonthPoint> = (1..12).map { AnnualMonthPoint(it, 0L, 0, null, null) },
    val hourBuckets: List<Long> = List(HOURS) { 0L },
    val weekdayBuckets: List<Long> = List(DAYS_PER_WEEK) { 0L },
    val peakHour: Int? = null,
    val peakMonth: Int? = null,
    val peakDay: AnnualPeakDay? = null,
    val longestStreak: AnnualStreakWindow = AnnualStreakWindow(0, null, null),
    val sourceShares: List<AnnualSourceShare> = emptyList(),
    val coverMosaic: List<String> = emptyList(),
    val persona: AnnualPersona = AnnualPersona(
        id = ListeningPersonaId.ALL_DAY_COMPANION,
        radar = PersonaRadar(0f, 0f, 0f, 0f),
    ),
)

object AnnualReportEngine {

    /** 判断指定本地日期是否处于年末/新年黄金窗口（12月15日 – 次年1月15日）。 */
    fun isInYearEndWindow(month: Int, day: Int): Boolean =
        (month == ANNUAL_WINDOW_START_MONTH && day >= ANNUAL_WINDOW_START_DAY) ||
            (month == ANNUAL_WINDOW_END_MONTH && day <= ANNUAL_WINDOW_END_DAY)

    /**
     * 当前时刻应该展示哪一年的年度总结：
     * - 1 月 1 日–1 月 15 日：回看刚过去的 `year - 1`；
     * - 其余月份（含 12 月）：归属 `year`。
     */
    fun targetReportYear(year: Int, month: Int, day: Int): Int =
        if (month == ANNUAL_WINDOW_END_MONTH && day <= ANNUAL_WINDOW_END_DAY) year - 1 else year

    /**
     * 纯函数判定当前是否应展示首页横幅与一次性弹窗提醒。
     * 返回 `Pair(showHomeBanner, shouldPopupModal)`。
     */
    fun evaluateTrigger(
        mode: AnnualPromptMode,
        nowMillis: Long,
        report: AnnualReportData,
        promptedYear: Int?,
        dismissedBannerYear: Int?,
    ): Pair<Boolean, Boolean> {
        if (!report.hasEnoughData) return false to false
        if (mode == AnnualPromptMode.MANUAL_ONLY) return false to false
        val parts = localDateTimeOf(nowMillis)
        val inWindow = isInYearEndWindow(parts.month, parts.day)
        val showBanner = when (mode) {
            AnnualPromptMode.YEAR_END_WINDOW -> inWindow && dismissedBannerYear != report.year
            AnnualPromptMode.ALWAYS_BANNER -> dismissedBannerYear != report.year
            AnnualPromptMode.MANUAL_ONLY -> false
        }
        val shouldPopup = inWindow && promptedYear != report.year
        return showBanner to shouldPopup
    }

    /**
     * 基于全量历史生成指定年份的完整年度报告。
     *
     * 传全量历史的意义：`newDiscoveryCount` 需要知道某首歌在目标年份**之前**是否就已经听过；
     * 同时还能从跨年历史记录里为缺封面的老条目补齐 `coverUrl`。
     */
    fun generate(
        allRecords: List<PlayRecord>,
        year: Int,
        topN: Int = 10,
    ): AnnualReportData {
        if (allRecords.isEmpty()) return AnnualReportData(year = year)

        val sortedAll = allRecords.sortedBy { it.startedAt }
        val knownBeforeYear = HashSet<String>()
        val fallbackCoverByMedia = HashMap<String, String>()
        val yearRecords = ArrayList<PlayRecord>()

        for (r in sortedAll) {
            if (!r.coverUrl.isNullOrBlank()) {
                fallbackCoverByMedia[r.mediaId] = r.coverUrl
            }
            val rYear = Insights.yearOf(r.startedAt)
            if (rYear < year) {
                knownBeforeYear.add(r.mediaId)
            } else if (rYear == year) {
                yearRecords.add(r)
            }
        }

        if (yearRecords.isEmpty()) return AnnualReportData(year = year)

        val firstSeenInYear = HashSet<String>()
        val uniqueArtists = HashSet<String>()
        val uniqueAlbums = HashSet<String>()
        val hourBuckets = LongArray(HOURS)
        val weekdayBuckets = LongArray(DAYS_PER_WEEK)

        var totalMs = 0L
        var completedCount = 0
        var skippedCount = 0
        var losslessPlayCount = 0
        var losslessMs = 0L

        val trackAccum = HashMap<String, TrackAccum>()
        val artistAccum = HashMap<String, ArtistAccum>()
        val albumAccum = HashMap<String, AlbumAccum>()
        val dayAccum = HashMap<String, DayAccum>()
        val monthAccum = Array(12) { MonthAccum(it + 1) }
        val sourceAccum = HashMap<String, SourceAccum>()

        var latestNightRecord: PlayRecord? = null
        var latestNightScore = -1

        var currentRunMediaId: String? = null
        var currentRunCount = 0

        for (r in yearRecords) {
            val dt = localDateTimeOf(r.startedAt)
            val dateKey = Insights.dateKey(dt.year, dt.month, dt.day)
            val cover = r.coverUrl?.takeIf { it.isNotBlank() } ?: fallbackCoverByMedia[r.mediaId]

            totalMs += r.playedMs
            if (r.completed) completedCount++
            if (r.skipped) skippedCount++
            if (isLosslessQuality(r.qualityLabel)) {
                losslessPlayCount++
                losslessMs += r.playedMs
            }

            hourBuckets[dt.hour.coerceIn(0, HOURS - 1)] += r.playedMs
            weekdayBuckets[Insights.weekdayIndexOf(dateKey)] += r.playedMs

            if (r.mediaId !in knownBeforeYear) {
                firstSeenInYear.add(r.mediaId)
            }

            // 连续单曲循环统计
            if (currentRunMediaId == r.mediaId) {
                currentRunCount++
            } else {
                currentRunMediaId = r.mediaId
                currentRunCount = 1
            }

            // 曲目累计
            val ta = trackAccum.getOrPut(r.mediaId) {
                TrackAccum(
                    mediaId = r.mediaId,
                    name = r.name,
                    artist = r.artist,
                    album = r.album,
                    coverUrl = cover,
                )
            }
            ta.playedMs += r.playedMs
            ta.playCount += 1
            if (r.completed) ta.completedCount += 1
            if (ta.coverUrl.isNullOrBlank() && !cover.isNullOrBlank()) ta.coverUrl = cover
            if (ta.album.isNullOrBlank() && !r.album.isNullOrBlank()) ta.album = r.album
            if (currentRunCount > ta.maxConsecutivePlays) ta.maxConsecutivePlays = currentRunCount
            ta.dayCounts[dateKey] = (ta.dayCounts[dateKey] ?: 0) + 1

            // 歌手累计（支持多歌手拆分）
            val artists = Insights.effectiveArtists(r)
            for (artistName in artists) {
                uniqueArtists.add(artistName)
                val aa = artistAccum.getOrPut(artistName) { ArtistAccum(artistName) }
                aa.playedMs += r.playedMs
                aa.playCount += 1
                aa.trackMs[r.mediaId] = (aa.trackMs[r.mediaId] ?: 0L) + r.playedMs
                aa.trackNames[r.mediaId] = r.name
                if (!cover.isNullOrBlank()) {
                    aa.coverUrl = cover
                    aa.trackCovers[r.mediaId] = cover
                }
            }

            // 专辑累计
            val albumName = r.album?.trim()?.takeIf { it.isNotEmpty() }
            if (albumName != null) {
                val albumKey = r.albumId?.takeIf { it.isNotBlank() } ?: "$albumName::${r.artist}"
                uniqueAlbums.add(albumKey)
                val ala = albumAccum.getOrPut(albumKey) {
                    AlbumAccum(key = albumKey, name = albumName, artist = r.artist, coverUrl = cover)
                }
                ala.playedMs += r.playedMs
                ala.playCount += 1
                if (ala.coverUrl.isNullOrBlank() && !cover.isNullOrBlank()) ala.coverUrl = cover
            }

            // 按日累计
            val da = dayAccum.getOrPut(dateKey) { DayAccum(dateKey) }
            da.playedMs += r.playedMs
            da.playCount += 1
            da.trackCounts[r.mediaId] = (da.trackCounts[r.mediaId] ?: 0) + 1
            da.trackNames[r.mediaId] = r.name
            if (!cover.isNullOrBlank()) da.trackCovers[r.mediaId] = cover

            // 按月累计
            val ma = monthAccum[(dt.month - 1).coerceIn(0, 11)]
            ma.playedMs += r.playedMs
            ma.playCount += 1
            ma.trackMs[r.mediaId] = (ma.trackMs[r.mediaId] ?: 0L) + r.playedMs
            ma.trackNames[r.mediaId] = r.name
            if (!cover.isNullOrBlank()) ma.trackCovers[r.mediaId] = cover

            // 来源分布
            val src = r.sourceType?.trim()?.takeIf { it.isNotEmpty() } ?: defaultSourceOf(r.provider)
            val sa = sourceAccum.getOrPut(src) { SourceAccum(src) }
            sa.playedMs += r.playedMs
            sa.playCount += 1

            // 深夜最晚听歌时刻（00:00–04:59，越接近 04:59 越晚；否则 23:00–23:59）
            val nightScore = when (dt.hour) {
                in 0..4 -> 24 * 60 + dt.hour * 60 + dt.minute
                23 -> 23 * 60 + dt.minute
                else -> -1
            }
            if (nightScore > latestNightScore) {
                latestNightScore = nightScore
                latestNightRecord = r
            }
        }

        val topTracks = trackAccum.values
            .sortedByDescending { it.playedMs }
            .take(topN)
            .map { ta ->
                val peakEntry = ta.dayCounts.maxByOrNull { it.value }
                AnnualTrackHighlight(
                    mediaId = ta.mediaId,
                    name = ta.name,
                    artist = ta.artist,
                    album = ta.album,
                    coverUrl = ta.coverUrl,
                    playedMs = ta.playedMs,
                    playCount = ta.playCount,
                    completedCount = ta.completedCount,
                    maxConsecutivePlays = ta.maxConsecutivePlays,
                    peakDayKey = peakEntry?.key,
                    peakDayCount = peakEntry?.value ?: 0,
                )
            }

        val topArtists = artistAccum.values
            .sortedByDescending { it.playedMs }
            .take(topN)
            .map { aa ->
                val share = if (totalMs > 0L) {
                    ((aa.playedMs * 100.0) / totalMs).roundToInt().coerceIn(0, 100)
                } else {
                    0
                }
                val topTrackId = aa.trackMs.maxByOrNull { it.value }?.key
                AnnualArtistHighlight(
                    name = aa.name,
                    playedMs = aa.playedMs,
                    playCount = aa.playCount,
                    uniqueTrackCount = aa.trackMs.size,
                    sharePercent = share,
                    coverUrl = topTrackId?.let { aa.trackCovers[it] } ?: aa.coverUrl,
                    topTrackName = topTrackId?.let { aa.trackNames[it] },
                )
            }

        val topAlbums = albumAccum.values
            .sortedByDescending { it.playedMs }
            .take(5)
            .map { ala ->
                AnnualAlbumHighlight(
                    key = ala.key,
                    name = ala.name,
                    artist = ala.artist,
                    coverUrl = ala.coverUrl,
                    playedMs = ala.playedMs,
                    playCount = ala.playCount,
                )
            }

        val peakDay = dayAccum.values.maxByOrNull { it.playedMs }?.let { da ->
            val topEntry = da.trackCounts.maxByOrNull { it.value }
            AnnualPeakDay(
                dateKey = da.dateKey,
                playedMs = da.playedMs,
                playCount = da.playCount,
                topTrackName = topEntry?.key?.let { da.trackNames[it] },
                topTrackCoverUrl = topEntry?.key?.let { da.trackCovers[it] ?: fallbackCoverByMedia[it] },
                topTrackCount = topEntry?.value ?: 0,
            )
        }

        val monthly = monthAccum.map { ma ->
            val topId = ma.trackMs.maxByOrNull { it.value }?.key
            AnnualMonthPoint(
                month = ma.month,
                playedMs = ma.playedMs,
                playCount = ma.playCount,
                topTrackName = topId?.let { ma.trackNames[it] },
                topTrackCoverUrl = topId?.let { ma.trackCovers[it] ?: fallbackCoverByMedia[it] },
            )
        }

        val peakMonth = monthly.filter { it.playedMs > 0L }.maxByOrNull { it.playedMs }?.month
        val peakHour = hourBuckets.indices.maxByOrNull { hourBuckets[it] }
            ?.takeIf { hourBuckets[it] > 0L }

        val longestStreak = computeStreakWindow(dayAccum.values)

        val sourceShares = sourceAccum.values
            .sortedByDescending { it.playedMs }
            .map { AnnualSourceShare(it.sourceType, it.playedMs, it.playCount) }

        val coverMosaic = buildList {
            val seen = HashSet<String>()
            topTracks.forEach { it.coverUrl?.let { url -> if (seen.add(url)) add(url) } }
            topAlbums.forEach { it.coverUrl?.let { url -> if (seen.add(url)) add(url) } }
            yearRecords.asReversed().forEach {
                if (size >= 12) return@forEach
                val c = it.coverUrl?.takeIf { u -> u.isNotBlank() } ?: fallbackCoverByMedia[it.mediaId]
                if (!c.isNullOrBlank() && seen.add(c)) add(c)
            }
        }.take(12)

        val persona = computePersona(
            totalMs = totalMs,
            playCount = yearRecords.size,
            completedCount = completedCount,
            uniqueTrackCount = trackAccum.size,
            newDiscoveryCount = firstSeenInYear.size,
            losslessMs = losslessMs,
            hourBuckets = hourBuckets,
            topTracks = topTracks,
            topArtists = topArtists,
        )

        val hasEnoughData = yearRecords.size >= ANNUAL_MIN_PLAYS || totalMs >= ANNUAL_MIN_MS

        return AnnualReportData(
            year = year,
            hasEnoughData = hasEnoughData,
            totalMs = totalMs,
            playCount = yearRecords.size,
            uniqueTrackCount = trackAccum.size,
            uniqueArtistCount = uniqueArtists.size,
            uniqueAlbumCount = uniqueAlbums.size,
            newDiscoveryCount = firstSeenInYear.size,
            activeDays = dayAccum.size,
            completedCount = completedCount,
            skippedCount = skippedCount,
            losslessPlayCount = losslessPlayCount,
            losslessMs = losslessMs,
            firstPlay = yearRecords.first().toMoment(fallbackCoverByMedia),
            latestPlay = yearRecords.last().toMoment(fallbackCoverByMedia),
            latestNightPlay = latestNightRecord?.toMoment(fallbackCoverByMedia),
            topTracks = topTracks,
            topArtists = topArtists,
            topAlbums = topAlbums,
            monthly = monthly,
            hourBuckets = hourBuckets.toList(),
            weekdayBuckets = weekdayBuckets.toList(),
            peakHour = peakHour,
            peakMonth = peakMonth,
            peakDay = peakDay,
            longestStreak = longestStreak,
            sourceShares = sourceShares,
            coverMosaic = coverMosaic,
            persona = persona,
        )
    }

    private fun PlayRecord.toMoment(fallbackCovers: Map<String, String>): AnnualMoment {
        val dt = localDateTimeOf(startedAt)
        val cover = coverUrl?.takeIf { it.isNotBlank() } ?: fallbackCovers[mediaId]
        return AnnualMoment(
            mediaId = mediaId,
            name = name,
            artist = artist,
            coverUrl = cover,
            startedAt = startedAt,
            dateKey = Insights.dateKey(dt.year, dt.month, dt.day),
            hour = dt.hour,
            minute = dt.minute,
        )
    }

    private fun computeStreakWindow(days: Collection<DayAccum>): AnnualStreakWindow {
        val hitDays = days.asSequence()
            .filter { it.playedMs >= STREAK_MIN_MS }
            .mapNotNull { Insights.dayNumberOf(it.dateKey) }
            .distinct()
            .sorted()
            .toList()
        if (hitDays.isEmpty()) return AnnualStreakWindow(0, null, null)

        var bestLen = 0
        var bestStart = hitDays.first()
        var bestEnd = hitDays.first()

        var curLen = 0
        var curStart = hitDays.first()
        var prev: Long? = null
        for (d in hitDays) {
            if (prev != null && d == prev + 1L) {
                curLen++
            } else {
                curLen = 1
                curStart = d
            }
            if (curLen > bestLen) {
                bestLen = curLen
                bestStart = curStart
                bestEnd = d
            }
            prev = d
        }
        return AnnualStreakWindow(
            days = bestLen,
            startDateKey = Insights.dateKeyOfDayNumber(bestStart),
            endDateKey = Insights.dateKeyOfDayNumber(bestEnd),
        )
    }

    private fun computePersona(
        totalMs: Long,
        playCount: Int,
        completedCount: Int,
        uniqueTrackCount: Int,
        newDiscoveryCount: Int,
        losslessMs: Long,
        hourBuckets: LongArray,
        topTracks: List<AnnualTrackHighlight>,
        topArtists: List<AnnualArtistHighlight>,
    ): AnnualPersona {
        val safeTotal = totalMs.coerceAtLeast(1L).toFloat()
        val nightMs = hourBuckets[22] + hourBuckets[23] + hourBuckets[0] +
            hourBuckets[1] + hourBuckets[2] + hourBuckets[3] + hourBuckets[4]
        val dawnMs = hourBuckets[5] + hourBuckets[6] + hourBuckets[7] + hourBuckets[8]

        val nightRatio = (nightMs / safeTotal).coerceIn(0f, 1f)
        val dawnRatio = (dawnMs / safeTotal).coerceIn(0f, 1f)
        val explorationRatio = if (uniqueTrackCount > 0) {
            (newDiscoveryCount.toFloat() / uniqueTrackCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val top3ArtistShare = (topArtists.take(3).sumOf { it.sharePercent } / 100f).coerceIn(0f, 1f)
        val maxConsecutive = topTracks.firstOrNull()?.maxConsecutivePlays ?: 0
        val completionRatio = if (playCount > 0) (completedCount.toFloat() / playCount).coerceIn(0f, 1f) else 0f
        val losslessRatio = (losslessMs / safeTotal).coerceIn(0f, 1f)

        val radar = PersonaRadar(
            nocturnal = (nightRatio * 2.2f).coerceIn(0.15f, 1f),
            exploration = ((explorationRatio * 0.7f) + (uniqueTrackCount / 400f).coerceAtMost(0.3f)).coerceIn(0.15f, 1f),
            loyalty = maxOf(top3ArtistShare, (maxConsecutive / 10f).coerceAtMost(1f)).coerceIn(0.15f, 1f),
            immersion = (completionRatio * 0.65f + (totalMs / (120 * 3_600_000f)).coerceAtMost(0.35f)).coerceIn(0.15f, 1f),
        )

        val id = when {
            nightRatio >= 0.34f -> ListeningPersonaId.MIDNIGHT_WANDERER
            maxConsecutive >= 5 || (topTracks.firstOrNull()?.playCount ?: 0) >= 40 -> ListeningPersonaId.LOOP_ROMANTIC
            dawnRatio >= 0.25f -> ListeningPersonaId.DAWN_CHORUS
            losslessRatio >= 0.55f -> ListeningPersonaId.LOSSLESS_AUDIOPHILE
            explorationRatio >= 0.60f && uniqueTrackCount >= 50 -> ListeningPersonaId.TRACK_EXPLORER
            else -> ListeningPersonaId.ALL_DAY_COMPANION
        }
        return AnnualPersona(id = id, radar = radar)
    }

    private fun isLosslessQuality(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        val lower = label.lowercase()
        return lower.contains("lossless") ||
            lower.contains("hires") ||
            lower.contains("hi-res") ||
            lower.contains("flac") ||
            lower.contains("sq") ||
            lower.contains("母带") ||
            lower.contains("无损") ||
            lower.contains("臻品")
    }

    private fun defaultSourceOf(provider: String): String =
        if (provider == "local") "local" else "library"

    private class TrackAccum(
        val mediaId: String,
        val name: String,
        val artist: String,
        var album: String?,
        var coverUrl: String?,
    ) {
        var playedMs: Long = 0L
        var playCount: Int = 0
        var completedCount: Int = 0
        var maxConsecutivePlays: Int = 0
        val dayCounts = HashMap<String, Int>()
    }

    private class ArtistAccum(val name: String) {
        var playedMs: Long = 0L
        var playCount: Int = 0
        var coverUrl: String? = null
        val trackMs = HashMap<String, Long>()
        val trackNames = HashMap<String, String>()
        val trackCovers = HashMap<String, String>()
    }

    private class AlbumAccum(
        val key: String,
        val name: String,
        val artist: String,
        var coverUrl: String?,
    ) {
        var playedMs: Long = 0L
        var playCount: Int = 0
    }

    private class DayAccum(val dateKey: String) {
        var playedMs: Long = 0L
        var playCount: Int = 0
        val trackCounts = HashMap<String, Int>()
        val trackNames = HashMap<String, String>()
        val trackCovers = HashMap<String, String>()
    }

    private class MonthAccum(val month: Int) {
        var playedMs: Long = 0L
        var playCount: Int = 0
        val trackMs = HashMap<String, Long>()
        val trackNames = HashMap<String, String>()
        val trackCovers = HashMap<String, String>()
    }

    private class SourceAccum(val sourceType: String) {
        var playedMs: Long = 0L
        var playCount: Int = 0
    }
}
