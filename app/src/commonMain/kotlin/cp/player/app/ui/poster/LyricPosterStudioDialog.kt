package cp.player.app.ui.poster

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import cp.player.app.ui.component.CpLoadingIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.ImageSaveResult
import cp.player.app.platform.saveImageToLocal
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.theme.cpSheetSurface
import cp.player.app.ui.theme.extractCoverFluidPalette
import cp.player.app.ui.theme.loadCoverBitmap
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.LyricsState
import cp.player.core.playback.SyncedLyricLine
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cp.player.core.util.PlatformDispatchers

private const val PosterCoverDecodePx = 720
private const val TabStyle = 0
private const val TabLyrics = 1

/**
 * 词境工坊（Lyric Poster Studio）：
 * 实时选句、切换 4 套杂志级版式、封面流体取色并导出高清 PNG 海报。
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
    var isSaving by remember { mutableStateOf(false) }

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

    val savePoster: () -> Unit = {
        if (!isSaving) {
            isSaving = true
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
                    val result = if (pngBytes == null || pngBytes.isEmpty()) {
                        ImageSaveResult.Failed
                    } else {
                        val fileName = sanitizePosterFileName("${track.name}-${track.artist}-${config.template.name.lowercase()}")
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
                } finally {
                    isSaving = false
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 1040.dp)
                .fillMaxWidth()
                .heightIn(max = 780.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = cpSheetSurface(),
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isWide = maxWidth >= 760.dp
                Column(modifier = Modifier.fillMaxWidth()) {
                    StudioTopBar(
                        title = s.player.lyricPosterTitle,
                        subtitle = "${track.name} · ${track.artist}",
                        onClose = { if (!isSaving) onDismiss() },
                    )

                    if (isWide) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(min = 500.dp, max = 660.dp)
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            PosterPreviewStage(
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
                                isSaving = isSaving,
                                onSave = savePoster,
                                modifier = Modifier
                                    .width(360.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PosterPreviewStage(
                                payload = payload,
                                palette = palette,
                                config = config,
                                coverBitmap = coverBitmap,
                                fontFamily = fontFamily,
                                spDivisor = spDivisor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(270.dp),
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
                                isSaving = isSaving,
                                onSave = savePoster,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 240.dp, max = 340.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTopBar(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            CpText(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            CpText(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PosterPreviewStage(
    payload: LyricPosterPayload,
    palette: LyricPosterPalette,
    config: LyricPosterConfig,
    coverBitmap: ImageBitmap?,
    fontFamily: androidx.compose.ui.text.font.FontFamily?,
    spDivisor: Float,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val qrPainter = if (config.showQrCode && !payload.shareUrl.isNullOrBlank()) {
        rememberQrCodePainter(payload.shareUrl)
    } else {
        null
    }
    val stageBg = cpSheetInnerSurface()
    val aspect = config.template.widthPx.toFloat() / config.template.heightPx.toFloat()

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(stageBg)
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 1f)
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
}

@OptIn(ExperimentalLayoutApi::class)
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
    isSaving: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部切换胶囊：版式与风格 / 选择歌词
        Surface(
            shape = CircleShape,
            color = cpSheetInnerSurface(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SegmentedTabChip(
                    label = s.player.lyricPosterTabStyle,
                    selected = activeTab == TabStyle,
                    onClick = { onSelectTab(TabStyle) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedTabChip(
                    label = "${s.player.lyricPosterTabLyrics} (${selectedIndices.size})",
                    selected = activeTab == TabLyrics,
                    onClick = { onSelectTab(TabLyrics) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 中间内容区
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (activeTab == TabStyle) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LyricPosterTemplate.entries.forEach { tpl ->
                            val selected = config.template == tpl
                            FilterChip(
                                selected = selected,
                                onClick = { onConfigChange(config.copy(template = tpl)) },
                                label = {
                                    CpText(
                                        text = templateLabel(s, tpl),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cpSheetInnerSurface(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            PosterToggleRow(
                                label = s.player.lyricPosterDarkTone,
                                checked = config.darkMode,
                                onCheckedChange = { onConfigChange(config.copy(darkMode = it)) },
                            )
                            if (hasTranslations) {
                                PosterToggleRow(
                                    label = s.player.lyricPosterShowTranslation,
                                    checked = config.showTranslation,
                                    onCheckedChange = { onConfigChange(config.copy(showTranslation = it)) },
                                )
                            }
                            if (hasQualityBadge) {
                                PosterToggleRow(
                                    label = s.player.lyricPosterShowQuality,
                                    checked = config.showQualityBadge,
                                    onCheckedChange = { onConfigChange(config.copy(showQualityBadge = it)) },
                                )
                            }
                            PosterToggleRow(
                                label = s.player.lyricPosterShowTimestamp,
                                checked = config.showTimestamp,
                                onCheckedChange = { onConfigChange(config.copy(showTimestamp = it)) },
                            )
                            if (hasQrUrl) {
                                PosterToggleRow(
                                    label = s.player.lyricPosterShowQr,
                                    checked = config.showQrCode,
                                    onCheckedChange = { onConfigChange(config.copy(showQrCode = it)) },
                                )
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CpText(
                            text = s.player.lyricPosterSelectedCount(selectedIndices.size, MaxPosterLyricLines),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (selectableLines.isNotEmpty()) {
                            TextButton(onClick = onResetLines) {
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
                            color = cpSheetInnerSurface(),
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
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(selectableLines) { idx, line ->
                                val selected = idx in selectedIndices
                                val bg by animateColorAsState(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer else cpSheetInnerSurface(),
                                )
                                val fg = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = bg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onToggleLine(idx) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = fg,
                                                modifier = Modifier.size(18.dp),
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

        // 底部主保存操作
        Button(
            onClick = onSave,
            enabled = !isSaving,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            if (isSaving) {
                CpLoadingIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                CpText(s.player.lyricPosterSaving, fontWeight = FontWeight.SemiBold)
            } else {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                CpText(s.player.lyricPosterSave, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SegmentedTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
    )
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = CircleShape,
        color = bg,
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            CpText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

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
            .padding(vertical = 4.dp),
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
        )
    }
}

private fun templateLabel(s: CpStrings, template: LyricPosterTemplate): String = when (template) {
    LyricPosterTemplate.CINEMA -> s.player.lyricPosterTemplateCinema
    LyricPosterTemplate.VINYL -> s.player.lyricPosterTemplateVinyl
    LyricPosterTemplate.FLUID_GLASS -> s.player.lyricPosterTemplateFluid
    LyricPosterTemplate.EDITORIAL -> s.player.lyricPosterTemplateEditorial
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
