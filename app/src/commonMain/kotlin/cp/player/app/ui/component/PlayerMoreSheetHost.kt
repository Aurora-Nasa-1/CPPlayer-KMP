package cp.player.app.ui.component

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.AiStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.poster.LyricPosterStudioDialog
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiFeatureStatus
import cp.player.core.ai.AiLyricsTranslationProgress
import cp.player.core.music.CPMediaId
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.launch

// =====================================================================
// 「更多」弹层的共享宿主（窄屏播放页 / 桌面宽屏播放页两处挂载）
// =====================================================================

/**
 * 「更多」弹层及其全部二级弹窗的开关状态。
 *
 * 由**调用方**实例化并持有：窄屏（`PlayerScreenContent`）与桌面宽屏
 * （`DesktopPlayerScreen`）是互斥切换的两套布局，各持一份与 `showQueueSheet` 同理，
 * 不做跨布局持久 —— 切换布局时未完成的弹层自然关闭，符合直觉。
 */
@Stable
class PlayerMoreSheetState {
    var showMoreMenu by mutableStateOf(false)
    var showAddToPlaylist by mutableStateOf(false)
    var showSleepTimer by mutableStateOf(false)
    var showSongInfo by mutableStateOf(false)
    var showMetadataEditor by mutableStateOf(false)
    var showDevicePicker by mutableStateOf(false)
    var showSimilarSongs by mutableStateOf(false)
    var showLyricOffset by mutableStateOf(false)
    var showPlaybackSpeed by mutableStateOf(false)
    var showDjDesk by mutableStateOf(false)
    var showLyricPoster by mutableStateOf(false)
}

@Composable
fun rememberPlayerMoreSheetState(): PlayerMoreSheetState = remember { PlayerMoreSheetState() }

/**
 * 「更多」弹层 + 四个二级弹窗（加入歌单 / 睡眠定时 / 歌曲信息 / 相似歌曲）的宿主，
 * 以及**全部动作实现**（下载 / 分享 / 不感兴趣）的唯一一份。
 *
 * 背景：这套东西原先内联在 `PlayerScreenContent` 的 `PlayerPage` 调用点里，
 * 桌面宽屏（`DesktopPlayerScreen`）作为**桌面默认形态**反而完全够不到这组功能
 * —— 详见 docs/history/PLAYER_MORE_MENU_PORT.md 缺口 A。收进共享宿主后两套布局
 * 复用同一实现，不会再各自长出一份然后漂移。
 *
 * 注意：`PlayerMoreBottomSheet` 内部每个动作按钮都会先回调动作、再自行 `onDismiss`，
 * 所以这里「开二级弹窗」的回调不需要先关菜单。
 */
