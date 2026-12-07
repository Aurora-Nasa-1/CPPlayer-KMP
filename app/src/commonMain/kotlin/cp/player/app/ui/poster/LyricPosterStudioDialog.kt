package cp.player.app.ui.poster

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.ImageSaveResult
import cp.player.app.platform.ImageShareResult
import cp.player.app.platform.saveImageToLocal
import cp.player.app.platform.shareImage
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpDialog
import cp.player.app.ui.component.CpDialogDefaults
import cp.player.app.ui.component.CpDialogHeader
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.extractCoverFluidPalette
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.theme.rememberCpPageTransitions
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.LyricsState
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.PlatformDispatchers
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PosterCoverDecodePx = 720
private const val TabStyle = 0
private const val TabLyrics = 1

private enum class PosterExportAction {
    SAVE,
    SHARE,
}

/**
 * 词境工坊（Lyric Poster Studio）：
 * 实时选句、切换 4 套杂志级版式、封面流体取色，并支持导出高清 PNG 或直接分享海报。
 */
@Composable
fun LyricPosterStudioDialog(
    track: TrackSummary,
    lyricsState: LyricsState,
    activeLyricIndex: Int,
    formatInfo: AudioFormatInfo?,
    sourceQualityLabel: String?,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val systemDark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    val fontFamily = MaterialTheme.typography.bodyLarge.fontFamily
    val density = LocalDensity.current
    val spDivisor = remember(density) { (density.density * density.fontScale).coerceAtLeast(0.1f) }

    val rawLines = remember(lyricsState) {
        (lyricsState as? LyricsState.Success)?.lines.orEmpty()
    }
    val selectableLines = remember(rawLines) { filterSelectablePosterLyrics(rawLines) }
    val activeRawLine = rawLines.getOrNull(activeLyricIndex)

    var selectedIndices by remember(track.id, selectableLines) {
        mutableStateOf(pickInitialLyricIndices(selectableLines, activeRawLine, maxCount = 3))
    }
    var config by remember(track.id) {
        mutableStateOf(
            LyricPosterConfig(
                template = LyricPosterTemplate.FLUID_GLASS,
                darkMode = systemDark,
                showTranslation = selectableLines.any { !it.translation.isNullOrBlank() },
            ),
        )
    }
    var activeTab by remember { mutableIntStateOf(TabStyle) }
    var exportAction by remember { mutableStateOf<PosterExportAction?>(null) }
    val isBusy = exportAction != null

    var coverBitmap by remember(track.coverUrl) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(track.coverUrl) {
        val url = track.coverUrl?.takeIf { it.isNotBlank() }
        coverBitmap = if (url != null) {
            withContext(PlatformDispatchers.IO) { loadCoverBitmap(url, PosterCoverDecodePx) }
        } else {
            null
        }
    }

    val globalFluidPalette by AppModel.currentCoverFluidPalette.collectAsState()
    val coverSeed by AppModel.coverSeedFlow.collectAsState()
    var extractedFluidPalette by remember(track.coverUrl, config.darkMode) { mutableStateOf<List<Color>?>(null) }
    LaunchedEffect(coverBitmap, config.darkMode) {
        val bmp = coverBitmap
        extractedFluidPalette = if (bmp != null) {
            withContext(Dispatchers.Default) { extractCoverFluidPalette(bmp, config.darkMode) }
        } else {
            null
        }
    }

    val palette = remember(extractedFluidPalette, globalFluidPalette, coverSeed, config.darkMode) {
        val fallbackFluid = if (config.darkMode == systemDark) globalFluidPalette else null
        resolvePosterPalette(
            fluidPalette = extractedFluidPalette ?: fallbackFluid,
            seedColor = coverSeed,
            dark = config.darkMode,
        )
    }

    val selectedLines = remember(selectableLines, selectedIndices) {
        selectedIndices.sorted().mapNotNull { selectableLines.getOrNull(it) }
    }
    val shareUrl = remember(track.id, track.name, track.artist) { buildPosterSharePayload(track) }
    val qualityBadge = remember(formatInfo, sourceQualityLabel) {
        formatPosterQualityBadge(formatInfo, sourceQualityLabel)
    }
    val payload = remember(track, selectedLines, qualityBadge, shareUrl) {
        LyricPosterPayload(
            trackName = track.name,
            artist = track.artist,
            album = track.album,
            lines = selectedLines,
            qualityBadge = qualityBadge,
            shareUrl = shareUrl,
            firstTimestampMs = selectedLines.firstOrNull()?.time,
        )
    }
    val hasTranslations = remember(selectableLines) {
        selectableLines.any { !it.translation.isNullOrBlank() }
    }

    val exportPoster: (PosterExportAction) -> Unit = export@{ action ->
        if (exportAction != null) return@export
        exportAction = action
        scope.launch {
            try {
                val pngBytes = withContext(Dispatchers.Default) {
                    renderLyricPosterPng(
                        payload = payload,
                        palette = palette,
                        config = config,
                        coverBitmap = coverBitmap,
                        textMeasurer = textMeasurer,
                        fontFamily = fontFamily,
                        spDivisor = spDivisor,
                    )
                }
                val fileName = sanitizePosterFileName("${track.name}-${track.artist}-${config.template.name.lowercase()}")
                when (action) {
                    PosterExportAction.SAVE -> {
                        val result = if (pngBytes == null || pngBytes.isEmpty()) {
                            ImageSaveResult.Failed
                        } else {
                            withContext(PlatformDispatchers.IO) {
                                saveImageToLocal(
                                    imageBytes = pngBytes,
                                    fileName = fileName,
                                    extension = "png",
                                    dialogTitle = s.player.lyricPosterSaveDialogTitle,
                                )
                            }
                        }
                        when (result) {
                            is ImageSaveResult.Saved -> {
                                val msg = result.location?.let { s.player.lyricPosterSavedTo(it) } ?: s.player.lyricPosterSaved
                                UiEvents.notify(msg)
                            }
                            ImageSaveResult.Cancelled -> Unit
                            ImageSaveResult.Failed -> UiEvents.notify(s.player.lyricPosterSaveFailed)
                        }
                    }

                    PosterExportAction.SHARE -> {
                        val result = if (pngBytes == null || pngBytes.isEmpty()) {
                            ImageShareResult.Failed
                        } else {
                            withContext(PlatformDispatchers.IO) {
                                shareImage(
                                    imageBytes = pngBytes,
                                    fileName = fileName,
                                    extension = "png",
                                    shareText = "${track.name} - ${track.artist}",
                                    chooserTitle = s.player.lyricPosterShareTitle,
                                )
                            }
                        }
                        when (result) {
                            is ImageShareResult.Shared -> {
                                if (result.copiedToClipboard) {
                                    UiEvents.notify(s.player.lyricPosterSharedClipboard)
                                }
                            }
                            ImageShareResult.Unsupported -> UiEvents.notify(s.player.lyricPosterShareUnsupported)
                            ImageShareResult.Failed -> UiEvents.notify(s.player.lyricPosterShareFailed)
                        }
                    }
                }
            } finally {
                exportAction = null
            }
        }
    }

    CpDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        modifier = Modifier
            .padding(16.dp)
            .widthIn(max = 1040.dp)
            .fillMaxWidth()
            .heightIn(max = 780.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 760.dp
            Column(modifier = Modifier.fillMaxWidth()) {
                CpDialogHeader(
                    title = s.player.lyricPosterTitle,
                    subtitle = "${track.name} · ${track.artist}",
                    icon = Icons.Filled.Palette,
                    onClose = { if (!isBusy) onDismiss() },
                    closeEnabled = !isBusy,
                )

                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 500.dp, max = 648.dp)
                            .padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        PosterPreviewStage(
                            s = s,
                            payload = payload,
                            palette = palette,
                            config = config,
                            coverBitmap = coverBitmap,
                            fontFamily = fontFamily,
                            spDivisor = spDivisor,
                            modifier = Modifier
                                .weight(1.15f)
                                .fillMaxHeight(),
                        )

                        StudioControlColumn(
                            s = s,
                            activeTab = activeTab,
                            onSelectTab = { activeTab = it },
                            config = config,
                            onConfigChange = { config = it },
                            hasTranslations = hasTranslations,
                            hasQualityBadge = !qualityBadge.isNullOrBlank(),
                            hasQrUrl = !shareUrl.isNullOrBlank(),
                            selectableLines = selectableLines,
                            selectedIndices = selectedIndices,
                            onToggleLine = { idx ->
                                selectedIndices = toggleSelectedIndex(selectedIndices, idx)
                            },
                            onResetLines = {
                                selectedIndices = pickInitialLyricIndices(selectableLines, activeRawLine, maxCount = 3)
                            },
                            exportAction = exportAction,
                            onSave = { exportPoster(PosterExportAction.SAVE) },
                            onShare = { exportPoster(PosterExportAction.SHARE) },
                            compactTabs = false,
                            modifier = Modifier
                                .width(368.dp)
                                .fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PosterPreviewStage(
                            s = s,
                            payload = payload,
                            palette = palette,
                            config = config,
                            coverBitmap = coverBitmap,
                            fontFamily = fontFamily,
                            spDivisor = spDivisor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(268.dp),
                        )

                        StudioControlColumn(
                            s = s,
                            activeTab = activeTab,
                            onSelectTab = { activeTab = it },
                            config = config,
                            onConfigChange = { config = it },
                            hasTranslations = hasTranslations,
                            hasQualityBadge = !qualityBadge.isNullOrBlank(),
                            hasQrUrl = !shareUrl.isNullOrBlank(),
                            selectableLines = selectableLines,
                            selectedIndices = selectedIndices,
                            onToggleLine = { idx ->
                                selectedIndices = toggleSelectedIndex(selectedIndices, idx)
                            },
                            onResetLines = {
                                selectedIndices = pickInitialLyricIndices(selectableLines, activeRawLine, maxCount = 3)
                            },
                            exportAction = exportAction,
                            onSave = { exportPoster(PosterExportAction.SAVE) },
                            onShare = { exportPoster(PosterExportAction.SHARE) },
                            compactTabs = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 248.dp, max = 348.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterPreviewStage(
    s: CpStrings,
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    fontFamily: FontFamily?,
    spDivisor: Float,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val qrPainter = if (config.showQrCode && !payload.shareUrl.isNullOrBlank()) {
        rememberQrCodePainter(payload.shareUrl)
    } else {
        null
    }
    val stageBg = CpDialogDefaults.innerContainerColor()
    val targetAspect = config.template.widthPx.toFloat() / config.template.heightPx.toFloat()
    val animatedAspect by animateFloatAsState(
        targetValue = targetAspect,
        animationSpec = CpMotion.spatial(),
        label = "posterAspect",
    )

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = stageBg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .aspectRatio(animatedAspect, matchHeightConstraintsFirst = animatedAspect < 1f)
                        .shadow(16.dp, MaterialTheme.shapes.medium, clip = false)
                        .clip(MaterialTheme.shapes.medium),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawLyricPoster(
                            payload = payload,
                            palette = palette,
                            config = config,
                            coverBitmap = coverBitmap,
                            textMeasurer = textMeasurer,
                            fontFamily = fontFamily,
                            qrPainter = qrPainter,
                            spDivisor = spDivisor,
                        )
                    }
                }
            }

            // 预览画幅规格胶囊：展示当前模板与导出分辨率
            Surface(
                shape = CircleShape,
                color = CpDialogDefaults.containerColor().copy(alpha = 0.92f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
            ) {
                CpText(
                    text = "${templateLabel(s, config.template)} · ${config.template.widthPx}×${config.template.heightPx}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StudioControlColumn(
    s: CpStrings,
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    config: LyricPosterConfig,
    onConfigChange: (LyricPosterConfig) -> Unit,
    hasTranslations: Boolean,
    hasQualityBadge: Boolean,
    hasQrUrl: Boolean,
    selectableLines: List<SyncedLyricLine>,
    selectedIndices: Set<Int>,
    onToggleLine: (Int) -> Unit,
    onResetLines: () -> Unit,
    exportAction: PosterExportAction?,
    onSave: () -> Unit,
    onShare: () -> Unit,
    compactTabs: Boolean,
    modifier: Modifier = Modifier,
) {
    val pageTransitions = rememberCpPageTransitions()
    val switcherItems = remember(s, selectedIndices.size) {
        listOf(
            CpViewSwitcherItem(
                label = s.player.lyricPosterTabStyle,
                icon = Icons.Filled.Palette,
            ),
            CpViewSwitcherItem(
                label = s.player.lyricPosterTabLyrics,
                icon = Icons.Filled.Lyrics,
                badge = selectedIndices.size.takeIf { it > 0 }?.toString(),
            ),
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // M3E 连通形变页签切换器
        CpViewSwitcher(
            items = switcherItems,
            selectedIndex = activeTab,
            onSelect = onSelectTab,
            compact = compactTabs,
            containerColor = CpDialogDefaults.innerContainerColor(),
        )

        // 中间内容区：M3E Shared Axis X 横向切换动效
        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { pageTransitions.sharedAxisX(isPop = targetState == TabStyle) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "posterStudioTab",
        ) { tab ->
            if (tab == TabStyle) {
                StyleControlsPane(
                    s = s,
                    config = config,
                    onConfigChange = onConfigChange,
                    hasTranslations = hasTranslations,
                    hasQualityBadge = hasQualityBadge,
                    hasQrUrl = hasQrUrl,
                )
            } else {
                LyricsSelectionPane(
                    s = s,
                    selectableLines = selectableLines,
                    selectedIndices = selectedIndices,
                    onToggleLine = onToggleLine,
                    onResetLines = onResetLines,
                )
            }
        }

        // 底部 M3E 双胶囊动作组：保存 + 分享
        PosterExportActionsRow(
            s = s,
            exportAction = exportAction,
            onSave = onSave,
            onShare = onShare,
        )
    }
}

@Composable
private fun StyleControlsPane(
    s: CpStrings,
    config: LyricPosterConfig,
    onConfigChange: (LyricPosterConfig) -> Unit,
    hasTranslations: Boolean,
    hasQualityBadge: Boolean,
    hasQrUrl: Boolean,
) {
    val toggleRows = buildList {
        add(
            PosterToggleSpec(
                label = s.player.lyricPosterDarkTone,
                checked = config.darkMode,
                onCheckedChange = { onConfigChange(config.copy(darkMode = it)) },
            ),
        )
        if (hasTranslations) {
            add(
                PosterToggleSpec(
                    label = s.player.lyricPosterShowTranslation,
                    checked = config.showTranslation,
                    onCheckedChange = { onConfigChange(config.copy(showTranslation = it)) },
                ),
            )
        }
        if (hasQualityBadge) {
            add(
                PosterToggleSpec(
                    label = s.player.lyricPosterShowQuality,
                    checked = config.showQualityBadge,
                    onCheckedChange = { onConfigChange(config.copy(showQualityBadge = it)) },
                ),
            )
        }
        add(
            PosterToggleSpec(
                label = s.player.lyricPosterShowTimestamp,
                checked = config.showTimestamp,
                onCheckedChange = { onConfigChange(config.copy(showTimestamp = it)) },
            ),
        )
        if (hasQrUrl) {
            add(
                PosterToggleSpec(
                    label = s.player.lyricPosterShowQr,
                    checked = config.showQrCode,
                    onCheckedChange = { onConfigChange(config.copy(showQrCode = it)) },
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CpText(
            text = s.player.lyricPosterSectionTemplate,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )

        // 2×2 M3E 切换胶囊网格：选中态由形状变形为全圆胶囊
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LyricPosterTemplate.entries.chunked(2).forEach { rowTemplates ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowTemplates.forEach { tpl ->
                        CpToggleChip(
                            checked = config.template == tpl,
                            onCheckedChange = { onConfigChange(config.copy(template = tpl)) },
                            label = templateLabel(s, tpl),
                            icon = templateIcon(tpl),
                            containerColor = CpDialogDefaults.innerContainerColor(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        CpText(
            text = s.player.lyricPosterSectionOptions,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp),
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            color = CpDialogDefaults.innerContainerColor(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                toggleRows.forEachIndexed { index, item ->
                    PosterToggleRow(
                        label = item.label,
                        checked = item.checked,
                        onCheckedChange = item.onCheckedChange,
                    )
                    if (index < toggleRows.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsSelectionPane(
    s: CpStrings,
    selectableLines: List<SyncedLyricLine>,
    selectedIndices: Set<Int>,
    onToggleLine: (Int) -> Unit,
    onResetLines: () -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = ((selectedIndices.minOrNull() ?: 0) - 1).coerceAtLeast(0),
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                CpText(
                    text = s.player.lyricPosterSelectedCount(selectedIndices.size, MaxPosterLyricLines),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
            if (selectableLines.isNotEmpty()) {
                TextButton(
                    onClick = onResetLines,
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    CpText(s.player.lyricOffsetReset, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (selectableLines.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = CpDialogDefaults.innerContainerColor(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                CpText(
                    text = s.player.lyricPosterNoLyricsHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                    maxLines = 3,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(selectableLines) { idx, line ->
                    val selected = idx in selectedIndices
                    val bg by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            CpDialogDefaults.innerContainerColor()
                        },
                        animationSpec = CpMotion.effects(),
                        label = "posterLyricBg",
                    )
                    val corner by animateDpAsState(
                        targetValue = if (selected) 20.dp else 12.dp,
                        animationSpec = CpMotion.spatialFast(),
                        label = "posterLyricCorner",
                    )
                    val fg = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val rowShape = RoundedCornerShape(corner)
                    Surface(
                        shape = rowShape,
                        color = bg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .cpPressScale()
                            .clip(rowShape)
                            .clickable { onToggleLine(idx) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                CpText(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = fg,
                                    maxLines = 2,
                                )
                                if (!line.translation.isNullOrBlank()) {
                                    CpText(
                                        text = line.translation!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = fg.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = selected,
                                enter = scaleIn(CpMotion.spatialFast()) + fadeIn(CpMotion.effectsFast()),
                                exit = scaleOut(CpMotion.spatialFast()) + fadeOut(CpMotion.effectsFast()),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(14.dp),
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

@Composable
private fun PosterExportActionsRow(
    s: CpStrings,
    exportAction: PosterExportAction?,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    val isBusy = exportAction != null
    val isSaving = exportAction == PosterExportAction.SAVE
    val isSharing = exportAction == PosterExportAction.SHARE

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FilledTonalButton(
            onClick = onSave,
            enabled = !isBusy,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .cpPressScale(),
        ) {
            if (isSaving) {
                CpLoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.width(6.dp))
                CpAutoSizeText(
                    text = s.player.lyricPosterSaving,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpAutoSizeText(
                    text = s.player.lyricPosterSave,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Button(
            onClick = onShare,
            enabled = !isBusy,
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .cpPressScale(),
        ) {
            if (isSharing) {
                CpLoadingIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(6.dp))
                CpAutoSizeText(
                    text = s.player.lyricPosterSharing,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpAutoSizeText(
                    text = s.player.lyricPosterShare,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

private data class PosterToggleSpec(
    val label: String,
    val checked: Boolean,
    val onCheckedChange: (Boolean) -> Unit,
)

@Composable
private fun PosterToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        CpText(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            thumbContent = cpSwitchThumbContent(checked),
        )
    }
}

private fun templateLabel(s: CpStrings, template: LyricPosterTemplate): String = when (template) {
    LyricPosterTemplate.CINEMA -> s.player.lyricPosterTemplateCinema
    LyricPosterTemplate.VINYL -> s.player.lyricPosterTemplateVinyl
    LyricPosterTemplate.FLUID_GLASS -> s.player.lyricPosterTemplateFluid
    LyricPosterTemplate.EDITORIAL -> s.player.lyricPosterTemplateEditorial
}

private fun templateIcon(template: LyricPosterTemplate): ImageVector = when (template) {
    LyricPosterTemplate.CINEMA -> Icons.Filled.Movie
    LyricPosterTemplate.VINYL -> Icons.Filled.Album
    LyricPosterTemplate.FLUID_GLASS -> Icons.Filled.AutoAwesome
    LyricPosterTemplate.EDITORIAL -> Icons.AutoMirrored.Filled.MenuBook
}

private fun toggleSelectedIndex(current: Set<Int>, index: Int): Set<Int> {
    if (index in current) return current - index
    if (current.size >= MaxPosterLyricLines) {
        val oldest = current.minOrNull()
        return if (oldest != null) (current - oldest) + index else current
    }
    return current + index
}

private fun buildPosterSharePayload(track: TrackSummary): String {
    val parsed = runCatching { CPMediaId.parse(track.id) }.getOrNull()
    if (parsed != null && parsed.providerId != "local" && parsed.resourceId.isNotEmpty() && parsed.resourceId.all(Char::isDigit)) {
        return "https://music.163.com/song?id=${parsed.resourceId}"
    }
    return "${track.name} - ${track.artist}"
}
