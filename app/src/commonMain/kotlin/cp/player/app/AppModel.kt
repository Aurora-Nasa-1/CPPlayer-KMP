package cp.player.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.notify.MessageNotifyPrefs
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialCapabilities
import cp.player.app.presentation.SocialFeature
import cp.player.app.repository.AuthRepository
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.MusicRepositoryProvider
import cp.player.app.repository.SocialRepository
import cp.player.app.shortcut.ShortcutAction
import cp.player.app.shortcut.ShortcutBinding
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.theme.AppFontFace
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.ColorSource
import cp.player.app.ui.theme.CpPaletteStyle
import cp.player.app.ui.theme.CustomBackgroundScope
import cp.player.app.ui.theme.FluidBackgroundStyle
import cp.player.app.ui.theme.PlayerCoverScope
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.util.UiEvents
import cp.player.app.version.AppVersion
import cp.player.app.widget.NowPlayingWidgetCoordinator
import cp.player.core.BackendResult
import cp.player.core.BackendState
import cp.player.core.ImportResult
import cp.player.core.MusicBackend
import cp.player.core.api.LyricsSourceMode
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.LocalServerStatus
import cp.player.core.control.OutputMode
import cp.player.core.control.PushResult
import cp.player.core.download.DownloadConfig
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualPromptMode
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.DailyAgg
import cp.player.core.insights.InsightsSummary
import cp.player.core.insights.PlayRecord
import cp.player.core.listentogether.HeartbeatInfo
import cp.player.core.listentogether.ListenTogetherEngine
import cp.player.core.listentogether.ListenTogetherState
import cp.player.core.listentogether.SdkListenTogetherBackend
import cp.player.core.lyricpush.LiveUpdateDisplayMode
import cp.player.core.lyricpush.LiveUpdateSecondaryMode
import cp.player.core.lyricpush.LyricContentMode
import cp.player.core.lyricpush.LyricPushConfig
import cp.player.core.lyricpush.LyricSecondaryMode
import cp.player.core.lyricpush.OPlusLyricMode
import cp.player.core.lyricpush.XiaomiSuperIslandConfig
import cp.player.core.lyrics.LyricsSourceRegistry
import cp.player.core.monitor.HealthMonitor
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.AndroidAudioFocusConfig
import cp.player.core.playback.AudioEffectCapabilities
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.PlaybackTempoPitchConfig
import cp.player.core.playback.AutoPlayCustomType
import cp.player.core.playback.AutoPlayMode
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.EqualizerWidthMode
import cp.player.core.playback.FadeConfig
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.UserEqualizerPreset
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.LegacyProviderModule
import cp.player.core.provider.ProviderCookieStorage
import cp.player.core.scrobble.ScrobbleHub
import cp.player.core.sync.DeviceIdentity
import cp.player.core.sync.DiscoveryStats
import cp.player.core.sync.PeerState
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * 诊断页只读视图类型（转发 [HealthMonitor] 的嵌套类型）。
 *
 * UI 一律 import 这两个别名，不直接 import `core.monitor.*`——
 * 边界规则见 docs/dev/ARCHITECTURE.md §3.2。
 */
typealias HealthLevel = HealthMonitor.HealthLevel
typealias ApiCallRecord = HealthMonitor.ApiCallRecord

/**
 * 应用顶层服务定位器。
 *
 * 各子域状态与持久化实现按职责拆至 `AppAppearanceStore`、`AppUiPrefsStore`、
 * `AppPlaybackPrefsStore`、`AppConnectivityStore`、`AppDownloadController`、
 * `AppAccountController`、`AppHistoryController`、`AppInsightsController` 与 `AppLanSyncController`，
 * 这里保留统一的对外访问门面与后端/Provider 生命周期编排。
 */
object AppModel {

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    /** AppModel 内部协程域（资料/收藏刷新等后台任务）。 */
    val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val backend: MusicBackend get() = MusicBackend.instance
    val backendState: StateFlow<BackendState> get() = backend.stateFlow

    private val fallbackActiveProviderFlow = MutableStateFlow<BackendProvider?>(null)
    val activeProviderFlow: StateFlow<BackendProvider?>
        get() = runCatching { backend.activeProviderFlow }.getOrDefault(fallbackActiveProviderFlow)

    private val fallbackSdkSessionChanges = MutableStateFlow(0L)
    val sdkSessionChanges: StateFlow<Long>
        get() = runCatching { backend.sdkSessionChanges }.getOrDefault(fallbackSdkSessionChanges)

