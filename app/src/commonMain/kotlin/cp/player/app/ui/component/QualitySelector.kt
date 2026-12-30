package cp.player.app.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion

/**
 * 音质档位选择器 —— 两处入口共用同一份「档位表 + 文案表」。
 *
 * 现已支持当前音源自定义音质选项（由 [AppModel.currentQualityOptions] 提供）。
 * 用户选中的是具体音源档位，底层映射并持久化其原生 targetQuality（如 "hires"），
 * 在切换音源时由系统自动寻找对应映射档位或平滑降级。
 */

/**
 * 迷你播放器右栏的音质 chip。
 *
 * @param level 当前档位（原生 targetQuality 标识，如 standard / exhigh / lossless / hires）。
 * @param position 在分组按钮中的位置，用于生成 M3E 外全圆 / 内小圆角并在展开或按压时弹性舒张。
 * @param useTonalContainer 静止时是否使用微弱 tonal 底色以显现分组圆角轮廓。
 */
@Composable
fun QualityMenuChip(
    level: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    position: MiniBarGroupPosition = MiniBarGroupPosition.Standalone,
    useTonalContainer: Boolean = false,
    tonalContainerColor: Color? = null,
) {
    val s = cpStrings()
    val gen by AppModel.sourceGeneration.collectAsState()
    val options = remember(gen) { AppModel.currentQualityOptions() }
    val activeOption = options.firstOrNull { it.targetQuality == level }
    val displayLabel = activeOption?.customLabel ?: s.quality.labelOf(level)

    var expanded by remember { mutableStateOf(false) }

    val menuItems = remember(options, level, s) {
        options.map { candidate ->
            val optionLabel = candidate.customLabel ?: s.quality.labelOf(candidate.targetQuality)
            val isSelected = candidate.targetQuality == level
            CpContextMenuItem(
                label = optionLabel,
                isSelected = isSelected,
                onClick = {
                    if (!isSelected) onSelect(candidate.targetQuality)
                },
            )
        }
    }

    CpAnchoredMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        items = menuItems,
        modifier = modifier,
    ) {
        if (compact) {
            MiniBarIconButton(
                icon = Icons.Filled.GraphicEq,
                contentDescription = s.player.quality + " · " + displayLabel,
                onClick = { expanded = true },
                active = expanded,
                position = position,
                useTonalContainer = useTonalContainer,
                tonalContainerColor = tonalContainerColor,
            )
            return@CpAnchoredMenu
        }
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val latched = rememberPressLatch(pressed, holdMillis = 100L)
        val idleBg = when {
            !useTonalContainer -> Color.Transparent
            tonalContainerColor != null -> tonalContainerColor
            else -> miniBarTonalContainerColor()
        }
        val container by animateColorAsState(
            targetValue = if (expanded) MaterialTheme.colorScheme.secondaryContainer else idleBg,
            animationSpec = CpMotion.effectsFast(),
            label = "qualityChipBg",
        )
        val ink by animateColorAsState(
            targetValue = if (expanded) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            animationSpec = CpMotion.effectsFast(),
            label = "qualityChipInk",
        )
        val shape = rememberMiniBarButtonShape(
            position = position,
            size = 40.dp,
            active = expanded,
            pressed = latched,
        )
        Surface(
            onClick = { expanded = true },
            interactionSource = interaction,
            modifier = Modifier
                .height(40.dp)
                .cpPressScale(interaction, pressedScale = 0.94f),
            shape = shape,
            color = container,
            contentColor = ink,
        ) {
            Row(
                modifier = Modifier.fillMaxHeight().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = s.player.quality,
                    modifier = Modifier.size(14.dp),
                )
                CpText(
                    text = displayLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = ink,
                    maxLines = 1,
                )
            }
        }
    }
}
