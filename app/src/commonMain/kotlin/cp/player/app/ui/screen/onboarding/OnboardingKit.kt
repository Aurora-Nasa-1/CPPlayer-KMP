@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.screen.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import cp.player.app.ui.component.CpCoverPolygons
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.rememberSegmentShape
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface

/** 轮廓变化放慢，让固定的唱片纹路与音符仍然容易辨认。 */
private const val OnboardingHeroMorphSegmentMillis = 1600

/** 步骤小标签（「欢迎使用」「第 2 步」这类）。药丸形状，主色容器底。 */
@Composable
internal fun OnboardingEyebrow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

/** 同一行使用完整的字阶与行高，标题在系统大字号下允许自然换行。 */
@Composable
internal fun OnboardingHeader(
    eyebrow: String?,
    title: String,
    description: String? = null,
    accentTitle: String? = null,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val readableWidth = maxWidth / LocalDensity.current.fontScale
        val type = MaterialTheme.typography
        val titleStyle = when {
            readableWidth < 260.dp -> type.headlineSmall
            readableWidth < 330.dp -> type.headlineMedium
            accentTitle != null && readableWidth >= 414.dp -> type.displayMedium
            accentTitle != null -> type.displaySmall
            else -> type.headlineLarge
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (eyebrow != null) {
                OnboardingEyebrow(eyebrow)
                Spacer(Modifier.height(12.dp))
            }
            Column(
                modifier = Modifier.semantics(mergeDescendants = true) { heading() },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CpText(
                    text = title,
                    style = titleStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = Int.MAX_VALUE,
                )
                if (!accentTitle.isNullOrBlank()) {
                    CpText(
                        text = accentTitle,
                        style = titleStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                CpText(
                    text = description,
                    style = if (readableWidth < 320.dp) type.bodyMedium else type.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 视觉主体

/** 拼贴里的一块图形。抽成数据类是为了让 5 个位置的取值集中在一处可读。 */
private class CollageSlot(
    val fraction: Float,
    val align: Alignment,
    val rotation: Float,
    val dx: Dp,
    val dy: Dp,
    val container: Color,
    val content: Color,
    val shape: Shape,
)

/**
 * 图标拼贴：一个中心大图形 + 四角散落的小图形。
 *
 * 用途是「这一屏在讲什么」的视觉化 —— 音源页散落插件图标、完成页散落勾选与音符。
 * 全部由 Material 图标 + 主题色容器绘制，因此**换主题自动换色**，也不占包体。
 *
 * 尺寸按容器高度等比推导（`fraction`），矮窗口下自动缩小，不会撑破版式。
 */
@Composable
internal fun OnboardingIconCollage(
    icons: List<ImageVector>,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
) {
    if (icons.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(height),
        contentAlignment = Alignment.Center,
    ) {
        val unit = minOf(maxHeight, height, maxWidth * 0.52f)
        val slots = listOf(
            CollageSlot(0.72f, Alignment.Center, -10f, 0.dp, 0.dp,
                scheme.secondaryContainer, scheme.onSecondaryContainer, MaterialTheme.shapes.extraLarge),
            CollageSlot(0.36f, Alignment.TopStart, 14f, 26.dp, 6.dp,
                scheme.surface, scheme.onSurface.copy(alpha = 0.72f), CircleShape),
            CollageSlot(0.34f, Alignment.BottomEnd, 6f, (-24).dp, (-6).dp,
                scheme.primary, scheme.onPrimary, CircleShape),
            CollageSlot(0.40f, Alignment.TopEnd, -18f, (-22).dp, 12.dp,
                scheme.tertiaryContainer, scheme.onTertiaryContainer, MaterialTheme.shapes.largeIncreased),
            CollageSlot(0.30f, Alignment.BottomStart, 10f, 22.dp, (-10).dp,
                scheme.primaryContainer, scheme.onPrimaryContainer, MaterialTheme.shapes.large),
        )
        icons.take(slots.size).forEachIndexed { index, icon ->
            val slot = slots[index]
            val box = unit * slot.fraction
            Surface(
                modifier = Modifier
                    .size(box)
                    .align(slot.align)
                    .offset(slot.dx, slot.dy)
                    .graphicsLayer { rotationZ = slot.rotation },
                shape = slot.shape,
                color = slot.container,
                contentColor = slot.content,
                tonalElevation = if (index == 0) 2.dp else 0.dp,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(box * 0.44f),
                    )
                }
            }
        }
    }
}

/**
 * 音轨两侧是静态波形，中央唱片在封面的四种近圆轮廓间过渡。
 * 在绘制阶段读取时间轴，每帧只刷新唱片，不触发整个欢迎页重新测量。
 */
@Composable
internal fun OnboardingArtwork(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val polygons = remember {
        // Cookie9Sided、Sunny、SoftBurst、Cookie4Sided 都能容纳中央的圆形唱片标签。
        CpCoverPolygons.let { listOf(it[1], it[4], it[0], it[5]) }
    }
    val morphs = remember(polygons) {
        List(polygons.size) { index -> Morph(polygons[index], polygons[(index + 1) % polygons.size]) }
    }
    val transition = rememberInfiniteTransition(label = "onboarding-hero")
    val timeline by transition.animateFloat(
        initialValue = 0f,
        targetValue = polygons.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = polygons.size * OnboardingHeroMorphSegmentMillis,
                easing = LinearEasing,
            ),
        ),
        label = "onboarding-hero-timeline",
    )
    val bars = remember { floatArrayOf(0.16f, 0.42f, 0.26f, 0.62f, 0.38f, 0.8f) }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val disc = minOf(maxHeight, maxWidth * 0.66f)
        Box(
            Modifier
                .width(minOf(maxWidth, disc * 1.9f))
                .height(disc)
                .drawBehind {
                    val step = size.width / (bars.size * 2 + 6)
                    bars.forEachIndexed { i, amplitude ->
                        val x = step * (i + 0.5f)
                        val half = amplitude * center.y
                        val color = when (i % 3) {
                            0 -> scheme.tertiaryContainer
                            1 -> scheme.primaryContainer
                            else -> scheme.secondaryContainer
                        }
                        fun drawBar(at: Float) {
                            drawLine(
                                color = color,
                                start = Offset(at, center.y - half),
                                end = Offset(at, center.y + half),
                                strokeWidth = step * 0.7f,
                                cap = StrokeCap.Round,
                            )
                        }
                        drawBar(x)
                        drawBar(size.width - x)
                    }
                },
        )
        Box(
            modifier = Modifier
                .size(disc)
                .drawBehind {
                    val position = timeline
                    val index = position.toInt().coerceIn(polygons.indices)
                    val progress = CpMotion.StandardEasing.transform((position - index).coerceIn(0f, 1f))
                    val shape = CpMorphShape(polygons[index], morphs[index], progress)
                    drawOutline(shape.createOutline(size, layoutDirection, this), scheme.primary)
                    val radius = size.minDimension
                    repeat(2) { groove ->
                        drawCircle(
                            color = scheme.onPrimary.copy(alpha = 0.22f),
                            radius = radius * (0.29f + groove * 0.05f),
                            style = Stroke(width = radius * 0.009f),
                        )
                    }
                    drawCircle(scheme.primaryContainer, radius = radius * 0.23f)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(disc * 0.29f),
            )
        }
    }
}

// ---------------------------------------------------------------- 容器 / 行

/** 引导页里的卡片容器（功能行、选项、空态都用它）。 */
@Composable
internal fun OnboardingCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

/** 三项能力共享一张表面，由图标和文字层次区分。 */
@Composable
internal fun OnboardingFeatureRow(icon: ImageVector, title: String, body: String, spacious: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = if (spacious) 12.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(if (spacious) 28.dp else 24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CpText(
                text = title,
                style = if (spacious) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = Int.MAX_VALUE,
            )
            CpText(
                text = body,
                style = if (spacious) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = Int.MAX_VALUE,
            )
        }
    }
}