    private val _socialCapabilities = MutableStateFlow(SocialCapabilities())
    internal val socialCapabilities: StateFlow<SocialCapabilities> by lazy {
        modelScope.launch {
            combine(
                activeProviderFlow, sourceGeneration, accountGeneration, sdkSessionChanges,
            ) { provider, source, account, sessionRevision ->
                SocialCapabilities(
                    provider = provider,
                    sourceGeneration = source,
                    accountGeneration = account,
                    sessionRevision = sessionRevision,
                )
            }.collectLatest { session ->
                _socialCapabilities.value = session
                if (session.provider == null) return@collectLatest
                val operations = try {
                    backend.activeSdkCapabilities()
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (error: Exception) {
                    println("SDK capability lookup failed: ${session.provider.id}@${session.provider.version}: ${error::class.simpleName}")
                    null
                }
                currentCoroutineContext().ensureActive()
                if (activeProviderFlow.value !== session.provider ||
                    sourceGeneration.value != session.sourceGeneration ||
                    accountGeneration.value != session.accountGeneration ||
                    sdkSessionChanges.value != session.sessionRevision
                ) return@collectLatest
                _socialCapabilities.value = session.copy(operations = operations, failed = operations == null)
                refreshUnreadMessages()
            }
        }
        _socialCapabilities.asStateFlow()
    }

    internal fun socialAvailability(feature: SocialFeature): SocialAvailability =
        feature.availability(
            activeProviderFlow.value, backendState.value, socialCapabilities.value,
            sourceGeneration.value, accountGeneration.value, sdkSessionChanges.value,
        )

    fun activeProviderSupports(capability: String): Boolean =
        activeProvider()?.isFeatureAvailable(capability) ?: true

    private val _sourceGeneration = MutableStateFlow(0)
    val sourceGeneration: StateFlow<Int> = _sourceGeneration.asStateFlow()

    private fun bumpSourceGeneration() {
        _sourceGeneration.value += 1
        clearUnreadMessages()
    }

    private val _accountGeneration = MutableStateFlow(0)
    val accountGeneration: StateFlow<Int> = _accountGeneration.asStateFlow()

    private fun bumpAccountGeneration() { _accountGeneration.value += 1 }

    data class PlaylistChangeEvent(
        val playlistId: Long? = null,
        val resourceId: String? = playlistId?.toString(),
    )

    private val _playlistGeneration = MutableStateFlow(0)
    val playlistGeneration: StateFlow<Int> = _playlistGeneration.asStateFlow()

    private val _playlistEvents = MutableSharedFlow<PlaylistChangeEvent>(extraBufferCapacity = 16)
    val playlistEvents: SharedFlow<PlaylistChangeEvent> = _playlistEvents.asSharedFlow()

    fun notifyPlaylistChanged(playlistId: Long? = null) {
        _playlistGeneration.value += 1
        _playlistEvents.tryEmit(PlaylistChangeEvent(playlistId))
    }

    fun notifyPlaylistChanged(resourceId: String) {
        _playlistGeneration.value += 1
        _playlistEvents.tryEmit(PlaylistChangeEvent(resourceId.toLongOrNull(), resourceId))
    }

    private val _albumFavoriteGeneration = MutableStateFlow(0)
    val albumFavoriteGeneration: StateFlow<Int> = _albumFavoriteGeneration.asStateFlow()

    @Volatile
    private var lastChangedAlbumId: Long? = null
    @Volatile
    private var lastChangedAlbumResourceId: String? = null

    fun isLastChangedByResource(albumId: String?): Boolean =
        albumId != null && lastChangedAlbumResourceId == albumId

    fun notifyAlbumFavoriteResourceChanged(albumId: String) {
        lastChangedAlbumResourceId = albumId
        lastChangedAlbumId = albumId.toLongOrNull()
        _albumFavoriteGeneration.value += 1
    }

    fun isLastChangedBySelf(albumId: Long?): Boolean =
        albumId != null && lastChangedAlbumId == albumId

    fun notifyAlbumFavoriteChanged(albumId: Long? = null) {
        lastChangedAlbumId = albumId
        lastChangedAlbumResourceId = albumId?.toString()
        _albumFavoriteGeneration.value += 1
    }

    val state: BackendState get() = backend.state
    val isFirstRun: Boolean get() = backend.getAvailableProviders().isEmpty()
    val cookieStorage: ProviderCookieStorage get() = backend.cookieStorage

    /** 全局设置存储（按目录+namespace 共享单例，避免互相回写覆盖）。 */
    val settings: SettingsStorage by lazy { defaultSettingsStorage() }

    private val musicRepositoryProvider by lazy {
        MusicRepositoryProvider { backend.unifiedSource }
    }
    val musicRepository: MusicRepository get() = musicRepositoryProvider.get()

    fun trimMemoryForBackground() {
        runCatching { playback.trimInMemoryCaches() }
        runCatching { backend.trimProviderHostCaches() }
        modelScope.launch { runCatching { musicRepository.trimReadCachesForLowMemory() } }
    }

    val socialRepository: SocialRepository
        get() {
            val capabilities = _socialCapabilities.value
            return SocialRepository(backend.unifiedSource) { operation ->
                val provider = capabilities.provider
                if (provider != null && operation in capabilities.operations.orEmpty()) {
                    println("SDK operation declared but unsupported: ${provider.id}@${provider.version} $operation")
                }
            }
        }

    val authRepository: AuthRepository
        get() = AuthRepository(backend.unifiedSource, activeProvider()?.defaultCountryCode)

    val sleepAfterTrack: Int get() = PlaybackController.SLEEP_AFTER_TRACK

    fun activeProviderId(): String = runCatching { backend.activeProviderId() }.getOrDefault("default")

    fun toMediaId(idOrMediaId: String, providerId: String? = null): String {
        val provider = providerId?.takeIf { it.isNotBlank() } ?: activeProviderId()
        return CPMediaId.toCanonicalMediaId(idOrMediaId, providerId = provider)
    }

    fun toRawTrackId(idOrMediaId: String): String = CPMediaId.toRawResourceId(idOrMediaId)

    fun toMvMediaId(mvId: Long, providerId: String? = null, trackId: String? = null): String {
        val trackProvider = trackId?.let { CPMediaId.parseOrNull(it)?.providerId }
            ?.takeIf { it.isNotBlank() && it != "local" }
        val provider = providerId?.takeIf { it.isNotBlank() && it != "local" }
            ?: trackProvider
            ?: activeProviderId()
        return "$provider://mv/$mvId"
    }

    fun isTrackLiked(idOrMediaId: String, likedIds: Set<String>): Boolean {
        if (idOrMediaId.isBlank() || CPMediaId.isLocal(idOrMediaId)) return false
        val rawId = toRawTrackId(idOrMediaId)
        return rawId.isNotBlank() && rawId in likedIds
    }

    val health: HealthMonitor get() = backend.health
    val playback: PlaybackController get() = backend.playbackController

    val listenTogether: ListenTogetherEngine by lazy {
        ListenTogetherEngine(
            backend = SdkListenTogetherBackend(backend.unifiedSource),
            scope = modelScope,
            myUserId = { userProfileFlow.value?.uid ?: 0L },
            heartbeatInfo = {
                val snapshot = playback.state.value
                val parsed = snapshot.currentTrack?.let { runCatching { CPMediaId.parse(it.id) }.getOrNull() }
                if (parsed == null || parsed.providerId != backend.activeProviderId()) null
                else HeartbeatInfo(
                    songId = parsed.resourceId,
                    isPlaying = snapshot.isPlaying,
                    progressMs = snapshot.positionMs,
                )
            },
            playback = backend.playbackController,
            bareSongIdOf = { mediaId ->
                runCatching { CPMediaId.parse(mediaId) }.getOrNull()
                    ?.takeIf { it.providerId == backend.activeProviderId() && it.resourceType == "song" }
                    ?.resourceId
            },
            mediaIdForSong = { songId -> "${backend.activeProviderId()}://song/$songId" },
        ).also { engine ->
            modelScope.launch {
                backend.unifiedSource.accountChanges.collect { engine.resetSession() }
            }
        }
    }

    val listenTogetherState: StateFlow<ListenTogetherState> get() = listenTogether.state

    fun playTrackClicked(mediaId: String, defaultPlay: suspend () -> Unit) {
        val lt = listenTogetherState.value
        if (lt.inRoom && listenTogether.followEnabled && playbackPrefs.listenTogetherAddNextPref.value) {
            modelScope.launch {
                runCatching { playback.addNextToQueue(mediaId) }
                UiEvents.notify(strings().social.together.addedToNextToast)
            }
        } else {
            modelScope.launch { defaultPlay() }
        }
    }

    fun markInitialized() {
        uiPrefs._onboardingDone.value = OnboardingVersionPolicy.resolveAndMigrateOnStartup(
            storage = settings,
            currentVersionName = AppVersion.versionName,
        )
        _initialized.value = true
        trackMetadata.attachLyricoListener()
        NowPlayingWidgetCoordinator.start()
    }

    fun retryBackendBootstrap() {
        if (backend.state is BackendState.Error) {
            if (backend.retryActivation() is BackendResult.Success) {
                onActiveProviderActivated(syncQuality = true)
            }
        }
        _initialized.value = true
    }

    // ============ 子域控制器 ============

    private val appearance by lazy {
        AppAppearanceStore(::settings, modelScope, ::playback)
    }

    private val uiPrefs by lazy {
        AppUiPrefsStore(::settings, ::playback) { enabled ->
            if (enabled) clearUnreadMessages() else refreshUnreadMessages()
        }
    }

    private val playbackPrefs by lazy {
        AppPlaybackPrefsStore(::settings, ::backend, modelScope, ::activeProvider, ::musicRepository) { toMediaId(it) }
    }

    private val audioOutput by lazy {
        AppAudioOutputStore(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            scope = modelScope,
            audioEffectProvider = { playbackPrefs.audioEffect() },
            applyAudioEffect = { playbackPrefs.setAudioEffect(it) },
            isAndroidExclusiveActive = {
                cp.player.core.license.VipLicenseManager.isVipActive &&
                    playbackPrefs.audioEnginePref.read() == cp.player.core.playback.PlaybackSessionSettings.ENGINE_FLICK_HIRES
            },
        )
    }

    private val connectivity by lazy {
        AppConnectivityStore(::settings, ::backend, modelScope)
    }

    private val downloadController by lazy {
        AppDownloadController(::settings, ::backend, modelScope, ::activeProviderId, ::playbackQuality)
    }

    private val accountController by lazy {
        AppAccountController(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            scope = modelScope,
            activeProvider = ::activeProvider,
            activeProviderId = ::activeProviderId,
            sourceGeneration = ::sourceGeneration,
            bumpAccountGeneration = ::bumpAccountGeneration,
            hideMessagesEntry = ::hideMessagesEntry,
            socialAvailability = ::socialAvailability,
            socialRepositoryProvider = ::socialRepository,
            onClearAccountLocalData = {
                clearRecentTracks()
                clearSearchHistory()
                runCatching { clearListeningRecords() }
            },
        )
    }

    private val historyController: AppHistoryController by lazy {
        AppHistoryController(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            scope = modelScope,
            activeProviderId = ::activeProviderId,
            toMediaId = ::toMediaId,
            musicRepositoryProvider = ::musicRepository,
            inListenTogetherRoom = { listenTogetherState.value.inRoom },
            stringsProvider = ::strings,
            onRecentEnrichedTriggerCovers = { insightsController.triggerCoverEnrich(null) },
        )
    }

    private val insightsController: AppInsightsController by lazy {
        AppInsightsController(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            scope = modelScope,
            activeProviderFlow = ::activeProviderFlow,
            sdkSessionChanges = ::sdkSessionChanges,
            activeProviderId = ::activeProviderId,
            recentTracksSnapshot = { historyController.recentTracksSnapshot() },
            stringsProvider = ::strings,
        )
    }

    private val lanSyncController by lazy {
        AppLanSyncController(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            scope = modelScope,
            streamPortProvider = { localServerConfig().streamPort },
            insightsProvider = { insightsController },
        )
    }

    private val dlnaController by lazy {
        AppDlnaController(
            backendProvider = ::backend,
            scope = modelScope,
        )
    }

    // ============ 主题、语言与背景 ============

    val themeModeFlow: StateFlow<ThemeMode> get() = appearance.themeModePref.flow
    fun themeMode(): ThemeMode = appearance.themeModePref.read()
    fun setThemeMode(mode: ThemeMode) = appearance.themeModePref.set(mode)

    val appLanguageFlow: StateFlow<AppLanguage> get() = appearance.appLanguagePref.flow
    fun appLanguage(): AppLanguage = appearance.appLanguagePref.read()
    fun setAppLanguage(language: AppLanguage) = appearance.appLanguagePref.set(language)
    fun strings(): CpStrings = CpStrings.of(appLanguage())

    val colorSourceFlow: StateFlow<ColorSource> get() = appearance.colorSourcePref.flow
    fun colorSource(): ColorSource = appearance.colorSourcePref.read()
    fun setColorSource(source: ColorSource) = appearance.colorSourcePref.set(source)

    val fixedColorPresetIdFlow: StateFlow<String> get() = appearance.fixedColorPresetPref.flow
    fun fixedColorPresetId(): String = appearance.fixedColorPresetPref.read()
    fun setFixedColorPresetId(id: String) = appearance.fixedColorPresetPref.set(id)

    val paletteStyleFlow: StateFlow<CpPaletteStyle> get() = appearance.paletteStylePref.flow
    fun paletteStyle(): CpPaletteStyle = appearance.paletteStylePref.read()
    fun setPaletteStyle(style: CpPaletteStyle) = appearance.paletteStylePref.set(style)

    val playerCoverScopeFlow: StateFlow<PlayerCoverScope> get() = appearance.playerCoverScopePref.flow
    fun playerCoverScope(): PlayerCoverScope = appearance.playerCoverScopePref.read()
    fun setPlayerCoverScope(scope: PlayerCoverScope) = appearance.playerCoverScopePref.set(scope)

    val coverSeedFlow: StateFlow<Color?> get() = appearance.coverSeedFlow
    val currentCoverFluidPalette: StateFlow<List<Color>?> get() = appearance.currentCoverFluidPalette
    val wallpaperSeedFlow: StateFlow<Color?> get() = appearance.wallpaperSeedFlow

    val pureBlackFlow: StateFlow<Boolean> get() = appearance.pureBlackPref.flow
    fun pureBlack(): Boolean = appearance.pureBlackPref.read()
    fun setPureBlack(enabled: Boolean) = appearance.pureBlackPref.set(enabled)

    val smoothCornersFlow: StateFlow<Boolean> get() = appearance.smoothCornersPref.flow
    fun smoothCorners(): Boolean = appearance.smoothCornersPref.read()
    fun setSmoothCorners(enabled: Boolean) = appearance.smoothCornersPref.set(enabled)

    val desktopContextMenuLargeFlow: StateFlow<Boolean> get() = appearance.desktopContextMenuLargePref.flow
    fun desktopContextMenuLarge(): Boolean = appearance.desktopContextMenuLargePref.read()
    fun setDesktopContextMenuLarge(enabled: Boolean) = appearance.desktopContextMenuLargePref.set(enabled)

    val fluidBackgroundFlow: StateFlow<Boolean> get() = appearance.fluidBackgroundPref.flow
    fun fluidBackground(): Boolean = appearance.fluidBackgroundPref.read()
    fun setFluidBackground(enabled: Boolean) = appearance.fluidBackgroundPref.set(enabled)

    val fluidBackgroundStyleFlow: StateFlow<FluidBackgroundStyle> get() = appearance.fluidBackgroundStylePref.flow
    fun setFluidBackgroundStyle(style: FluidBackgroundStyle) = appearance.fluidBackgroundStylePref.set(style)

    val fluidBackgroundDarkOverlayFlow: StateFlow<Boolean> get() = appearance.fluidBackgroundDarkOverlayPref.flow
    fun setFluidBackgroundDarkOverlay(enabled: Boolean) = appearance.fluidBackgroundDarkOverlayPref.set(enabled)

    val fluidBackgroundFollowPlayerFlow: StateFlow<Boolean> get() = appearance.fluidBackgroundFollowPlayerPref.flow
    fun fluidBackgroundFollowPlayer(): Boolean = appearance.fluidBackgroundFollowPlayerPref.read()
    fun setFluidBackgroundFollowPlayer(enabled: Boolean) = appearance.fluidBackgroundFollowPlayerPref.set(enabled)

    val desktopPlayerVolumeVisibleFlow: StateFlow<Boolean> get() = appearance.desktopPlayerVolumeVisiblePref.flow
    fun setDesktopPlayerVolumeVisible(visible: Boolean) = appearance.desktopPlayerVolumeVisiblePref.set(visible)
    val desktopPlayerSpectrumVisibleFlow: StateFlow<Boolean> get() = appearance.desktopPlayerSpectrumVisiblePref.flow
    fun setDesktopPlayerSpectrumVisible(visible: Boolean) = appearance.desktopPlayerSpectrumVisiblePref.set(visible)

    val desktopPlayerExpressiveStyleFlow: StateFlow<Boolean> get() = appearance.desktopPlayerExpressiveStylePref.flow
    fun setDesktopPlayerExpressiveStyle(expressive: Boolean) = appearance.desktopPlayerExpressiveStylePref.set(expressive)

    val fluidBackgroundFpsFlow: StateFlow<Int> get() = appearance.fluidBackgroundFpsPref.flow
    fun fluidBackgroundFps(): Int = appearance.fluidBackgroundFpsPref.read()
    fun setFluidBackgroundFps(fps: Int) = appearance.fluidBackgroundFpsPref.set(fps)

    val customBackgroundEnabledFlow: StateFlow<Boolean> get() = appearance.customBackgroundEnabledPref.flow
    fun customBackgroundEnabled(): Boolean = appearance.customBackgroundEnabledPref.read()
    fun setCustomBackgroundEnabled(enabled: Boolean) = appearance.customBackgroundEnabledPref.set(enabled)

    val customBackgroundScopeFlow: StateFlow<CustomBackgroundScope> get() = appearance.customBackgroundScopePref.flow
    fun customBackgroundScope(): CustomBackgroundScope = appearance.customBackgroundScopePref.read()
    fun setCustomBackgroundScope(scope: CustomBackgroundScope) = appearance.customBackgroundScopePref.set(scope)

    val customBackgroundPlayerImagePathFlow: StateFlow<String?> get() = appearance.customBackgroundPlayerImagePathFlow
    val customBackgroundInterfaceImagePathFlow: StateFlow<String?> get() = appearance.customBackgroundInterfaceImagePathFlow
    fun customBackgroundPlayerImagePath(): String? = appearance.customBackgroundPlayerImagePath()
    fun setCustomBackgroundPlayerImagePath(path: String?) = appearance.setCustomBackgroundPlayerImagePath(path)
    fun customBackgroundInterfaceImagePath(): String? = appearance.customBackgroundInterfaceImagePath()
    fun setCustomBackgroundInterfaceImagePath(path: String?) = appearance.setCustomBackgroundInterfaceImagePath(path)

    val customBackgroundColorExtractScopeFlow: StateFlow<CustomBackgroundScope> get() = appearance.customBackgroundColorExtractScopeFlow
    val customBackgroundColorExtractFlow: StateFlow<Boolean> get() = appearance.customBackgroundColorExtractFlow
    fun customBackgroundColorExtractScope(): CustomBackgroundScope = appearance.customBackgroundColorExtractScope()
    fun setCustomBackgroundColorExtractScope(scope: CustomBackgroundScope) = appearance.setCustomBackgroundColorExtractScope(scope)
    fun customBackgroundColorExtract(): Boolean = appearance.customBackgroundColorExtract()
    fun setCustomBackgroundColorExtract(enabled: Boolean) = appearance.setCustomBackgroundColorExtract(enabled)

    val customBackgroundSplitTuningFlow: StateFlow<Boolean> get() = appearance.customBackgroundSplitTuningPref.flow
    fun customBackgroundSplitTuning(): Boolean = appearance.customBackgroundSplitTuningPref.read()
    fun setCustomBackgroundSplitTuning(enabled: Boolean) = appearance.customBackgroundSplitTuningPref.set(enabled)

    val customBackgroundInterfaceSeedFlow: StateFlow<Color?> get() = appearance.customBackgroundInterfaceSeedFlow
    val customBackgroundPlayerSeedFlow: StateFlow<Color?> get() = appearance.customBackgroundPlayerSeedFlow
    val customBackgroundPlayerColorSourcePathFlow: StateFlow<String?> get() = appearance.customBackgroundPlayerColorSourcePathFlow

    val customBackgroundDimFlow: StateFlow<Float> get() = appearance.customBackgroundDimPref.flow
    fun customBackgroundDim(): Float = appearance.customBackgroundDimPref.read()
    fun previewCustomBackgroundDim(dim: Float) = appearance.customBackgroundDimPref.preview(dim)
    fun setCustomBackgroundDim(dim: Float) = appearance.customBackgroundDimPref.set(dim)

    val customBackgroundBlurFlow: StateFlow<Float> get() = appearance.customBackgroundBlurPref.flow
    fun customBackgroundBlur(): Float = appearance.customBackgroundBlurPref.read()
    fun previewCustomBackgroundBlur(blur: Float) = appearance.customBackgroundBlurPref.preview(blur)
    fun setCustomBackgroundBlur(blur: Float) = appearance.customBackgroundBlurPref.set(blur)

    val customBackgroundPlayerDimFlow: StateFlow<Float> get() = appearance.customBackgroundPlayerDimPref.flow
    fun customBackgroundPlayerDim(): Float = appearance.customBackgroundPlayerDimPref.read()
    fun previewCustomBackgroundPlayerDim(dim: Float) = appearance.customBackgroundPlayerDimPref.preview(dim)
    fun setCustomBackgroundPlayerDim(dim: Float) = appearance.customBackgroundPlayerDimPref.set(dim)

    val customBackgroundPlayerBlurFlow: StateFlow<Float> get() = appearance.customBackgroundPlayerBlurPref.flow
    fun customBackgroundPlayerBlur(): Float = appearance.customBackgroundPlayerBlurPref.read()
    fun previewCustomBackgroundPlayerBlur(blur: Float) = appearance.customBackgroundPlayerBlurPref.preview(blur)
    fun setCustomBackgroundPlayerBlur(blur: Float) = appearance.customBackgroundPlayerBlurPref.set(blur)

    val customBackgroundGlassFlow: StateFlow<Boolean> get() = appearance.customBackgroundGlassPref.flow
    fun customBackgroundGlass(): Boolean = appearance.customBackgroundGlassPref.read()
    fun setCustomBackgroundGlass(enabled: Boolean) = appearance.customBackgroundGlassPref.set(enabled)

    fun startCoverColorTracking() = appearance.startCoverColorTracking()

    // ============ 播放设置、音质、音效与快捷键 ============

    val keepLastPlaybackFlow: StateFlow<Boolean> get() = playbackPrefs.keepLastPlaybackFlow
    fun keepLastPlayback(): Boolean = playbackPrefs.keepLastPlayback()
    fun setKeepLastPlayback(enabled: Boolean) = playbackPrefs.setKeepLastPlayback(enabled)

    val autoPlayModeFlow: StateFlow<AutoPlayMode> get() = playbackPrefs.autoPlayModeFlow
    fun autoPlayMode(): AutoPlayMode = playbackPrefs.autoPlayMode()
    fun setAutoPlayMode(mode: AutoPlayMode) = playbackPrefs.setAutoPlayMode(mode)

    val autoPlayCustomTypeFlow: StateFlow<AutoPlayCustomType> get() = playbackPrefs.autoPlayCustomTypeFlow
    fun autoPlayCustomType(): AutoPlayCustomType = playbackPrefs.autoPlayCustomType()
    val autoPlayCustomIdFlow: StateFlow<String> get() = playbackPrefs.autoPlayCustomIdFlow
    fun autoPlayCustomId(): String = playbackPrefs.autoPlayCustomId()
    val autoPlayCustomTitleFlow: StateFlow<String> get() = playbackPrefs.autoPlayCustomTitleFlow
    fun autoPlayCustomTitle(): String = playbackPrefs.autoPlayCustomTitle()
    fun setAutoPlayCustomTarget(type: AutoPlayCustomType, id: String, title: String) =
        playbackPrefs.setAutoPlayCustomTarget(type, id, title)
    fun clearAutoPlayCustomTarget() = playbackPrefs.clearAutoPlayCustomTarget()
    fun triggerStartupAutoPlay() = playbackPrefs.triggerStartupAutoPlay()

    val preloadNextFlow: StateFlow<Boolean> get() = playbackPrefs.preloadNextPref.flow
    fun preloadNext(): Boolean = playbackPrefs.preloadNextPref.read()
    fun setPreloadNext(enabled: Boolean) = playbackPrefs.preloadNextPref.set(enabled)

    val listenTogetherAddNextFlow: StateFlow<Boolean> get() = playbackPrefs.listenTogetherAddNextPref.flow
    fun listenTogetherAddNext(): Boolean = playbackPrefs.listenTogetherAddNextPref.read()
    fun setListenTogetherAddNext(enabled: Boolean) = playbackPrefs.listenTogetherAddNextPref.set(enabled)

    val audioEngineFlow: StateFlow<String> get() = playbackPrefs.audioEnginePref.flow
    fun audioEngine(): String = playbackPrefs.audioEnginePref.read()
    fun setAudioEngine(engine: String) = playbackPrefs.audioEnginePref.set(engine)

    val wasapiExclusiveFlow: StateFlow<Boolean> get() = playbackPrefs.wasapiExclusivePref.flow
    fun setWasapiExclusive(enabled: Boolean) = playbackPrefs.wasapiExclusivePref.set(enabled)

    val androidUsbExclusiveFlow: StateFlow<Boolean> get() = playbackPrefs.androidUsbExclusivePref.flow
    fun setAndroidUsbExclusive(enabled: Boolean) = playbackPrefs.androidUsbExclusivePref.set(enabled)

    val androidUsbAutoResumeFlow: StateFlow<Boolean> get() = playbackPrefs.androidUsbAutoResumePref.flow
    fun setAndroidUsbAutoResume(enabled: Boolean) = playbackPrefs.androidUsbAutoResumePref.set(enabled)

    val androidAudioFocusFlow: StateFlow<AndroidAudioFocusConfig> get() = playbackPrefs.androidAudioFocusFlow
    fun setAndroidAudioFocus(config: AndroidAudioFocusConfig) = playbackPrefs.setAndroidAudioFocus(config)

    val flickDsdModeFlow: StateFlow<Int> get() = playbackPrefs.flickDsdModeFlow
    fun setFlickDsdMode(mode: Int) = playbackPrefs.setFlickDsdMode(mode)
    val ffmpegEnabledFlow: StateFlow<Boolean> get() = playbackPrefs.ffmpegEnabledFlow
    fun setFfmpegEnabled(enabled: Boolean) = playbackPrefs.setFfmpegEnabled(enabled)
    val ffmpegModeFlow: StateFlow<Int> get() = playbackPrefs.ffmpegModeFlow
    fun setFfmpegMode(mode: Int) = playbackPrefs.setFfmpegMode(mode)
    val ffmpegPathFlow: StateFlow<String> get() = playbackPrefs.ffmpegPathFlow
    fun setFfmpegPath(path: String) = playbackPrefs.setFfmpegPath(path)
    val resamplerTargetRateFlow: StateFlow<Int> get() = playbackPrefs.resamplerTargetRateFlow
    fun setResamplerTargetRate(rateHz: Int) = playbackPrefs.setResamplerTargetRate(rateHz)
    val resamplerAlgorithmFlow: StateFlow<Int> get() = playbackPrefs.resamplerAlgorithmFlow
    fun setResamplerAlgorithm(algorithm: Int) = playbackPrefs.setResamplerAlgorithm(algorithm)
    val usbVolumeModeFlow: StateFlow<Int> get() = playbackPrefs.usbVolumeModeFlow
    fun setUsbVolumeMode(mode: Int) = playbackPrefs.setUsbVolumeMode(mode)
    val usbBitDepthFlow: StateFlow<Int> get() = playbackPrefs.usbBitDepthFlow
    fun setUsbBitDepth(bitDepth: Int) = playbackPrefs.setUsbBitDepth(bitDepth)
    val usbVerifyClockFlow: StateFlow<Boolean> get() = playbackPrefs.usbVerifyClockFlow
    fun setUsbVerifyClock(enabled: Boolean) = playbackPrefs.setUsbVerifyClock(enabled)
    val usbHardwareMuteFlow: StateFlow<Boolean> get() = playbackPrefs.usbHardwareMuteFlow
    fun setUsbHardwareMute(enabled: Boolean) = playbackPrefs.setUsbHardwareMute(enabled)
    fun syncFlickEngineToggles() = playbackPrefs.syncFlickEngineToggles()

    // ---- 输出设备（Preferred Device）、蓝牙策略、设备档案、ReplayGain 与信号路径 ----

    val outputDevicesFlow: StateFlow<List<cp.player.core.playback.AudioOutputDevice>>
        get() = audioOutput.devicesFlow
    val activeOutputDeviceFlow: StateFlow<cp.player.core.playback.AudioOutputDevice?>
        get() = audioOutput.activeDeviceFlow
    val bluetoothCodecFlow: StateFlow<cp.player.core.playback.BluetoothCodecInfo?>
        get() = audioOutput.bluetoothCodecFlow
    val preferredOutputDeviceIdFlow: StateFlow<String>
        get() = audioOutput.preferredDeviceIdFlow
    val deviceProfilesFlow: StateFlow<List<cp.player.core.playback.AudioDeviceProfile>>
        get() = audioOutput.profilesFlow
    val btAutoResumeFlow: StateFlow<Boolean> get() = audioOutput.btAutoResumeFlow
    val btPauseOnDisconnectFlow: StateFlow<Boolean> get() = audioOutput.btPauseOnDisconnectFlow
    val btFallbackMuteFlow: StateFlow<Boolean> get() = audioOutput.btFallbackMuteFlow
    val btAvoidExclusiveFlow: StateFlow<Boolean> get() = audioOutput.btAvoidExclusiveFlow
    val btKeepAliveSilenceMsFlow: StateFlow<Int> get() = audioOutput.btKeepAliveSilenceMsFlow
    val lyricLatencyOffsetMsFlow: StateFlow<Int> get() = audioOutput.lyricLatencyOffsetMsFlow
    val volumeRampOnSwitchFlow: StateFlow<Boolean> get() = audioOutput.volumeRampOnSwitchFlow
    val maxSafeVolumePercentFlow: StateFlow<Int> get() = audioOutput.maxSafeVolumePercentFlow
    val deviceProfileAutoApplyFlow: StateFlow<Boolean> get() = audioOutput.deviceProfileAutoApplyFlow
    val replayGainConfigFlow: StateFlow<cp.player.core.playback.ReplayGainConfig>
        get() = audioOutput.replayGainConfigFlow

    fun syncAudioOutput() {
        runCatching { audioOutput.attachPlatform(backend.platformContext) }
    }
    fun refreshOutputDevices() = audioOutput.refreshDevices()
    fun setPreferredOutputDevice(deviceId: String) = audioOutput.setPreferredOutputDevice(deviceId)
    fun setBtAutoResume(enabled: Boolean) = audioOutput.setBtAutoResume(enabled)
    fun setBtPauseOnDisconnect(enabled: Boolean) = audioOutput.setBtPauseOnDisconnect(enabled)
    fun setBtFallbackMute(enabled: Boolean) = audioOutput.setBtFallbackMute(enabled)
    fun setBtAvoidExclusive(enabled: Boolean) = audioOutput.setBtAvoidExclusive(enabled)
    fun setBtKeepAliveSilenceMs(ms: Int) = audioOutput.setBtKeepAliveSilenceMs(ms)
    fun setLyricLatencyOffsetMs(ms: Int) = audioOutput.setLyricLatencyOffsetMs(ms)
    fun setVolumeRampOnSwitch(enabled: Boolean) = audioOutput.setVolumeRampOnSwitch(enabled)
    fun setMaxSafeVolumePercent(percent: Int) = audioOutput.setMaxSafeVolumePercent(percent)
    fun setDeviceProfileAutoApply(enabled: Boolean) = audioOutput.setDeviceProfileAutoApply(enabled)
    fun setReplayGainConfig(config: cp.player.core.playback.ReplayGainConfig) =
        audioOutput.setReplayGainConfig(config)
    fun saveDeviceProfile(profile: cp.player.core.playback.AudioDeviceProfile) =
        audioOutput.saveProfile(profile)
    fun removeDeviceProfile(deviceKey: String) = audioOutput.removeProfile(deviceKey)
    fun captureCurrentDeviceProfile() = audioOutput.captureCurrentDeviceProfile()
    fun applySuggestedProfileForActiveDevice() = audioOutput.applySuggestedProfileForActiveDevice()
    fun currentSignalPath(): cp.player.core.playback.AudioSignalPath = audioOutput.currentSignalPath()

    val audioEffectFlow: StateFlow<AudioEffectConfig> get() = playbackPrefs.audioEffectFlow
    fun audioEffect(): AudioEffectConfig = playbackPrefs.audioEffect()
    fun audioEffectCapabilities(): AudioEffectCapabilities = playbackPrefs.audioEffectCapabilities()
    fun setAudioEffect(config: AudioEffectConfig) = playbackPrefs.setAudioEffect(config)
    fun syncAudioEffect() = playbackPrefs.syncAudioEffect()

    val customPresetsFlow: StateFlow<List<UserEqualizerPreset>> get() = playbackPrefs.customPresetsFlow
    fun setCustomPresets(presets: List<UserEqualizerPreset>) = playbackPrefs.setCustomPresets(presets)
    val pinnedPresetsFlow: StateFlow<List<String>> get() = playbackPrefs.pinnedPresetsFlow
    fun setPinnedPresets(pinned: List<String>) = playbackPrefs.setPinnedPresets(pinned)
    val equalizerViewModeFlow: StateFlow<EqualizerViewMode> get() = playbackPrefs.equalizerViewModeFlow
    fun setEqualizerViewMode(mode: EqualizerViewMode) = playbackPrefs.setEqualizerViewMode(mode)
    val advancedPeqModeFlow: StateFlow<Boolean> get() = playbackPrefs.advancedPeqModeFlow
    fun setAdvancedPeqMode(enabled: Boolean) = playbackPrefs.setAdvancedPeqMode(enabled)
    val equalizerWidthModeFlow: StateFlow<EqualizerWidthMode> get() = playbackPrefs.equalizerWidthModeFlow
    fun setEqualizerWidthMode(mode: EqualizerWidthMode) = playbackPrefs.setEqualizerWidthMode(mode)

    val fadeFlow: StateFlow<FadeConfig> get() = playbackPrefs.fadeFlow
    fun fade(): FadeConfig = playbackPrefs.fade()
    fun setFade(config: FadeConfig) = playbackPrefs.setFade(config)
    fun syncFade() = playbackPrefs.syncFade()

    val tempoPitchFlow: StateFlow<PlaybackTempoPitchConfig> get() = playbackPrefs.tempoPitchFlow
    fun tempoPitch(): PlaybackTempoPitchConfig = playbackPrefs.tempoPitch()
    fun supportsPlaybackSpeed(): Boolean = playbackPrefs.supportsPlaybackSpeed()
    fun supportsPlaybackPitch(): Boolean = playbackPrefs.supportsPlaybackPitch()
    fun setTempoPitch(config: PlaybackTempoPitchConfig) = playbackPrefs.setTempoPitch(config)
    fun setPlaybackSpeed(speed: Float) = playbackPrefs.setPlaybackSpeed(speed)
    fun setPlaybackPitchSemitones(semitones: Float) = playbackPrefs.setPlaybackPitchSemitones(semitones)
    fun setPlaybackPreservePitch(preserve: Boolean) = playbackPrefs.setPlaybackPreservePitch(preserve)
    fun resetPlaybackSpeedAndPitch() = playbackPrefs.resetPlaybackSpeedAndPitch()
    fun syncPlaybackSpeedAndPitch() = playbackPrefs.syncPlaybackSpeedAndPitch()

    val qualityLevels: List<String> get() = playbackPrefs.qualityLevels

    data class DisplayQualityOption(
        val key: String,
        val targetQuality: String,
        val customLabel: String? = null,
    )

    fun currentQualityOptions(): List<DisplayQualityOption> = playbackPrefs.currentQualityOptions()

    val playbackQualityFlow: StateFlow<String> get() = playbackPrefs.playbackQualityPref.flow
    fun playbackQuality(): String = playbackPrefs.playbackQualityPref.read()
    fun setPlaybackQuality(level: String) = playbackPrefs.playbackQualityPref.set(level)

    val meteredPlaybackQualityFlow: StateFlow<String> get() = playbackPrefs.meteredPlaybackQualityPref.flow
    fun meteredPlaybackQuality(): String = playbackPrefs.meteredPlaybackQualityPref.read()
    fun setMeteredPlaybackQuality(level: String) = playbackPrefs.meteredPlaybackQualityPref.set(level)

    fun effectivePlaybackQuality(): String = playbackPrefs.effectivePlaybackQuality()
    fun onNetworkMeteredChanged(metered: Boolean) = playbackPrefs.onNetworkMeteredChanged(metered)
    fun syncPlaybackQuality() = playbackPrefs.syncPlaybackQuality()

    val lyricsSourceModeFlow: StateFlow<LyricsSourceMode> get() = playbackPrefs.lyricsSourceModePref.flow
    fun lyricsSourceMode(): LyricsSourceMode = playbackPrefs.lyricsSourceModePref.read()
    fun setLyricsSourceMode(mode: LyricsSourceMode) = playbackPrefs.lyricsSourceModePref.set(mode)
    val lyricsSources: LyricsSourceRegistry get() = backend.lyricsSourceRegistry

    val keyboardShortcutsEnabledFlow: StateFlow<Boolean> get() = playbackPrefs.keyboardShortcutsEnabledPref.flow
    fun isKeyboardShortcutsEnabled(): Boolean = playbackPrefs.keyboardShortcutsEnabledPref.value
    fun setKeyboardShortcutsEnabled(enabled: Boolean) = playbackPrefs.keyboardShortcutsEnabledPref.set(enabled)
    val shortcutBindingsFlow: StateFlow<Map<String, ShortcutBinding?>> get() = playbackPrefs.shortcutBindingsFlow
    fun shortcutBinding(action: ShortcutAction): ShortcutBinding? = playbackPrefs.shortcutBinding(action)
    fun setShortcutBinding(action: ShortcutAction, binding: ShortcutBinding) = playbackPrefs.setShortcutBinding(action, binding)
    fun unbindShortcut(action: ShortcutAction) = playbackPrefs.unbindShortcut(action)
    fun resetShortcut(action: ShortcutAction) = playbackPrefs.resetShortcut(action)
    fun resetAllShortcuts() = playbackPrefs.resetAllShortcuts()
    fun matchShortcut(event: KeyEvent): ShortcutAction? = playbackPrefs.matchShortcut(event)

    // ============ 界面与行为偏好 ============

    val fontRoundnessFlow: StateFlow<Int?> get() = uiPrefs.fontRoundnessPref.flow
    fun fontRoundness(): Int? = uiPrefs.fontRoundnessPref.read()
    fun effectiveFontRoundness(): Int = uiPrefs.effectiveFontRoundness()
    fun setFontRoundness(value: Int?) = uiPrefs.fontRoundnessPref.set(value)

    val fontFaceEnabledFlow: StateFlow<Map<AppFontFace, Boolean>> get() = uiPrefs.fontFaceEnabledFlow
    fun isFontFaceEnabled(face: AppFontFace): Boolean = uiPrefs.isFontFaceEnabled(face)
    fun setFontFaceEnabled(face: AppFontFace, enabled: Boolean) = uiPrefs.setFontFaceEnabled(face, enabled)

    val bottomBarAutoHideFlow: StateFlow<Boolean> get() = uiPrefs.bottomBarAutoHidePref.flow
    fun setBottomBarAutoHide(enabled: Boolean) = uiPrefs.bottomBarAutoHidePref.set(enabled)
    val bottomBarStyleFlow: StateFlow<BottomBarStyle> get() = uiPrefs.bottomBarStylePref.flow
    fun setBottomBarStyle(style: BottomBarStyle) = uiPrefs.bottomBarStylePref.set(style)
    val bottomBarCompactFlow: StateFlow<Boolean> get() = uiPrefs.bottomBarCompactPref.flow
    fun setBottomBarCompact(enabled: Boolean) = uiPrefs.bottomBarCompactPref.set(enabled)
    val bottomBarCornerRadiusFlow: StateFlow<Int> get() = uiPrefs.bottomBarCornerRadiusPref.flow
    fun setBottomBarCornerRadius(radius: Int) = uiPrefs.bottomBarCornerRadiusPref.set(radius)

    val navRailExpandedFlow: StateFlow<Boolean> get() = uiPrefs.navRailExpandedPref.flow
    fun setNavRailExpanded(expanded: Boolean) = uiPrefs.navRailExpandedPref.set(expanded)
    val navShortcutsFlow: StateFlow<List<String>> get() = uiPrefs.navShortcutsPref.flow
    fun setNavShortcuts(keys: List<String>) = uiPrefs.navShortcutsPref.set(keys)

    val predictiveBackEnabledFlow: StateFlow<Boolean> get() = uiPrefs.predictiveBackEnabledPref.flow
    fun predictiveBackEnabled(): Boolean = uiPrefs.predictiveBackEnabledPref.value
    fun setPredictiveBackEnabled(enabled: Boolean) = uiPrefs.predictiveBackEnabledPref.set(enabled)

    val rememberPageScrollPositionFlow: StateFlow<Boolean> get() = uiPrefs.rememberPageScrollPositionPref.flow
    fun rememberPageScrollPosition(): Boolean = uiPrefs.rememberPageScrollPositionPref.value
    fun setRememberPageScrollPosition(enabled: Boolean) = uiPrefs.rememberPageScrollPositionPref.set(enabled)

    val smartReturnPredictionFlow: StateFlow<Boolean> get() = uiPrefs.smartReturnPredictionPref.flow
    fun smartReturnPrediction(): Boolean = uiPrefs.smartReturnPredictionPref.value
    fun setSmartReturnPrediction(enabled: Boolean) = uiPrefs.smartReturnPredictionPref.set(enabled)

    val desktopPlaylistDoubleClickFlow: StateFlow<Boolean> get() = uiPrefs.desktopPlaylistDoubleClickPref.flow
    fun setDesktopPlaylistDoubleClick(enabled: Boolean) = uiPrefs.desktopPlaylistDoubleClickPref.set(enabled)
    fun ensureAnchorStoreConfigured() = uiPrefs.ensureAnchorStoreConfigured()

    val dynamicReplacesSearchFlow: StateFlow<Boolean> get() = uiPrefs.dynamicReplacesSearchPref.flow
    fun dynamicReplacesSearch(): Boolean = uiPrefs.dynamicReplacesSearchPref.value
    fun setDynamicReplacesSearch(enabled: Boolean) = uiPrefs.dynamicReplacesSearchPref.set(enabled)

    val hideDynamicEntryFlow: StateFlow<Boolean> get() = uiPrefs.hideDynamicEntryPref.flow
    fun hideDynamicEntry(): Boolean = uiPrefs.hideDynamicEntryPref.value
    fun setHideDynamicEntry(enabled: Boolean) = uiPrefs.hideDynamicEntryPref.set(enabled)

    val hideMessagesEntryFlow: StateFlow<Boolean> get() = uiPrefs.hideMessagesEntryPref.flow
    fun hideMessagesEntry(): Boolean = uiPrefs.hideMessagesEntryPref.value
    fun setHideMessagesEntry(enabled: Boolean) = uiPrefs.hideMessagesEntryPref.set(enabled)

    val coverFlightAnimationFlow: StateFlow<Boolean> get() = uiPrefs.coverFlightAnimationPref.flow
    fun coverFlightAnimation(): Boolean = uiPrefs.coverFlightAnimationPref.value
    fun setCoverFlightAnimation(enabled: Boolean) = uiPrefs.coverFlightAnimationPref.set(enabled)

    val showSongAlbumFlow: StateFlow<Boolean> get() = uiPrefs.showSongAlbumPref.flow
    fun showSongAlbum(): Boolean = uiPrefs.showSongAlbumPref.value
    fun setShowSongAlbum(enabled: Boolean) = uiPrefs.showSongAlbumPref.set(enabled)

    val playlistFastScrollbarFlow: StateFlow<Boolean> get() = uiPrefs.playlistFastScrollbarPref.flow
    fun playlistFastScrollbar(): Boolean = uiPrefs.playlistFastScrollbarPref.value
    fun setPlaylistFastScrollbar(enabled: Boolean) = uiPrefs.playlistFastScrollbarPref.set(enabled)

    val songItemSwipeActionsFlow: StateFlow<Boolean> get() = uiPrefs.songItemSwipeActionsPref.flow
    fun songItemSwipeActions(): Boolean = uiPrefs.songItemSwipeActionsPref.value
    fun setSongItemSwipeActions(enabled: Boolean) = uiPrefs.songItemSwipeActionsPref.set(enabled)

    val showMiniPlayerLyricsFlow: StateFlow<Boolean> get() = uiPrefs.showMiniPlayerLyricsPref.flow
    fun setShowMiniPlayerLyrics(enabled: Boolean) = uiPrefs.showMiniPlayerLyricsPref.set(enabled)

    val miniPlayerFloatingFlow: StateFlow<Boolean> get() = uiPrefs.miniPlayerFloatingPref.flow
    fun miniPlayerFloating(): Boolean = uiPrefs.miniPlayerFloatingPref.value
    fun setMiniPlayerFloating(floating: Boolean) = uiPrefs.miniPlayerFloatingPref.set(floating)

    val showRubyLyricsFlow: StateFlow<Boolean> get() = uiPrefs.showRubyLyricsPref.flow
    fun showRubyLyrics(): Boolean = uiPrefs.showRubyLyricsPref.value
    fun setShowRubyLyrics(enabled: Boolean) = uiPrefs.showRubyLyricsPref.set(enabled)

    val showRomanizationLyricsFlow: StateFlow<Boolean> get() = uiPrefs.showRomanizationLyricsPref.flow
    fun showRomanizationLyrics(): Boolean = uiPrefs.showRomanizationLyricsPref.value
    fun setShowRomanizationLyrics(enabled: Boolean) = uiPrefs.showRomanizationLyricsPref.set(enabled)

    val lyricsAlignmentModeFlow: StateFlow<LyricsAlignmentMode> get() = uiPrefs.lyricsAlignmentModePref.flow
    fun lyricsAlignmentMode(): LyricsAlignmentMode = uiPrefs.lyricsAlignmentModePref.value
    fun setLyricsAlignmentMode(mode: LyricsAlignmentMode) = uiPrefs.lyricsAlignmentModePref.set(mode)

    val mobilePlayerCustomConfigFlow: StateFlow<MobilePlayerCustomConfig> get() = uiPrefs.mobilePlayerCustomConfigFlow
    fun mobilePlayerCustomConfig(): MobilePlayerCustomConfig = uiPrefs.mobilePlayerCustomConfigFlow.value
    fun updateMobilePlayerCustomConfig(transform: (MobilePlayerCustomConfig) -> MobilePlayerCustomConfig) =
        uiPrefs.updateMobilePlayerCustomConfig(transform)
    fun setMobilePlayerStyle(style: MobilePlayerStyle) =
        uiPrefs.updateMobilePlayerCustomConfig { it.copy(style = style) }
    fun resetMobilePlayerCustomConfig() =
        uiPrefs.updateMobilePlayerCustomConfig { MobilePlayerCustomConfig() }

    val lyricsWordSegmentationFlow: StateFlow<Boolean> get() = uiPrefs.lyricsWordSegmentationPref.flow
    fun lyricsWordSegmentation(): Boolean = uiPrefs.lyricsWordSegmentationPref.value
    fun setLyricsWordSegmentation(enabled: Boolean) = uiPrefs.lyricsWordSegmentationPref.set(enabled)

    val smartKaraokeLrcFlow: StateFlow<Boolean> get() = uiPrefs.smartKaraokeLrcPref.flow
    fun smartKaraokeLrc(): Boolean = uiPrefs.smartKaraokeLrcPref.value
    fun setSmartKaraokeLrc(enabled: Boolean) = uiPrefs.smartKaraokeLrcPref.set(enabled)
    fun syncSmartKaraokeLrc() = uiPrefs.syncSmartKaraokeLrc()

    val onboardingDoneFlow: StateFlow<Boolean> get() = uiPrefs.onboardingDoneFlow
    fun setOnboardingDone(done: Boolean = true) = uiPrefs.setOnboardingDone(done)

    val isolationSwitchAccountFlow: StateFlow<Boolean> get() = uiPrefs.isolationSwitchAccountPref.flow
    fun isolationSwitchAccount(): Boolean = uiPrefs.isolationSwitchAccountPref.value
    fun setIsolationSwitchAccount(enabled: Boolean) = uiPrefs.isolationSwitchAccountPref.set(enabled)

    val aggressiveStandbyFlow: StateFlow<Boolean> get() = uiPrefs.aggressiveStandbyPref.flow
    fun setAggressiveStandby(enabled: Boolean) = uiPrefs.aggressiveStandbyPref.set(enabled)
    fun restoreAggressiveStandby() = uiPrefs.restoreAggressiveStandby()

    val heatmapGreenFlow: StateFlow<Boolean> get() = uiPrefs.heatmapGreenPref.flow
    fun setHeatmapGreen(enabled: Boolean) = uiPrefs.heatmapGreenPref.set(enabled)

    // ============ 本地服务器输出与歌词投放 ============

    val localServerConfigFlow: StateFlow<LocalServerConfig> get() = connectivity.localServerConfigFlow
    val localServerStatus: StateFlow<LocalServerStatus> get() = connectivity.localServerStatus
    val lastPushResult: StateFlow<PushResult?> get() = connectivity.lastPushResult
    fun localServerConfig(): LocalServerConfig = connectivity.localServerConfig()
    fun setLocalServerEnabled(enabled: Boolean) = connectivity.setLocalServerEnabled(enabled)
    fun setOutputMode(mode: OutputMode) = connectivity.setOutputMode(mode)
    fun setLocalServerBind(address: String) = connectivity.setLocalServerBind(address)
    fun setLocalServerStreamPort(port: Int) = connectivity.setLocalServerStreamPort(port)
    fun setReceiverBaseUrl(url: String) = connectivity.setReceiverBaseUrl(url)
    fun setPushEnabled(enabled: Boolean) = connectivity.setPushEnabled(enabled)
    fun setExposeStream(enabled: Boolean) = connectivity.setExposeStream(enabled)
    fun setExposeDataApi(enabled: Boolean) = connectivity.setExposeDataApi(enabled)
    fun setAllowRemoteControl(enabled: Boolean) = connectivity.setAllowRemoteControl(enabled)
    fun setExposeMcp(enabled: Boolean) = connectivity.setExposeMcp(enabled)
    fun regenerateLocalServerToken(): String = connectivity.regenerateLocalServerToken()
    fun restoreLocalServer() = connectivity.restoreLocalServer()

    val lyricPushConfigFlow: StateFlow<LyricPushConfig> get() = connectivity.lyricPushConfigFlow
    fun lyricPushConfig(): LyricPushConfig = connectivity.lyricPushConfig()
    fun restoreLyricPush() = connectivity.restoreLyricPush()
    fun setLyriconEnabled(enabled: Boolean) = connectivity.setLyriconEnabled(enabled)
    fun setLyriconSecondary(mode: LyricSecondaryMode) = connectivity.setLyriconSecondary(mode)
    fun setSuperLyricEnabled(enabled: Boolean) = connectivity.setSuperLyricEnabled(enabled)
    fun setSuperLyricSecondary(mode: LyricSecondaryMode) = connectivity.setSuperLyricSecondary(mode)
    fun setLyricGetterEnabled(enabled: Boolean) = connectivity.setLyricGetterEnabled(enabled)
    fun setXiaomiSuperIslandEnabled(enabled: Boolean) = connectivity.setXiaomiSuperIslandEnabled(enabled)
    fun setXiaomiSuperIsland(config: XiaomiSuperIslandConfig) = connectivity.setXiaomiSuperIsland(config)
    fun setColorOsEnabled(enabled: Boolean) = connectivity.setColorOsEnabled(enabled)
    fun setColorOsMode(mode: OPlusLyricMode) = connectivity.setColorOsMode(mode)
    fun setStatusBarLyricEnabled(enabled: Boolean) = connectivity.setStatusBarLyricEnabled(enabled)
    fun setStatusBarSecondary(mode: LyricSecondaryMode) = connectivity.setStatusBarSecondary(mode)
    fun setHeadsUpLyricEnabled(enabled: Boolean) = connectivity.setHeadsUpLyricEnabled(enabled)
    fun setLiveUpdateEnabled(enabled: Boolean) = connectivity.setLiveUpdateEnabled(enabled)
    fun setLiveUpdateContent(mode: LyricContentMode) = connectivity.setLiveUpdateContent(mode)
    fun setLiveUpdateDisplay(mode: LiveUpdateDisplayMode) = connectivity.setLiveUpdateDisplay(mode)
    fun setLiveUpdateSecondary(mode: LiveUpdateSecondaryMode) = connectivity.setLiveUpdateSecondary(mode)
    fun setMediaNotificationLyricEnabled(enabled: Boolean) = connectivity.setMediaNotificationLyricEnabled(enabled)
    fun setMediaNotificationSecondary(mode: LyricSecondaryMode) = connectivity.setMediaNotificationSecondary(mode)
    fun probeReceiver(onResult: (PushResult) -> Unit) = connectivity.probeReceiver(onResult)
    fun pushCurrentTrack(onResult: (PushResult) -> Unit) = connectivity.pushCurrentTrack(onResult)
    fun pushQueueToReceiver(onResult: (PushResult) -> Unit) = connectivity.pushQueueToReceiver(onResult)

    // ============ 下载与本地媒体 ============

    val downloads get() = backend.downloadManager
    val localMedia get() = backend.localMedia
    val trackMetadata: TrackMetadataStore by lazy {
        TrackMetadataStore(
            settingsProvider = ::settings,
            backendProvider = ::backend,
            repositoryProvider = ::musicRepository,
            scope = modelScope,
        )
    }
    val isLocalOnlyFlow: StateFlow<Boolean> get() = downloadController.isLocalOnlyFlow
    fun localPathOfMediaId(mediaId: String?): String? = downloadController.localPathOfMediaId(mediaId)
    val currentFavoriteFlow: StateFlow<Boolean> get() = downloadController.currentFavoriteFlow
    fun toggleFavoriteOf(mediaId: String?) = downloadController.toggleFavoriteOf(mediaId)

    val KEY_DOWNLOAD_DIR: String = DownloadConfig.KEY_DOWNLOAD_ROOT_DIR
    val downloadDirFlow: StateFlow<String> get() = downloadController.downloadDirFlow
    fun downloadDir(): String = downloadController.downloadDir()
    fun setDownloadDir(path: String) = downloadController.setDownloadDir(path)
    fun isDownloaded(mediaId: String): Boolean = downloadController.isDownloaded(mediaId)
    fun cancelDownload(id: String) = downloadController.cancelDownload(id)
    fun downloadTrack(track: TrackSummary, level: String = playbackQuality()) =
        downloadController.downloadTrack(track, level)
    fun downloadTracks(tracks: List<TrackSummary>, level: String = playbackQuality()) =
        downloadController.downloadTracks(tracks, level)

    // ============ 用户资料、未读与私信通知 ============

    data class UserProfile(
        val uid: Long,
        val nickname: String,
        val avatarUrl: String,
        val resourceId: String = uid.toString(),
        val accountType: String? = null,
        val expiresAtEpochMs: Long? = null,
    )

    data class MessageOpenRequest(
        val providerId: String,
        val peerUid: Long,
        val title: String,
    )

    val userProfileFlow: StateFlow<UserProfile?> get() = accountController.userProfileFlow
    fun getCachedUserProfile(): UserProfile? = accountController.getCachedUserProfile()
    fun refreshUserProfile() = accountController.refreshUserProfile()
    suspend fun refreshUserProfileAwait(): UserProfile? = accountController.refreshUserProfileAwait()
    internal suspend fun publishVerifiedAccount(profile: UserProfile) = accountController.publishVerifiedAccount(profile)
    internal suspend fun publishSignedOutAccount(providerId: String) = accountController.publishSignedOutAccount(providerId)

    val unreadMessagesFlow: StateFlow<Int> get() = accountController.unreadMessagesFlow
    fun refreshUnreadMessages() = accountController.refreshUnreadMessages()
    fun clearUnreadMessages() = accountController.clearUnreadMessages()

    val messageNotifyPrefs: MessageNotifyPrefs get() = accountController.messageNotifyPrefs
    fun syncMessageWatch() = accountController.syncMessageWatch()
    fun isMessageNotifySubscribed(uid: Long): Boolean = accountController.isMessageNotifySubscribed(uid)
    fun messageNotifySubscribedUids(): Set<Long> = accountController.messageNotifySubscribedUids()
    fun messageNotifySubscribedCount(): Int = accountController.messageNotifySubscribedCount()
    fun messageNotifyGuideDone(): Boolean = accountController.messageNotifyGuideDone()
    fun markMessageNotifyGuideDone() = accountController.markMessageNotifyGuideDone()
    fun messageNotifyMasterEnabled(): Boolean = accountController.messageNotifyMasterEnabled()
    fun setMessageNotifyMasterEnabled(enabled: Boolean) = accountController.setMessageNotifyMasterEnabled(enabled)
    fun toggleMessageNotify(uid: Long, enabled: Boolean = !isMessageNotifySubscribed(uid)): Boolean =
        accountController.toggleMessageNotify(uid, enabled)
    fun setActiveChatPeer(uid: Long?) = accountController.setActiveChatPeer(uid)

    val pendingMessageOpenFlow: StateFlow<MessageOpenRequest?> get() = accountController.pendingMessageOpenFlow
    fun onMessageNotificationClicked(providerId: String, peerUid: Long, title: String) =
        accountController.onMessageNotificationClicked(providerId, peerUid, title)
    fun consumePendingMessageOpen() = accountController.consumePendingMessageOpen()
    suspend fun clearUserProfile() = accountController.clearUserProfile()

    // ============ 最近播放、FM 与 AI 队列续播 ============

    fun clearRecentTracks() = historyController.clearRecentTracks()
    fun clearSearchHistory() = historyController.clearSearchHistory()
    val recentTracksFlow: StateFlow<List<TrackSummary>> get() = historyController.recentTracksFlow
    fun startHistoryRecorder() = historyController.startHistoryRecorder()

    private var webDavAutoBackupStarted = false

    /** 按用户配置的间隔在后台尝试执行一次 WebDAV 自动备份（失败静默记录到配置状态）。 */
    fun startWebDavAutoBackup() {
        if (webDavAutoBackupStarted) return
        webDavAutoBackupStarted = true
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            runCatching {
                backend.webDavBackupService.maybeRunAutoBackup(appVersion = backend.appVersionName())
            }
        }
    }
    val queueContinueLoadingFlow: StateFlow<Boolean> get() = historyController.queueContinueLoadingFlow
    internal fun personalFmSource(mode: String, subMode: String): String = historyController.personalFmSource(mode, subMode)
    fun startFmAutoLoader() = historyController.startFmAutoLoader()
    fun startQueueContinueWatcher() = historyController.startQueueContinueWatcher()
    fun continueListeningWithAi(autoPlayIfEmpty: Boolean = true) = historyController.continueListeningWithAi(autoPlayIfEmpty)
    fun toggleQueueContinueAuto() = historyController.toggleQueueContinueAuto()
    fun startRecentTracksEnrich() = historyController.startRecentTracksEnrich()

