package cp.player.app

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.HeartRating
import androidx.media3.common.Player
import androidx.media3.common.Rating
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import cp.player.core.playback.flick.FlickEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Android system media-session host. The shared controller remains the source of
 * truth for in-app playback; this service keeps the process eligible for playback
 * controls while the activity is backgrounded.
 */
class PlaybackMediaSessionService : MediaSessionService() {
    private var serviceScope: CoroutineScope? = null
    private var controllerPlayer: ControllerMediaSessionPlayer? = null
    private var player: ControllerForwardingPlayer? = null
    private var mediaSession: MediaSession? = null
    private var favoriteObserveJob: Job? = null
    private var lastFavoriteButtonState: Pair<Boolean, Boolean>? = null

    /**
     * 歌词写回媒体会话的通道（ColorOS 锁屏岛 extras + 蓝牙/车机通知歌词）。
     *
     * 注册到 `core` 的全局表里：`core` 的歌词投放协调器拿不到本服务实例
     * （它比服务先初始化），所以只能由服务在创建时把实现挂上去、销毁时摘掉。
     */
    private var lyricSink: LyricMetadataSink? = null

    override fun onCreate() {
        (application as? CPPlayerApplication)?.backend
        AppModel.markInitialized()
        cp.player.app.widget.NowPlayingWidgetCoordinator.start()
        super.onCreate()
        // ⚠️ 预热磁盘缓存（SimpleCache 首次构造要开 SQLite，是主线程 IO 大头）。
        // 同步在 onCreate（主线程）做的话，首次播放那一下会被拖住；
        // 放 IO 线程预热，等下面 ControllerForwardingPlayer 真正 get() 时多半已就绪。
        Thread {
            runCatching { cp.player.core.playback.SharedMedia3Player.getCache(this) }
        }.apply {
            isDaemon = true
            name = "media-cache-prewarm"
        }.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        serviceScope = scope
        // 由 PlaybackController 统一驱动 MediaSession Player：无论是 Media3 还是 FlickEngine，
        // 通知栏/锁屏卡片/封面/进度条/蓝牙 AVRCP 与状态栏歌词都能完整呈现并双向控制。
        val backendPlayer = ControllerMediaSessionPlayer(Looper.getMainLooper(), scope) {
            AppModel.playback
        }
        val initialHasTrack = runCatching { AppModel.playback.state.value.currentTrack != null }.getOrDefault(false)
        val initialIsFavorite = runCatching { AppModel.currentFavoriteFlow.value }.getOrDefault(false)
        backendPlayer.setFavorite(initialIsFavorite)
        backendPlayer.startObserving()
        controllerPlayer = backendPlayer
        val sessionPlayer = ControllerForwardingPlayer(backendPlayer) {
            AppModel.playback
        }
        player = sessionPlayer
        // 歌词写回挂在同一个 sessionPlayer 上：媒体会话、蓝牙 AVRCP 与 ColorOS
        // 读的都是它的 currentMediaItem.mediaMetadata。
        val sink = LyricMetadataSink { sessionPlayer }
        lyricSink = sink
        cp.player.app.platform.lyricpush.LyricPushSinks.metadataSink = sink
        // 通知栏那个小图标：media3 默认用它自带的占位图（media3_notification_small_icon），
        // 在状态栏里和本应用没有任何关系。换成自己的单色播放三角。
        // ⚠️ 状态栏图标必须是**白色剪影 + 透明底**，系统会统一着色 —— 带颜色的图会被糊成色块。
        // 资源由 scripts/gen_app_icon.py 生成（drawable-*/ic_stat_playback.png）。
        // ⚠️ 必须在下面的 addSession 之前：addSession 会**立即**创建
        // MediaNotificationManager，它用「当时的 provider」定终，顺序反了小图标不生效。
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_stat_playback)
            }
        )
        val session = MediaSession.Builder(this, sessionPlayer)
            // 点通知 / 锁屏卡片回到播放界面。
            // ⚠️ 这不是「锦上添花」：DefaultMediaNotificationProvider 用
            // session.getSessionActivity() 建通知的 contentIntent，为 null 时通知**不可点**。
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .setCallback(SessionCallback())
            .setMediaButtonPreferences(listOf(buildFavoriteButton(initialHasTrack, initialIsFavorite)))
            .build()
        lastFavoriteButtonState = initialHasTrack to initialIsFavorite
        mediaSession = session
        addSession(session)
        startFavoriteObserving()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        controllerPlayer?.startObserving()
        startFavoriteObserving()
        return super.onStartCommand(intent, flags, startId)
    }

    private fun startFavoriteObserving() {
        if (favoriteObserveJob?.isActive == true) return
        val scope = serviceScope ?: return
        val playback = runCatching { AppModel.playback }.getOrNull() ?: return
        favoriteObserveJob = scope.launch(Dispatchers.Main.immediate) {
            combine(
                playback.state.map { it.currentTrack != null }.distinctUntilChanged(),
                AppModel.currentFavoriteFlow,
            ) { hasTrack, isFavorite ->
                hasTrack to isFavorite
            }.distinctUntilChanged().collect { (hasTrack, isFavorite) ->
                updateFavoriteState(hasTrack, isFavorite)
            }
        }
    }

    private fun updateFavoriteState(hasTrack: Boolean, isFavorite: Boolean) {
        controllerPlayer?.setFavorite(isFavorite)
        val next = hasTrack to isFavorite
        if (next == lastFavoriteButtonState) return
        lastFavoriteButtonState = next
        mediaSession?.setMediaButtonPreferences(listOf(buildFavoriteButton(hasTrack, isFavorite)))
    }

    private fun buildFavoriteButton(hasTrack: Boolean, isFavorite: Boolean): CommandButton {
        val icon = if (isFavorite) {
            CommandButton.ICON_HEART_FILLED
        } else {
            CommandButton.ICON_HEART_UNFILLED
        }
        val label = getString(
            if (isFavorite) R.string.notification_action_unfavorite else R.string.notification_action_favorite
        )
        return CommandButton.Builder(icon)
            .setSessionCommand(TOGGLE_FAVORITE_COMMAND)
            .setDisplayName(label)
            .setEnabled(hasTrack)
            .build()
    }

    private fun toggleCurrentTrackFavorite() {
        val mediaId = runCatching { AppModel.playback.state.value.currentTrack?.id }.getOrNull()
        if (!mediaId.isNullOrBlank()) {
            AppModel.toggleFavoriteOf(mediaId)
        }
    }

    private fun setCurrentTrackFavoriteIfNeeded(targetMediaId: String?, targetFavorite: Boolean) {
        val currentMediaId = runCatching { AppModel.playback.state.value.currentTrack?.id }.getOrNull()
        if (currentMediaId.isNullOrBlank()) return
        if (targetMediaId != null && targetMediaId != currentMediaId) return
        val currentFavorite = runCatching { AppModel.currentFavoriteFlow.value }.getOrDefault(false)
        if (currentFavorite != targetFavorite) {
            AppModel.toggleFavoriteOf(currentMediaId)
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val defaults = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
            val sessionCommands = defaults.availableSessionCommands.buildUpon()
                .add(TOGGLE_FAVORITE_COMMAND)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(defaults.availablePlayerCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_TOGGLE_FAVORITE) {
                toggleCurrentTrackFavorite()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onSetRating(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaId: String,
            rating: Rating,
        ): ListenableFuture<SessionResult> {
            val heart = rating as? HeartRating
                ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            setCurrentTrackFavoriteIfNeeded(mediaId, heart.isHeart)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onSetRating(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            rating: Rating,
        ): ListenableFuture<SessionResult> {
            val heart = rating as? HeartRating
                ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            setCurrentTrackFavoriteIfNeeded(targetMediaId = null, targetFavorite = heart.isHeart)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /**
     * 用户从「最近任务」划掉 app 卡片时不自毁。
     *
     * 默认实现在「暂停中」也会收摊，且 **1.11.1 起从 `stopSelf()` 升级为
     * `pauseAllPlayersAndStopSelf()`（会连带暂停播放）** —— 暂停后划卡片即停播、
     * 通知消失、进程随即失去前台资格，恰好抵消 manifest 里 `stopWithTask="false"`
     * 的保活意图。
     * 这里改为：只要引擎里还有可续播的曲目（READY/BUFFERING，含暂停）就保活；
     * 真正空闲（IDLE / 已播完）才停掉自己。**1.11.1 复核后仍必须覆写**（默认更激进了）。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        val keepAlive = hasResumablePlayback(p)
        // 只要当前并非正在播放中（含暂停 / 空闲），就立刻释放 USB 独占，避免划掉卡片后其它应用无声。
        runCatching { AppModel.playback.releaseExclusiveAudioIfIdle() }
        runCatching { FlickEngineManager.releaseUsbIfIdle() }
        if (keepAlive) return
        stopSelf()
        // 故意不调 super：其默认逻辑与上述意图冲突（见 KDoc）。
    }

    override fun onUpdateNotification(session: MediaSession, runInForeground: Boolean) {
        super.onUpdateNotification(session, runInForeground || hasResumablePlayback(player))
    }

    /** 引擎或 App 控制器里是否还有可续播内容（兼容 Media3 与 FlickEngine）。 */
    private fun hasResumablePlayback(p: Player? = player): Boolean {
        val exoResumable = p != null && runCatching {
            p.mediaItemCount > 0 && p.playbackState != Player.STATE_IDLE
        }.getOrDefault(false)
        if (exoResumable) return true
        return runCatching {
            val st = AppModel.playback.state.value
            st.currentTrack != null && (st.isPlaying || st.isBuffering || st.queue.isNotEmpty())
        }.getOrDefault(false)
    }

    override fun onDestroy() {
        runCatching { AppModel.playback.releaseExclusiveAudioIfIdle() }
        runCatching { FlickEngineManager.releaseUsbIfIdle() }
        favoriteObserveJob?.cancel()
        favoriteObserveJob = null
        lastFavoriteButtonState = null
        controllerPlayer?.stopObserving()
        controllerPlayer = null
        serviceScope?.cancel()
        serviceScope = null
        // 先摘歌词通道再释放会话：否则会话销毁后 sink 仍被 core 持有，
        // 下一帧歌词会对着已释放的播放器调 replaceMediaItem。
        if (cp.player.app.platform.lyricpush.LyricPushSinks.metadataSink === lyricSink) {
            cp.player.app.platform.lyricpush.LyricPushSinks.metadataSink = null
        }
        lyricSink?.release()
        lyricSink = null
        mediaSession?.release()
        mediaSession = null
        // SharedMedia3Player is released by the playback controller lifecycle.
        player = null
        super.onDestroy()
    }

    private companion object {
        const val ACTION_TOGGLE_FAVORITE = "cp.player.app.action.TOGGLE_FAVORITE"
        val TOGGLE_FAVORITE_COMMAND = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
    }
}
