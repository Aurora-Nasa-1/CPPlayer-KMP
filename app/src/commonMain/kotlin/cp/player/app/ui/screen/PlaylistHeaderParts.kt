package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.cpNestedSurface

/** 大字体下缩小封面，为播放按钮留出空间。 */
@Composable
internal fun trackListRailCoverSize(): Dp = if (LocalDensity.current.fontScale >= 1.4f) 184.dp else 240.dp

/** 歌单和专辑的展开顶栏共用。大字体时把状态和统计合并为可完整揭示的一行。 */
@Composable
internal fun TrackListTitleDetails(
    title: String,
    status: String,
    metadata: String,
    modifier: Modifier = Modifier,
    statusContainer: Color = cpNestedSurface(),
    statusContent: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        val largeText = fontScale >= 1.3f
        val compactMeta = largeText || maxWidth < 244.dp
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CpAutoSizeText(
                text = title,
                style = if (largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = if (largeText) 1 else 2,
                emphasized = largeText,
                minFontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (compactMeta) {
                CpAutoSizeText(
                    text = listOf(status, metadata).filter { it.isNotBlank() }.joinToString(" · "),
                    minFontSize = 11.sp,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(shape = CircleShape, color = statusContainer) {
                        CpText(
                            text = status,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusContent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (metadata.isNotBlank()) {
                        CpText(
                            text = metadata,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