    // ============ 听歌习惯、年度报告与打卡 ============

    val scrobbleHub: ScrobbleHub get() = insightsController.scrobbleHub
    val listeningRecordsFlow: StateFlow<List<PlayRecord>> get() = insightsController.listeningRecordsFlow
    val insightsSummaryFlow: StateFlow<InsightsSummary> get() = insightsController.insightsSummaryFlow
    val dailyInsightsFlow: StateFlow<List<DailyAgg>> get() = insightsController.dailyInsightsFlow
    val listeningRecordingEnabledFlow: StateFlow<Boolean> get() = insightsController.listeningRecordingEnabledPref.flow
    val listeningIncognitoFlow: StateFlow<Boolean> get() = insightsController.listeningIncognitoPref.flow
    val listeningMinRecordSecondsFlow: StateFlow<Int> get() = insightsController.listeningMinRecordSecondsPref.flow
    val annualPromptModeFlow: StateFlow<AnnualPromptMode> get() = insightsController.annualPromptModePref.flow
    val availableReportYearsFlow: StateFlow<List<Int>> get() = insightsController.availableReportYearsFlow
    val annualHomeBannerYearFlow: StateFlow<Int?> get() = insightsController.annualHomeBannerYearFlow
    val annualPendingPopupYearFlow: StateFlow<Int?> get() = insightsController.annualPendingPopupYearFlow
    val annualAiNotesHiddenFlow: StateFlow<Boolean> get() = insightsController.annualAiNotesHiddenPref.flow
    val annualNarrativeLensFlow: StateFlow<AnnualNarrativeLens> get() = insightsController.annualNarrativeLensPref.flow
    val insightsWriteErrorFlow: StateFlow<String?> get() = insightsController.insightsWriteErrorFlow
    val cloudListeningFlow: StateFlow<CloudListeningSnapshot> get() = insightsController.cloudListeningFlow

