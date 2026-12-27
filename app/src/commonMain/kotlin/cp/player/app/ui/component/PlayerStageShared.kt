@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.CoverShapeMode
import cp.player.app.ui.model.MobilePlayerCustomConfig
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.ArtistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.core.playback.RepeatMode
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 解析封面舞台外晕色。抽成纯函数便于单测：
 * 当播放器取色范围不含大播放器时，即使缓存里保留了封面色盘也必须回退到主题主色。
 */
internal fun resolveArtworkGlowColor(
    allowCover: Boolean,
    cachedPalette: List<Color>?,
    currentPalette: List<Color>?,
    primary: Color,
): Color = if (allowCover) {
    cachedPalette?.firstOrNull() ?: currentPalette?.firstOrNull() ?: primary
} else {
    primary
}

/**
 * 封面舞台容器：柔和主色外晕 + 播放状态圆角/微缩呼吸 + 1dp 玻璃微光内描边。
 *
 * 桌面端与平板端共用同一套视觉质感；不依赖 `AppModel.playback`，可直接用于离屏渲染。
 */
@Composable
internal fun PlayerArtworkStage(
    track: TrackSummary,
    isPlaying: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    playingCorner: Dp = 20.dp,
    pausedCorner: Dp = 28.dp,
    showAmbientGlow: Boolean = true,
    pinTopEdge: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val isDark = LocalIsDarkTheme.current
    val primary = MaterialTheme.colorScheme.primary
    val playerCoverScope by AppModel.playerCoverScopeFlow.collectAsState()
    val customBgPlayerSeed by AppModel.customBackgroundPlayerSeedFlow.collectAsState()
    val allowCover = customBgPlayerSeed == null && playerCoverScope.appliesToFull()
    // 订阅当前封面动态色盘，保证异步取色完成后光晕同步平滑切换；范围不含大播放器或已启用自定义背景取色时直落主题主色。
    val currentFluidPalette by AppModel.currentCoverFluidPalette.collectAsState()
    val rawGlowColor = remember(track.coverUrl, isDark, currentFluidPalette, primary, allowCover) {
        val cached = if (allowCover) {
            track.coverUrl?.takeIf { it.isNotBlank() }?.let {
                CoverFluidPaletteCache.get(it, isDark)
            }
        } else null
        resolveArtworkGlowColor(
            allowCover = allowCover,
            cachedPalette = cached,
            currentPalette = currentFluidPalette,
            primary = primary,
        )
    }
    val glowColor by animateColorAsState(
        targetValue = rawGlowColor,
        animationSpec = CpMotion.effectsSlow(),
        label = "playerArtworkGlowColor",
    )
    // 20dp/28dp 对应 ShapeTokens 的 largeIncreased / extraLarge，因驱动连续呼吸动画采用 Dp 状态。
    val corner by animateDpAsState(
        targetValue = if (isPlaying) playingCorner else pausedCorner,
        animationSpec = CpMotion.spatialSlow(),
        label = "playerArtworkCorner",
    )
    val scale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.96f,
        animationSpec = CpMotion.spatialSlow(),
        label = "playerArtworkScale",
    )
    val elevation by animateDpAsState(
        targetValue = if (isPlaying) 16.dp else 8.dp,
        animationSpec = CpMotion.spatialSlow(),
        label = "playerArtworkElevation",
    )
    val shape = cp.player.app.ui.theme.rememberCpCornerShape(corner)
    val targetPx = with(LocalDensity.current) { size.toPx() }.toInt().coerceIn(160, 1024)

    val borderBrush = remember(isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
            ),
        )
    }

    Box(
        modifier = modifier
            .then(
                if (showAmbientGlow) {
                    Modifier.drawBehind {
                        val center = Offset(this.size.width / 2f, this.size.height * 0.54f)
                        val radius = this.size.maxDimension * 0.82f
                        drawCircle(
                            brush = Brush.radialGradient(
                                0f to glowColor.copy(alpha = if (isDark) 0.24f else 0.16f),
                                0.55f to glowColor.copy(alpha = if (isDark) 0.08f else 0.05f),
                                1f to Color.Transparent,
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )
                    }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = artworkModifier
                .size(size)
                .aspectRatio(1f)
                .graphicsLayer {
                    if (pinTopEdge) transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = elevation,
                    shape = shape,
                    clip = false,
                    ambientColor = glowColor.copy(alpha = if (isDark) 0.24f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.34f else 0.20f),
                )
                .clip(shape)
                .border(BorderStroke(1.dp, borderBrush), shape),
        ) {
            val spatialSpec = CpMotion.spatial<Float>()
            val spatialFastSpec = CpMotion.spatialFast<Float>()
            val effectsSpec = CpMotion.effects<Float>()
            val effectsFastSpec = CpMotion.effectsFast<Float>()
            AnimatedContent(
                targetState = track.coverUrl ?: track.id,
                transitionSpec = {
                    (fadeIn(effectsSpec) + scaleIn(spatialSpec, initialScale = 0.94f)) togetherWith
                        (fadeOut(effectsFastSpec) + scaleOut(spatialFastSpec, targetScale = 1.03f))
                },
                label = "playerArtworkTrackTransition",
            ) { coverKey ->
                val url = if (coverKey == track.id) track.coverUrl else coverKey
                CpArtworkImage(
                    request = rememberCoverImageRequest(url, targetPx = targetPx, placeholderBucketPx = 256),
                    contentDescription = track.album ?: track.name,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = corner,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            overlay()
        }
    }
}

/**
 * 播放页左栏曲目信息头（专辑眉标 + 曲名 + 歌手 + MV/收藏动作 + 音质/引擎胶囊）。
 */
@Composable
internal fun PlayerTrackInfoBlock(
    state: PlaybackUiState,
    track: TrackSummary,
    titleStyle: TextStyle,
    artistStyle: TextStyle,
    onArtistClick: ((ArtistSummary) -> Unit)?,
    onLike: (() -> Unit)?,
    onOpenMv: ((Long) -> Unit)?,
    onOpenAudioEngine: (() -> Unit)?,
    showMetaChips: Boolean = true,
    showQualityBadge: Boolean = true,
    touchFriendly: Boolean = false,
    outlinedQualityBadge: Boolean = false,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val actionSize = if (touchFriendly) CpSpacing.touchTarget else 36.dp
    val iconSize = if (touchFriendly) 22.dp else 19.dp

    Column(modifier = modifier.fillMaxWidth()) {
        if (!track.album.isNullOrBlank()) {
            AlbumEyebrow(
                album = track.album,
                fallback = s.player.nowPlaying,
            )
            Spacer(Modifier.height(4.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                CpText(
                    text = track.name,
                    style = titleStyle,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    emphasized = true,
                    marqueeEnabled = state.isPlaying,
                    modifier = titleModifier.fillMaxWidth(),
                )
                TrackArtistText(
                    track = track,
                    onArtistClick = onArtistClick,
                    style = artistStyle.copy(textAlign = TextAlign.Start),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = artistModifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                track.mvId?.takeIf { it > 0 }?.let { mvId ->
                    if (onOpenMv != null) {
                        PlayerInlineActionButton(
                            icon = Icons.Rounded.SmartDisplay,
                            label = s.player.playMv,
                            size = actionSize,
                            iconSize = iconSize,
                            showTooltip = !touchFriendly,
                            onClick = { onOpenMv(mvId) },
                        )
                    }
                }
                if (onLike != null) {
                    PlayerInlineActionButton(
                        icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        label = if (state.isFavorite) s.player.unfavoriteTrack else s.player.favoriteTrack,
                        active = state.isFavorite,
                        size = actionSize,
                        iconSize = CpSpacing.playerFavoriteIcon,
                        showTooltip = !touchFriendly,
                        onClick = onLike,
                    )
                }
            }
        }
        if (showMetaChips) {
            PlayerMetaBadgeRow(
                state = state,
                onOpenAudioEngine = onOpenAudioEngine,
                outlinedQualityBadge = outlinedQualityBadge,
                showQualityBadge = showQualityBadge,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun PlayerInlineActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    showTooltip: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Surface(
            onClick = onClick,
            modifier = Modifier.size(size).cpPressScale(),
            shape = CircleShape,
            color = Color.Transparent,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(iconSize),
                    tint = if (active) colors.primary else colors.onSurfaceVariant,
                )
            }
        }
    }
    if (showTooltip) {
        CpHoverReveal(
            fullText = label,
            placement = CpHoverRevealPlacement.Above,
        ) { content() }
    } else {
        content()
    }
}

/** 本地音频可能没有编解码器名称，展示前剔除空片段和多余分隔符。 */
internal fun PlaybackUiState.playerQualityLabel(): String? =
    listOfNotNull(sourceQualityLabel, formatInfo?.qualityLabel)
        .flatMap { it.split('·') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(" · ")
        .ifEmpty { null }

@Composable
internal fun PlayerMetaBadgeRow(
    state: PlaybackUiState,
    onOpenAudioEngine: (() -> Unit)?,
    modifier: Modifier = Modifier,
    outlinedQualityBadge: Boolean = false,
    showQualityBadge: Boolean = true,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val qualityLabel = if (showQualityBadge) state.playerQualityLabel() else null
    val isAndroid = cp.player.app.platform.isAndroidPlatform()
    val vipActive = cp.player.core.license.VipLicenseManager.licenseState.collectAsState().value.isActivated
    val engineKey = AppModel.audioEngineFlow.collectAsState().value
    val exclusiveOn = AppModel.wasapiExclusiveFlow.collectAsState().value
    val engineChip = when {
        isAndroid && vipActive && engineKey == PlaybackSessionSettings.ENGINE_FLICK_HIRES -> "Flick Hi-Res"
        !isAndroid && vipActive && exclusiveOn -> s.player.exclusiveBadge
        else -> null
    }
    if (qualityLabel == null && engineChip == null) return

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        qualityLabel?.let {
            PlayerBadgePill(
                text = it,
                container = if (outlinedQualityBadge) colors.onSurface.copy(alpha = 0.07f) else cpNestedSurface().copy(alpha = 0.72f),
                content = colors.onSurfaceVariant,
                outlined = outlinedQualityBadge,
            )
        }
        if (engineChip != null) {
            PlayerBadgePill(
                text = engineChip,
                container = colors.tertiaryContainer,
                content = colors.onTertiaryContainer,
                onClick = onOpenAudioEngine,
            )
        }
    }
}

@Composable
private fun PlayerBadgePill(
    text: String,
    container: Color,
    content: Color,
    onClick: (() -> Unit)? = null,
    outlined: Boolean = false,
) {
    val shape = if (outlined) CircleShape else MaterialTheme.shapes.small
    val label: @Composable () -> Unit = {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = container) { label() }
    } else {
        Surface(
            shape = shape,
            color = container,
            border = if (outlined) BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)) else null,
        ) { label() }
    }
}

/**
 * 封面左右滑动切歌交互：跟手阻尼偏移 + 临界震动提示 + 速度/位移松手判定。
 *
 * 供经典单页与 M3E 表现力播放页共用，避免两处重复维护手势状态。
 */
@Composable
internal fun rememberPlayerArtworkSwipe(
    trackId: String,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
): Pair<Animatable<Float, AnimationVector1D>, Modifier> {
    val artworkSwipeX = remember { Animatable(0f) }
    val artworkScope = rememberCoroutineScope()
    val haptics = LocalCpHaptics.current
    val dismissHandler = LocalPlayerDismissHandler.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    val maxSwipeOffsetPx = with(density) { 104.dp.toPx() }
    val flingVelocityPx = with(density) { 650.dp.toPx() }
    val currentSkipNext by rememberUpdatedState(onSkipNext)
    val currentSkipPrev by rememberUpdatedState(onSkipPrevious)
    val swipeReturnSpec = CpMotion.spatial<Float>()
    val modifier = Modifier.pointerInput(trackId, swipeThresholdPx) {
        val tracker = VelocityTracker()
        var totalDrag = 0f
        var armed = false
        detectHorizontalDragGestures(
            onDragStart = {
                tracker.resetTracking()
                totalDrag = 0f
                armed = false
            },
            onHorizontalDrag = { change, dragAmount ->
                if (dismissHandler?.isDragging == true) return@detectHorizontalDragGestures
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                totalDrag += dragAmount
                val visualX = (totalDrag * 0.55f).coerceIn(-maxSwipeOffsetPx, maxSwipeOffsetPx)
                artworkScope.launch { artworkSwipeX.snapTo(visualX) }
                val nextArmed = abs(totalDrag) >= swipeThresholdPx
                if (nextArmed && !armed) {
                    armed = true
                    haptics.perform(CpHaptic.Tick)
                } else if (!nextArmed) {
                    armed = false
                }
            },
            onDragEnd = {
                val velocityX = runCatching { tracker.calculateVelocity().x }.getOrDefault(0f)
                val triggered = abs(totalDrag) >= swipeThresholdPx || abs(velocityX) >= flingVelocityPx
                if (triggered) {
                    if (!armed) haptics.perform(CpHaptic.Tick)
                    if (totalDrag < 0f || (totalDrag == 0f && velocityX < 0f)) {
                        currentSkipNext()
                    } else {
                        currentSkipPrev()
                    }
                }
                artworkScope.launch { artworkSwipeX.animateTo(0f, swipeReturnSpec) }
            },
            onDragCancel = {
                artworkScope.launch { artworkSwipeX.animateTo(0f, swipeReturnSpec) }
            },
        )
    }
    return artworkSwipeX to modifier
}

/**
 * 歌词展开后的无操作自动沉浸计时器：超时后调用 [onImmersiveChange] 进入沉浸态，
 * 任一指针交互即时唤醒并消费该次恢复事件。
 */
@Composable
internal fun rememberPlayerImmersiveIdleModifier(
    lyricsExpanded: Boolean,
    isImmersive: Boolean,
    config: MobilePlayerCustomConfig,
    onImmersiveChange: (Boolean) -> Unit,
): Modifier {
    var lastInteractionTime by remember { mutableLongStateOf(currentTimeMillis()) }

    LaunchedEffect(
        lyricsExpanded,
        isImmersive,
        lastInteractionTime,
        config.lyricsImmersiveEnabled,
        config.lyricsImmersiveTimeoutSeconds,
    ) {
        if (!lyricsExpanded || !config.lyricsImmersiveEnabled || isImmersive) {
            return@LaunchedEffect
        }
        val timeoutMs = config.lyricsImmersiveTimeoutSeconds.coerceIn(2, 15) * 1000L
        while (true) {
            val elapsed = currentTimeMillis() - lastInteractionTime
            val remaining = timeoutMs - elapsed
            if (remaining <= 0L) {
                onImmersiveChange(true)
                break
            }
            delay(remaining.coerceAtLeast(100L))
        }
    }

    return if (lyricsExpanded && config.lyricsImmersiveEnabled) {
        Modifier.pointerInput(isImmersive) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    lastInteractionTime = currentTimeMillis()
                    if (isImmersive) {
                        onImmersiveChange(false)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        }
    } else {
        Modifier
    }
}

/**
 * 构造播放页底部 [CpPlayerModeBar] 的模式分段列表（随机 / 循环 / 红心 / 可选队列 / 可选更多）。
 *
 * `onQueue` 只在「版式里没有别处能打开播放队列」的场景传（如平板 M3E 竖屏：顶栏没有动作簇、
 * 右栏也不存在），否则会与顶栏的队列钮重复。
 */
@Composable
internal fun rememberPlayerModeBarSegments(
    state: PlaybackUiState,
    onShuffle: (() -> Unit)?,
    onRepeat: (() -> Unit)?,
    onLike: () -> Unit,
    onQueue: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
): List<CpModeBarSegment> {
    val s = cpStrings().player
    return buildList {
        if (onShuffle != null) {
            add(
                CpModeBarSegment(
                    active = state.shuffleEnabled,
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = s.shuffle,
                    onClick = onShuffle,
                ),
            )
        }
        if (onRepeat != null) {
            add(
                CpModeBarSegment(
                    active = state.repeatMode != RepeatMode.OFF,
                    icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = when (state.repeatMode) {
                        RepeatMode.ONE -> s.repeatOne
                        RepeatMode.ALL -> s.repeatAll
                        RepeatMode.OFF -> s.repeat
                    },
                    onClick = onRepeat,
                ),
            )
        }
        add(
            CpModeBarSegment(
                active = state.isFavorite,
                icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (state.isFavorite) s.unlike else s.like,
                onClick = onLike,
            ),
        )
        if (onQueue != null) {
            add(
                CpModeBarSegment(
                    active = false,
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = s.queue,
                    onClick = onQueue,
                ),
            )
        }
        if (onMore != null) {
            add(
                CpModeBarSegment(
                    active = false,
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = s.more,
                    onClick = onMore,
                ),
            )
        }
    }
}

/**
 * 按 [CoverShapeMode] 解析当前曲目应使用的花型索引（null 表示走 [trackId] 稳定哈希）。
 */
@Composable
internal fun rememberResolvedCoverShapeIndex(
    trackId: String,
    mode: CoverShapeMode,
    fixedIndex: Int,
): Int? {
    var cycleIndex by remember { mutableIntStateOf(fixedIndex.coerceIn(0, CpCoverPolygons.lastIndex)) }
    var lastTrackId by remember { mutableStateOf(trackId) }
    LaunchedEffect(trackId, mode) {
        if (mode == CoverShapeMode.Cycle && trackId != lastTrackId) {
            lastTrackId = trackId
            cycleIndex = (cycleIndex + 1) % CpCoverPolygons.size
        } else if (trackId != lastTrackId) {
            lastTrackId = trackId
        }
    }
    return when (mode) {
        CoverShapeMode.Fixed -> fixedIndex.coerceIn(0, CpCoverPolygons.lastIndex)
        CoverShapeMode.Cycle -> cycleIndex
        CoverShapeMode.PerSong -> null
    }
}
