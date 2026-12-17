package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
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
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.circadianColorForHour
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.poster.renderAnnualPosterPng
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.CoverSampleSizePx
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.theme.extractSeedColor
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.AnnualReportEngine
import cp.player.core.music.CPMediaId
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private const val CHAPTER_COUNT = 8

/**
 * M3 Expressive 年度听歌总结全屏沉浸故事页。
 *
 * 结合 `MaterialShapes` 几何形变、封面动态取色流体光晕、分段式 `LinearWavyProgressIndicator`、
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
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnnualReportContent(
    initialYear: Int?,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val s = cpStrings()
    val ins = s.insights
    val scope = rememberCoroutineScope()
    val expanded = LocalIsExpanded.current
    val isDark = LocalIsDarkTheme.current
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()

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

    // 动态封面种子色提取：按当前章节主封面随页变化背景流体氛围。
    val chapterCoverUrl = remember(report, chapter) { spotlightCoverForChapter(report, chapter) }
    var extractedSeed by remember(chapterCoverUrl) { mutableStateOf<Color?>(null) }
    LaunchedEffect(chapterCoverUrl) {
        extractedSeed = null
        if (chapterCoverUrl.isNullOrBlank()) return@LaunchedEffect
        val seed = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = loadCoverBitmap(chapterCoverUrl, CoverSampleSizePx) ?: return@runCatching null
                extractSeedColor(bmp)
            }.getOrNull()
        }
        extractedSeed = seed
    }

    val defaultChapterPrimary = MaterialTheme.colorScheme.primary
    val defaultChapterTertiary = MaterialTheme.colorScheme.tertiary
    val targetPrimary = extractedSeed ?: when (chapter) {
        0 -> defaultChapterPrimary
        2 -> Color(0xFFFF6D4D)
        3 -> Color(0xFF9C6BFF)
        4 -> circadianColorForHour(report.peakHour ?: 21)
        5 -> Color(0xFF3E7BFA)
        6 -> Color(0xFFE056FD)
        else -> defaultChapterPrimary
    }
    val targetTertiary = when (chapter) {
        0 -> defaultChapterTertiary
        1 -> Color(0xFF00C2A8)
        4 -> circadianColorForHour(((report.peakHour ?: 21) + 7) % 24)
        6 -> Color(0xFFFFA94D)
        else -> defaultChapterTertiary
    }
    val animPrimary by animateColorAsState(targetPrimary, CpMotion.effects(), label = "annualPrimary")
    val animTertiary by animateColorAsState(targetTertiary, CpMotion.effects(), label = "annualTertiary")

    // 海报导出 & 歌单保存状态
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

    val onSavePlaylist: () -> Unit = save@{
        if (savingPlaylist || report.topTracks.isEmpty()) return@save
        savingPlaylist = true
        scope.launch {
            val playlistName = ins.annualPlaylistTitle(report.year)
            val ok = withContext(PlatformDispatchers.IO) {
                val active = AppModel.activeProvider()
                if (active != null) {
                    val cloudIds = report.topTracks
                        .filter { !it.mediaId.startsWith("local://") }
                        .map { CPMediaId.toRawResourceId(it.mediaId) }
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
                val localPaths = report.topTracks
                    .filter { it.mediaId.startsWith("local://") }
                    .map { it.mediaId.removePrefix("local://audio/").removePrefix("local://video/") }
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

    val onShareSummary: () -> Unit = {
        val text = ins.annualShareBody(
            year = report.year,
            duration = formatDurationShort(report.totalMs, s),
            topTrack = report.topTracks.firstOrNull()?.name,
            topArtist = report.topArtists.firstOrNull()?.name,
        )
        shareText(text)
    }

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
        color = cpPageSurface(),
    ) {
        Box(Modifier.fillMaxSize()) {
            // 1. 流体呼吸光晕底层背景
            AnnualAmbientBackdrop(
                primaryGlow = animPrimary,
                tertiaryGlow = animTertiary,
                isDark = isDark,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = safeInsets.calculateTopPadding() + 8.dp,
                        bottom = safeInsets.calculateBottomPadding(),
                    ),
            ) {
                // 2. 顶部：返回 + 8 段 M3E 波浪章节进度条 + 年份切换 + 设置按钮
                AnnualTopChrome(
                    year = selectedYear,
                    yearChoices = yearChoices,
                    currentChapter = chapter,
                    hasData = report.hasEnoughData,
                    accentColor = animPrimary,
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
                    // 3. 主舞台：宽屏双栏杂志布局 / 手机全屏故事流
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .widthIn(max = 720.dp),
                        ) { page ->
                            val isActive = page == chapter
                            when (page) {
                                0 -> PrologueChapter(report, s, onPlayTrack = playTrackById)
                                1 -> VolumeChapter(report, s, isActive = isActive)
                                2 -> AnthemChapter(
                                    report = report,
                                    strings = s,
                                    playingTrackId = playbackState.currentTrack?.id,
                                    onPlayTrack = playTrackById,
                                )
                                3 -> MuseChapter(report, s)
                                4 -> RhythmChapter(report, s, isActive = isActive)
                                5 -> HabitsChapter(report, s, onPlayTrack = playTrackById)
                                6 -> PersonaChapter(report, s, isActive = isActive)
                                else -> FinaleChapter(
                                    report = report,
                                    strings = s,
                                    savingPlaylist = savingPlaylist,
                                    exportingPoster = exportingPoster,
                                    onPlayTopTracks = onPlayTopTracks,
                                    onSavePlaylist = onSavePlaylist,
                                    onExportPoster = onExportPoster,
                                    onShareSummary = onShareSummary,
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
                                    .width(248.dp)
                                    .fillMaxHeight()
                                    .padding(end = 20.dp, top = 12.dp, bottom = 96.dp),
                            )
                        }
                    }
                }
            }

            // 4. 底部悬浮 M3E HorizontalFloatingToolbar + SplitButtonLayout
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
                        containerColor = cpCardSurface().copy(alpha = 0.96f),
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
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnualAmbientBackdrop(
    primaryGlow: Color,
    tertiaryGlow: Color,
    isDark: Boolean,
) {
    val inf = rememberInfiniteTransition(label = "annualGlow")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2f * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "glowPhase",
    )
    val baseAlpha = if (isDark) 0.28f else 0.16f
    Canvas(Modifier.fillMaxSize()) {
        val cx1 = size.width * (0.25f + 0.06f * cos(phase))
        val cy1 = size.height * (0.22f + 0.05f * sin(phase))
        val r1 = size.maxDimension * 0.58f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = baseAlpha), Color.Transparent),
                center = Offset(cx1, cy1),
                radius = r1,
            ),
            center = Offset(cx1, cy1),
            radius = r1,
        )

        val cx2 = size.width * (0.78f - 0.06f * sin(phase))
        val cy2 = size.height * (0.74f + 0.05f * cos(phase))
        val r2 = size.maxDimension * 0.52f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryGlow.copy(alpha = baseAlpha * 0.85f), Color.Transparent),
                center = Offset(cx2, cy2),
                radius = r2,
            ),
            center = Offset(cx2, cy2),
            radius = r2,
        )
    }
}

@Composable
private fun AnnualTopChrome(
    year: Int,
    yearChoices: List<Int>,
    currentChapter: Int,
    hasData: Boolean,
    accentColor: Color,
    strings: cp.player.app.i18n.CpStrings,
    onBack: () -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectChapter: (Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val ins = strings.insights
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
                FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
                CpText(
                    text = ins.annualScreenTitle(year),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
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
                FilledTonalIconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Tune, contentDescription = ins.insightsSettingsTitle)
                }
            }
        }

        // 8 段故事进度条：当前页使用 M3E 波浪动态进度条
        if (hasData) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(CHAPTER_COUNT) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(16.dp)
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
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                )
                            }
                            else -> {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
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
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface().copy(alpha = 0.84f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            names.forEachIndexed { idx, label ->
                val active = idx == currentChapter
                Surface(
                    shape = if (active) CircleShape else MaterialTheme.shapes.large,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(if (active) CircleShape else MaterialTheme.shapes.large)
                        .clickable { onSelectChapter(idx) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(
                                    if (active) CpMorphShape(MaterialShapes.Cookie9Sided) else CircleShape,
                                )
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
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
                            maxLines = 1,
                        )
                    }
                }
            }

            if (soundtrackEnabled && !currentTrackName.isNullOrBlank()) {
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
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
                            maxLines = 1,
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