    fun refreshCloudListeningStats(range: String = cloudListeningFlow.value.range) =
        insightsController.refreshCloudListeningStats(range)

    fun todayKey(): String = insightsController.todayKey()
    fun startListeningRecorder() = insightsController.startListeningRecorder()
    fun ensureListeningCoversEnriched(priorityYear: Int? = null) = insightsController.ensureListeningCoversEnriched(priorityYear)
    fun reportBrokenListeningCover(mediaId: String?, failedCoverUrl: String?) =
        insightsController.reportBrokenListeningCover(mediaId, failedCoverUrl)
    fun recomputeAnnualTriggers() = insightsController.recomputeAnnualTriggers()
    fun annualReportFor(year: Int): AnnualReportData = insightsController.annualReportFor(year)
    fun defaultAnnualReportYear(): Int = insightsController.defaultAnnualReportYear()
    fun setListeningRecordingEnabled(enabled: Boolean) = insightsController.listeningRecordingEnabledPref.set(enabled)
    fun setListeningIncognito(enabled: Boolean) = insightsController.listeningIncognitoPref.set(enabled)
    fun setListeningMinRecordSeconds(seconds: Int) = insightsController.listeningMinRecordSecondsPref.set(seconds)
    fun setAnnualPromptMode(mode: AnnualPromptMode) = insightsController.annualPromptModePref.set(mode)
    fun setAnnualAiNotesHidden(hidden: Boolean) = insightsController.annualAiNotesHiddenPref.set(hidden)
    fun setAnnualNarrativeLens(lens: AnnualNarrativeLens) = insightsController.annualNarrativeLensPref.set(lens)
    fun markAnnualPrompted(year: Int) = insightsController.markAnnualPrompted(year)
    fun dismissAnnualBanner(year: Int) = insightsController.dismissAnnualBanner(year)
    fun resetAnnualPromptTiming() = insightsController.resetAnnualPromptTiming()
    fun exportListeningRecordsJsonl(): String = insightsController.exportListeningRecordsJsonl()
    fun importListeningRecordsJsonl(content: String): Pair<Int, Int> = insightsController.importListeningRecordsJsonl(content)
    fun clearListeningYear(year: Int): Boolean = insightsController.clearListeningYear(year)
    fun clearListeningRecords(): Boolean = insightsController.clearListeningRecords()