@Composable
fun PlayerMoreSheets(
    state: PlaybackUiState,
    sheets: PlayerMoreSheetState,
    onOpenComments: (() -> Unit)? = null,
) {
    val track = state.currentTrack ?: return
    val scope = rememberCoroutineScope()
    val s = cpStrings()
    // 音质是**全局设置**（落盘 + 同步给控制器），与迷你播放器那个 chip 读写同一份。
    // 订阅放在顶层而不是弹层分支里：它是纯设置流，不碰后端，随时可读。
    val qualityLevel by AppModel.playbackQualityFlow.collectAsState()

    // ⚠️ controller 只在弹层 / 弹窗真正打开的分支里解析，**不要**提到函数顶层：
    // AppModel.playback → MusicBackend.instance 在后端未 init 的环境（desktopTest 的
    // 离屏渲染、未来可能的 preview）会直接抛错 —— 那些环境同样会组合本组件
    // （showMoreMenu=false），急切求值等于让整个宿主变成「不可组合」。

    if (sheets.showMoreMenu) {
        val controller = AppModel.playback
        // CompositionLocal 只能在 @Composable 上下文里读，而 onClick 回调不是组合上下文。
        // 所以在这里（组合期）取出根 Navigator，回调里用捕获的引用。
        val appNavigator = LocalAppNavigator.current
        val mobileConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
        val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
        val translationService = remember { runCatching { MusicBackend.instance.aiLyricsTranslation }.getOrNull() }
        val translationProgress = translationService?.statusFlow?.collectAsState()?.value ?: AiLyricsTranslationProgress.Idle
        val isZh = s.player.songInfo == "歌曲信息"
        val translationBadge = when {
            translationProgress is AiLyricsTranslationProgress.Translating &&
                translationProgress.mediaId == track.id -> s.ai.lyricsTranslationBadgeRunning
            state.lyricsInfo?.format?.contains("AI 翻译", ignoreCase = true) == true ||
                (translationProgress is AiLyricsTranslationProgress.Succeeded && translationProgress.mediaId == track.id) ->
                s.ai.lyricsTranslationBadgeDone
            else -> "AI"
        }
        val onTranslateAction = if (aiConfig.isFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION)) {
            { triggerAiLyricsTranslation(s.ai, isZh) }
        } else {
            null
        }
        val tempoPitch by AppModel.tempoPitchFlow.collectAsState()
        val speedBadge = if (tempoPitch.isDefault) {
            null
        } else {
            val speedPart = cp.player.core.playback.PlaybackTempoPitch.formatSpeed(tempoPitch.clampedSpeed)
            if (kotlin.math.abs(tempoPitch.clampedSemitones) >= 0.05f) {
                "$speedPart · ${cp.player.core.playback.PlaybackTempoPitch.formatSemitones(tempoPitch.clampedSemitones)}st"
            } else {
                speedPart
            }
        }
        PlayerMoreBottomSheet(
            track = track,
            isDownloaded = AppModel.isDownloaded(track.id),
            sleepAfterTrack = state.sleepAfterTrack,
            sleepTimerRemainingMs = state.sleepTimerRemainingMs,
            onDismiss = { sheets.showMoreMenu = false },
            onAddToPlaylist = { sheets.showAddToPlaylist = true },
            onDownload = { AppModel.downloadTrack(track) },
            onSleepTimer = { sheets.showSleepTimer = true },
            onShare = {
                shareText("${track.name} - ${track.artist}\nhttps://music.163.com/song?id=${CPMediaId.toRawResourceId(track.id)}")
            },
            onShowInfo = { sheets.showSongInfo = true },
            onEditMetadata = { sheets.showMetadataEditor = true },
            onOpenSimilar = { sheets.showSimilarSongs = true },
            onOpenLyricOffset = { sheets.showLyricOffset = true },
            onOpenLyricSync = { appNavigator.pushRoot(AppRoute.LyricSyncStudio) },
            // 一起听是**整页**体验（要盖住窗口含侧栏），所以走 pushRoot。
            onListenTogether = {
                appNavigator.pushRoot(AppRoute.ListenTogether)
            },
            onHandoff = { sheets.showDevicePicker = true },
            onDislike = {
                scope.launch {
                    val src = state.sourceId.orEmpty().lowercase()
                    val scene = when {
                        src.contains("fm") -> "personal_fm"
                        src.contains("daily") || src.contains("-101") || src.contains("每日推荐") -> "daily"
                        else -> "general"
                    }
                    val playedSec = (state.positionMs / 1000L).toInt().coerceAtLeast(0)
                    when (
                        AppModel.musicRepository.dislikeRecommendation(
                            songId = track.id,
                            scene = scene,
                            playedSeconds = playedSec,
                            artist = track.artist,
                        )
                    ) {
                        is BackendResult.Success -> {
                            UiEvents.notify(s.player.disliked)
                            if (controller.state.value.currentTrack?.id == track.id) controller.skipNext()
                        }
                        else -> UiEvents.notify(s.library.operationFailed)
                    }
                }
            },
            qualityLevel = qualityLevel,
            onSelectQuality = AppModel::setPlaybackQuality,
            immersiveLyrics = mobileConfig.lyricsImmersiveEnabled,
            onToggleImmersiveLyrics = if (isAndroidPlatform()) {
                { AppModel.updateMobilePlayerCustomConfig { it.copy(lyricsImmersiveEnabled = !it.lyricsImmersiveEnabled) } }
            } else null,
            onOpenPlayerSettings = {
                appNavigator.pushRoot(AppRoute.MobilePlayerSettings())
            },
            onOpenAudioEffects = {
                appNavigator.pushRoot(AppRoute.AudioEngineSettings)
            },
            onOpenPlaybackSpeed = { sheets.showPlaybackSpeed = true },
            playbackSpeedBadge = speedBadge,
            onOpenDjDesk = { sheets.showDjDesk = true },
            onOpenLyricPoster = { sheets.showLyricPoster = true },
            onTranslateLyricsWithAi = onTranslateAction,
            lyricsTranslationBadge = translationBadge,
            onOpenComments = onOpenComments,
        )
    }

    if (rememberA2uiEntryEnabled() && sheets.showDjDesk) {
        LivingDjDeskSheet(
            onDismiss = { sheets.showDjDesk = false },
        )
    }

    if (sheets.showSimilarSongs) {
        LegacyModalBottomSheet(
            onDismissRequest = { sheets.showSimilarSongs = false },
            skipPartiallyExpanded = true,
        ) {
            SimilarSongsPanel(
                seedTrackId = track.id,
                onBack = { sheets.showSimilarSongs = false },
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.85f),
            )
        }
    }

    if (sheets.showAddToPlaylist) {
        AddToPlaylistSheet(
            trackId = track.id,
            onDismiss = { sheets.showAddToPlaylist = false },
        )
    }

    if (sheets.showDevicePicker) {
        DevicePickerSheet(
            onDismiss = { sheets.showDevicePicker = false },
        )
    }

    if (sheets.showSleepTimer) {
        val controller = AppModel.playback
        SleepTimerDialog(
            activeRemainingMs = state.sleepTimerRemainingMs,
            afterTrackActive = state.sleepAfterTrack,
            onSelect = controller::setSleepTimer,
            onCancelTimer = controller::cancelSleepTimer,
            onDismiss = { sheets.showSleepTimer = false },
        )
    }

    if (sheets.showSongInfo) {
        val appNavigator = LocalAppNavigator.current
        SongInfoDialog(
            track = track,
            formatInfo = state.formatInfo,
            lyricsInfo = state.lyricsInfo,
            sourceQualityLabel = state.sourceQualityLabel,
            qualityLevel = qualityLevel,
            onSelectQuality = AppModel::setPlaybackQuality,
            onArtistClick = track.artists.firstOrNull { it.id > 0L || it.resourceId.isNotBlank() }?.let { artist ->
                {
                    sheets.showSongInfo = false
                    appNavigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId))
                }
            },
            onDismiss = { sheets.showSongInfo = false },
        )
    }

    if (sheets.showLyricOffset) {
        val appNavigator = LocalAppNavigator.current
        LyricOffsetDialog(
            track = track,
            onOpenLyricSync = {
                sheets.showLyricOffset = false
                appNavigator.pushRoot(AppRoute.LyricSyncStudio)
            },
            onDismiss = { sheets.showLyricOffset = false },
        )
    }

    if (sheets.showPlaybackSpeed) {
        PlaybackSpeedDialog(
            onDismiss = { sheets.showPlaybackSpeed = false },
        )
    }

    if (sheets.showLyricPoster) {
        LyricPosterStudioDialog(
            track = track,
            lyricsState = state.lyrics,
            activeLyricIndex = state.activeLyricIndex,
            formatInfo = state.formatInfo,
            sourceQualityLabel = state.sourceQualityLabel,
            onDismiss = { sheets.showLyricPoster = false },
        )
    }

    if (sheets.showMetadataEditor) {
        SongMetadataEditorDialog(
            track = AppModel.trackMetadata.applyTo(track),
            onDismiss = { sheets.showMetadataEditor = false },
        )
    }
}

