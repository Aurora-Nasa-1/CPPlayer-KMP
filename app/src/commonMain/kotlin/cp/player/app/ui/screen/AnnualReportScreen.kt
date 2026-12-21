package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import cp.player.app.AppModel
import cp.player.app.i18n.InsightStringsEn
import cp.player.app.i18n.cpStrings
import cp.player.app.insights.AnnualAiNarrativeService
import cp.player.app.insights.AnnualRefreshOutcome
import cp.player.app.ui.poster.AnnualPosterStyle
import cp.player.app.platform.ImageSaveResult
import cp.player.app.platform.saveImageToLocal
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpFloatingToolbar
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalPlayerTopInset
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.circadianColorForHour
import cp.player.app.ui.component.cpStandaloneFluidBackground
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.poster.renderAnnualPosterPng
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpPaletteStyle
import cp.player.app.ui.theme.DynamicSeedThemeHost
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.theme.extractCoverFluidPalette
import cp.player.app.ui.theme.extractSeedColor
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfigManager
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.AnnualReportEngine
import cp.player.core.music.CPMediaId
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CHAPTER_COUNT = 8

/**
 * M3 Expressive 年度听歌总结全屏沉浸故事页。
 *
 * 结合全窗口 `MeshGradientPainter` / AGSL 流体背景、章节动态取色 `MaterialExpressiveTheme`、
 * `MaterialShapes` 几何形变、分段式 `LinearWavyProgressIndicator`、
 * `HorizontalFloatingToolbar` + `SplitButtonLayout` 与 1080×1920 离屏海报导出。
 */
