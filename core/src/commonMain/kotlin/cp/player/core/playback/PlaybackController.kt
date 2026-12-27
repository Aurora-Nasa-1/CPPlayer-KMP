package cp.player.core.playback

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 前端播放控制的**唯一入口**。
 *
 * UI 只与此接口对话；内部由 [PlaybackControllerImpl] 实现，
 * 协调 [PlatformPlayer]（播放）+ [cp.player.core.music.UnifiedMusicSource]（取 URL/详情）
 * + 同一个 [cp.player.core.music.UnifiedMusicSource]（歌词/scrobble）。
 *
 * 前端禁止：直接调 [cp.player.core.music.UnifiedMusicSource]、做 Song ↔ MediaItem 转换、
 * 感知引擎类型、轮询位置。一切差异由此接口及其 StateFlow 屏蔽。
 */
interface PlaybackController {
    /** 完整渲染状态流。前端 collect 后直接渲染。 */
    val state: StateFlow<PlaybackUiState>

    /**
     * seek 最终没能生效的事件流（宽限期已过、乐观值已放弃）。
     *
     * 前端应据此提示用户。**不消费它**的话，一次失败的 seek 只能表现为
     * 「进度条自己弹回原位」——用户无法区分「我拖错了」和「这个音源不能定位」。
     * 是事件流不是状态：重新订阅时不该被重放。
     */
    val seekFailures: SharedFlow<SeekFailure>

    // ============ 单曲/队列 ============

    /** 播放单首曲目（替换当前队列，仅含此曲）。 */
    suspend fun play(mediaId: String) {
        playQueue(listOf(mediaId), startIndex = 0)
    }

    /** 播放指定曲目列表（替换队列），从 [startIndex] 起。 */
    suspend fun playQueue(mediaIds: List<String>, startIndex: Int = 0, sourceId: String? = null)

    /** Load a transferred queue at its starting position and await the requested playback state. */
    suspend fun takeOverQueue(
        mediaIds: List<String>,
        startIndex: Int,
        positionMs: Long,
        playWhenReady: Boolean,
    ): Boolean = false

    /** 设置队列但不立即播放。 */
    suspend fun setQueue(mediaIds: List<String>, startIndex: Int = 0, sourceId: String? = null)

    /**
     * 在当前队列尾部追加。
     *
     * 队列条目按 `mediaId` **唯一**（队列弹层用它做 LazyColumn 的 key）：
     * 已在队列里的同一首不会再追加。
     */
    suspend fun addToQueue(mediaId: String)

    /**
     * 「下一首播放」：插到**当前曲目之后**，本曲播完立刻轮到它。
     *
     * 随机模式下同样插在当前曲的下一个播放位（不是队列末尾 —— 电台/长队列里
     * 追加到末尾意味着几小时后才轮到，等于没加）。该曲已在队列其他位置时，
     * 等价于把它**移到**下一首，而不是重复添加。没有在播曲目时退化为普通追加。
     *
     * ⚠️ 刻意**不给默认实现**：默认成 `addToQueue` 会与本条语义完全相反，任何未覆写的
     * 实现 / 测试替身都会把「下一首播放」静默做成「追加队尾」。抽象化让编译器强制实现方
     * 表态（本仓唯一实现 [PlaybackControllerImpl] 已覆写）。
     */
    suspend fun addNextToQueue(mediaId: String)

    /** 从队列中移除指定索引；若移除的是当前曲目，按规则跳到下一首。 */
    suspend fun removeQueueItem(index: Int)

    /** 在队列内移动条目（拖拽重排），from 与 to 均为当前队列索引。 */
    suspend fun moveQueueItem(from: Int, to: Int)

    /** 清空队列并停止。 */
    suspend fun clearQueue()

    /** 跳到队列指定索引并播放。 */
    suspend fun playAt(index: Int)

    // ============ 播控 ============

    fun togglePlayPause()
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun skipNext()
    fun skipPrevious()
    fun setRepeatMode(mode: RepeatMode)
    fun toggleShuffle()

    // ============ 收藏 ============

    /** 当前账号已收藏的歌曲 ID 集合（裸资源 ID，非 mediaId）。未登录/未加载时为空集。 */
    val likedIds: StateFlow<Set<String>>

    /** 切换当前播放曲目的收藏状态（乐观更新，失败自动回滚）。 */
    suspend fun toggleFavorite()

    /** 切换指定 mediaId 曲目的收藏状态（供列表/弹层使用）。 */
    suspend fun toggleFavoriteFor(mediaId: String)

    /** 强制重新拉取收藏列表（登录/登出/切换账号后调用）。 */
    suspend fun refreshFavorites()

    // ============ 音质 ============

    /** 设置在线播放音质等级（standard/exhigh/lossless/hires…），作用于后续加载的曲目。 */
    fun setQuality(level: String)

    // ============ 预加载 ============