/**
 * 播放器内手动触发 AI 歌词翻译的共享动作（供「更多」抽屉与桌面播放页菜单复用）。
 */
internal fun triggerAiLyricsTranslation(
    aiStrings: AiStrings,
    isZh: Boolean,
) {
    val config = AiConfigManager.instance.currentConfig
    when (config.featureStatus(AiFeatureId.LYRICS_TRANSLATION)) {
        AiFeatureStatus.DISABLED_BY_MASTER,
        AiFeatureStatus.DISABLED_BY_FEATURE,
        -> {
            UiEvents.notify(aiStrings.lyricsTranslationDisabled)
            return
        }
        AiFeatureStatus.NOT_CONFIGURED -> {
            UiEvents.notify(aiStrings.lyricsTranslationNeedConfig)
            return
        }
        AiFeatureStatus.READY -> Unit
    }

    val controller = AppModel.playback
    val uiState = controller.state.value
    val lines = (uiState.lyrics as? LyricsState.Success)?.lines
    if (uiState.currentTrack == null || lines.isNullOrEmpty()) {
        UiEvents.notify(aiStrings.lyricsTranslationNoLyrics)
        return
    }

    val targetOverride = if (config.lyricsTranslationTargetLanguage.equals("auto", ignoreCase = true)) {
        if (isZh) "zh-Hans" else "en"
    } else {
        null
    }

    UiEvents.notify(aiStrings.lyricsTranslationStarting)
    AppModel.modelScope.launch {
        val result = controller.translateCurrentLyricsWithAi(
            force = true,
            targetLanguageOverride = targetOverride,
        )
        result.fold(
            onSuccess = { count ->
                if (count > 0) {
                    AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = true) }
                    UiEvents.notify(aiStrings.lyricsTranslationSuccessToast(count))
                } else {
                    UiEvents.notify(aiStrings.lyricsTranslationNoNewLinesToast)
                }
            },
            onFailure = { err ->
                UiEvents.notify(err.message ?: aiStrings.lyricsTranslationFailedToast)
            },
        )
    }
}
