package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.platform.hasAudioRecordPermission
import cp.player.app.platform.permissionRevision
import cp.player.app.platform.requestAudioRecordPermission
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpCircularWavyProgressIndeterminate
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.core.recognition.AudioFingerprintExtractor
import cp.player.core.recognition.AudioRecognitionResult
import cp.player.core.recognition.NeteaseAudioMatchClient
import cp.player.core.recognition.NeteaseShazamV2Extractor
import cp.player.core.recognition.RecognizedSongMatch
import cp.player.core.recognition.createPlatformAudioRecorder
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private sealed interface RecognitionUiState {
    data object Idle : RecognitionUiState
    data object Listening : RecognitionUiState
    data object Matching : RecognitionUiState
    data object PermissionRequired : RecognitionUiState
    data class Matched(val matches: List<RecognizedSongMatch>) : RecognitionUiState
    data class NoMatch(val message: String) : RecognitionUiState
    data class Error(val message: String) : RecognitionUiState
    data class RecordedWithoutExtractor(val durationSec: Float, val sampleCount: Int) : RecognitionUiState
}

/**
 * 听歌识曲页面（Material 3 Expressive）。
 *
 * 对应 `reference/netease-module-rust` 中的 `/api/music/audio/match` 接口，
 * 搭配跨平台 8kHz 单声道麦克风采集、脉冲声波球体与可折叠的指纹直查面板。
 */