    // ============ 局域网发现、同步与无缝转移 ============

    data class LanSyncState(
        val serverRunning: Boolean = false,
        val error: String? = null,
        val lastSyncAt: Long? = null,
        val lastSyncSummary: String = "",
    )

    sealed interface HandoffState {
        data object NoTrack : HandoffState
        data class Starting(val deviceName: String) : HandoffState
        data class Done(val deviceName: String) : HandoffState
        data class Failed(val reason: String?) : HandoffState
        data class TakenOver(val fromName: String, val trackName: String) : HandoffState
        data class TakeOverFailed(val fromName: String, val reason: String) : HandoffState

        val failed: Boolean
            get() = this is Failed || this is TakeOverFailed || this is NoTrack

        fun textOf(strings: CpStrings): String = when (this) {
            is NoTrack -> strings.standby.handoffNoTrack
            is Starting -> strings.standby.handoffStarting(deviceName)
            is Done -> strings.standby.handoffDone(deviceName)
            is Failed -> strings.standby.handoffFailed(reason?.takeIf { it.isNotBlank() } ?: strings.standby.noResponse)
            is TakenOver -> strings.standby.handoffTakenOver(fromName, trackName)
            is TakeOverFailed -> strings.standby.handoffTakeOverFailed(fromName, reason)
        }
    }