/**
 * 小标签串：欢迎页的三个卖点、账号页的三个权益。
 *
 * 用 `FlowRow` 而不是 `Row`：英文标签（`Plug-in providers`）在 360dp 上排不下三枚，
 * `Row` 会直接把第三枚裁掉，`FlowRow` 会换行 —— 换行难看一点，但信息完整。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingChips(
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEach { label ->
            Surface(
                shape = CircleShape,
                color = cpNestedSurface(),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = Int.MAX_VALUE,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/** 默认用 M3E 连通切换器。大字下整行容不下两个标签时，改为可换行的单选列表。 */
@Composable
internal fun OnboardingTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    icons: List<ImageVector>,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val readableWidth = maxWidth / LocalDensity.current.fontScale
        if (readableWidth >= 240.dp) {
            CpViewSwitcher(
                items = labels.mapIndexed { index, label -> CpViewSwitcherItem(label, icons[index]) },
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                compact = readableWidth < 304.dp,
            )
        } else {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                labels.forEachIndexed { index, label ->
                    OnboardingOptionCard(
                        icon = icons[index],
                        title = label,
                        selected = index == selectedIndex,
                        index = index,
                        count = labels.size,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    }
}

/** 外观与音源共用可读屏、可键盘操作的单选组。音源切换时由业务层禁用正在使用的项。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingOptionCard(
    icon: ImageVector,
    title: String,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    description: String? = null,
    enabled: Boolean = true,
    badge: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else cpCardSurface(),
        animationSpec = CpMotion.effects(),
        label = "onboardingOptionContainer",
    )
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
        shape = rememberSegmentShape(index, count, pressed),
        color = container,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        interactionSource = interactions,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CpSpacing.formRowMinHeight)
                .padding(horizontal = CpSpacing.formRowHorizontal, vertical = CpSpacing.formRowVertical),
            horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CpText(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = Int.MAX_VALUE,
                    )
                    if (badge != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (selected) scheme.primary else scheme.secondaryContainer,
                            contentColor = if (selected) scheme.onPrimary else scheme.onSecondaryContainer,
                        ) {
                            CpText(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = Int.MAX_VALUE,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (description != null) {
                    CpText(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}

/** 页内操作允许随语言和字号增高。 */
@Composable
internal fun OnboardingActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tonal: Boolean = false,
) {
    val buttonModifier = modifier.fillMaxWidth().heightIn(min = ButtonDefaults.MediumContainerHeight)
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        CpText(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = Int.MAX_VALUE,
        )
    }
    val padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    if (tonal) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
            modifier = buttonModifier,
            contentPadding = padding,
        ) { content() }
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
            modifier = buttonModifier,
            contentPadding = padding,
        ) { content() }
    }
}