class SongRecognitionScreen(
    private val extractor: AudioFingerprintExtractor = NeteaseShazamV2Extractor(),
) : RoutePage {

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val scope = rememberCoroutineScope()
        val matchClient = remember { NeteaseAudioMatchClient() }
        val recorder = remember { createPlatformAudioRecorder() }
        val amplitude by recorder.amplitude.collectAsState()

        val permRev by permissionRevision.collectAsState()
        var uiState by remember { mutableStateOf<RecognitionUiState>(RecognitionUiState.Idle) }
        var showManualPanel by remember { mutableStateOf(!extractor.isAvailable) }
        var manualFp by remember { mutableStateOf("") }
        var manualDuration by remember { mutableStateOf("6") }

        LaunchedEffect(permRev) {
            if (uiState is RecognitionUiState.PermissionRequired && hasAudioRecordPermission()) {
                uiState = RecognitionUiState.Idle
            }
        }

        DisposableEffect(Unit) {
            onDispose { recorder.stop() }
        }

        fun beginRecording() {
            if (uiState is RecognitionUiState.Listening || uiState is RecognitionUiState.Matching) return
            uiState = RecognitionUiState.Listening
            scope.launch {
                val clipResult = recorder.record(maxDurationMs = 6_000L)
                clipResult.fold(
                    onSuccess = { clip ->
                        if (!extractor.isAvailable) {
                            uiState = RecognitionUiState.RecordedWithoutExtractor(
                                durationSec = clip.durationSec,
                                sampleCount = clip.pcmMono.size,
                            )
                            showManualPanel = true
                            return@fold
                        }
                        uiState = RecognitionUiState.Matching
                        val fp: String?
                        val queryDurationSec: Float
                        if (extractor is NeteaseShazamV2Extractor) {
                            val adaptive = extractor.extractAdaptive(clip.pcmMono, clip.sampleRateHz)
                            fp = adaptive?.audioFp
                            queryDurationSec = adaptive?.formDurationSec ?: clip.durationSec
                        } else {
                            fp = extractor.extract(clip.pcmMono, clip.durationSec)
                            queryDurationSec = clip.durationSec
                        }
                        if (fp.isNullOrBlank()) {
                            uiState = RecognitionUiState.Error("音频指纹提取失败（请确保录音时长 ≥ 1 秒且包含有效声音）")
                            return@fold
                        }
                        uiState = when (val res = matchClient.matchByFingerprint(fp, queryDurationSec)) {
                            is AudioRecognitionResult.Matched -> RecognitionUiState.Matched(res.matches)
                            AudioRecognitionResult.NoMatch -> RecognitionUiState.NoMatch("未能匹配到歌曲，请靠近声源再试一次")
                            is AudioRecognitionResult.Error -> RecognitionUiState.Error(res.message)
                        }
                    },
                    onFailure = { err ->
                        uiState = if (!hasAudioRecordPermission()) {
                            RecognitionUiState.PermissionRequired
                        } else {
                            RecognitionUiState.Error(err.message ?: "无法启动麦克风录音")
                        }
                    },
                )
            }
        }

        fun startListening() {
            if (uiState is RecognitionUiState.Listening || uiState is RecognitionUiState.Matching) return
            if (!hasAudioRecordPermission()) {
                requestAudioRecordPermission(openSettingsIfBlocked = false) { granted ->
                    if (granted) {
                        beginRecording()
                    } else {
                        uiState = RecognitionUiState.PermissionRequired
                    }
                }
                return
            }
            beginRecording()
        }

        fun stopListening() {
            recorder.stop()
        }

        fun matchByManualFp() {
            val fp = manualFp.trim()
            if (fp.isEmpty()) {
                uiState = RecognitionUiState.Error("请先输入有效的 shazam_v2 音频指纹（audioFP）")
                return
            }
            val duration = manualDuration.toFloatOrNull()?.takeIf { it > 0f } ?: 6f
            uiState = RecognitionUiState.Matching
            scope.launch {
                uiState = when (val res = matchClient.matchByFingerprint(fp, duration)) {
                    is AudioRecognitionResult.Matched -> RecognitionUiState.Matched(res.matches)
                    AudioRecognitionResult.NoMatch -> RecognitionUiState.NoMatch("网易云未返回匹配结果，请确认指纹与时长正确")
                    is AudioRecognitionResult.Error -> RecognitionUiState.Error(res.message)
                }
            }
        }

        CpRouteScaffold(
            title = "听歌识曲",
            subtitle = "shazam_v2 · 内置纯 Kotlin 音频指纹",
            onBack = { navigator.pop() },
            appBarStyle = CpAppBarStyle.MediumFlexible,
        ) { contentModifier ->
            Box(
                modifier = contentModifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = CpSpacing.pageHorizontal, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 核心视觉：M3E 音频识别球体
                    RecognitionOrbStage(
                        state = uiState,
                        amplitude = amplitude,
                        onClick = {
                            when (uiState) {
                                is RecognitionUiState.Listening -> stopListening()
                                is RecognitionUiState.Matching -> Unit
                                else -> startListening()
                            }
                        },
                    )

                    Spacer(Modifier.height(18.dp))

                    // 状态标题与副标题
                    AnimatedContent(
                        targetState = uiState,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "recognitionStatusText",
                    ) { state ->
                        val (headline, detail) = statusCopy(state)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        ) {
                            CpText(
                                text = headline,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            CpText(
                                text = detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    AnimatedVisibility(
                        visible = uiState is RecognitionUiState.PermissionRequired,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FilledTonalButton(
                                onClick = {
                                    requestAudioRecordPermission(openSettingsIfBlocked = true) { granted ->
                                        if (granted) beginRecording()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                CpText("授权麦克风权限")
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    // 识别结果卡片列表
                    AnimatedVisibility(
                        visible = uiState is RecognitionUiState.Matched,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        val matches = (uiState as? RecognitionUiState.Matched)?.matches.orEmpty()
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                CpText(
                                    text = "匹配结果（${matches.size}）",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            matches.forEachIndexed { index, match ->
                                MatchResultCard(
                                    match = match,
                                    isPrimary = index == 0,
                                    onSearchTrack = {
                                        val q = listOf(match.title, match.artist)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" ")
                                        navigator.push(AppRoute.Search(initialQuery = q))
                                    },
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    // 能力说明卡片（透明说明 AFP 指纹算法边界）
                    if (!extractor.isAvailable) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp).padding(top = 2.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    CpText(
                                        text = "音频指纹算法说明",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    CpText(
                                        text = "已完整移植网易云 /api/music/audio/match 接口与 8kHz 单声道麦克风采集。因上游 netease-module-rust 不包含 shazam_v2（afp.wasm）指纹提取算法，自动录音识曲需接入外部 AFP 引擎；目前可直接通过下方指纹面板联调线上接口。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.88f),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    // 可折叠：手动指纹直查面板（端到端验证 /audio/match）
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showManualPanel = !showManualPanel }
                                    .padding(horizontal = 20.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Fingerprint,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    CpText(
                                        text = "使用音频指纹直查",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    CpText(
                                        text = "直接调用网易云 shazam_v2 识曲接口",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = if (showManualPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            AnimatedVisibility(visible = showManualPanel) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OutlinedTextField(
                                        value = manualFp,
                                        onValueChange = { manualFp = it },
                                        label = { CpText("audioFP（shazam_v2 原始指纹）") },
                                        placeholder = { CpText("粘贴 Base64 / rawdata 指纹字符串") },
                                        minLines = 2,
                                        maxLines = 4,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        OutlinedTextField(
                                            value = manualDuration,
                                            onValueChange = { manualDuration = it },
                                            label = { CpText("时长（秒）") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.width(120.dp),
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (manualFp.isNotBlank()) {
                                            TextButton(onClick = { manualFp = "" }) {
                                                CpText("清空")
                                            }
                                        }
                                        Button(
                                            onClick = { matchByManualFp() },
                                            enabled = uiState !is RecognitionUiState.Matching,
                                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                            shapes = ButtonDefaults.shapes(),
                                        ) {
                                            CpText("开始匹配")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecognitionOrbStage(
    state: RecognitionUiState,
    amplitude: Float,
    onClick: () -> Unit,
) {
    val isListening = state is RecognitionUiState.Listening
    val isMatching = state is RecognitionUiState.Matching
    val isMatched = state is RecognitionUiState.Matched

    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val tertiary = MaterialTheme.colorScheme.tertiary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer

    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulsePhase",
    )
    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbRotation",
    )

    val ampScale by animateFloatAsState(
        targetValue = if (isListening) 1f + amplitude * 0.22f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
        label = "ampScale",
    )

    val orbShape = when {
        isListening -> MaterialShapes.Cookie9Sided.toShape()
        isMatching -> MaterialShapes.SoftBurst.toShape()
        isMatched -> MaterialShapes.Cookie6Sided.toShape()
        else -> MaterialShapes.Circle.toShape()
    }

    val containerColor = when {
        isListening -> primary
        isMatching -> tertiary
        isMatched -> primaryContainer
        else -> primaryContainer
    }
    val contentColor = when {
        isListening -> onPrimary
        isMatching -> MaterialTheme.colorScheme.onTertiary
        else -> onPrimaryContainer
    }

    Box(
        modifier = Modifier.size(256.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 柔和径向光晕底座
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.42f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = if (isListening) 0.26f else 0.14f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = size.minDimension * 0.5f,
                ),
                radius = size.minDimension * 0.5f,
                center = center,
            )

            // 监听态扩散波纹环
            if (isListening || isMatching) {
                for (i in 0..1) {
                    val p = (pulsePhase + i * 0.5f) % 1f
                    val ringRadius = baseRadius * (0.72f + p * 0.45f)
                    val ringAlpha = (1f - p) * (0.36f + amplitude * 0.35f)
                    drawCircle(
                        color = (if (isMatching) tertiary else primary).copy(alpha = ringAlpha.coerceIn(0f, 0.7f)),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = 3.dp.toPx()),
                    )
                }
            }
        }

        // 识别中叠加 M3E 圆形波浪指示器
        if (isMatching) {
            CpCircularWavyProgressIndeterminate(
                modifier = Modifier.size(168.dp),
                color = tertiary,
            )
        }

        // 主交互变形球体
        Surface(
            modifier = Modifier
                .size(136.dp)
                .scale(ampScale)
                .rotate(if (isListening || isMatching) rotationAngle else 0f)
                .clip(orbShape)
                .clickable(onClick = onClick),
            shape = orbShape,
            color = containerColor,
            shadowElevation = if (isListening) 10.dp else 4.dp,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .rotate(if (isListening || isMatching) -rotationAngle else 0f),
            ) {
                when {
                    isMatching -> CpLoadingIndicator(
                        modifier = Modifier.size(56.dp),
                        color = contentColor,
                    )
                    isListening -> Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "停止录音",
                        tint = contentColor,
                        modifier = Modifier.size(48.dp),
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "开始听歌识曲",
                        tint = contentColor,
                        modifier = Modifier.size(48.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MatchResultCard(
    match: RecognizedSongMatch,
    isPrimary: Boolean,
    onSearchTrack: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onSearchTrack),
        shape = RoundedCornerShape(24.dp),
        color = if (isPrimary) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (!match.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = match.coverUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = match.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOf(match.artist, match.album).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    CpText(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val metaParts = buildList {
                    if (match.startTimeMs > 0L) add("片段位于 ${match.startTimeMs / 1000}s")
                    if (match.score != null) add("匹配度 ${(match.score!! * 100).roundToInt()}%")
                }
                if (metaParts.isNotEmpty()) {
                    CpText(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            FilledTonalButton(
                onClick = onSearchTrack,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                CpText("搜索")
            }
        }
    }
}

private fun statusCopy(state: RecognitionUiState): Pair<String, String> = when (state) {
    RecognitionUiState.Idle -> "轻触开始听歌识曲" to "采集约 6 秒 8kHz 单声道音频，匹配网易云曲库"
    RecognitionUiState.Listening -> "正在聆听…" to "请将麦克风靠近声源，再次点击可提前结束"
    RecognitionUiState.Matching -> "正在识别歌曲…" to "正在向网易云 /api/music/audio/match 发起匹配"
    RecognitionUiState.PermissionRequired -> "需要麦克风权限" to "听歌识曲需要录音权限以采集环境音频，请先授权"
    is RecognitionUiState.Matched -> "已找到匹配歌曲" to "点击结果卡片即可在当前音源中搜索播放"
    is RecognitionUiState.NoMatch -> "暂未识别到" to state.message
    is RecognitionUiState.Error -> "识别出错" to state.message
    is RecognitionUiState.RecordedWithoutExtractor -> {
        val sec = ((state.durationSec * 10).roundToInt() / 10f)
        "已完成 ${sec}s 录音采集" to "已采集 ${state.sampleCount} 个 8kHz 采样点；接入 AFP 指纹引擎后即可自动提交识别"
    }
}