    val deviceIdentity: DeviceIdentity get() = lanSyncController.deviceIdentity
    val discoveredPeersFlow: StateFlow<List<PeerState>> get() = lanSyncController.discoveredPeersFlow
    val deviceDiscoveryRunningFlow: StateFlow<Boolean> get() = lanSyncController.deviceDiscoveryRunningFlow
    val deviceDiscoveryErrorFlow: StateFlow<String?> get() = lanSyncController.deviceDiscoveryErrorFlow
    val deviceDiscoveryStatsFlow: StateFlow<DiscoveryStats> get() = lanSyncController.deviceDiscoveryStatsFlow
    val lanVisibleFlow: StateFlow<Boolean> get() = lanSyncController.lanVisiblePref.flow
    fun setLanVisible(visible: Boolean) = lanSyncController.lanVisiblePref.set(visible)
    fun restoreLanVisibility() = lanSyncController.restoreLanVisibility()
    fun startDeviceDiscovery() = lanSyncController.startDeviceDiscovery()
    fun stopDeviceDiscovery() = lanSyncController.stopDeviceDiscovery()

    val lanSyncEnabledFlow: StateFlow<Boolean> get() = lanSyncController.lanSyncEnabledPref.flow
    val lanSyncStateFlow: StateFlow<LanSyncState> get() = lanSyncController.lanSyncStateFlow
    fun setLanSyncEnabled(enabled: Boolean) = lanSyncController.lanSyncEnabledPref.set(enabled)
    fun restoreLanSync() = lanSyncController.restoreLanSync()
    val handoffStateFlow: StateFlow<HandoffState?> get() = lanSyncController.handoffStateFlow
    fun handoffTo(address: String, deviceName: String) = lanSyncController.handoffTo(address, deviceName)
    fun syncNow() = lanSyncController.syncNow()

