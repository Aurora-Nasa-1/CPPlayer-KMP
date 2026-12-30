package cp.player.app.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack
import cp.player.app.ui.theme.cpCardSurface

/**
 * Material 3 Expressive「Bento」卡片族。
 *
 * 给「我的」页提供一组可自由拼装的仪表盘积木：大圆角、色调化容器、按下微缩回弹。
 * 所有容器色都取 [MaterialTheme.colorScheme]，因此完整跟随动态取色与深浅模式，
 * **不写死任何品牌色**。
 *
 * ⚠️ 中性卡片（`surfaceContainerHigh` 一类）在「纯黑」模式下会被 [cp.player.app.ui.theme.CpTheme]
 * 压成 `#000`，与背景同色而丢掉边界。所以这里统一叠一层 [bentoOutline]：
 * 普通模式下几乎看不见，纯黑模式下正好用来勾出卡片轮廓。
 */

/**
 * 卡片轻量描边：在卡片自身已有明度差（浅色 `T100 / T94`，深色 `T17.5 / T7`）的基础上，
 * 只补一条柔和的 `outlineVariant` 细线（纯黑模式 0.45 / 浅色 0.35 / 深色 0.28），
 * 与侧边栏、迷你播放条及无描边列表卡保持同一视觉重量，不再显得生硬方正。
 */
@Composable
fun bentoOutline(): BorderStroke = BorderStroke(
    width = 1.dp,
    color = MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = when {
            LocalPureBlack.current -> 0.45f
            LocalIsDarkTheme.current -> 0.28f
            else -> 0.35f
        },
    ),
)

@Composable
internal fun bentoOptionalOutline(): BorderStroke? =
    if (LocalPureBlack.current) bentoOutline() else null

/** [contentColorFor] 只认语义角色，拿到未知色会返回 Unspecified，这里兜底成 onSurface。 */
@Composable
private fun bentoContentColor(container: Color): Color {
    val mapped = contentColorFor(container)
    return if (mapped == Color.Unspecified) MaterialTheme.colorScheme.onSurface else mapped
}

/**
 * Bento 基础卡片：大圆角 + 按下微缩 + 内容铺满。
 *
 * 高度由调用方决定（`Modifier.height(…)` / `fillMaxHeight()`），卡片内部按
 * `SpaceBetween` 排布，因此同一行里的卡片天然等高。
 *
 * @param onClick 为 null 时退化成静态容器（例如内部每个小方格各自可点的「偏好设置」卡）。
 * @param fillHeight 内容是否撑满卡片高度。
 *   ⚠️ **内容高度由自己决定的卡片必须传 false**：`fillMaxHeight()` 会把父容器的
 *   `maxHeight` 当成目标高度，所以只要卡片被放进一个**高度有界**的容器
 *   （普通 `Column`、固定高度的 `Row`），它就会一路撑满并让 `SpaceBetween`
 *   把内容撕开。放在 `LazyColumn` 的 item 里碰巧没事（那边高度是无界的），
 *   但这是巧合而不是保证 —— 别依赖它。
 */
@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = cpCardSurface(),
    contentColor: Color = bentoContentColor(containerColor),
    border: BorderStroke? = if (containerColor == cpCardSurface()) bentoOptionalOutline() else null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    fillHeight: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val (interactionSource, pressModifier) = rememberPressedScale()
    val liquidGlass = LocalLiquidGlassEnabled.current && containerColor == cpCardSurface()
    val resolvedBorder = if (liquidGlass && border == bentoOptionalOutline()) {
        rememberLiquidGlassBorder(LiquidGlassPreset.Card)
    } else {
        border
    }
    val resolvedColor = if (liquidGlass) Color.Transparent else containerColor
    val glassModifier = if (liquidGlass) {
        Modifier.cpLiquidGlass(
            preset = LiquidGlassPreset.Card,
            shape = MaterialTheme.shapes.extraLarge,
        )
    } else {
        Modifier
    }
    val body: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
                .padding(contentPadding),
            verticalArrangement = if (fillHeight) Arrangement.SpaceBetween else Arrangement.Top,
            content = content,
        )
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.then(glassModifier).then(pressModifier),
            shape = MaterialTheme.shapes.extraLarge,
            color = resolvedColor,
            contentColor = contentColor,
            border = resolvedBorder,
            interactionSource = interactionSource,
        ) { body() }
    } else {
        Surface(
            modifier = modifier.then(glassModifier),
            shape = MaterialTheme.shapes.extraLarge,
            color = resolvedColor,
            contentColor = contentColor,
            border = resolvedBorder,
        ) { body() }
    }
}
