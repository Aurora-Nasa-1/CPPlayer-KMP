package cp.player.app.ui.screen.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import cp.player.app.ui.component.CpCoverPolygons
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpChromeSurface
import cp.player.app.ui.theme.cpNestedSurface

/**
 * 新手引导的版式组件库（M3 Expressive）。
 *
 * 引导页与普通页面最大的差别是**一屏只讲一件事**：一个标题、一句说明、一块视觉主体、
 * 一个主行动。所以这里不复用设置页的 `SettingsSection`，而是另起一套更松、更大的版式：
 *
 * - 标题用 `displaySmall`（32sp）+ 大圆角、大间距，一屏只有一个视觉重心；
 * - 主体视觉统一走 [OnboardingIconCollage] / [OnboardingArtwork]，
 *   不用位图资源（桌面 / 移动 / 多语言共用一套，换主题时自动跟着变色）；
 * - 行动区固定在悬浮底栏 [OnboardingBottomBar]，主按钮的形状随步骤变形；欢迎页 Hero
 *   （[OnboardingArtwork]）另有持续的有机形状变换 —— 这两处是 M3E「shape variety +
 *   highlight moment」的落点。
 *
 * ⚠️ 这一层只放**纯参数**组件：不读 `AppModel`、不读导航，离屏渲染可直接调用。
 */

/** 引导内容的统一最大宽度：再宽会让标题与正文之间的视线距离过长。 */
internal val OnboardingMaxContentWidth = 620.dp

/** 页面级纵向内边距（标题与底栏之间的呼吸空间）。 */
private val PageVertical = 12.dp

/** 欢迎页 Hero 区域高度：与旧版主视觉占位一致，标题 / chips 之间的节奏不变。 */
private val OnboardingHeroAreaHeight = 216.dp

/** 中央形变徽章的外接尺寸；多边形会按自身轮廓缩放填满这块方形区域。 */
private val OnboardingHeroBadgeSize = 168.dp

/** 每一段形状变换的时长（毫秒）；7 个多边形走完一整圈约 4 秒。 */
private const val OnboardingHeroMorphSegmentMillis = 560

/**
 * 引导页的滚动容器。
 *
 * 所有步骤都套这一层：内容比屏幕高时能滚（长列表、大字号、窄窗口），
 * 矮屏也不会把底栏挤掉 —— 底栏在容器**外面**，由 `OnboardingContent` 固定住。
 */
@Composable
internal fun OnboardingScrollColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = PageVertical),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** 内容列：居中、限制最大宽度。每个步骤的第一层子容器都用它。 */
@Composable
internal fun OnboardingColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .widthIn(max = OnboardingMaxContentWidth)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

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

/**
 * 步骤标题区：小标签 + 大标题（可带强调色的第二行）+ 一句说明。
 *
 * 标题刻意用 `displaySmall` 而不是 `headlineSmall`：引导页是「产品第一次开口」，
 * 字阶要比日常页面大一档，才有 M3E 的编辑感。
 *
 * @param accentTitle 第二行标题，用主色渲染；与 [title] 分开传是为了只染后半句。
 */
