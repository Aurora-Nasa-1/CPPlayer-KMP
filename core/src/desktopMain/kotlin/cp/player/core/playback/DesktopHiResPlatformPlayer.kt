package cp.player.core.playback

import cp.player.core.monitor.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Logger

/**
 * 桌面端 Hi-Res 发烧播放器（专有 FlickEngine：Windows 支持 WASAPI 独占直通与
 * Bit-Perfect 源码输出；macOS / Linux 走 CoreAudio / ALSA 共享输出；三平台都带 DSD 软解）。
 *
 * 作为桌面端未来的专有付费高级功能或 Hi-Fi 发烧友特权模式。
 */
class DesktopHiResPlatformPlayer(
    private val localizer: StreamLocalizer = DesktopStreamLocalizer(),
    /**
     * 是否以 WASAPI 独占（Bit-Perfect）模式打开设备。
     *
     * ⚠️ **默认值必须是 `false`**：独占会让其它应用在播放期间彻底静音，
     * 这是用户必须自己点头的选择（VIP + 设置页开关），不能由构造函数顺手替人决定。
     */
    val isExclusive: Boolean = false,
) : PlatformPlayer {

    private companion object {
        val logger: Logger = Logger.getLogger("DesktopHiResPlatformPlayer")

        /**
         * 两次音效下发的最小间隔（ms）。
         *
         * 取 50 ms：拖推子时既能挡掉每帧一次的重建（听感上的细碎咔哒），
         * 又能在松手后 1~2 帧内把最终值送到引擎（不至于有迟滞感）。
         */
        const val EFFECT_MIN_INTERVAL_MS = 50L
    }

    private data class QueuedNextRequest(
        val mediaId: String,
        val source: String,
        val headers: Map<String, String>,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var eventJob: Job? = null

    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()

    private val _seekFailures = MutableSharedFlow<SeekFailure>(extraBufferCapacity = 8)
    override val seekFailures: SharedFlow<SeekFailure> = _seekFailures.asSharedFlow()

    private val _nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
    override val nativeTrackTransitions: StateFlow<NativeTrackTransition?> = _nativeTrackTransitions.asStateFlow()
    private val _nativeCrossfadeStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val nativeCrossfadeStartedEvents: SharedFlow<Unit> =
        _nativeCrossfadeStartedEvents.asSharedFlow()
    private var nativeTransitionSequence = 0L
    @Volatile private var currentMediaId: String? = null
    private val queuedMediaIds = ConcurrentHashMap<String, String>()
    @Volatile private var lastQueuedNext: QueuedNextRequest? = null
    private val queueEpoch = AtomicLong(0L)
    private val playbackEpoch = AtomicLong(0L)
    @Volatile private var isReleased = false
    @Volatile private var pauseOrStopRequested = false
    @Volatile private var lastLoadStartPosMs = 0L

    // WASAPI 独占只存在于 Windows：macOS（CoreAudio）/ Linux（ALSA）恒为共享输出。
    override val supportsExclusiveAudio: Boolean
        get() = isExclusive && DesktopHiResEngine.isWindowsHost && DesktopHiResEngine.isExclusiveMode

    /**
     * 响度均衡（compressor + limiter）只有 apiLevel ≥ 2 的 DLL 才有 JNI 导出。
     * 用 getter 而不是一次性 val：设置页可能在引擎 init 之前就读能力位。
     */
    override val audioEffectCapabilities: AudioEffectCapabilities
        get() = AudioEffectCapabilities(
            supportsEqualizer = true,
            supportsPreamp = DesktopHiResEngine.supportsPreamp,
            supportsBalance = true,
            supportsVirtualizer = true,
            supportsLeveling = DesktopHiResEngine.supportsExtendedFeatures,
            supportsFilterTypes = DesktopHiResEngine.supportsFilterTypes,
            supportsTone = DesktopHiResEngine.supportsFilterTypes,
            supportsStereoWidth = true,
            supportsMonoOutput = true,
            supportsReverb = true,
            supportsCompressor = DesktopHiResEngine.supportsExtendedFeatures,
            supportsLimiter = DesktopHiResEngine.supportsExtendedFeatures,
            supportsLoudnessContour = DesktopHiResEngine.supportsDynamicLoudness,
            supportsCrossfeed = DesktopHiResEngine.supportsSpatialAndConvolver,
            supportsSurround360 = DesktopHiResEngine.supportsSpatialAndConvolver,
            supportsPanoramic360 = DesktopHiResEngine.supportsSpatialAndConvolver,
            supportsConvolver = DesktopHiResEngine.supportsSpatialAndConvolver,
            supportsUpmixer = DesktopHiResEngine.supportsUpmixer,
        )

    // ============ 引擎级通用能力 ============

    private data class LoadRequest(
        val url: String,
        val startPositionMs: Long,
        val headers: Map<String, String>,
        val metadata: PlaybackMetadata?,
    )

    override val supportsPlaybackSpeed: Boolean get() = DesktopHiResEngine.supportsExtendedFeatures
    override val playbackSpeed: Float get() = DesktopHiResEngine.getPlaybackSpeed()

    override fun setPlaybackSpeed(speed: Float) {
        lastPlaybackSpeed = speed
        if (!DesktopHiResEngine.supportsExtendedFeatures) return
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setPlaybackSpeed(speed)
        }
    }

    override val supportsGaplessQueue: Boolean
        get() = DesktopHiResEngine.supportsExtendedFeatures

    private fun enqueueOnEngineLocked(source: String, headers: Map<String, String>): Boolean =
        if (source.startsWith("http://", true) || source.startsWith("https://", true)) {
            DesktopHiResEngine.queueNextUrl(source, headers)
        } else {
            DesktopHiResEngine.queueNext(source)
        }

    private suspend fun enqueueNext(mediaId: String?, source: String, headers: Map<String, String>): Boolean {
        if (!DesktopHiResEngine.supportsExtendedFeatures) {
            queueEpoch.incrementAndGet()
            lastQueuedNext = null
            hasQueuedNext = false
            return false
        }
        val epoch = queueEpoch.incrementAndGet()
        hasQueuedNext = false
        lastQueuedNext = mediaId?.let { QueuedNextRequest(it, source, headers) }
        if (mediaId != null) {
            queuedMediaIds.entries.removeIf { it.value != currentMediaId }
            queuedMediaIds[source] = mediaId
        }
        return withContext(DesktopHiResEngine.engineDispatcher) {
            if (queueEpoch.get() != epoch) return@withContext false
            val ok = enqueueOnEngineLocked(source, headers)
            if (queueEpoch.get() != epoch) return@withContext false
            if (ok) {
                hasQueuedNext = true
            } else {
                logger.fine("queueNext rejected: $source")
                if (mediaId != null) queuedMediaIds.remove(source)
            }
            ok
        }
    }

    override suspend fun queueNext(source: String, headers: Map<String, String>): Boolean =
        enqueueNext(null, source, headers)

    override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean =
        enqueueNext(mediaId, source, headers)

    override val supportsNativeCrossfade: Boolean
        get() = DesktopHiResEngine.supportsExtendedFeatures

    /**
     * 引擎的真交叉淡化需要下一首已入队，且当前不是直通 / DoP 管线。
     *
     * 旧引擎在网络流拿不到 `n_frames` 时会因总长为 0 而无法起手；新引擎已在解码器 EOF 后
     * 用 ring buffer 剩余量兜底。Kotlin 侧没有逐帧剩余事件，不能再用“引擎已报总长 > 0”作为
     * 让位前提，否则会出现 Rust 已能晚触发、宿主却同时跑音量斜坡的双重控制。
     */
    override val nativeCrossfadeReady: Boolean
        get() = DesktopHiResEngine.supportsExtendedFeatures &&
            hasQueuedNext &&
            DesktopHiResEngine.isCrossfadePipelineActive()

    /** 引擎自报的总时长（只由 Progress 写入，不被曲目元信息污染）；0 = 引擎不知道。 */
    @Volatile private var engineKnownDurationMs = 0L

    /** 本曲是否已成功把下一首排进引擎队列（原生换源后清掉，等下一条 preload 再置位）。 */
    @Volatile private var hasQueuedNext = false

    /**
     * 刚执行完 [load]、引擎还没真正切到新源：此间轮询到的进度仍属于上一首。
     * 为真且仍处于 Buffering（且没有待定 seek）时丢弃进度事件，避免把刚清零的进度条
     * 又写回上一首断开的时间；引擎上报 Playing 或原生换源后解除。
     */
    @Volatile private var awaitingFreshProgress = false

    @Volatile private var lastCrossfadeConfig: Pair<Boolean, Long>? = null
    @Volatile private var lastCrossfadeCurve: Int? = null
    @Volatile private var lastCrossfadeEnhancement: CrossfadeEnhancementPayload? = null
    @Volatile private var lastFadeGain: Float = 1f
    @Volatile private var lastPlaybackSpeed: Float? = null

    private data class CrossfadeEnhancementPayload(
        val smartMode: Boolean,
        val equalPowerBlend: Float,
        val multibandAmount: Float,
        val filterSweepAmount: Float,
        val reverbTailAmount: Float,
        val dynamicDuckingAmount: Float,
    )
    @Volatile private var lastAudioEffectConfig: AudioEffectConfig? = null
    @Volatile private var lastLoadRequest: LoadRequest? = null

    override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
        val clampedDurationMs = durationMs.coerceAtLeast(0L)
        lastCrossfadeConfig = enabled to clampedDurationMs
        if (!DesktopHiResEngine.supportsExtendedFeatures) return
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setCrossfade(enabled, clampedDurationMs / 1000f)
        }
    }

    override val supportsSeekableRemoteStreams: Boolean
        get() = DesktopHiResEngine.supportsExtendedFeatures

    override fun setNativeCrossfadeCurve(curveCode: Int) {
        val clamped = curveCode.coerceIn(0, 3)
        lastCrossfadeCurve = clamped
        if (!DesktopHiResEngine.supportsExtendedFeatures) return
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setCrossfadeCurve(clamped)
        }
    }

    override fun setNativeCrossfadeEnhancement(
        smartMode: Boolean,
        equalPowerBlend: Float,
        multibandAmount: Float,
        filterSweepAmount: Float,
        reverbTailAmount: Float,
        dynamicDuckingAmount: Float,
    ) {
        val payload = CrossfadeEnhancementPayload(
            smartMode = smartMode,
            equalPowerBlend = equalPowerBlend.coerceIn(0f, 1f),
            multibandAmount = multibandAmount.coerceIn(0f, 1f),
            filterSweepAmount = filterSweepAmount.coerceIn(0f, 1f),
            reverbTailAmount = reverbTailAmount.coerceIn(0f, 1f),
            dynamicDuckingAmount = dynamicDuckingAmount.coerceIn(0f, 1f),
        )
        lastCrossfadeEnhancement = payload
        if (!DesktopHiResEngine.supportsSmartCrossfadeDsp) return
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setCrossfadeEnhancement(
                smartMode = payload.smartMode,
                equalPowerBlend = payload.equalPowerBlend,
                multibandAmount = payload.multibandAmount,
                filterSweepAmount = payload.filterSweepAmount,
                reverbTailAmount = payload.reverbTailAmount,
                dynamicDuckingAmount = payload.dynamicDuckingAmount,
            )
        }
    }

    override fun setFadeGain(gain: Float) {
        val safe = if (gain.isFinite()) gain.coerceIn(0f, 1f) else 1f
        lastFadeGain = safe
        if (!DesktopHiResEngine.supportsDynamicLoudness) return
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setFadeGain(safe)
        }
    }

    @Volatile private var currentVolume = 1.0f
    private var lastReportedEnginePositionMs = 0L

    // ============ 音效下发的去抖与 diff ============
    //
    // 拖 PEQ 推子时 UI 每帧都会调 [applyAudioEffect]，一帧一次全量下发等于
    // 「每个 16 ms 重建一次整条 biquad 链」：JNI 调用排队、系数在双缓冲里连续翻页，
    // 听感上就是拖动时的细碎咔哒。这里做两件事：
    //  1. **diff**：参数指纹没变就什么都不做（松手后 UI 仍会重复提交同一份配置）；
    //  2. **去抖**：两次下发之间至少间隔 [EFFECT_MIN_INTERVAL_MS]，且**保证尾包一定发出** ——
    //     直接「限流丢弃」会让推子停在中间值时最后一格永远不生效，那比咔哒更糟。
    private var lastPeqSignature: String? = null
    private var lastFxSignature: String? = null
    private var lastDynamicsSignature: String? = null
    private var lastPreampSignature: String? = null
    private var lastConvolverSignature: String? = null
    private var lastSpatialSignature: String? = null
    private var lastUpmixerSignature: String? = null
    private var lastLoudnessSignature: String? = null
    private var effectJob: Job? = null

    /** 上一次下发时刻（`System.nanoTime()` 的毫秒折算），只用于去抖间隔。 */
    @Volatile private var lastEffectDispatchAtMs = 0L

    private val seekTracker: PendingSeekTracker = PendingSeekTracker(
        enginePositionMs = { lastReportedEnginePositionMs },
        dispatchSeek = ::dispatchSeekToEngine,
    )

    /**
     * [PendingSeekTracker] 的下发回调。
     *
     * 起始位置 seek（装载曲目时的 startPositionMs）失败不提示用户，但排队的下一首已被
     * 取消，必须重新排回引擎；用户 seek 则直接作废排队，交给宿主重新决定下一首。
     * 放在独立方法里而不是写进 [seekTracker] 的初始化 lambda：后者会在自己的初始化
     * 表达式里引用尚未初始化的属性，属于编译器不报、IDE 标红的写法。
     */
    private fun dispatchSeekToEngine(target: Long): Boolean {
        val isStartSeek = seekTracker.pendingOrigin == SeekOrigin.START_POSITION
        val requeue = if (isStartSeek) lastQueuedNext else null
        if (!isStartSeek) {
            lastQueuedNext = null
            queuedMediaIds.entries.removeIf { it.value != currentMediaId }
        }
        hasQueuedNext = false
        val epoch = queueEpoch.incrementAndGet()
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            val seekOk = DesktopHiResEngine.seek(target / 1000.0)
            if (requeue != null && seekOk && queueEpoch.get() == epoch) {
                val requeued = enqueueOnEngineLocked(requeue.source, requeue.headers)
                if (requeued && queueEpoch.get() == epoch) {
                    hasQueuedNext = true
                }
            }
        }
        return true
    }

    init {
        DesktopHiResEngine.setExclusiveMode(isExclusive)
        val ready = DesktopHiResEngine.initEngine()
        if (!ready) {
            logger.warning("DesktopHiResEngine not initialized (library not found).")
            _state.value = PlatformPlaybackState.Error("Desktop Hi-Res native library not ready")
        } else {
            observeEngineEvents()
        }
    }

    private fun observeEngineEvents() {
        eventJob?.cancel()
        eventJob = scope.launch {
            DesktopHiResEngine.audioEvents.collect { event ->
                when (event) {
                    is DesktopAudioEvent.StateChanged -> handleStateChanged(event.state)
                    is DesktopAudioEvent.Progress -> handleProgress(event)
                    is DesktopAudioEvent.FormatChanged -> handleFormatChanged(event)
                    is DesktopAudioEvent.TrackEnded -> handleTrackEnded(event.path)
                    is DesktopAudioEvent.CrossfadeStarted -> handleNativeTransition(event.toPath)
                    is DesktopAudioEvent.NextTrackReady -> {
                        // NextTrackReady 仅表示下一首在原生队列中完成探测与排队（在 queueNext 成功后即时触发），
                        // 绝非换源事件。若在此处换源会导致当前曲播放数秒后 UI 提前跳到下一首。
                    }
                    is DesktopAudioEvent.Error -> handleError(event.message)
                }
            }
        }
    }

    private fun handleStateChanged(engineState: String) {
        // crossfading 是引擎双源淡化真正起手的瞬时信号，不是新的播放状态：转发给淡化控制器后直接返回，
        // 避免落入 else -> _state.value 把同一状态写回 StateFlow，也跳过下面的 Ended/Paused 守卫。
        if (engineState.equals("crossfading", ignoreCase = true)) {
            _nativeCrossfadeStartedEvents.tryEmit(Unit)
            return
        }
        val newState = when (engineState.lowercase()) {
            "playing" -> PlatformPlaybackState.Playing
            "paused" -> PlatformPlaybackState.Paused
            "buffering" -> PlatformPlaybackState.Buffering
            "idle", "stopped" -> PlatformPlaybackState.Idle
            else -> _state.value
        }
        // ⚠️ 引擎播完（无 gapless 队列）时先发 TrackEnded 紧跟 StateChanged(Stopped)
        // （engine.rs finished_rx 处理），StateFlow 合并快速赋值会让 Ended 被 Idle 吞掉
        // ⇒ PlaybackControllerImpl.onTrackEnded() 永远不触发、播完不切下一首。
        // 与 PlatformPlayer.android.kt 的 STATE_ENDED 保护同构：Ended 只能被
        // Playing/Buffering（新曲开始）覆写，不能被 Idle/Paused 吞掉。
        // 暂停/停止指令刚下发但尚未在引擎线程执行时，丢弃旧播放流程残留的 Buffering/Playing。
        if (pauseOrStopRequested &&
            (newState == PlatformPlaybackState.Buffering || newState == PlatformPlaybackState.Playing)
        ) {
            return
        }
        if (_state.value == PlatformPlaybackState.Ended &&
            (newState == PlatformPlaybackState.Idle || newState == PlatformPlaybackState.Paused)
        ) {
            return
        }
        // 出错后引擎可能紧跟上报 Idle；保留 Error，避免吞掉重试与错误提示。
        if (_state.value is PlatformPlaybackState.Error && newState == PlatformPlaybackState.Idle) {
            return
        }
        if (newState == PlatformPlaybackState.Playing) awaitingFreshProgress = false
        _state.value = newState
    }

    private fun handleProgress(event: DesktopAudioEvent.Progress) {
        val actualPosMs = (event.positionSecs * 1000.0).toLong()
        // 换曲后引擎尚未切到新源（load 到 PlayPrepared 生效之间）轮询到的仍是上一首的进度；
        // 若进度已明显回到新曲起始位置附近，解除屏蔽，避免因 Playing 事件丢失而永久停在缓冲中。
        if (awaitingFreshProgress &&
            _state.value == PlatformPlaybackState.Buffering &&
            seekTracker.targetMs == null
        ) {
            val nearStart = kotlin.math.abs(actualPosMs - lastLoadStartPosMs) <= 1_500L
            if (!nearStart) return
            awaitingFreshProgress = false
        }
        val durMs = (event.durationSecs * 1000.0).toLong()

        if (durMs > 0 && _durationMs.value != durMs) {
            _durationMs.value = durMs
        }
        // 仅记录引擎自报总长；未知时长不再作为原生淡化让位的必要条件（见 nativeCrossfadeReady）。
        if (durMs > 0) engineKnownDurationMs = durMs

        lastReportedEnginePositionMs = actualPosMs
        val isReady = _state.value == PlatformPlaybackState.Playing || _state.value == PlatformPlaybackState.Paused
        val isLoading = _state.value == PlatformPlaybackState.Buffering
        val tick = seekTracker.tick(actualPosMs, isReady, isLoading)

        when (tick) {
            is PendingSeekTracker.Tick.Hold -> _positionMs.value = tick.valueMs
            is PendingSeekTracker.Tick.Reached -> _positionMs.value = actualPosMs
            is PendingSeekTracker.Tick.GaveUp -> {
                _positionMs.value = tick.actualMs
                // 起始位置（恢复上次进度）失败是误报，不打扰用户 —— 见 [SeekOrigin]。
                if (tick.origin == SeekOrigin.USER) {
                    _seekFailures.tryEmit(SeekFailure(tick.targetMs, tick.actualMs))
                }
            }
            PendingSeekTracker.Tick.Idle -> _positionMs.value = actualPosMs
        }
    }

    private fun handleFormatChanged(event: DesktopAudioEvent.FormatChanged) {
        _formatInfo.value = AudioFormatInfo(
            codecName = event.codecName.ifEmpty { "PCM" },
            sampleRate = event.sampleRate,
            bitDepth = if (event.bitDepth > 0) event.bitDepth else 16,
            channels = if (event.channels > 0) event.channels else 2,
            bitrate = if (event.bitrate > 0) event.bitrate else null,
        )
    }

    private fun handleTrackEnded() {
        _state.value = PlatformPlaybackState.Ended
    }

    private fun handleTrackEnded(path: String) {
        if (isNativeQueuedTrackEnding(currentMediaId, queuedMediaIds, path)) return
        handleTrackEnded()
    }

    private fun handleNativeTransition(path: String) {
        val mediaId = resolveNativeTransitionMediaId(currentMediaId, queuedMediaIds, path) ?: return
        seekTracker.cancel()
        // 排队的下一首已被引擎提升为当前曲：总长与排队标记都属于上一首，必须作废。
        queueEpoch.incrementAndGet()
        awaitingFreshProgress = false
        pauseOrStopRequested = false
        lastLoadStartPosMs = 0L
        lastQueuedNext = null
        hasQueuedNext = false
        engineKnownDurationMs = 0L
        val previous = currentMediaId
        currentMediaId = mediaId
        queuedMediaIds.entries.removeIf { it.value != mediaId }
        _positionMs.value = 0L
        _nativeTrackTransitions.value = NativeTrackTransition(mediaId, previous, ++nativeTransitionSequence)
    }

    private fun handleError(message: String) {
        if (message.contains("seek", ignoreCase = true)) {
            logger.warning("Desktop Hi-Res seek error (non-fatal): $message")
            AppLog.flick(AppLog.Level.WARN, "DesktopHiResPlayer", "Seek error (non-fatal): $message")
            // 起始位置（恢复上次进度）失败是误报，不打扰用户 —— 见 [SeekOrigin]。
            if (seekTracker.pendingOrigin != SeekOrigin.START_POSITION) {
                _seekFailures.tryEmit(SeekFailure(seekTracker.targetMs ?: lastReportedEnginePositionMs, lastReportedEnginePositionMs))
            }
            return
        }
        logger.severe("Desktop Hi-Res engine error: $message")
        AppLog.flick(AppLog.Level.ERROR, "DesktopHiResPlayer", "Playback error: $message", "exclusive=$isExclusive")
        _state.value = PlatformPlaybackState.Error(message)
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        val loadEpoch = playbackEpoch.incrementAndGet()
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        // 换曲即失效：等新的 Progress / preload 再置位。
        engineKnownDurationMs = 0L
        hasQueuedNext = false
        currentMediaId = metadata?.id
        lastLoadRequest = LoadRequest(url, startPositionMs, headers, metadata)
        seekTracker.cancel()
        pauseOrStopRequested = false
        lastLoadStartPosMs = startPositionMs
        lastReportedEnginePositionMs = startPositionMs
        awaitingFreshProgress = true
        _durationMs.value = metadata?.durationMs ?: 0L
        _positionMs.value = startPositionMs
        _state.value = PlatformPlaybackState.Buffering

        loadResolved(url, startPositionMs, headers, metadata, expectedEpoch = loadEpoch)
    }

    private fun isStale(epoch: Long): Boolean = isReleased || playbackEpoch.get() != epoch

    private suspend fun loadResolved(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
        expectedEpoch: Long,
    ) {
        if (isStale(expectedEpoch)) return
        when (val resolved = resolvePlayablePath(url, headers, metadata)) {
            is ResolvedSource.Local -> startLocalPlayback(resolved.path, startPositionMs, expectedEpoch)

            is ResolvedSource.Stream -> {
                val streamOk = withContext(DesktopHiResEngine.engineDispatcher) {
                    !isStale(expectedEpoch) && DesktopHiResEngine.playUrl(resolved.url, resolved.headers)
                }
                if (isStale(expectedEpoch)) return
                if (streamOk) {
                    logger.info("Streaming directly (Range-seekable): ${resolved.url}")
                    AppLog.flick(
                        AppLog.Level.INFO,
                        "DesktopHiResPlayer",
                        "Direct stream opened (exclusive=$isExclusive): ${AppLog.sanitizeSource(resolved.url)}",
                        "startPosMs=$startPositionMs",
                    )
                    withContext(DesktopHiResEngine.engineDispatcher) {
                        if (!isStale(expectedEpoch)) replayEngineStateLocked()
                    }
                    if (!isStale(expectedEpoch) && startPositionMs > 0L) {
                        seekTracker.request(startPositionMs, engineReady = false, origin = SeekOrigin.START_POSITION)
                    }
                } else {
                    // 直连失败：在 engineDispatcher 外落盘回退，避免阻塞暂停/停止/切歌。
                    logger.warning("Direct streaming unavailable, falling back to local buffering: ${resolved.url}")
                    AppLog.flick(
                        AppLog.Level.WARN,
                        "DesktopHiResPlayer",
                        "Direct stream failed; falling back to local cache: ${AppLog.sanitizeSource(resolved.url)}",
                    )
                    val cached = localizer.cachedPath(resolved.cacheKey)
                    val local = cached ?: localizer.localize(
                        resolved.url, resolved.cacheKey, resolved.headers, resolved.meta,
                    )
                    if (isStale(expectedEpoch)) return
                    if (local != null) {
                        startLocalPlayback(local, startPositionMs, expectedEpoch)
                    } else {
                        _state.value = PlatformPlaybackState.Error(
                            "无法播放该网络音频：直连与本地缓冲均失败（${resolved.host}）",
                        )
                    }
                }
            }

            is ResolvedSource.Unavailable -> {
                if (isStale(expectedEpoch)) return
                println("[CPPlayer Hi-Res Player] Stream unavailable: ${resolved.reason}")
                _state.value = PlatformPlaybackState.Error(
                    "当前音频内核不支持直连网络流，且本地缓冲失败（${resolved.reason}）",
                )
            }
        }
    }

    private fun replayEngineStateLocked() {
        DesktopHiResEngine.setVolume(currentVolume)
        lastPlaybackSpeed?.let { speed ->
            if (DesktopHiResEngine.supportsExtendedFeatures) {
                DesktopHiResEngine.setPlaybackSpeed(speed)
            }
        }
        val cf = lastCrossfadeConfig
        if (cf != null && DesktopHiResEngine.supportsExtendedFeatures) {
            DesktopHiResEngine.setCrossfade(cf.first, cf.second / 1000f)
        }
        val curve = lastCrossfadeCurve
        if (curve != null && DesktopHiResEngine.supportsExtendedFeatures) {
            DesktopHiResEngine.setCrossfadeCurve(curve)
        }
        val enh = lastCrossfadeEnhancement
        if (enh != null && DesktopHiResEngine.supportsSmartCrossfadeDsp) {
            DesktopHiResEngine.setCrossfadeEnhancement(
                smartMode = enh.smartMode,
                equalPowerBlend = enh.equalPowerBlend,
                multibandAmount = enh.multibandAmount,
                filterSweepAmount = enh.filterSweepAmount,
                reverbTailAmount = enh.reverbTailAmount,
                dynamicDuckingAmount = enh.dynamicDuckingAmount,
            )
        }
        if (DesktopHiResEngine.supportsDynamicLoudness) {
            DesktopHiResEngine.setFadeGain(lastFadeGain)
        }
        val cfg = lastAudioEffectConfig
        if (cfg != null) {
            lastPeqSignature = null
            lastFxSignature = null
            lastDynamicsSignature = null
            lastPreampSignature = null
            lastConvolverSignature = null
            lastSpatialSignature = null
            lastUpmixerSignature = null
            lastLoudnessSignature = null
            dispatchAudioEffectLocked(cfg)
        }
    }

    private suspend fun startLocalPlayback(path: String, startPositionMs: Long, expectedEpoch: Long) {
        if (isStale(expectedEpoch)) return
        println("[CPPlayer Hi-Res Player] Playing physical path: $path")
        withContext(DesktopHiResEngine.engineDispatcher) {
            if (isStale(expectedEpoch)) return@withContext
            val ok = DesktopHiResEngine.play(path)
            if (isStale(expectedEpoch)) return@withContext
            AppLog.flick(
                if (ok) AppLog.Level.INFO else AppLog.Level.ERROR,
                "DesktopHiResPlayer",
                "Local playback open($ok, exclusive=$isExclusive): ${AppLog.sanitizeSource(path)}",
                "startPosMs=$startPositionMs",
            )
            if (!ok) {
                _state.value = PlatformPlaybackState.Error("Failed to open audio track in Desktop Hi-Res engine: $path")
            } else {
                replayEngineStateLocked()
                if (startPositionMs > 0L) {
                    seekTracker.request(startPositionMs, engineReady = false, origin = SeekOrigin.START_POSITION)
                }
            }
        }
    }

    /** [resolvePlayablePath] 的结论：优先直连流，缓存命中则播本地，旧引擎才落盘。 */
    private sealed interface ResolvedSource {
        data class Local(val path: String) : ResolvedSource
        data class Stream(
            val url: String,
            val headers: Map<String, String>,
            val cacheKey: String,
            val meta: SongCacheMeta,
            val host: String,
        ) : ResolvedSource
        data class Unavailable(val reason: String) : ResolvedSource
    }

    /**
     * 把 `load()` 收到的 URL 变成**引擎真能打开的东西**。
     *
     * - 本地路径 / 缓存命中 ⇒ [ResolvedSource.Local]（秒开、立刻可拖）；
     * - apiLevel ≥ 2 的 DLL ⇒ [ResolvedSource.Stream]，由 Rust 的 Range 数据源边下边播，
     *   **不再阻塞等待整首下载**；
     * - 旧 DLL（只会 `audio_play(PathBuf)`）⇒ 维持老的「先落盘再播」，
     *   落盘失败就明确报错，**绝不把 URL 原样喂给引擎**（那必然失败且报错误导）。
     */
    private suspend fun resolvePlayablePath(
        url: String,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ): ResolvedSource {
        val isHttp = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        if (!isHttp) return ResolvedSource.Local(url)

        val cacheKey = metadata?.cacheKey?.takeIf { it.isNotBlank() } ?: url
        val host = url.substringAfter("://").substringBefore('/').ifBlank { "unknown host" }
        val meta = SongCacheMeta(title = metadata?.title, artist = metadata?.artist)

        val cached = localizer.cachedPath(cacheKey)
        if (cached != null) {
            logger.info("Using cached local audio file: $cached")
            return ResolvedSource.Local(cached)
        }

        if (DesktopHiResEngine.supportsExtendedFeatures) {
            return ResolvedSource.Stream(url, headers, cacheKey, meta, host)
        }

        val localized = localizer.localize(url, cacheKey, headers, meta)
        return if (localized != null) {
            logger.info("Legacy engine: stream buffered to local file: $localized")
            ResolvedSource.Local(localized)
        } else {
            ResolvedSource.Unavailable(reason = host)
        }
    }

    override fun play() {
        if (isReleased) return
        pauseOrStopRequested = false
        val currentState = _state.value
        val req = lastLoadRequest
        if ((currentState == PlatformPlaybackState.Ended || currentState == PlatformPlaybackState.Idle) && req != null) {
            val epoch = playbackEpoch.incrementAndGet()
            lastLoadStartPosMs = 0L
            awaitingFreshProgress = true
            _state.value = PlatformPlaybackState.Buffering
            scope.launch {
                loadResolved(req.url, 0L, req.headers, req.metadata, expectedEpoch = epoch)
            }
            return
        }
        val resumeEpoch = playbackEpoch.get()
        scope.launch {
            val resumed = withContext(DesktopHiResEngine.engineDispatcher) {
                if (isReleased || playbackEpoch.get() != resumeEpoch) return@withContext true
                DesktopHiResEngine.resume()
            }
            if (!resumed && req != null && !isReleased && playbackEpoch.get() == resumeEpoch) {
                val resumePos = maxOf(_positionMs.value, lastReportedEnginePositionMs).coerceAtLeast(0L)
                lastLoadStartPosMs = resumePos
                awaitingFreshProgress = true
                _state.value = PlatformPlaybackState.Buffering
                loadResolved(req.url, resumePos, req.headers, req.metadata, expectedEpoch = resumeEpoch)
            }
        }
    }

    override fun pause() {
        pauseOrStopRequested = true
        val epoch = playbackEpoch.incrementAndGet()
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            if (isReleased || playbackEpoch.get() != epoch) return@launch
            DesktopHiResEngine.pause()
        }
    }

    override fun seekTo(positionMs: Long) {
        // ⚠️ 只有**时长已知**时才夹到时长内。旧写法是
        // `positionMs.coerceIn(0L, _durationMs.value.coerceAtLeast(0L))`，
        // 而时长在「引擎还没报 FormatChanged/Progress」或「曲目元信息没有 duration」时是 0
        // ⇒ coerceIn(0, 0) 恒等于 0，用户一拖进度条就被钉回开头，且 PendingSeekTracker
        // 会把这当成一次用户 seek 去和引擎对账，最终报一次假失败。
        val duration = _durationMs.value
        val clamped = if (duration > 0L) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val isReady = _state.value == PlatformPlaybackState.Playing || _state.value == PlatformPlaybackState.Paused
        seekTracker.request(clamped, isReady)
        _positionMs.value = clamped
    }

    override fun stop() {
        pauseOrStopRequested = true
        val epoch = playbackEpoch.incrementAndGet()
        seekTracker.cancel()
        awaitingFreshProgress = false
        lastReportedEnginePositionMs = 0L
        lastLoadStartPosMs = 0L
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        hasQueuedNext = false
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            if (isReleased || playbackEpoch.get() != epoch) return@launch
            DesktopHiResEngine.stop()
        }
        _state.value = PlatformPlaybackState.Idle
    }

    override fun release() {
        isReleased = true
        pauseOrStopRequested = true
        playbackEpoch.incrementAndGet()
        eventJob?.cancel()
        eventJob = null
        effectJob?.cancel()
        effectJob = null
        seekTracker.cancel()
        awaitingFreshProgress = false
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        hasQueuedNext = false
        // 在专属 JNI 线程上串行执行 stop + shutdownEngine，避免与队列里在途的 play/seek 竞争句柄。
        runCatching {
            kotlinx.coroutines.runBlocking(DesktopHiResEngine.engineDispatcher) {
                DesktopHiResEngine.stop()
                DesktopHiResEngine.shutdownEngine()
            }
        }
        _state.value = PlatformPlaybackState.Idle
    }

    override fun setVolume(volume: Float) {
        currentVolume = volume.coerceIn(0f, 1f)
        scope.launch(DesktopHiResEngine.engineDispatcher) {
            DesktopHiResEngine.setVolume(currentVolume)
        }
    }

    override fun getVolume(): Float = currentVolume

    /**
     * 应用音效配置（全量覆盖语义，内部做 diff + 去抖）。
     *
     * 参数怎么算、为什么这么算，全部在 [FlickPeqMapper] 里（可单测）。
     * 这里只负责「什么时候真的下发」：
     * - 指纹相同的重复提交直接返回 —— 设置页每次重组都会提交同一份配置；
     * - 指纹变了才排队，且与上一次下发至少间隔 [EFFECT_MIN_INTERVAL_MS]；
     * - 排队期间若又来了新配置，**取消旧任务、按最新那份重排**（尾包一定是最新值）。
     */
    override fun applyAudioEffect(config: AudioEffectConfig) {
        lastAudioEffectConfig = config
        if (!DesktopHiResEngine.isAvailable) return

        val typesSupported = DesktopHiResEngine.supportsFilterTypes
        val peq = if (config.enabled) {
            FlickPeqMapper.peqPlan(config.equalizer, config.tone, typesSupported)
        } else {
            FlickPeqMapper.PeqPlan.EMPTY
        }
        val spatialConvSupported = DesktopHiResEngine.supportsSpatialAndConvolver
        val fx = if (config.enabled) {
            FlickPeqMapper.fxPlan(config.mixer, normalizedFx = spatialConvSupported)
        } else {
            FlickPeqMapper.FxPlan.OFF
        }
        val dynamics = FlickPeqMapper.dynamicsPlan(
            leveling = config.leveling,
            compressor = config.compressor,
            limiter = config.limiter,
            overallEnabled = config.enabled,
        )
        val dynamicsSupported = DesktopHiResEngine.supportsExtendedFeatures
        val preampSupported = DesktopHiResEngine.supportsPreamp
        val upmixerSupported = DesktopHiResEngine.supportsUpmixer
        val peqSignature = peq.signature()
        val fxSignature = fx.signature()
        val dynamicsSignature = if (dynamicsSupported) dynamics.signature() else "unsupported"
        val preampSignature = if (preampSupported) {
            FlickPeqMapper.preampPlan(config).signature()
        } else {
            "unsupported"
        }
        val convolverSignature = if (spatialConvSupported) {
            FlickPeqMapper.convolverPlan(config.convolver, config.enabled).signature()
        } else {
            "unsupported"
        }
        val spatialSignature = if (spatialConvSupported) {
            FlickPeqMapper.spatialPlan(config.spatial, config.enabled).signature()
        } else {
            "unsupported"
        }
        val upmixerSignature = if (upmixerSupported) {
            FlickPeqMapper.upmixerPlan(config.spatial, config.enabled).signature()
        } else {
            "unsupported"
        }
        val loudnessSupported = DesktopHiResEngine.supportsDynamicLoudness
        val loudnessEnabled = config.enabled && config.enhancement.loudnessContourEnabled
        val loudnessAmount = (config.enhancement.loudnessContourPercent / 100f).coerceIn(0f, 1f)
        val loudnessFadeAware = config.enhancement.loudnessContourFadeAware
        val loudnessSignature = if (loudnessSupported) {
            "$loudnessEnabled:${(loudnessAmount * 1000).toInt()}:$loudnessFadeAware"
        } else {
            "unsupported"
        }
        if (peqSignature == lastPeqSignature &&
            fxSignature == lastFxSignature &&
            dynamicsSignature == lastDynamicsSignature &&
            preampSignature == lastPreampSignature &&
            convolverSignature == lastConvolverSignature &&
            spatialSignature == lastSpatialSignature &&
            upmixerSignature == lastUpmixerSignature &&
            loudnessSignature == lastLoudnessSignature
        ) return

        effectJob?.cancel()
        effectJob = scope.launch {
            val sinceLast = System.nanoTime() / 1_000_000L - lastEffectDispatchAtMs
            val waitMs = EFFECT_MIN_INTERVAL_MS - sinceLast
            if (waitMs > 0L) delay(waitMs)

            withContext(DesktopHiResEngine.engineDispatcher) {
                dispatchAudioEffectLocked(config)
            }
        }
    }

    private fun dispatchAudioEffectLocked(config: AudioEffectConfig) {
        val preamp = FlickPeqMapper.preampPlan(config)
        val preampSupported = DesktopHiResEngine.supportsPreamp
        val typesSupported = DesktopHiResEngine.supportsFilterTypes
        val peq = if (config.enabled) {
            FlickPeqMapper.peqPlan(config.equalizer, config.tone, typesSupported)
        } else {
            FlickPeqMapper.PeqPlan.EMPTY
        }
        val spatialConvSupported = DesktopHiResEngine.supportsSpatialAndConvolver
        val fx = if (config.enabled) {
            FlickPeqMapper.fxPlan(config.mixer, normalizedFx = spatialConvSupported)
        } else {
            FlickPeqMapper.FxPlan.OFF
        }
        val dynamics = FlickPeqMapper.dynamicsPlan(
            leveling = config.leveling,
            compressor = config.compressor,
            limiter = config.limiter,
            overallEnabled = config.enabled,
        )
        val dynamicsSupported = DesktopHiResEngine.supportsExtendedFeatures
        val upmixerSupported = DesktopHiResEngine.supportsUpmixer
        val convolver = FlickPeqMapper.convolverPlan(config.convolver, config.enabled)
        val spatial = FlickPeqMapper.spatialPlan(config.spatial, config.enabled)
        val upmixer = FlickPeqMapper.upmixerPlan(config.spatial, config.enabled)
        val preampSignature = if (preampSupported) preamp.signature() else "unsupported"
        val peqSignature = peq.signature()
        val fxSignature = fx.signature()
        val dynamicsSignature = if (dynamicsSupported) dynamics.signature() else "unsupported"
        val convolverSignature = if (spatialConvSupported) convolver.signature() else "unsupported"
        val spatialSignature = if (spatialConvSupported) spatial.signature() else "unsupported"
        val upmixerSignature = if (upmixerSupported) upmixer.signature() else "unsupported"

        // 前级先发：引擎按命令顺序应用，而它的语义就是「链首」—— 后发会让 EQ 先按未扣
        // 电平算一遍（同一帧内虽然听不出来，但配对录制抓到的"处理前"会差这一级）。
        if (preampSignature != lastPreampSignature) {
            // 旧库没有该符号时 [supportsPreamp] 为 false，这里整段跳过且不记指纹，
            // 换上新 DLL 后无需重启设置页即可生效。
            val applied = if (preampSupported) {
                DesktopHiResEngine.setPreampGain(if (preamp.active) preamp.gainDb else 0f)
            } else {
                true
            }
            // 引擎未 init 时 setPreampGain 返回 false：不锁死指纹，load() 时重放补发。
            if (applied) lastPreampSignature = preampSignature
        }

        if (peqSignature != lastPeqSignature) {
            // ⚠️ 只有**引擎真的接受了**才记指纹：引擎尚未 init（或 AudioEngineHandle 未建）时
            // setEqualizer 返回 false，此时不锁死指纹并在 load() 时由 replayEngineStateLocked 补发。
            val applied: Boolean = when {
                peq.active && typesSupported -> DesktopHiResEngine.setEqualizerV3(
                    enabled = true,
                    freqs = peq.freqsHz,
                    gains = peq.gainsDb,
                    qs = peq.qs,
                    types = peq.types,
                )
                peq.active -> DesktopHiResEngine.setEqualizer(
                    enabled = true,
                    freqs = peq.freqsHz,
                    gains = peq.gainsDb,
                    qs = peq.qs,
                )
                lastPeqSignature == null -> true
                typesSupported -> DesktopHiResEngine.setEqualizerV3(
                    enabled = false,
                    freqs = FloatArray(0),
                    gains = FloatArray(0),
                    qs = FloatArray(0),
                    types = IntArray(0),
                )
                else -> DesktopHiResEngine.setEqualizer(
                    enabled = false,
                    freqs = FloatArray(0),
                    gains = FloatArray(0),
                    qs = FloatArray(0),
                )
            }
            if (applied) lastPeqSignature = peqSignature
        }

        if (fxSignature != lastFxSignature) {
            val applied = if (fx.enabled || lastFxSignature != null) {
                DesktopHiResEngine.setFx(
                    enabled = fx.enabled,
                    balance = fx.balance,
                    damp = fx.damp,
                    filterHz = fx.filterHz,
                    delayMs = fx.delayMs,
                    size = fx.size,
                    mix = fx.mix,
                    feedback = fx.feedback,
                    width = fx.width,
                )
            } else {
                true
            }
            if (applied) lastFxSignature = fxSignature
        }

        if (dynamicsSupported && dynamicsSignature != lastDynamicsSignature) {
            val shouldDispatch = dynamics.compressorEnabled ||
                dynamics.limiterEnabled ||
                lastDynamicsSignature != null
            val applied = if (!shouldDispatch) {
                true
            } else {
                val compressorOk = DesktopHiResEngine.setCompressor(
                    enabled = dynamics.compressorEnabled,
                    thresholdDb = dynamics.thresholdDb,
                    ratio = dynamics.ratio,
                    attackMs = dynamics.attackMs,
                    releaseMs = dynamics.releaseMs,
                    makeupGainDb = dynamics.makeupGainDb,
                )
                val limiterOk = DesktopHiResEngine.setLimiter(
                    enabled = dynamics.limiterEnabled,
                    inputGainDb = dynamics.inputGainDb,
                    ceilingDb = dynamics.ceilingDb,
                    releaseMs = dynamics.limiterReleaseMs,
                )
                compressorOk && limiterOk
            }
            if (applied) lastDynamicsSignature = dynamicsSignature
        } else if (!dynamicsSupported) {
            if (lastDynamicsSignature != null && lastDynamicsSignature != "unsupported") {
                DesktopHiResEngine.setCompressor(
                    enabled = false,
                    thresholdDb = 0f,
                    ratio = 1f,
                    attackMs = 0f,
                    releaseMs = 0f,
                    makeupGainDb = 0f,
                )
                DesktopHiResEngine.setLimiter(
                    enabled = false,
                    inputGainDb = 0f,
                    ceilingDb = 0f,
                    releaseMs = 0f,
                )
            }
            lastDynamicsSignature = dynamicsSignature
        }

        if (spatialConvSupported && convolverSignature != lastConvolverSignature) {
            val shouldDispatch = convolver.active || lastConvolverSignature != null
            val applied = if (shouldDispatch) {
                DesktopHiResEngine.setConvolver(
                    enabled = convolver.enabled,
                    irPath = convolver.irPath,
                    mix = convolver.mix,
                    gainDb = convolver.gainDb,
                    normalize = convolver.normalize,
                )
            } else {
                true
            }
            if (applied) lastConvolverSignature = convolverSignature
        } else if (!spatialConvSupported) {
            lastConvolverSignature = convolverSignature
        }

        if (spatialConvSupported && spatialSignature != lastSpatialSignature) {
            val shouldDispatch = spatial.active || lastSpatialSignature != null
            val applied = if (shouldDispatch) {
                DesktopHiResEngine.setSpatial(
                    surroundEnabled = spatial.surroundEnabled,
                    surroundIntensity = spatial.surroundIntensity,
                    surroundRotationSpeed = spatial.surroundRotationSpeed,
                    panoramicEnabled = spatial.panoramicEnabled,
                    panoramicIntensity = spatial.panoramicIntensity,
                    panoramicAzimuth = spatial.panoramicAzimuth,
                    panoramicElevation = spatial.panoramicElevation,
                    crossfeedEnabled = spatial.crossfeedEnabled,
                    crossfeedLowCutHz = spatial.crossfeedLowCutHz,
                    crossfeedHighCutHz = spatial.crossfeedHighCutHz,
                    crossfeedAttenuationDb = spatial.crossfeedAttenuationDb,
                )
            } else {
                true
            }
            if (applied) lastSpatialSignature = spatialSignature
        } else if (!spatialConvSupported) {
            lastSpatialSignature = spatialSignature
        }

        if (upmixerSupported && upmixerSignature != lastUpmixerSignature) {
            val shouldDispatch = upmixer.active || lastUpmixerSignature != null
            val applied = if (shouldDispatch) {
                DesktopHiResEngine.setUpmixer(
                    enabled = upmixer.enabled,
                    layout = upmixer.layout,
                    stretch = upmixer.stretch,
                    quality = upmixer.quality,
                    mix = upmixer.mix,
                )
            } else {
                true
            }
            if (applied) lastUpmixerSignature = upmixerSignature
        } else if (!upmixerSupported) {
            lastUpmixerSignature = upmixerSignature
        }

        val loudnessSupported = DesktopHiResEngine.supportsDynamicLoudness
        val loudnessEnabled = config.enabled && config.enhancement.loudnessContourEnabled
        val loudnessAmount = (config.enhancement.loudnessContourPercent / 100f).coerceIn(0f, 1f)
        val loudnessFadeAware = config.enhancement.loudnessContourFadeAware
        val loudnessSignature = if (loudnessSupported) {
            "$loudnessEnabled:${(loudnessAmount * 1000).toInt()}:$loudnessFadeAware"
        } else {
            "unsupported"
        }
        if (loudnessSupported && loudnessSignature != lastLoudnessSignature) {
            val shouldDispatch = loudnessEnabled || lastLoudnessSignature != null
            val applied = if (shouldDispatch) {
                DesktopHiResEngine.setDynamicLoudness(
                    enabled = loudnessEnabled,
                    amount = loudnessAmount,
                    fadeAware = loudnessFadeAware,
                )
            } else {
                true
            }
            if (applied) lastLoudnessSignature = loudnessSignature
        } else if (!loudnessSupported) {
            lastLoudnessSignature = loudnessSignature
        }

        lastEffectDispatchAtMs = System.nanoTime() / 1_000_000L
    }
}
