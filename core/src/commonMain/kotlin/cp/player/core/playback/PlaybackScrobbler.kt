package cp.player.core.playback

import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.music.UnifiedMusicSource
import cp.player.sdk.IdRequest
import cp.player.sdk.PlayStateRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * 听歌打卡（Scrobble）、实时播放状态接力与歌单播放量协同组件。
 *
 * 职责：
 * 1. 播放中每秒累计收听秒数，并在每 [SCROBBLE_INTERVAL_S] 秒定时上报打卡与实时播放状态心跳。
 * 2. 完播、切歌、暂停时结算累计收听时长并同步播放状态。
 * 3. 从远端歌单起播时按歌单去重上报一次播放量（`updatePlaylistPlaycount`）。
 * 4. 驱动播放期间的定期 tick 回调（例如会话保存）。
 */
internal class PlaybackScrobbler(
    private val source: UnifiedMusicSource,
    private val scope: CoroutineScope,
    private val onPeriodicSave: () -> Unit,
) {
    private var scrobbleTickJob: Job? = null
    private var scrobbledSeconds = 0
    private var lastScrobbledSeconds = 0
    private var lastSubmittedStateSeconds = -1
    private var activeSessionId: String? = null
    private var lastReportedPlaylistId: String? = null

    private var activeMediaId: String? = null
    private var activeSummary: TrackSummary? = null
    private var activeSourceId: String? = null

    fun onPlaying() {
        submitPlayState(force = true)
        if (scrobbleTickJob?.isActive == true) return
        scrobbleTickJob = scope.launch {
            while (true) {
                delay(1_000L)
                scrobbledSeconds += 1
                if (scrobbledSeconds % SCROBBLE_INTERVAL_S == 0) {
                    flush()
                    submitPlayState(force = false)
                }
                if (scrobbledSeconds % PlaybackSessionStore.SESSION_SAVE_INTERVAL_S == 0) {
                    onPeriodicSave()
                }
            }
        }
    }

    fun onPaused() {
        scrobbleTickJob?.cancel()
        scrobbleTickJob = null
        submitPlayState(force = true)
    }

    fun setActiveTrack(mediaId: String?, summary: TrackSummary?, sourceId: String?) {
        val changed = activeMediaId != mediaId
        activeMediaId = mediaId
        activeSummary = summary
        activeSourceId = sourceId
        if (changed) {
            activeSessionId = if (mediaId != null) generateSessionId() else null
            lastSubmittedStateSeconds = -1
            reportPlaylistPlaycountIfNeeded(mediaId, summary, sourceId)
        }
    }

    fun updateActiveSummary(mediaId: String, summary: TrackSummary?, sourceId: String?) {
        if (activeMediaId == mediaId) {
            activeSummary = summary
            if (activeSourceId == null || activeSourceId == "0") {
                activeSourceId = sourceId ?: summary?.album ?: "0"
                reportPlaylistPlaycountIfNeeded(mediaId, summary, activeSourceId)
            }
        }
    }

    fun resetCounts() {
        scrobbledSeconds = 0
        lastScrobbledSeconds = 0
        lastSubmittedStateSeconds = -1
    }

    fun flush() {
        val mediaId = activeMediaId ?: return
        val summary = activeSummary
        val sourceId = activeSourceId ?: summary?.album ?: "0"
        val seconds = scrobbledSeconds
        if (seconds <= 0 || seconds == lastScrobbledSeconds) return
        val id = runCatching { CPMediaId.parse(mediaId) }.getOrNull() ?: return
        if (id.providerId == "local") return

        lastScrobbledSeconds = seconds
        scope.launch {
            runCatching {
                source.scrobble(mediaId, sourceId, seconds)
            }
        }
    }

    private fun submitPlayState(force: Boolean) {
        val mediaId = activeMediaId ?: return
        val seconds = scrobbledSeconds.coerceAtLeast(0)
        if (!force && seconds == lastSubmittedStateSeconds) return
        val id = runCatching { CPMediaId.parse(mediaId) }.getOrNull() ?: return
        if (id.providerId == "local") return
        val sessionId = activeSessionId ?: generateSessionId().also { activeSessionId = it }

        lastSubmittedStateSeconds = seconds
        scope.launch {
            runCatching {
                source.submitPlayState(
                    PlayStateRequest(
                        id = id.resourceId,
                        progressSeconds = seconds,
                        playMode = "list_loop",
                        sessionId = sessionId,
                        type = "song",
                    )
                )
            }
        }
    }

    private fun reportPlaylistPlaycountIfNeeded(
        mediaId: String?,
        summary: TrackSummary?,
        sourceId: String?,
    ) {
        val raw = sourceId?.trim().orEmpty()
        if (raw.isEmpty() || raw == "0" || raw == summary?.album) return
        // 仅对看起来像真实远端歌单 ID 的来源上报，避免误传专辑名或占位字符串。
        if (!raw.all { it.isDigit() }) return
        if (raw == lastReportedPlaylistId) return
        val id = mediaId?.let { runCatching { CPMediaId.parse(it) }.getOrNull() } ?: return
        if (id.providerId == "local") return

        lastReportedPlaylistId = raw
        scope.launch {
            runCatching {
                source.updatePlaylistPlaycount(IdRequest(raw))
            }
        }
    }

    private fun generateSessionId(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return buildString(12) {
            repeat(12) { append(chars[Random.nextInt(chars.length)]) }
        }
    }

    fun cancel() {
        scrobbleTickJob?.cancel()
        scrobbleTickJob = null
    }

    companion object {
        const val SCROBBLE_INTERVAL_S = 30
    }
}