    // ============ DLNA 发送端（MediaRenderer 投屏） ============

    val dlnaDevicesFlow: StateFlow<List<cp.player.core.dlna.DlnaDevice>>
        get() = dlnaController.devicesFlow
    val dlnaScanningFlow: StateFlow<Boolean>
        get() = dlnaController.scanningFlow
    val dlnaErrorFlow: StateFlow<String?>
        get() = dlnaController.errorFlow
    val dlnaActiveSessionFlow: StateFlow<cp.player.core.dlna.DlnaCastSession?>
        get() = dlnaController.activeSessionFlow
    internal val dlnaStatusStateFlow: StateFlow<AppDlnaController.DlnaCastUiState?>
        get() = dlnaController.statusStateFlow

    fun startDlnaDiscovery() = dlnaController.startDiscovery()
    fun stopDlnaDiscovery() = dlnaController.stopDiscovery()
    fun refreshDlnaDiscovery() = dlnaController.refreshDiscovery()
    fun dlnaCastCurrentTo(device: cp.player.core.dlna.DlnaDevice) = dlnaController.castCurrentTrackTo(device)
    fun dlnaTogglePlayPause() = dlnaController.togglePlayPause()
    fun dlnaStopCasting() = dlnaController.stopCasting()
    fun dlnaSeekTo(positionMs: Long) = dlnaController.seekTo(positionMs)
    fun dlnaSetVolume(percent: Int) = dlnaController.setVolume(percent)
    fun dlnaSetMute(muted: Boolean) = dlnaController.setMute(muted)