/** 页内提示条：导入结果、云端错误、二维码恢复提示。 */
@Composable
internal fun OnboardingNotice(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = if (isError) scheme.errorContainer.copy(alpha = 0.55f) else cpNestedSurface(),
        contentColor = if (isError) scheme.onErrorContainer else scheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isError) Icons.Filled.Warning else Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            CpText(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 长音源名和大字号都能独立换行，标签不会被右侧值挤掉。 */
@Composable
internal fun OnboardingSummaryRow(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = CpSpacing.formRowVertical),
        horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CpText(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = Int.MAX_VALUE,
            )
            CpText(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = Int.MAX_VALUE,
            )
        }
    }
}

// ---------------------------------------------------------------- 底栏

/** 操作位于分页器外。宽屏将进度放在按钮之间，紧凑屏为主操作保留一整行。 */
@Composable
internal fun OnboardingBottomBar(
    stepIndex: Int,
    stepCount: Int,
    primaryLabel: String,
    onPrimary: () -> Unit,
    primaryIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowForward,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val inline = maxWidth >= 560.dp * scale
        val compactBack = !inline && minOf(maxWidth, 560.dp) < 360.dp * scale
        val textOnly = !inline && maxWidth / scale < 220.dp
        val short = maxHeight < 400.dp
        val buttonHeight = if (short) CpSpacing.touchTarget else ButtonDefaults.MediumContainerHeight
        val backAction: @Composable () -> Unit = {
            if (onBack != null && backLabel != null) {
                FilledTonalButton(
                    onClick = onBack,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.heightIn(min = buttonHeight),
                    contentPadding = PaddingValues(horizontal = if (compactBack) 14.dp else 20.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = if (compactBack) backLabel else null,
                        modifier = Modifier.size(20.dp),
                    )
                    if (!compactBack) {
                        Spacer(Modifier.width(8.dp))
                        CpText(backLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        val primaryAction: @Composable (Modifier) -> Unit = { width ->
            Button(
                onClick = onPrimary,
                shapes = ButtonDefaults.shapes(
                    shape = if (stepIndex % 2 == 0) CircleShape else MaterialTheme.shapes.largeIncreased,
                    pressedShape = MaterialTheme.shapes.medium,
                ),
                contentPadding = PaddingValues(horizontal = if (compactBack) 12.dp else 24.dp, vertical = 10.dp),
                modifier = width.heightIn(min = buttonHeight),
            ) {
                CpText(
                    text = primaryLabel,
                    style = if (textOnly) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = Int.MAX_VALUE,
                )
                if (!textOnly) {
                    Spacer(Modifier.width(8.dp))
                    Icon(primaryIcon, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = if (short) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!inline) {
                OnboardingStepDots(current = stepIndex, total = stepCount)
                Spacer(Modifier.height(if (short) 6.dp else 16.dp))
            }
            Row(
                modifier = Modifier.widthIn(max = if (inline) 1056.dp else 560.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (inline) {
                    // 左右两列等宽，隐藏返回或切换语言时，步骤轨道仍然位于屏幕正中。
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { backAction() }
                    OnboardingStepDots(current = stepIndex, total = stepCount)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        primaryAction(Modifier.widthIn(min = 168.dp))
                    }
                } else {
                    backAction()
                    primaryAction(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 步骤胶囊轨道：已完成的步骤是短胶囊，当前步骤拉长，未到的是浅色短胶囊。
 *
 * 步骤标题已包含进度，读屏无需重复播报。
 */
@Composable
private fun OnboardingStepDots(
    current: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { index ->
            val active = index == current
            val width by animateDpAsState(
                targetValue = if (active) 22.dp else 7.dp,
                animationSpec = CpMotion.spatialFast(),
                label = "onboardingDotWidth",
            )
            val color by animateColorAsState(
                targetValue = when {
                    active -> MaterialTheme.colorScheme.primary
                    index < current -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                },
                animationSpec = CpMotion.effects(),
                label = "onboardingDotColor",
            )
            Box(
                Modifier
                    .width(width.coerceAtLeast(4.dp))
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}