class AnnualReportScreen(private val initialYear: Int? = null) : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        AnnualReportContent(
            initialYear = initialYear,
            onBack = { navigator.pop() },
            onOpenSettings = { navigator.push(AppRoute.InsightsSettings) },
            onOpenAiSettings = { navigator.push(AppRoute.AiSettings) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnnualReportContent(
    initialYear: Int?,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiSettings: () -> Unit,
) {
    val s = cpStrings()
    val ins = s.insights
    val scope = rememberCoroutineScope()
    val expanded = LocalIsExpanded.current
    val isDark = LocalIsDarkTheme.current
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    val topChromeInset = LocalPlayerTopInset.current

    val records by AppModel.listeningRecordsFlow.collectAsState()
    val availableYears by AppModel.availableReportYearsFlow.collectAsState()
    val playbackState by AppModel.playback.state.collectAsState()
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val sdkSessionRev by AppModel.sdkSessionChanges.collectAsState()
    val currentProviderId = activeProvider?.id ?: AppModel.activeProviderId()

    val fallbackYear = remember(availableYears) { AppModel.defaultAnnualReportYear() }
    val yearChoices = remember(availableYears, fallbackYear, initialYear) {
        val base = (availableYears + listOfNotNull(initialYear, fallbackYear)).distinct().sortedDescending()
        base.take(4)
    }
    var selectedYear by remember(initialYear, fallbackYear) {
        mutableIntStateOf(initialYear ?: fallbackYear)
    }
    val report = remember(records, selectedYear) {
        AnnualReportEngine.generate(records, selectedYear)
    }

    val narrativeStates by AnnualAiNarrativeService.shared.statesFlow.collectAsState()
    val mixStates by AnnualAiNarrativeService.shared.mixStatesFlow.collectAsState()
    val generatingMixKeys by AnnualAiNarrativeService.shared.generatingMixKeysFlow.collectAsState()
    val notesHidden by AppModel.annualAiNotesHiddenFlow.collectAsState()
    val selectedLens by AppModel.annualNarrativeLensFlow.collectAsState()
    val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
    val reportLang = remember(s) { if (ins === InsightStringsEn) "en" else "zh" }
    val narrativeKey = remember(selectedYear, reportLang, selectedLens) {
        AnnualAiNarrativeService.shared.keyOf(selectedYear, reportLang, selectedLens)
    }
    val mixKey = remember(selectedYear, reportLang, currentProviderId) {
        AnnualAiNarrativeService.shared.mixKeyOf(selectedYear, reportLang, currentProviderId)
    }
    val nextMix = mixStates[mixKey]
    val generatingMix = mixKey in generatingMixKeys
    val narrativeState = remember(report, reportLang, selectedLens, narrativeStates, aiConfig) {
        if (!report.hasEnoughData) {
            null
        } else {
            narrativeStates[narrativeKey]
                ?: AnnualAiNarrativeService.shared.immediateFallbackState(report, reportLang, selectedLens)
        }
    }

    LaunchedEffect(
        selectedYear,
        report.hasEnoughData,
        report.playCount,
        report.totalMs,
        reportLang,
        selectedLens,
        aiConfig.enabled,
        aiConfig.annualInsightsEnabled,
        aiConfig.provider,
        aiConfig.baseUri,
        aiConfig.model,
        aiConfig.annualInsightsModel,
        aiConfig.apiKey,
    ) {
        if (report.hasEnoughData) {
            AnnualAiNarrativeService.shared.ensureLoaded(
                report = report,
                language = reportLang,
                lens = selectedLens,
                forceRefresh = false,
            )
        }
    }

    val onRefreshAiNotes: () -> Unit = {
        if (report.hasEnoughData) {
            scope.launch {
                val outcome = AnnualAiNarrativeService.shared.ensureLoaded(
                    report = report,
                    language = reportLang,
                    lens = selectedLens,
                    forceRefresh = true,
                )
                UiEvents.notify(
                    if (outcome == AnnualRefreshOutcome.UPDATED) ins.annualAiUpdatedToast
                    else ins.annualAiRefreshSkippedToast,
                )
            }
        }
    }

    val onGenerateNextMix: (Boolean) -> Unit = { force ->
        if (report.hasEnoughData) {
            scope.launch {
                val mix = AnnualAiNarrativeService.shared.generateNextChapterMix(
                    report = report,
                    language = reportLang,
                    providerId = currentProviderId,
                    forceRefresh = force,
                )
                if (mix == null) {
                    UiEvents.notify(ins.annualNextMixFailed)
                }
            }
        }
    }

    // 进入即标记该年份已阅，当年黄金窗口不再重复弹窗。
    LaunchedEffect(selectedYear, report.hasEnoughData) {
        if (report.hasEnoughData) {
            AppModel.markAnnualPrompted(selectedYear)
        }
    }

    // 进入年度总结、切换年份或切换/激活音源时，优先补齐该年度缺失的歌曲封面。
    LaunchedEffect(selectedYear, currentProviderId, sdkSessionRev) {
        AppModel.ensureListeningCoversEnriched(selectedYear)
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { CHAPTER_COUNT })
    val chapter = pagerState.currentPage

    // 章节配乐 BGM 联动
    var soundtrackEnabled by remember { mutableStateOf(false) }
    val playTrackById: (String) -> Unit = { mediaId ->
        if (isPlayableForAnnual(mediaId, currentProviderId)) {
            val canonical = CPMediaId.toCanonicalMediaId(mediaId, currentProviderId)
            scope.launch {
                AppModel.playback.playQueue(listOf(canonical), startIndex = 0)
            }
        } else {
            UiEvents.notify(ins.recentOtherSourceBlocked)
        }
    }

    LaunchedEffect(soundtrackEnabled, chapter, selectedYear) {
        if (!soundtrackEnabled) return@LaunchedEffect
        val targetId = spotlightMediaIdForChapter(report, chapter) ?: return@LaunchedEffect
        if (isPlayableForAnnual(targetId, currentProviderId) &&
            playbackState.currentTrack?.id != targetId
        ) {
            val canonical = CPMediaId.toCanonicalMediaId(targetId, currentProviderId)
            AppModel.playback.playQueue(listOf(canonical), startIndex = 0)
        }
    }

    // 动态封面种子色 & 4 色流体色盘提取：按当前章节主封面随页变化背景流体与 M3E 配色。
    val chapterCoverUrl = remember(report, chapter) { spotlightCoverForChapter(report, chapter) }
    var extractedSeed by remember(chapterCoverUrl) { mutableStateOf<Color?>(null) }
    var extractedFluidPalette by remember(chapterCoverUrl, isDark) { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(chapterCoverUrl, isDark) {
        extractedSeed = null
        extractedFluidPalette = null
        if (chapterCoverUrl.isNullOrBlank()) return@LaunchedEffect
        val (seed, fluid) = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = loadCoverBitmap(chapterCoverUrl, CoverSampleSizePx)
                    ?: return@runCatching null to null
                extractSeedColor(bmp) to extractCoverFluidPalette(bmp, isDark)
            }.getOrDefault(null to null)
        }
        extractedSeed = seed
        extractedFluidPalette = fluid
    }

    val defaultChapterPrimary = MaterialTheme.colorScheme.primary
    val defaultChapterTertiary = MaterialTheme.colorScheme.tertiary
    val chapterFallbackPrimary = when (chapter) {
        0 -> Color(0xFF5B6BFF)
        1 -> Color(0xFF00BFA5)
        2 -> Color(0xFFFF6D4D)
        3 -> Color(0xFF9C6BFF)
        4 -> circadianColorForHour(report.peakHour ?: 21)
        5 -> Color(0xFF3E7BFA)
        6 -> Color(0xFFE056FD)
        else -> defaultChapterPrimary
    }
    val targetPrimary = extractedSeed ?: chapterFallbackPrimary
    val targetTertiary = when (chapter) {
        0 -> Color(0xFFFF7A59)
        1 -> Color(0xFF7B61FF)
        2 -> Color(0xFFFFB74D)
        3 -> Color(0xFF00C2A8)
        4 -> circadianColorForHour(((report.peakHour ?: 21) + 7) % 24)
        5 -> Color(0xFF6B5CE7)
        6 -> Color(0xFFFFA94D)
        else -> defaultChapterTertiary
    }
    val animPrimary by animateColorAsState(targetPrimary, CpMotion.effects(), label = "annualPrimary")
    val animTertiary by animateColorAsState(targetTertiary, CpMotion.effects(), label = "annualTertiary")

    val chapterFluidPalette = remember(extractedFluidPalette, targetPrimary, targetTertiary, isDark) {
        extractedFluidPalette ?: buildChapterFluidPalette(
            primary = targetPrimary,
            tertiary = targetTertiary,
            dark = isDark,
        )
    }

    // 海报导出 & 歌单保存状态
    var posterStyle by remember { mutableStateOf(AnnualPosterStyle.CLASSIC_DATA) }
    var exportingPoster by remember { mutableStateOf(false) }
    var savingPlaylist by remember { mutableStateOf(false) }
    var showSplitMenu by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer()
    val fontFamily = MaterialTheme.typography.bodyLarge.fontFamily
    val density = LocalDensity.current
    val spDivisor = remember(density) { (density.density * density.fontScale).coerceAtLeast(0.1f) }

    val onExportPoster: () -> Unit = export@{
        if (exportingPoster) return@export
        exportingPoster = true
        scope.launch {
            val bytes = withContext(PlatformDispatchers.IO) {
                renderAnnualPosterPng(
                    report = report,
                    strings = s,
                    primaryAccent = animPrimary,
                    tertiaryAccent = animTertiary,
                    textMeasurer = textMeasurer,
                    fontFamily = fontFamily,
                    spDivisor = spDivisor,
                    posterStyle = posterStyle,
                    narrative = narrativeState?.narrative,
                )
            }
            if (bytes != null) {
                val res = saveImageToLocal(
                    imageBytes = bytes,
                    fileName = "CPPlayer-${report.year}-Annual-Recap",
                    extension = "png",
                    dialogTitle = ins.annualExportPoster,
                )
                when (res) {
                    is ImageSaveResult.Saved -> UiEvents.notify(ins.annualPosterSaved)
                    ImageSaveResult.Failed -> UiEvents.notify(ins.annualPosterFailed)
                    ImageSaveResult.Cancelled -> Unit
                }
            } else {
                UiEvents.notify(ins.annualPosterFailed)
            }
            exportingPoster = false
        }
    }

    val onPlayTopTracks: () -> Unit = {
        val playable = report.topTracks
            .filter { isPlayableForAnnual(it.mediaId, currentProviderId) }
            .map { CPMediaId.toCanonicalMediaId(it.mediaId, currentProviderId) }
        if (playable.isEmpty()) {
            UiEvents.notify(ins.recentOtherSourceBlocked)
        } else {
            scope.launch { AppModel.playback.playQueue(playable, startIndex = 0) }
        }
    }

    val saveTracksAsPlaylist: (String, List<String>) -> Unit = save@{ playlistName, rawMediaIds ->
        if (savingPlaylist || rawMediaIds.isEmpty()) return@save
        savingPlaylist = true
        scope.launch {
            val ok = withContext(PlatformDispatchers.IO) {
                val active = AppModel.activeProvider()
                if (active != null) {
                    val cloudIds = rawMediaIds
                        .filter { !it.startsWith("local://") }
                        .map { CPMediaId.toRawResourceId(it) }
                        .filter { it.isNotBlank() }
                        .distinct()
                    if (cloudIds.isNotEmpty()) {
                        val created = runCatching {
                            AppModel.musicRepository.createPlaylistResource(playlistName)
                        }.getOrNull() as? BackendResult.Success
                        val newId = created?.data
                        if (newId != null) {
                            return@withContext runCatching {
                                AppModel.musicRepository.addTracksToPlaylist(newId, cloudIds)
                            }.getOrDefault(false)
                        }
                    }
                }
                val localPaths = rawMediaIds
                    .filter { it.startsWith("local://") }
                    .map { it.removePrefix("local://audio/").removePrefix("local://video/") }
                    .filter { it.isNotBlank() }
                val pl = AppModel.localMedia.playlists.createPlaylist(playlistName)
                if (localPaths.isNotEmpty()) {
                    AppModel.localMedia.playlists.addTracks(pl.id, localPaths)
                }
                true
            }
            UiEvents.notify(
                if (ok) ins.annualPlaylistSaved(playlistName) else ins.exportHistoryFailed,
            )
            savingPlaylist = false
        }
    }

    val onSavePlaylist: () -> Unit = {
        saveTracksAsPlaylist(
            ins.annualPlaylistTitle(report.year),
            report.topTracks.map { it.mediaId },
        )
    }

    val onPlayNextMix: () -> Unit = {
        val ids = nextMix?.mediaIds.orEmpty()
        if (ids.isEmpty()) {
            UiEvents.notify(ins.annualNextMixFailed)
        } else {
            scope.launch { AppModel.playback.playQueue(ids, startIndex = 0) }
        }
    }

    val onSaveNextMix: () -> Unit = {
        val mix = nextMix
        if (mix != null && mix.mediaIds.isNotEmpty()) {
            saveTracksAsPlaylist(
                ins.annualNextMixPlaylistTitle(mix.targetYear),
                mix.mediaIds,
            )
        }
    }

    val onShareSummary: () -> Unit = {
        val text = ins.annualShareBody(
            year = report.year,
            duration = formatDurationShort(report.totalMs, s),
            topTrack = report.topTracks.firstOrNull()?.name,
            topArtist = report.topArtists.firstOrNull()?.name,
        )
        shareText(text)
    }

    val pageSurface = cpPageSurface()
    val fallbackBrush = remember(chapterFluidPalette, pageSurface) {
        Brush.verticalGradient(
            listOf(
                chapterFluidPalette.firstOrNull()?.copy(alpha = 0.65f) ?: pageSurface,
                chapterFluidPalette.lastOrNull() ?: pageSurface,
            ),
        )
    }

    DynamicSeedThemeHost(
        seedColor = targetPrimary,
        style = CpPaletteStyle.EXPRESSIVE,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.Escape -> {
                            onBack()
                            true
                        }
                        Key.DirectionRight -> {
                            if (chapter < CHAPTER_COUNT - 1) {
                                scope.launch { pagerState.animateScrollToPage(chapter + 1) }
                            }
                            true
                        }
                        Key.DirectionLeft -> {
                            if (chapter > 0) {
                                scope.launch { pagerState.animateScrollToPage(chapter - 1) }
                            }
                            true
                        }
                        else -> false
                    }
                },
            color = pageSurface,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .cpStandaloneFluidBackground(
                        palette = chapterFluidPalette,
                        fallback = fallbackBrush,
                        speed = 0.78f,
                        scale = 1.72f,
                        playing = true,
                    ),
            ) {
                val topPadding = maxOf(safeInsets.calculateTopPadding(), topChromeInset) + 8.dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = topPadding,
                            bottom = safeInsets.calculateBottomPadding(),
                        ),
                ) {
                    // 顶部：返回 + 8 段 M3E 波浪章节进度条 + 章节指示胶囊 + 年份切换 + 设置按钮
                    AnnualTopChrome(
                        year = selectedYear,
                        yearChoices = yearChoices,
                        currentChapter = chapter,
                        chapterNames = ins.annualChapterNames,
                        hasData = report.hasEnoughData,
                        accentColor = MaterialTheme.colorScheme.primary,
                        strings = s,
                        onBack = onBack,
                        onSelectYear = { selectedYear = it },
                        onSelectChapter = { target ->
                            scope.launch { pagerState.animateScrollToPage(target) }
                        },
                        onOpenSettings = onOpenSettings,
                    )

                    if (!report.hasEnoughData) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            StateSurface {
                                ContentState(
                                    title = ins.annualNoDataTitle(selectedYear),
                                    message = ins.annualNoDataNote,
                                )
                            }
                        }
                    } else {
                        // 主舞台：占满界面，宽屏自适应双栏杂志布局 / 手机全屏故事流
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) { page ->
                                val isActive = page == chapter
                                when (page) {
                                    0 -> PrologueChapter(
                                        report = report,
                                        strings = s,
                                        onPlayTrack = playTrackById,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                    )
                                    1 -> VolumeChapter(report, s, isActive = isActive)
                                    2 -> AnthemChapter(
                                        report = report,
                                        strings = s,
                                        playingTrackId = playbackState.currentTrack?.id,
                                        onPlayTrack = playTrackById,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                    )
                                    3 -> MuseChapter(
                                        report = report,
                                        strings = s,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                    )
                                    4 -> RhythmChapter(
                                        report = report,
                                        strings = s,
                                        isActive = isActive,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                    )
                                    5 -> HabitsChapter(
                                        report = report,
                                        strings = s,
                                        onPlayTrack = playTrackById,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                    )
                                    6 -> PersonaChapter(
                                        report = report,
                                        strings = s,
                                        isActive = isActive,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                    )
                                    else -> FinaleChapter(
                                        report = report,
                                        strings = s,
                                        savingPlaylist = savingPlaylist,
                                        exportingPoster = exportingPoster,
                                        onPlayTopTracks = onPlayTopTracks,
                                        onSavePlaylist = onSavePlaylist,
                                        onExportPoster = onExportPoster,
                                        onShareSummary = onShareSummary,
                                        onCoverLoadFailed = AppModel::reportBrokenListeningCover,
                                        narrativeState = narrativeState,
                                        notesHidden = notesHidden,
                                        selectedLens = selectedLens,
                                        onSelectLens = AppModel::setAnnualNarrativeLens,
                                        nextMix = nextMix,
                                        generatingMix = generatingMix,
                                        onGenerateNextMix = { onGenerateNextMix(false) },
                                        onRemixNextMix = { onGenerateNextMix(true) },
                                        onPlayNextMix = onPlayNextMix,
                                        onSaveNextMix = onSaveNextMix,
                                        posterStyle = posterStyle,
                                        onSelectPosterStyle = { posterStyle = it },
                                        onRefreshAiNotes = onRefreshAiNotes,
                                        onOpenAiSettings = onOpenAiSettings,
                                    )
                                }
                            }

                            if (expanded) {
                                DesktopChapterRail(
                                    names = ins.annualChapterNames,
                                    currentChapter = chapter,
                                    soundtrackEnabled = soundtrackEnabled,
                                    currentTrackName = playbackState.currentTrack?.name,
                                    onSelectChapter = { target ->
                                        scope.launch { pagerState.animateScrollToPage(target) }
                                    },
                                    modifier = Modifier
                                        .width(204.dp)
                                        .fillMaxHeight()
                                        .padding(end = 20.dp, top = 12.dp, bottom = 92.dp),
                                )
                            }
                        }
                    }
                }

                // 底部悬浮 M3E HorizontalFloatingToolbar + SplitButtonLayout
                if (report.hasEnoughData) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = safeInsets.calculateBottomPadding() + 18.dp,
                                start = 16.dp,
                                end = 16.dp,
                            ),
                    ) {
                        CpFloatingToolbar(
                            expanded = true,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                alpha = if (isDark) 0.78f else 0.88f,
                            ),
                        ) {
                            IconButton(
                                onClick = {
                                    if (chapter > 0) scope.launch { pagerState.animateScrollToPage(chapter - 1) }
                                },
                                enabled = chapter > 0,
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                            }

                            ToggleButton(
                                checked = soundtrackEnabled,
                                onCheckedChange = { soundtrackEnabled = it },
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = Color.Transparent,
                                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                if (soundtrackEnabled && playbackState.isPlaying) {
                                    CpPlayingEqualizer(isPlaying = true)
                                } else {
                                    Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                CpText(
                                    text = if (soundtrackEnabled) ins.annualBgmOn else ins.annualBgmOff,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                )
                            }

                            Spacer(Modifier.width(6.dp))

                            Box {
                                val onFinale = chapter >= CHAPTER_COUNT - 1
                                val nextName = ins.annualChapterNames.getOrElse(chapter + 1) { "" }
                                CpSplitButton(
                                    modifier = Modifier.width(196.dp).height(44.dp),
                                    trailingWidth = 48.dp,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    onLeadingClick = {
                                        if (onFinale) {
                                            onExportPoster()
                                        } else {
                                            scope.launch { pagerState.animateScrollToPage(chapter + 1) }
                                        }
                                    },
                                    leadingContent = {
                                        Icon(
                                            imageVector = if (onFinale) Icons.Filled.Download else Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        CpText(
                                            text = if (onFinale) ins.annualExportPoster else nextName,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    },
                                    onTrailingClick = { showSplitMenu = true },
                                    trailingContent = {
                                        Icon(Icons.Filled.MoreVert, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                )

                                DropdownMenu(
                                    expanded = showSplitMenu,
                                    onDismissRequest = { showSplitMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { CpText(ins.annualExportPoster) },
                                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                        onClick = {
                                            showSplitMenu = false
                                            onExportPoster()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { CpText(ins.annualPlayTopTracks) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                                        onClick = {
                                            showSplitMenu = false
                                            onPlayTopTracks()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { CpText(ins.annualSavePlaylist) },
                                        leadingIcon = { Icon(Icons.Filled.PlaylistAdd, contentDescription = null) },
                                        onClick = {
                                            showSplitMenu = false
                                            onSavePlaylist()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { CpText(ins.annualShareSummary) },
                                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                        onClick = {
                                            showSplitMenu = false
                                            onShareSummary()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { CpText(if (notesHidden) ins.annualAiShowNotes else ins.annualAiHideNotes) },
                                        leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                        onClick = {
                                            showSplitMenu = false
                                            AppModel.setAnnualAiNotesHidden(!notesHidden)
                                        },
                                    )
                                    if (narrativeState?.aiStatus == cp.player.core.ai.AiFeatureStatus.READY) {
                                        DropdownMenuItem(
                                            text = { CpText(ins.annualAiRefreshAction) },
                                            leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                            onClick = {
                                                showSplitMenu = false
                                                onRefreshAiNotes()
                                            },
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
}

private fun buildChapterFluidPalette(
    primary: Color,
    tertiary: Color,
    dark: Boolean,
): List<Color> {
    val pHct = Hct.fromInt(primary.toArgb())
    val tHct = Hct.fromInt(tertiary.toArgb())
    return if (dark) {
        val blob1 = Color(Hct.from(pHct.hue, 80.0, 52.0).toInt())
        val blob2 = Color(Hct.from(tHct.hue, 76.0, 48.0).toInt())
        val blob3 = Color(Hct.from((pHct.hue + 48.0) % 360.0, 74.0, 46.0).toInt())
        val base = Color(Hct.from(pHct.hue, 18.0, 11.0).toInt())
        listOf(blob1, blob2, blob3, base)
    } else {
        val blob1 = Color(Hct.from(pHct.hue, 42.0, 84.0).toInt())
        val blob2 = Color(Hct.from(tHct.hue, 38.0, 86.0).toInt())
        val blob3 = Color(Hct.from((pHct.hue - 42.0 + 360.0) % 360.0, 40.0, 82.0).toInt())
        val base = Color(Hct.from(pHct.hue, 2.2, 98.2).toInt())
        listOf(blob1, blob2, blob3, base)
    }
}

@Composable
private fun AnnualTopChrome(
    year: Int,
    yearChoices: List<Int>,
    currentChapter: Int,
    chapterNames: List<String>,
    hasData: Boolean,
    accentColor: Color,
    strings: cp.player.app.i18n.CpStrings,
    onBack: () -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectChapter: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val ins = strings.insights
    val isDark = LocalIsDarkTheme.current
    val buttonContainer = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.62f else 0.78f)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                FilledTonalIconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = buttonContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        text = ins.annualScreenTitle(year),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                    )
                    if (hasData) {
                        val chapterTitle = chapterNames.getOrElse(currentChapter) { "" }
                        CpText(
                            text = "${ins.annualChapterProgress(currentChapter + 1, CHAPTER_COUNT)} · $chapterTitle",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (yearChoices.size > 1) {
                    CpConnectedChoice(
                        selectedIndex = yearChoices.indexOf(year).coerceAtLeast(0),
                        labels = yearChoices.map { it.toString() },
                        onSelect = { idx -> yearChoices.getOrNull(idx)?.let(onSelectYear) },
                        modifier = Modifier.width((yearChoices.size * 62).dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onOpenSettings,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = buttonContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = ins.insightsSettingsTitle)
                }
            }
        }

        // 8 段故事进度条：当前页使用 M3E 波浪动态进度条
        if (hasData) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(CHAPTER_COUNT) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(20.dp)
                            .clip(CircleShape)
                            .clickable { onSelectChapter(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            idx == currentChapter -> {
                                CpWavyProgress(
                                    progress = 1f,
                                    color = accentColor,
                                    waveFlowing = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            idx < currentChapter -> {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                )
                            }
                            else -> {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopChapterRail(
    names: List<String>,
    currentChapter: Int,
    soundtrackEnabled: Boolean,
    currentTrackName: String?,
    onSelectChapter: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val railScroll = rememberScrollState()
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.56f else 0.74f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.12f else 0.08f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(railScroll)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            names.forEachIndexed { idx, label ->
                val active = idx == currentChapter
                Surface(
                    shape = if (active) CircleShape else MaterialTheme.shapes.large,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f) else Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(if (active) CircleShape else MaterialTheme.shapes.large)
                        .clickable { onSelectChapter(idx) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(
                                    if (active) CpMorphShape(MaterialShapes.Cookie9Sided) else CircleShape,
                                )
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            CpText(
                                text = (idx + 1).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        CpText(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (soundtrackEnabled && !currentTrackName.isNullOrBlank()) {
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.88f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        CpText(
                            text = currentTrackName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private fun spotlightCoverForChapter(report: AnnualReportData, chapter: Int): String? = when (chapter) {
    0 -> report.firstPlay?.coverUrl ?: report.coverMosaic.firstOrNull()
    2 -> report.topTracks.firstOrNull()?.coverUrl
    3 -> report.topArtists.firstOrNull()?.coverUrl ?: report.topAlbums.firstOrNull()?.coverUrl
    4 -> report.peakDay?.topTrackCoverUrl ?: report.coverMosaic.getOrNull(1)
    5 -> report.latestNightPlay?.coverUrl
    else -> report.coverMosaic.firstOrNull()
}

private fun spotlightMediaIdForChapter(report: AnnualReportData, chapter: Int): String? = when (chapter) {
    0 -> report.firstPlay?.mediaId
    2 -> report.topTracks.firstOrNull()?.mediaId
    5 -> report.latestNightPlay?.mediaId
    else -> report.topTracks.firstOrNull()?.mediaId
}

private fun isPlayableForAnnual(mediaId: String, activeProviderId: String): Boolean {
    if (mediaId.startsWith("local://")) return true
    val provider = CPMediaId.parseOrNull(mediaId)?.providerId
    return provider == null || provider == activeProviderId
}