    /**
     * 设置是否开启下一首歌曲自动预加载。
     *
     * 默认空实现：测试假播放器与最小装配路径无需覆写。
     */
    fun setPreloadNext(enabled: Boolean) {}

    /**
     * 手动触发预加载下一首歌曲。
     *
     * 默认空实现。
     */
    fun preloadNext() {}

    /**
     * 设置是否把播放过的歌曲后台写入磁盘缓存。
     *
     * 默认空实现：测试假播放器与最小装配路径无需覆写。
     */
    fun setSongCacheEnabled(enabled: Boolean) {}

    // ============ 睡眠定时 ============

    /**
     * 设置睡眠定时：[minutes] > 0 表示 N 分钟后自动暂停；
     * 传 [SLEEP_AFTER_TRACK] 表示播完当前曲目后暂停。
     */
    fun setSleepTimer(minutes: Int)

    /** 取消睡眠定时。 */
    fun cancelSleepTimer()

    // ============ 歌词 ============

    /**
     * 从 [PlaybackUiState.lyrics] Flow 已合入主状态；
     * 此方法强制重新拉取当前曲目的歌词。
     */
    suspend fun refreshLyrics()

    /**
     * 使用 AI 为当前播放曲目的歌词生成逐行翻译。
     *
     * @param force 为 `true` 时忽略自动翻译总开关、已有译文跳过和同语种跳过策略，强制执行本次翻译。
     * @param targetLanguageOverride 可选目标语言代码覆盖（如 `"zh-Hans"` / `"en"`）。
     * @return 成功时返回本次新写入译文的歌词行/伴唱数。
     */
    suspend fun translateCurrentLyricsWithAi(
        force: Boolean = true,
        targetLanguageOverride: String? = null,
    ): Result<Int> = Result.failure(UnsupportedOperationException("当前播放器不支持 AI 歌词翻译"))

    /**
     * 原地更新指定曲目的展示元数据（与可选自定义歌词），不中断当前播放。
     *
     * 用于歌曲信息编辑、一键替换或外部编辑器（如 Lyrico）保存返回后的即时刷新。
     * 默认空实现，确保测试假实现无需改动。
     */
    fun updateTrackMetadata(
        mediaId: String,
        updated: cp.player.core.music.TrackSummary,
        overrideLyrics: String? = null,
    ) {}

    // ============ 音效 ============

    /**
     * 本平台对音效各能力的支持情况（见 [AudioEffectCapabilities]）。
     *
     * 由平台播放器直接透出。设置页据此**明示禁用**不支持的项，而不是让用户
     * 拖一个什么都不发生的滑杆（桌面 rodio 栈只有音量，没有效果链）。
     *
     * 默认 [AudioEffectCapabilities.NONE]：与 [setAudioEffect] 一样给默认实现，
     * 是为了让测试假播放器与最小装配路径**不必改动**
     * （与 [PlatformPlayer.audioEffectCapabilities] 同一套思路）。
     */
    val audioEffectCapabilities: AudioEffectCapabilities
        get() = AudioEffectCapabilities.NONE

    /**
     * 应用一份音效配置（全量覆盖）。见 [PlatformPlayer.applyAudioEffect] 的契约。
     *
     * 配置的**持久化不在这里**：写盘是前端的事（`AppModel` 读设置页的改动落盘），
     * 控制器只负责把当前配置作用到音频链上。这样重启后的恢复路径只有一条
     * （启动时读盘 → 调本方法），不会出现「控制器自己也记一份」的双份事实源。
     *
     * 默认空实现：不支持音效的实现无需覆写。
     */
    fun setAudioEffect(config: AudioEffectConfig) {}

    // ============ 播放速度 ============

    /**
     * 当前平台是否支持变速播放。
     *
     * 默认 false：测试假播放器、静止输出、Android 侧（未接变速）都不必实现。
     * 桌面 FlickEngine 在 apiLevel ≥ 2 时返回 true —— 与 `audioEffectCapabilities`
     * 同一套「先声明能力、再显示控件」的规矩，别让不支持的平台出现无效按钮。
     */
    val supportsPlaybackSpeed: Boolean get() = false

    /**
     * 设置播放速度，`1.0` = 原速，实现自行夹紧范围。不支持时静默忽略。
     *
     * 默认空实现，理由同 [setPreloadNext]。
     */
    fun setPlaybackSpeed(speed: Float) {}

    /** 当前平台是否支持独立变调（pitch shift）。不支持的引擎默认 false。 */
    val supportsPlaybackPitch: Boolean get() = false

    /**
     * 设置音高系数，`1.0` = 原调，实现自行夹紧范围（`0.5..2.0`）。不支持时静默忽略。
     */
    fun setPlaybackPitch(pitch: Float) {}

    // ============ 淡入淡出 ============