@Composable
internal fun OnboardingHeader(
    eyebrow: String,
    title: String,
    description: String? = null,
    accentTitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OnboardingEyebrow(eyebrow)
        Spacer(Modifier.height(14.dp))
        CpText(
            text = title,
            style = MaterialTheme.typography.displaySmall.copy(lineHeight = 40.sp),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        if (!accentTitle.isNullOrBlank()) {
            CpText(
                text = accentTitle,
                style = MaterialTheme.typography.displaySmall.copy(lineHeight = 40.sp),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            CpText(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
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
        val unit = minOf(maxHeight, height)
        val slots = listOf(
            CollageSlot(0.72f, Alignment.Center, -10f, 0.dp, 0.dp,
                scheme.secondaryContainer, scheme.onSecondaryContainer, RoundedCornerShape(28.dp)),
            CollageSlot(0.36f, Alignment.TopStart, 14f, 26.dp, 6.dp,
                scheme.surface, scheme.onSurface.copy(alpha = 0.72f), CircleShape),
            CollageSlot(0.34f, Alignment.BottomEnd, 6f, (-24).dp, (-6).dp,
                scheme.primary, scheme.onPrimary, CircleShape),
            CollageSlot(0.40f, Alignment.TopEnd, -18f, (-22).dp, 12.dp,
                scheme.tertiaryContainer, scheme.onTertiaryContainer, RoundedCornerShape(20.dp)),
            CollageSlot(0.30f, Alignment.BottomStart, 10f, 22.dp, (-10).dp,
                scheme.primaryContainer, scheme.onPrimaryContainer, RoundedCornerShape(14.dp)),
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
 * 欢迎页主视觉 Hero：一颗持续在 M3E 官方有机多边形（[CpCoverPolygons]）之间平滑形变的
 * 亮色徽章，中央是音乐音符 —— 用「形状表现力」本身做高光时刻，而不是堆叠多层装饰图形。
 *
 * 形变复用封面同一套 [Morph] + [CpMorphShape] 绘制：无限时间轴在 `0..多边形数` 之间线性
 * 推进，整数段决定「从哪个多边形变到下一个」，段内再套 [FastOutSlowInEasing] 缓动，
 * 每段都从静止起、到静止收；序列首尾相接（最后一个变回第一个），循环点两侧是同一个多边形，
 * 因此无限循环没有跳变。
 *
 * 不用图片资源：桌面、移动、深色、纯黑下都不需要第二套素材；填充用 `primary`、音符用
 * `onPrimary`，配色与对比度永远跟着主题走。
 */
@Composable
internal fun OnboardingArtwork(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val polygons = remember { CpCoverPolygons }
    // 闭合循环：最后一个多边形的下一个是第一个，保证时间轴走到末尾再回到 0 时轮廓一致。
    val morphs = remember(polygons) {
        List(polygons.size) { index ->
            Morph(polygons[index], polygons[(index + 1) % polygons.size])
        }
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

    val count = polygons.size
    // timeline 恰好走到末尾时 toInt() == count，coerce 回最后一段，fraction 因而为 1。
    val segment = timeline.toInt().coerceIn(0, count - 1)
    val fraction = (timeline - segment.toFloat()).coerceIn(0f, 1f)
    val heroShape = CpMorphShape(
        start = polygons[segment],
        morph = morphs[segment],
        progress = FastOutSlowInEasing.transform(fraction),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(OnboardingHeroAreaHeight),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(OnboardingHeroBadgeSize)
                .clip(heroShape)
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = scheme.onPrimary,
                modifier = Modifier.size(OnboardingHeroBadgeSize * 0.44f),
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
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

/** 功能行：图标块 + 标题 + 一句说明。欢迎页讲能力、完成页讲结果都用它。 */
@Composable
internal fun OnboardingFeatureRow(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                CpText(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
            }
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
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/**
 * 连通分段切换器（云端 / 本地）。
 *
 * 用「同一块表面被切成两段」的形状表达互斥选择：首段左圆右方、末段左方右圆，
 * 中间留 2dp 缝隙 —— 比 `SegmentedButton` 更轻，也比两个独立胶囊更像一个控件。
 */
@Composable
internal fun OnboardingTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector> = emptyList(),
) {
    if (labels.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val shape = when {
                labels.size == 1 -> RoundedCornerShape(18.dp)
                index == 0 -> RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                index == labels.lastIndex -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 18.dp, bottomEnd = 18.dp)
                else -> RoundedCornerShape(6.dp)
            }
            val container by animateColorAsState(
                targetValue = if (selected) scheme.primary else cpNestedSurface(),
                animationSpec = CpMotion.effects(),
                label = "onboardingTabContainer",
            )
            val content by animateColorAsState(
                targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                animationSpec = CpMotion.effects(),
                label = "onboardingTabContent",
            )
            Surface(
                onClick = { onSelect(index) },
                modifier = Modifier.weight(1f),
                shape = shape,
                color = container,
                contentColor = content,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    icons.getOrNull(index)?.let {
                        Icon(it, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 单选卡片（外观页的三档主题）。
 *
 * 选中态整块换成主色容器 + 右侧打勾，未选中态是普通卡片 + 空心点 ——
 * 不靠边框，避免浅色主题下描边糊在卡片底色里。
 *
 * @param badge 右上角的小徽标（「推荐」），null 时不占位。
 */
@Composable
internal fun OnboardingOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else cpCardSurface(),
        animationSpec = CpMotion.effects(),
        label = "onboardingOptionContainer",
    )
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = container,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(15.dp),
                color = if (selected) scheme.primary else scheme.secondaryContainer,
                contentColor = if (selected) scheme.onPrimary else scheme.onSecondaryContainer,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (badge != null) {
                        Surface(
                            shape = CircleShape,
                            color = if (selected) scheme.primary else scheme.primaryContainer,
                            contentColor = if (selected) scheme.onPrimary else scheme.onPrimaryContainer,
                        ) {
                            CpText(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                CpText(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        scheme.onPrimaryContainer.copy(alpha = 0.86f)
                    } else {
                        scheme.onSurfaceVariant
                    },
                    maxLines = Int.MAX_VALUE,
                )
            }
            Surface(
                modifier = Modifier.size(26.dp),
                shape = CircleShape,
                color = if (selected) scheme.primary else scheme.surfaceContainerHighest,
                contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    } else {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(scheme.onSurfaceVariant.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 音源切换卡（音源页「已加载的音源」）。
 *
 * 与外观的 [OnboardingOptionCard] 同一套选中态语言（主色容器底 + 右侧勾），
 * 差别只在语义：音源是「切换」不是「偏好」，所以多两条交互约束——
 *
 * - 已激活的卡禁用点击（再点无操作，也避免重复触发同步切换）；
 * - 导入 / 安装进行中（[enabled] 为假）整列不可点，防止切换和写盘并发。
 *
 * 切换中的短暂加载由调用方在徽标位给出（[selectedBadge] 只在选中时显示），
 * 这里不另起 loading 组件，避免引导页出现第二种转圈样式。
 *
 * @param selectedBadge 选中时标题旁的徽标文案（「当前活跃」），null 时不占位。
 */
@Composable
internal fun OnboardingProviderOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedBadge: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else cpCardSurface(),
        animationSpec = CpMotion.effects(),
        label = "onboardingProviderContainer",
    )
    val iconContainer by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.secondaryContainer,
        animationSpec = CpMotion.effects(),
        label = "onboardingProviderIconContainer",
    )
    val iconContent by animateColorAsState(
        targetValue = if (selected) scheme.onPrimary else scheme.onSecondaryContainer,
        animationSpec = CpMotion.effects(),
        label = "onboardingProviderIconContent",
    )
    Surface(
        onClick = onClick,
        enabled = enabled && !selected,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = container,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(15.dp),
                color = iconContainer,
                contentColor = iconContent,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    if (selected && selectedBadge != null) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.primary,
                            contentColor = scheme.onPrimary,
                        ) {
                            CpText(
                                text = selectedBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                CpText(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        scheme.onPrimaryContainer.copy(alpha = 0.86f)
                    } else {
                        scheme.onSurfaceVariant
                    },
                    maxLines = Int.MAX_VALUE,
                )
            }
            Surface(
                modifier = Modifier.size(26.dp),
                shape = CircleShape,
                color = if (selected) scheme.primary else scheme.surfaceContainerHighest,
                contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    } else {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(scheme.onSurfaceVariant.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
        }
    }
}

/** 页内主行动按钮（音源页的「开启云端」「选择 zip」）。与底栏主按钮同一档高度。 */
@Composable
internal fun OnboardingActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    tonal: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        CpText(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
        )
    }
    if (tonal) {
        androidx.compose.material3.FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth().height(56.dp),
            contentPadding = PaddingValues(horizontal = 18.dp),
        ) { content() }
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth().height(56.dp),
            contentPadding = PaddingValues(horizontal = 18.dp),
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

/** 完成页的摘要行：左侧说明，右侧取值。 */
@Composable
internal fun OnboardingSummaryRow(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        CpText(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        CpText(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 2,
        )
    }
}

// ---------------------------------------------------------------- 底栏

/**
 * 悬浮底栏：步骤进度 + 返回 + 主行动。
 *
 * 三条设计约束：
 *
 * 1. **常驻**。每一步的主行动都在同一个位置，用户不用在页面里找按钮；
 * 2. **形状随步骤变形**。圆角在 26dp / 18dp 之间来回，走 spatial 弹簧 ——
 *    翻页时能感觉到「换了一页」，而不是同一块板子上的字变了；
 * 3. **不遮内容**。底栏是 `Column` 的最后一个兄弟节点而不是叠在 pager 上，
 *    所以滚动内容永远不会被它压住。
 *
 * 步骤**文字**刻意不在这里：页面标题上方的 eyebrow 已经写了「第 x 步 / 共 N 步」，
 * 底栏只留一条会呼吸的胶囊轨道 —— 同一屏不重复同一句话。
 *
 * @param stepLabel 可选的步骤文案；传 null（默认）时只显示居中的胶囊轨道。
 */
@Composable
internal fun OnboardingBottomBar(
    stepIndex: Int,
    stepCount: Int,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    stepLabel: String? = null,
    primaryEnabled: Boolean = true,
    primaryIcon: ImageVector = Icons.AutoMirrored.Filled.ArrowForward,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    val corner by animateDpAsState(
        targetValue = if (stepIndex % 2 == 0) 26.dp else 18.dp,
        animationSpec = CpMotion.spatialSlow(),
        label = "onboardingPrimaryCorner",
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 12.dp, shape = shape, clip = false),
        shape = shape,
        color = cpChromeSurface(),
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 表面铺到屏幕最底边，内容躲开系统导航条 —— 与主壳层底栏同一套处理，
                // 否则 Android 手势条会压住主按钮下沿。
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (stepLabel != null) {
                    Arrangement.SpaceBetween
                } else {
                    Arrangement.Center
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (stepLabel != null) {
                    CpText(
                        text = stepLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                OnboardingStepDots(current = stepIndex, total = stepCount)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null && backLabel != null) {
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.height(50.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        CpText(backLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
                Button(
                    onClick = onPrimary,
                    enabled = primaryEnabled,
                    shape = RoundedCornerShape(corner),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    CpText(
                        text = primaryLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(primaryIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/**
 * 步骤胶囊轨道：已完成的步骤是短胶囊，当前步骤拉长，未到的是浅色短胶囊。
 *
 * 纯装饰 —— 步骤文字已经在左侧写了一遍，这里不再挂 `contentDescription`，
 * 否则读屏会把同一件事念两次。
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
                    .width(width)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}
