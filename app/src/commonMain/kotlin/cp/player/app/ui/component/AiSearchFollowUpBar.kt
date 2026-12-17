@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cp.player.app.ai.AiSearchTurn
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface

/**
 * AI 搜索结果页的追问栏：展示当前多轮上下文脉络，支持自然语言继续追问与快捷条件微调。
 *
 * 仅在用户显式发送（回车 / 发送按钮 / 点击快捷追问词）时触发，不在输入过程中逐字请求 AI。
 */
@Composable
fun AiSearchFollowUpBar(
    turns: List<AiSearchTurn>,
    isSearching: Boolean,
    onSubmitFollowUp: (String) -> Unit,
    modifier: Modifier = Modifier,
    onResetFollowUp: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val focusManager = LocalFocusManager.current
    var followUpInput by rememberSaveable { mutableStateOf("") }

    val submit: (String) -> Unit = { raw ->
        val text = raw.trim()
        if (text.isNotEmpty() && !isSearching) {
            focusManager.clearFocus()
            followUpInput = ""
            onSubmitFollowUp(text)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpCardSurface(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                CpText(
                    text = s.ai.aiSearchFollowUpTitle,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (turns.size > 1) {
                    Surface(
                        shape = CpShapes.full,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        CpText(
                            text = s.ai.aiSearchFollowUpTurn(turns.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            maxLines = 1,
                        )
                    }
                    if (onResetFollowUp != null) {
                        TextButton(
                            onClick = onResetFollowUp,
                            enabled = !isSearching,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            CpText(
                                text = s.ai.aiSearchFollowUpReset,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    }
                }
            }

            if (turns.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    turns.forEachIndexed { index, turn ->
                        if (index > 0) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Surface(
                            shape = CpShapes.full,
                            color = if (index == turns.lastIndex) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                cpNestedSurface()
                            },
                        ) {
                            CpText(
                                text = turn.query,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (index == turns.lastIndex) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = followUpInput,
                    onValueChange = { followUpInput = it },
                    placeholder = {
                        CpText(
                            text = s.ai.aiSearchFollowUpHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    enabled = !isSearching,
                    shape = CpShapes.full,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = cpNestedSurface(),
                        unfocusedContainerColor = cpNestedSurface(),
                        disabledContainerColor = cpNestedSurface(),
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = { submit(followUpInput) },
                    ),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(
                    onClick = { submit(followUpInput) },
                    enabled = followUpInput.isNotBlank() && !isSearching,
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(),
                ) {
                    if (isSearching) {
                        CpLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = s.ai.aiSearchFollowUpSend,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                s.ai.aiSearchFollowUpPresets.forEach { preset ->
                    CpToggleChip(
                        checked = false,
                        onCheckedChange = { submit(preset) },
                        label = preset,
                        enabled = !isSearching,
                        containerColor = cpNestedSurface(),
                    )
                }
            }
        }
    }
}