    // ============ Provider 管理 ============

    fun availableProviders(): List<BackendProvider> = backend.getAvailableProviders()

    private fun onActiveProviderActivated(syncQuality: Boolean = true) {
        bumpSourceGeneration()
        if (syncQuality) syncPlaybackQuality()
        accountController.onProviderActivated(activeProvider(), isolationSwitchAccount())
    }

    internal fun onRepositoryProviderInstalled(providerId: String) {
        if (activeProviderId() != providerId || activeProvider()?.isReady() != true) return
        onActiveProviderActivated(syncQuality = true)
    }

    fun activeProvider(): BackendProvider? = runCatching { backend.activeProvider() }.getOrNull()

    fun onProviderConfigurationChanged(providerId: String) {
        if (activeProviderId() != providerId) return
        onActiveProviderActivated(syncQuality = false)
    }

    fun switchProvider(provider: BackendProvider): BackendResult<Unit> {
        val result = backend.switchProvider(provider)
        if (result is BackendResult.Success) onActiveProviderActivated(syncQuality = true)
        return result
    }

    var lastSwitchError: String? = null
        private set

    fun switchOrReport(provider: BackendProvider): Boolean {
        val result = backend.switchProvider(provider)
        lastSwitchError = (result as? BackendResult.Error)?.message
            ?: (result as? BackendResult.Unsupported)?.message
        if (result.isSuccess) onActiveProviderActivated(syncQuality = true)
        return result.isSuccess
    }

    fun migrateProviderData(oldId: String?, newId: String) {
        if (oldId.isNullOrBlank() || oldId == newId) return
        runCatching {
            val oldCookie = cookieStorage.getCookie(oldId)
            if (!oldCookie.isNullOrEmpty() && cookieStorage.getCookie(newId).isNullOrEmpty()) {
                cookieStorage.saveCookie(newId, oldCookie)
            }
            val oldAccounts = settings.getString("saved_accounts_$oldId")
            if (!oldAccounts.isNullOrEmpty() && settings.getString("saved_accounts_$newId").isNullOrEmpty()) {
                settings.putString("saved_accounts_$newId", oldAccounts)
            }
            val oldActiveUid = settings.getString("active_account_$oldId")
            if (!oldActiveUid.isNullOrEmpty() && settings.getString("active_account_$newId").isNullOrEmpty()) {
                settings.putString("active_account_$newId", oldActiveUid)
            }
        }
    }

    private fun handleImportResult(result: ImportResult): ImportResult {
        when (result) {
            is ImportResult.Activated -> {
                migrateProviderData(result.replacedProviderId, result.provider.id)
                onActiveProviderActivated(syncQuality = true)
            }
            is ImportResult.Loaded -> migrateProviderData(result.replacedProviderId, result.provider.id)
            is ImportResult.PendingRestart, is ImportResult.Failed -> Unit
        }
        return result
    }

    fun importModule(zipPath: String): ImportResult = handleImportResult(backend.importModule(zipPath))

    fun updateModule(zipPath: String, targetId: String): ImportResult =
        handleImportResult(backend.updateModule(zipPath, targetId))

    fun exportModule(providerId: String, zipPath: String): BackendResult<Unit> =
        backend.exportModule(providerId, zipPath)

    fun deleteProvider(id: String): BackendResult<Unit> {
        val wasActive = activeProviderId() == id
        val result = backend.deleteModule(id)
        if (result is BackendResult.Success && wasActive) onActiveProviderActivated(syncQuality = true)
        return result
    }

    fun legacyProviderModulesToRemove(): List<LegacyProviderModule> = backend.findLegacyProviderModules()

    fun scheduleLegacyProviderCleanup(ids: Set<String>, targetVersionName: String): BackendResult<Unit> =
        backend.queueLegacyProviderCleanup(ids, targetVersionName)

    val lastLoadError: String? get() = backend.lastLoadError
}