    /**
     * 应用一份淡入淡出配置。设置页改完调这里。
     *
     * 与 [setAudioEffect] 的区别：淡入淡出是**事件驱动**的（切歌 / 曲末才动），
     * 不是一条常驻的效果链，所以不存在"换曲后要重放"的问题 ——
     * 一次设置立刻生效到**下一次**过渡事件上。
     *
     * 默认空实现：让测试假播放器与最小装配路径不必改动。
     */
    fun setFade(config: FadeConfig) {}

    /** 当前生效的淡入淡出配置（设置页用来回填控件）。默认关闭。 */
    fun fadeConfiguration(): FadeConfig = FadeConfig.OFF

    /** 当前「当前曲 → 下一曲」计算出的智能混音方案（关闭或队列无下一首时为 null）。 */
    val smartMixPlan: StateFlow<cp.player.core.playback.smartmix.SmartMixPlan?>
        get() = NoSmartMixPlan

    /** 注入可选的外部歌曲情绪/风格提示（例如来自 AI 歌曲画像缓存）。 */
    fun setSmartMixMoodHintProvider(provider: (mediaId: String) -> cp.player.core.playback.smartmix.SongMoodHint?) {}

    /** 手动触发重算当前智能混音方案（如队列或情绪标签更新后）。 */
    fun refreshSmartMixPlan() {}

    // ============ 智能逐字歌词 (Beta) ============

    /**
     * 开启/关闭针对无逐字的标准 LRC 歌词的智能逐字合成 (Beta)。
     *
     * 默认空实现：支持该特性的控制器覆写。
     */
    fun setSmartKaraokeLrcEnabled(enabled: Boolean) {}

    /** 当前是否开启无逐字的标准 LRC 歌词智能逐字合成 (Beta)。默认关闭。 */
    val isSmartKaraokeLrcEnabled: Boolean get() = false

    // ============ 其它 ============

    val currentVolume: Float get() = 1f
    fun setVolume(volume: Float)
    fun release()

    /** 重载/热切换底层播放引擎（在用户更改音频内核设置后调用）。默认空实现。 */
    fun reloadEngine() {}

    /** 原地重新绑定输出路由（例如 Android USB 独占开关切换后无感重连）。默认空实现。 */
    fun reloadOutputRouting() {}

    /** 重新应用 Android 音频焦点策略配置。默认空实现。 */
    fun reloadAudioFocusPolicy() {}

    /** 空闲或暂停退后台/清理服务时释放独占音频资源（不影响暂停态）。默认空实现。 */
    fun releaseExclusiveAudioIfIdle() {}

    /** 后台/低内存时裁剪非活跃缓存（歌词缓存等），默认空实现。 */
    fun trimInMemoryCaches() {}

    // ============ 输出设备、信号路径、ReplayGain 与蓝牙延迟补偿 ============

    /** 当前是否处于独占直通模式（Windows WASAPI Exclusive / Android USB Exclusive）。 */
    val supportsExclusiveAudio: Boolean get() = false

    /** 当前是否正走 UAC2 USB 独占直通会话。 */
    val isUsbDirectActive: Boolean get() = false

    /** 当前是否已应用 Android 14+ Bit-Perfect Mixer。 */
    val isBitPerfectMixerActive: Boolean get() = false

    /** 当前 USB DAC 硬件状态快照（非 USB 独占模式为 null）。 */
    val usbHardwareStatus: UsbHardwareStatus? get() = null

    /** 设置首选输出设备 ID（空串表示跟随系统默认）。 */
    fun setPreferredOutputDevice(deviceId: String) {}

    /** 设置歌词/频谱延迟偏移补偿（ms，正值延后歌词以匹配蓝牙 A2DP 延迟）。 */
    fun setLyricLatencyOffsetMs(offsetMs: Int) {}

    /** 更新 ReplayGain 2.0 静态增益配置。 */
    fun setReplayGainConfig(config: ReplayGainConfig) {}

    /** 更新当前播放曲目的 ReplayGain / R128 标签。 */
    fun setCurrentTrackReplayGain(tags: ReplayGainTags?) {}

    /** 当前实际生效的 ReplayGain 增益（dB），供信号路径诊断展示。 */
    val activeReplayGainDb: Float get() = 0f

    /** 设置全局安全音量上限（10..100%）。 */
    fun setMaxSafeVolumePercent(percent: Int) {}

    /** 设置当前设备档案的安全音量上限（0.1..1.0）。 */
    fun setDeviceMaxVolumeLimit(limit: Float) {}

    /** 在切换输出设备或蓝牙唤醒前导保护时触发平滑音量渐入。 */
    fun applyVolumeRamp(durationMs: Long) {}

    companion object {
        /** [setSleepTimer] 特殊值：播完当前曲目后暂停。 */
        const val SLEEP_AFTER_TRACK = 0
    }
}

private val NoSmartMixPlan: StateFlow<cp.player.core.playback.smartmix.SmartMixPlan?> =
    kotlinx.coroutines.flow.MutableStateFlow(null)
