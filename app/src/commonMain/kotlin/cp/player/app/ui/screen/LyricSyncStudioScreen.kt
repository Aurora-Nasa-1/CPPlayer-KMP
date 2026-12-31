package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberLyricFilePicker
import cp.player.app.platform.rememberLyricFileSaver
import cp.player.app.shortcut.TextInputShortcutGuard
import cp.player.app.ui.component.CpEmptyState
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.SmoothPositionSource
import cp.player.app.ui.component.resolveAnalyzableLocalPath
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.lyrics.LyricSyncCursor
import cp.player.core.lyrics.LyricSyncDraftLine
import cp.player.core.lyrics.LyricSyncEngine
import cp.player.core.lyrics.LyricSyncExportFormat
import cp.player.core.lyrics.LyricSyncGranularity
import cp.player.core.lyrics.LyricSyncWordSource
import cp.player.core.media.TrackMetadataOverride
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackTempoPitchConfig

private const val StudioTabPrepare = 0
private const val StudioTabSync = 1
private const val StudioTabExport = 2

private data class DraftSnapshot(
    val lines: List<LyricSyncDraftLine>,
    val cursor: LyricSyncCursor,
)

/**
 * 歌词打轴工坊（Lyric Sync Studio）。
 *
 * 参考 pxeemo/LySy 的流畅打轴交互，并深度融合本软件的智能逐字合成引擎
 *（`SmartKaraokeLrcSynthesizer`）、对唱/伴唱（TTML `ttm:agent` / `x-bg`）标注、
 * 异常长时间行检测、实时卡拉 OK 扫光预览以及持久化覆盖/边车文件写出。
 */
class LyricSyncStudioScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val colors = MaterialTheme.colorScheme
        val clipboard = LocalClipboardManager.current

        val controller = remember { runCatching { AppModel.playback }.getOrNull() }
        val stateFlow = controller?.state
        val playbackState = if (stateFlow != null) {
            stateFlow.collectAsState().value
        } else {
            cp.player.core.playback.PlaybackUiState()
        }
        val track = playbackState.currentTrack
        val tempoPitch by AppModel.tempoPitchFlow.collectAsState()

        // 守护全局快捷键：进入打轴工坊期间，Space / 方向键 / Ctrl+Z 等不被全局播放器劫持。
        DisposableEffect(Unit) {
            val endGuard = TextInputShortcutGuard.beginSession()
            onDispose { endGuard() }
        }

        // 平滑播放时钟（逐帧外推，仅在读取 State 的 lambda 内刷新）
        val positionSource = remember(track?.id) { SmoothPositionSource() }
        val smoothPositionMs = remember(positionSource) { mutableLongStateOf(playbackState.positionMs) }
        val latestPos by rememberUpdatedState(playbackState.positionMs)
        val latestPlaying by rememberUpdatedState(playbackState.isPlaying)

        LaunchedEffect(positionSource) {
            snapshotFlow { latestPos to latestPlaying }.collect { (pos, playing) ->
                positionSource.update(pos, playing)
                if (!playing) smoothPositionMs.longValue = pos
            }
        }
        LaunchedEffect(positionSource, playbackState.isPlaying) {
            if (!playbackState.isPlaying) return@LaunchedEffect
            while (true) {
                withFrameNanos {
                    smoothPositionMs.longValue = positionSource.currentMs()
                }
            }
        }

        // 打轴状态
        var granularity by remember { mutableStateOf(LyricSyncGranularity.WORD) }
        var draftLines by remember(track?.id) {
            val initialSynced = (playbackState.lyrics as? LyricsState.Success)?.lines.orEmpty()
            mutableStateOf(
                if (initialSynced.isNotEmpty()) {
                    LyricSyncEngine.fromSyncedLines(initialSynced, preserveTimestamps = true, granularity = LyricSyncGranularity.WORD)
                } else {
                    emptyList()
                },
            )
        }
        var cursor by remember(track?.id) { mutableStateOf(LyricSyncCursor(0, 0)) }
        var activeTab by remember(track?.id) {
            mutableIntStateOf(if (draftLines.isEmpty()) StudioTabPrepare else StudioTabSync)
        }
        var rawText by remember(track?.id) { mutableStateOf("") }
        var preserveTimestampsOnLoad by remember { mutableStateOf(true) }
        var reactionOffsetMs by remember { mutableLongStateOf(-50L) }
        var exportFormat by remember { mutableStateOf(LyricSyncExportFormat.ELRC) }
        var includeHeaders by remember { mutableStateOf(true) }
        var isEditingText by remember { mutableStateOf(false) }

        val localPath = remember(track?.id) { track?.id?.let(::resolveAnalyzableLocalPath) }
        val canWriteSidecar = remember(localPath) {
            !localPath.isNullOrBlank() &&
                !localPath.startsWith("content://") &&
                !localPath.contains("://")
        }
        var writeSidecar by remember(track?.id, canWriteSidecar) { mutableStateOf(canWriteSidecar) }

        // 撤销 / 重做历史栈（最多 80 步）
        val undoStack = remember(track?.id) { mutableStateListOf<DraftSnapshot>() }
        val redoStack = remember(track?.id) { mutableStateListOf<DraftSnapshot>() }

        fun commitChange(newLines: List<LyricSyncDraftLine>, newCursor: LyricSyncCursor = cursor) {
            undoStack.add(DraftSnapshot(draftLines, cursor))
            if (undoStack.size > 80) undoStack.removeAt(0)
            redoStack.clear()
            draftLines = newLines
            cursor = LyricSyncEngine.clampCursor(newLines, newCursor, granularity)
        }

        fun performUndo() {
            val prev = undoStack.removeLastOrNull() ?: return
            redoStack.add(DraftSnapshot(draftLines, cursor))
            draftLines = prev.lines
            cursor = LyricSyncEngine.clampCursor(prev.lines, prev.cursor, granularity)
        }

        fun performRedo() {
            val next = redoStack.removeLastOrNull() ?: return
            undoStack.add(DraftSnapshot(draftLines, cursor))
            draftLines = next.lines
            cursor = LyricSyncEngine.clampCursor(next.lines, next.cursor, granularity)
        }

        // 异常超长歌词行检测（融合 SmartKaraokeLrcSynthesizer）
        val anomalies = remember(draftLines) { LyricSyncEngine.detectAnomalies(draftLines) }
        val smartLineCount = remember(draftLines) {
            draftLines.count { it.wordSource == LyricSyncWordSource.SMART && it.hasAnyWordTiming }
        }
        val timedLineCount = remember(draftLines) { draftLines.count { it.isTimed } }

        // 导出预览文本（仅在 Export 页签或有改动时计算）
        val exportedText = remember(draftLines, exportFormat, includeHeaders, track?.name, track?.artist, track?.album, playbackState.durationMs) {
            if (activeTab == StudioTabExport) {
                LyricSyncEngine.export(
                    lines = draftLines,
                    format = exportFormat,
                    title = track?.name,
                    artist = track?.artist,
                    album = track?.album,
                    trackDurationMs = playbackState.durationMs,
                    includeHeaderTags = includeHeaders,
                )
            } else {
                ""
            }
        }

        // 文件导入与导出选择器
        val openLyricPicker = rememberLyricFilePicker { content ->
            if (!content.isNullOrBlank()) {
                val parsed = LyricSyncEngine.fromRawText(
                    raw = content,
                    preserveTimestamps = preserveTimestampsOnLoad,
                    granularity = granularity,
                )
                if (parsed.isNotEmpty()) {
                    rawText = content
                    commitChange(parsed, LyricSyncCursor(0, 0))
                    activeTab = StudioTabSync
                    UiEvents.notify("已导入 ${parsed.size} 行歌词")
                } else {
                    UiEvents.notify("未识别出有效歌词内容")
                }
            }
        }

        val exportFileName = remember(track?.name, exportFormat) {
            val base = track?.name?.replace(Regex("[\\\\/:*?\"<>|]"), "_")?.ifBlank { "lyrics" } ?: "lyrics"
            "$base.${exportFormat.extension}"
        }
        val saveLyricFile = rememberLyricFileSaver(
            fileName = exportFileName,
            extension = exportFormat.extension,
            provideContent = {
                LyricSyncEngine.export(
                    lines = draftLines,
                    format = exportFormat,
                    title = track?.name,
                    artist = track?.artist,
                    album = track?.album,
                    trackDurationMs = playbackState.durationMs,
                    includeHeaderTags = includeHeaders,
                )
            },
            onFinished = { saved ->
                if (saved) UiEvents.notify(s.player.lyricSyncSavedFile)
            },
        )

        // 核心打轴动作
        fun tapStamp() {
            if (draftLines.isEmpty()) return
            val rawPos = positionSource.currentMs()
            val effectiveMs = (rawPos + reactionOffsetMs).coerceAtLeast(0L)
            val result = LyricSyncEngine.stampAt(
                lines = draftLines,
                cursor = cursor,
                timestampMs = effectiveMs,
                granularity = granularity,
                autoAdvance = true,
            )
            commitChange(result.lines, result.cursor)
            if (result.completed) {
                UiEvents.notify(s.player.lyricSyncAllDone)
            }
        }

        fun stepBackAndUndo() {
            if (draftLines.isEmpty()) return
            val result = LyricSyncEngine.stepBackAndUndo(draftLines, cursor, granularity)
            commitChange(result.lines, result.cursor)
            result.suggestedSeekMs?.let { controller?.seekTo(it) }
        }

        fun stampLineEnd() {
            if (draftLines.isEmpty()) return
            val effectiveMs = (positionSource.currentMs() + reactionOffsetMs).coerceAtLeast(0L)
            val result = LyricSyncEngine.stampLineEnd(draftLines, cursor, effectiveMs, advanceToNextLine = true)
            commitChange(result.lines, result.cursor)
        }

        fun relistenCurrentLine() {
            val curStart = draftLines.getOrNull(cursor.lineIndex)?.startMs
                ?: (cursor.lineIndex - 1 downTo 0).firstNotNullOfOrNull { draftLines[it].startMs }
                ?: 0L
            controller?.seekTo((curStart - 1_500L).coerceAtLeast(0L))
        }

        fun nudgeActive(deltaMs: Long) {
            val next = LyricSyncEngine.nudgeTimestamp(draftLines, cursor, granularity, deltaMs)
            if (next != draftLines) commitChange(next, cursor)
        }

        fun smartFillAll() {
            val res = LyricSyncEngine.smartSynthesizeAll(draftLines, overwriteManual = false)
            if (res.updatedLineCount > 0) {
                commitChange(res.lines, cursor)
                UiEvents.notify(s.player.lyricSyncSmartFilled(res.updatedLineCount))
            } else if (timedLineCount == 0) {
                UiEvents.notify("请先打下至少一行的起始时间，再用智能逐字补全")
            } else {
                UiEvents.notify("当前所有已打轴行均已完成逐字时间")
            }
        }

        fun smartFillLine(idx: Int) {
            val res = LyricSyncEngine.smartSynthesizeLine(draftLines, idx)
            if (res.updatedLineCount > 0) {
                commitChange(res.lines, cursor)
                UiEvents.notify("已为第 ${idx + 1} 行智能补全逐字时间")
            } else {
                UiEvents.notify("请先为该行打下起始时间")
            }
        }

        fun applyToCurrentTrack() {
            if (track == null || timedLineCount == 0) return
            val applyFormat = if (exportFormat == LyricSyncExportFormat.TTML || draftLines.any { it.isBackground || it.alignment != cp.player.core.playback.LyricAlignment.UNSPECIFIED }) {
                LyricSyncExportFormat.TTML
            } else if (draftLines.any { it.hasAnyWordTiming }) {
                LyricSyncExportFormat.ELRC
            } else {
                LyricSyncExportFormat.LRC
            }
            val payload = LyricSyncEngine.export(
                lines = draftLines,
                format = applyFormat,
                title = track.name,
                artist = track.artist,
                album = track.album,
                trackDurationMs = playbackState.durationMs,
                includeHeaderTags = true,
            )
            val existing = AppModel.trackMetadata.overrideOf(track.id)
            val ov = (existing ?: TrackMetadataOverride(mediaId = track.id)).copy(
                mediaId = track.id,
                lyrics = payload,
            )
            val sidecarSaved = AppModel.trackMetadata.save(
                override = ov,
                baseTrack = track,
                localPath = localPath,
                writeSidecarLyrics = writeSidecar && canWriteSidecar,
            )
            UiEvents.notify(if (sidecarSaved) s.player.lyricSyncAppliedWithSidecar else s.player.lyricSyncApplied)
        }

        // 打轴焦点管理：进入打轴页自动获取键盘焦点
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(activeTab, isEditingText) {
            if (activeTab == StudioTabSync && !isEditingText) {
                runCatching { focusRequester.requestFocus() }
            }
        }

        // 列表自动滚动至当前打轴行
        val listState = rememberLazyListState()
        LaunchedEffect(cursor.lineIndex, activeTab) {
            if (activeTab == StudioTabSync && cursor.lineIndex in draftLines.indices) {
                val target = (cursor.lineIndex - 1).coerceAtLeast(0)
                runCatching { listState.animateScrollToItem(target) }
            }
        }

        // 当前/下一个待打点文本预览
        val currentTokenLabel = remember(draftLines, cursor, granularity) {
            val line = draftLines.getOrNull(cursor.lineIndex) ?: return@remember ""
            if (granularity == LyricSyncGranularity.LINE || line.words.isEmpty()) {
                line.text
            } else {
                line.words.getOrNull(cursor.wordIndex)?.text ?: line.text
            }
        }
        val nextTokenLabel = remember(draftLines, cursor, granularity) {
            val line = draftLines.getOrNull(cursor.lineIndex) ?: return@remember null
            if (granularity == LyricSyncGranularity.LINE || line.words.isEmpty()) {
                draftLines.getOrNull(cursor.lineIndex + 1)?.text
            } else {
                line.words.getOrNull(cursor.wordIndex + 1)?.text
                    ?: draftLines.getOrNull(cursor.lineIndex + 1)?.words?.firstOrNull()?.text
                    ?: draftLines.getOrNull(cursor.lineIndex + 1)?.text
            }
        }

        Surface(
            color = cpPageSurface(),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (event.key == Key.Escape) {
                        navigator.pop()
                        return@onPreviewKeyEvent true
                    }
                    if (isEditingText) return@onPreviewKeyEvent false

                    val ctrl = event.isCtrlPressed || event.isMetaPressed
                    if (ctrl) {
                        return@onPreviewKeyEvent when (event.key) {
                            Key.Z -> {
                                if (event.isShiftPressed) performRedo() else performUndo()
                                true
                            }
                            Key.Y -> {
                                performRedo()
                                true
                            }
                            else -> false
                        }
                    }

                    if (activeTab != StudioTabSync) return@onPreviewKeyEvent false

                    when (event.key) {
                        Key.Spacebar -> {
                            if (event.isShiftPressed) stepBackAndUndo() else tapStamp()
                            true
                        }
                        Key.Backspace -> {
                            stepBackAndUndo()
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            stampLineEnd()
                            true
                        }
                        Key.DirectionUp -> {
                            cursor = LyricSyncEngine.clampCursor(draftLines, LyricSyncCursor(cursor.lineIndex - 1, 0), granularity)
                            true
                        }
                        Key.DirectionDown -> {
                            cursor = LyricSyncEngine.clampCursor(draftLines, LyricSyncCursor(cursor.lineIndex + 1, 0), granularity)
                            true
                        }
                        Key.DirectionLeft -> {
                            if (event.isShiftPressed) nudgeActive(-100L)
                            else controller?.seekTo((positionSource.currentMs() - 2_000L).coerceAtLeast(0L))
                            true
                        }
                        Key.DirectionRight -> {
                            if (event.isShiftPressed) nudgeActive(100L)
                            else controller?.seekTo((positionSource.currentMs() + 2_000L).coerceAtMost(playbackState.durationMs.coerceAtLeast(1L)))
                            true
                        }
                        Key.P -> {
                            controller?.togglePlayPause()
                            true
                        }
                        Key.R -> {
                            relistenCurrentLine()
                            true
                        }
                        Key.S -> {
                            smartFillLine(cursor.lineIndex)
                            true
                        }
                        else -> false
                    }
                },
        ) {
            if (track == null) {
                Column(Modifier.fillMaxSize()) {
                    StudioTopBar(
                        title = s.player.lyricSyncTitle,
                        subtitle = null,
                        canUndo = false,
                        canRedo = false,
                        onBack = { navigator.pop() },
                        onUndo = {},
                        onRedo = {},
                    )
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        CpEmptyState(
                            title = s.player.lyricSyncTitle,
                            message = s.player.lyricSyncNoTrack,
                            icon = Icons.Rounded.MusicNote,
                            actionLabel = s.common.back,
                            onAction = { navigator.pop() },
                        )
                    }
                }
                return@Surface
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // 顶栏
                StudioTopBar(
                    title = s.player.lyricSyncTitle,
                    subtitle = "${track.name} · ${track.artist}",
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    onBack = { navigator.pop() },
                    onUndo = { performUndo() },
                    onRedo = { performRedo() },
                )

                // 整体打轴进度细线
                if (draftLines.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { (timedLineCount.toFloat() / draftLines.size).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = colors.primary,
                        trackColor = colors.surfaceContainerHighest,
                    )
                }

                // 3 阶段连接按钮组（M3E Connected ButtonGroup）
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    CpViewSwitcher(
                        items = listOf(
                            CpViewSwitcherItem(
                                label = s.player.lyricSyncTabPrepare,
                                icon = Icons.Rounded.EditNote,
                                badge = draftLines.size.takeIf { it > 0 }?.toString(),
                            ),
                            CpViewSwitcherItem(
                                label = s.player.lyricSyncTabSync,
                                icon = Icons.Rounded.TouchApp,
                                badge = if (draftLines.isNotEmpty()) "$timedLineCount/${draftLines.size}" else null,
                            ),
                            CpViewSwitcherItem(
                                label = s.player.lyricSyncTabExport,
                                icon = Icons.Rounded.Download,
                            ),
                        ),
                        selectedIndex = activeTab,
                        onSelect = { activeTab = it },
                        compact = false,
                    )
                }

                // 内容切换
                val tabFadeSpec = CpMotion.effectsFast<Float>()
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = { fadeIn(tabFadeSpec) togetherWith fadeOut(tabFadeSpec) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "lyricSyncTabContent",
                ) { tab ->
                    when (tab) {
                        StudioTabPrepare -> LyricSyncPreparePane(
                            lines = draftLines,
                            rawText = rawText,
                            preserveTimestampsOnLoad = preserveTimestampsOnLoad,
                            strings = s,
                            onRawTextChange = { rawText = it },
                            onTogglePreserveTimestamps = { preserveTimestampsOnLoad = it },
                            onParseRawToDraft = {
                                val parsed = LyricSyncEngine.fromRawText(rawText, preserveTimestampsOnLoad, granularity)
                                if (parsed.isNotEmpty()) {
                                    commitChange(parsed, LyricSyncCursor(0, 0))
                                    activeTab = StudioTabSync
                                    UiEvents.notify("已解析 ${parsed.size} 行歌词")
                                }
                            },
                            onLoadCurrentTrackLyrics = { keepTime ->
                                val synced = (playbackState.lyrics as? LyricsState.Success)?.lines.orEmpty()
                                if (synced.isEmpty()) {
                                    UiEvents.notify("当前歌曲暂无在线/本地歌词")
                                } else {
                                    val next = LyricSyncEngine.fromSyncedLines(synced, preserveTimestamps = keepTime, granularity = granularity)
                                    commitChange(next, LyricSyncCursor(0, 0))
                                    activeTab = StudioTabSync
                                    UiEvents.notify("已载入 ${next.size} 行歌词")
                                }
                            },
                            onImportFile = { openLyricPicker() },
                            onAddLine = {
                                commitChange(
                                    LyricSyncEngine.insertLineAfter(draftLines, draftLines.lastIndex, "", granularity),
                                    cursor,
                                )
                            },
                            onUpdateLineText = { idx, text ->
                                commitChange(LyricSyncEngine.updateLineText(draftLines, idx, text, granularity), cursor)
                            },
                            onUpdateLineTranslation = { idx, tr ->
                                commitChange(LyricSyncEngine.updateLineTranslation(draftLines, idx, tr), cursor)
                            },
                            onCycleAlignment = { idx ->
                                commitChange(LyricSyncEngine.cycleAlignment(draftLines, idx), cursor)
                            },
                            onToggleBackground = { idx ->
                                commitChange(LyricSyncEngine.toggleBackground(draftLines, idx), cursor)
                            },
                            onMoveLine = { from, to ->
                                commitChange(LyricSyncEngine.moveLine(draftLines, from, to), cursor)
                            },
                            onRemoveLine = { idx ->
                                commitChange(LyricSyncEngine.removeLine(draftLines, idx), cursor)
                            },
                            onSortByTimestamp = {
                                commitChange(LyricSyncEngine.sortByTimestamp(draftLines), cursor)
                            },
                            onClearAllTiming = {
                                commitChange(LyricSyncEngine.clearAllTiming(draftLines, granularity), LyricSyncCursor(0, 0))
                            },
                            onGoToSync = { activeTab = StudioTabSync },
                            onTextFocusChanged = { isEditingText = it },
                        )

                        StudioTabSync -> {
                            if (draftLines.isEmpty()) {
                                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CpEmptyState(
                                        title = "还没有歌词草稿",
                                        message = s.player.lyricSyncNoLines,
                                        icon = Icons.Rounded.EditNote,
                                        actionLabel = "去准备歌词",
                                        onAction = { activeTab = StudioTabPrepare },
                                    )
                                }
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    // 粒度与智能逐字融合工具栏
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        listOf(
                                            LyricSyncGranularity.LINE to s.player.lyricSyncModeLine,
                                            LyricSyncGranularity.WORD to s.player.lyricSyncModeWord,
                                            LyricSyncGranularity.SYLLABLE to s.player.lyricSyncModeSyllable,
                                        ).forEach { (mode, label) ->
                                            CpToggleChip(
                                                checked = granularity == mode,
                                                onCheckedChange = {
                                                    granularity = mode
                                                    draftLines = LyricSyncEngine.retokenizeUntimedOrEmpty(draftLines, mode)
                                                    cursor = LyricSyncEngine.clampCursor(draftLines, cursor, mode)
                                                },
                                                label = label,
                                            )
                                        }

                                        Spacer(Modifier.width(4.dp))

                                        // 智能逐字一键补全（融合 SmartKaraokeLrcSynthesizer）
                                        CpToggleChip(
                                            checked = smartLineCount > 0,
                                            onCheckedChange = { smartFillAll() },
                                            label = s.player.lyricSyncSmartFillAll,
                                            icon = Icons.Rounded.AutoAwesome,
                                            badge = smartLineCount.takeIf { it > 0 }?.toString(),
                                        )

                                        if (smartLineCount > 0) {
                                            CpToggleChip(
                                                checked = false,
                                                onCheckedChange = {
                                                    commitChange(LyricSyncEngine.clearSmartWords(draftLines, granularity), cursor)
                                                    UiEvents.notify("已清除智能合成逐字（保留行轴与手打逐字）")
                                                },
                                                label = s.player.lyricSyncClearSmart,
                                                icon = Icons.Rounded.CleaningServices,
                                            )
                                        }
                                    }

                                    // 响应式双栏 / 单栏打轴工作台
                                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        val isWide = maxWidth >= 840.dp
                                        val timelineContent: @Composable (Modifier) -> Unit = { listModifier ->
                                            LazyColumn(
                                                state = listState,
                                                modifier = listModifier,
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                itemsIndexed(
                                                    items = draftLines,
                                                    key = { _, item -> item.id },
                                                ) { idx, line ->
                                                    LyricSyncTimelineRow(
                                                        index = idx,
                                                        line = line,
                                                        isActiveLine = idx == cursor.lineIndex,
                                                        cursor = cursor,
                                                        granularity = granularity,
                                                        anomaly = anomalies[idx],
                                                        strings = s,
                                                        onSelectLine = {
                                                            cursor = LyricSyncEngine.clampCursor(draftLines, LyricSyncCursor(idx, 0), granularity)
                                                        },
                                                        onSelectWord = { wi ->
                                                            cursor = LyricSyncEngine.clampCursor(draftLines, LyricSyncCursor(idx, wi), granularity)
                                                        },
                                                        onSeekToMs = { ms -> controller?.seekTo(ms) },
                                                        onSmartFillLine = { smartFillLine(idx) },
                                                        onClampAnomaly = { anom ->
                                                            commitChange(LyricSyncEngine.clampAnomalyTail(draftLines, idx, anom), cursor)
                                                            UiEvents.notify("已截断尾部留白")
                                                        },
                                                        onCycleAlignment = {
                                                            commitChange(LyricSyncEngine.cycleAlignment(draftLines, idx), cursor)
                                                        },
                                                        onToggleBackground = {
                                                            commitChange(LyricSyncEngine.toggleBackground(draftLines, idx), cursor)
                                                        },
                                                        onClearLineTiming = {
                                                            commitChange(LyricSyncEngine.clearLineTiming(draftLines, idx, granularity), cursor)
                                                        },
                                                    )
                                                }
                                                item { Spacer(Modifier.height(16.dp)) }
                                            }
                                        }

                                        if (isWide) {
                                            Row(
                                                modifier = Modifier.fillMaxSize().padding(top = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                timelineContent(Modifier.weight(0.60f).fillMaxHeight())
                                                Column(
                                                    modifier = Modifier
                                                        .weight(0.40f)
                                                        .fillMaxHeight()
                                                        .padding(end = 16.dp, top = 6.dp, bottom = 12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    LiveKaraokePreviewCard(
                                                        lines = draftLines,
                                                        positionProvider = { smoothPositionMs.longValue },
                                                    )
                                                    LyricSyncTapDeck(
                                                        currentTokenLabel = currentTokenLabel,
                                                        nextTokenLabel = nextTokenLabel,
                                                        positionMs = smoothPositionMs.longValue,
                                                        durationMs = playbackState.durationMs,
                                                        isPlaying = playbackState.isPlaying,
                                                        playbackSpeed = tempoPitch.clampedSpeed,
                                                        reactionOffsetMs = reactionOffsetMs,
                                                        compact = false,
                                                        strings = s,
                                                        onTapStamp = { tapStamp() },
                                                        onStepBack = { stepBackAndUndo() },
                                                        onStampEnd = { stampLineEnd() },
                                                        onRelisten = { relistenCurrentLine() },
                                                        onTogglePlayPause = { controller?.togglePlayPause() },
                                                        onSeekTo = { ms -> controller?.seekTo(ms) },
                                                        onNudge = { delta -> nudgeActive(delta) },
                                                        onSpeedSelected = { spd -> AppModel.setPlaybackSpeed(spd) },
                                                        onOffsetSelected = { off -> reactionOffsetMs = off },
                                                    )
                                                    LyricSyncShortcutLegend()
                                                }
                                            }
                                        } else {
                                            Column(modifier = Modifier.fillMaxSize()) {
                                                timelineContent(Modifier.weight(1f).fillMaxWidth())
                                                LyricSyncTapDeck(
                                                    currentTokenLabel = currentTokenLabel,
                                                    nextTokenLabel = nextTokenLabel,
                                                    positionMs = smoothPositionMs.longValue,
                                                    durationMs = playbackState.durationMs,
                                                    isPlaying = playbackState.isPlaying,
                                                    playbackSpeed = tempoPitch.clampedSpeed,
                                                    reactionOffsetMs = reactionOffsetMs,
                                                    compact = true,
                                                    strings = s,
                                                    onTapStamp = { tapStamp() },
                                                    onStepBack = { stepBackAndUndo() },
                                                    onStampEnd = { stampLineEnd() },
                                                    onRelisten = { relistenCurrentLine() },
                                                    onTogglePlayPause = { controller?.togglePlayPause() },
                                                    onSeekTo = { ms -> controller?.seekTo(ms) },
                                                    onNudge = { delta -> nudgeActive(delta) },
                                                    onSpeedSelected = { spd -> AppModel.setPlaybackSpeed(spd) },
                                                    onOffsetSelected = { off -> reactionOffsetMs = off },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        StudioTabExport -> LyricSyncExportPane(
                            lines = draftLines,
                            exportFormat = exportFormat,
                            exportedText = exportedText,
                            includeHeaders = includeHeaders,
                            canWriteSidecar = canWriteSidecar,
                            writeSidecar = writeSidecar,
                            positionProvider = { smoothPositionMs.longValue },
                            isPlaying = playbackState.isPlaying,
                            strings = s,
                            onTogglePlayPause = { controller?.togglePlayPause() },
                            onSelectFormat = { exportFormat = it },
                            onToggleIncludeHeaders = { includeHeaders = it },
                            onToggleWriteSidecar = { writeSidecar = it },
                            onSmartFillAll = { smartFillAll() },
                            onApplyToTrack = { applyToCurrentTrack() },
                            onExportFile = { saveLyricFile() },
                            onCopyText = {
                                clipboard.setText(AnnotatedString(exportedText))
                                UiEvents.notify(s.player.lyricSyncCopied)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTopBar(
    title: String,
    subtitle: String?,
    canUndo: Boolean,
    canRedo: Boolean,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
        }
        Column(modifier = Modifier.weight(1f)) {
            CpText(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onUndo, enabled = canUndo) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
        }
        IconButton(onClick = onRedo, enabled = canRedo) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
        }
    }
}
