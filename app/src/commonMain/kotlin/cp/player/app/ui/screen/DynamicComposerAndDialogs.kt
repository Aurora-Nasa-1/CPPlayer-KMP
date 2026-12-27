@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.i18n.cpStrings
import cp.player.app.model.DynamicPost
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpDialog
import cp.player.app.ui.component.CpLinearProgress
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LegacyModalBottomSheet
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.app.ui.model.DynamicUiState
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.COMMENT_MAX_LENGTH
import cp.player.core.music.Comment
import cp.player.core.music.commentCodePointLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// ============================================================ 评论弹层

@Composable
internal fun DynamicCommentSheet(
    state: DynamicUiState,
    target: DynamicPost,
    onDismiss: () -> Unit,
    onLoad: (Boolean) -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    LegacyModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        "动态评论",
                        style = CpExpTitle.section("动态评论"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            target.userName.ifBlank { "未知用户" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            CpText(
                                "${target.commentCount} 条",
                                style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }

            when {
                state.commentsLoading && state.comments.isEmpty() -> Box(
                    Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center,
                ) { CpLoadingIndicator(Modifier.size(34.dp)) }

                state.commentsError != null && state.comments.isEmpty() -> ContentState(
                    title = "评论加载失败",
                    message = state.commentsError,
                    error = true,
                    actionLabel = "重试",
                    onAction = { onLoad(true) },
                )

                state.comments.isEmpty() -> ContentState(
                    title = "还没有评论",
                    message = "说点什么吧",
                    modifier = Modifier.padding(vertical = 16.dp),
                )

                else -> LazyScrollColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val commentKeys = uniqueLazyKeys(state.comments) { it.id.toString() }
                    items(state.comments.size, key = { commentKeys[it] }) { index ->
                        val comment = state.comments[index]
                        DynamicCommentRow(comment)
                    }
                    if (state.commentsHasMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                FilledTonalButton(
                                    onClick = { onLoad(false) },
                                    shapes = ButtonDefaults.shapes(),
                                ) { CpText(if (state.commentsLoading) "加载中…" else "查看更多评论") }
                            }
                        }
                    }
                }
            }

            state.commentsError?.takeIf { state.comments.isNotEmpty() }?.let { error ->
                CpText(
                    error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            val length = commentCodePointLength(state.commentDraft)
            val canSend = state.commentDraft.isNotBlank() && !state.commentSending && length <= COMMENT_MAX_LENGTH
            val isDark = LocalIsDarkTheme.current
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                shape = MaterialTheme.shapes.extraExtraLarge,
                color = cpSheetInnerSurface(),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.18f else 0.30f),
                ),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextField(
                        value = state.commentDraft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            CpText(
                                "写评论…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        maxLines = 3,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                    if (length > COMMENT_MAX_LENGTH - 30) {
                        CpText(
                            "$length/$COMMENT_MAX_LENGTH",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                            color = if (length > COMMENT_MAX_LENGTH) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                    val sendBg by animateColorAsState(
                        targetValue = if (canSend) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = CpMotion.effects(),
                        label = "dynamicCommentSendBg",
                    )
                    val sendTint by animateColorAsState(
                        targetValue = if (canSend) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        animationSpec = CpMotion.effects(),
                        label = "dynamicCommentSendTint",
                    )
                    FilledIconButton(
                        onClick = onSend,
                        enabled = canSend,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(38.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = sendBg,
                            contentColor = sendTint,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                        ),
                    ) {
                        if (state.commentSending) {
                            CpLoadingIndicator(Modifier.size(18.dp))
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送评论",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DynamicCommentRow(comment: Comment) {
    Surface(
        shape = cp.player.app.ui.theme.rememberCpCornerShape(18.dp),
        color = cpSheetInnerSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            DynamicAvatar(
                url = comment.avatar,
                contentDescription = comment.user,
                size = 34.dp,
                onClick = {},
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CpText(
                        comment.user.ifBlank { "匿名用户" },
                        style = CpTextStyles.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (comment.isHot) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    modifier = Modifier.size(11.dp),
                                )
                                CpText("热评", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                CpText(
                    comment.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        comment.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (comment.ipLocation.isNotBlank()) {
                        CpText(
                            comment.ipLocation,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (comment.likedCount > 0) {
                        CpText(
                            "♥ ${comment.likedCount}",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                            color = if (comment.liked) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ============================================================ 发布 / 转发 / 预览弹层

@Composable
internal fun DynamicComposer(
    canPublishText: Boolean,
    songTitle: String?,
    songArtist: String?,
    songCoverUrl: String?,
    onDismiss: () -> Unit,
    onPublish: suspend (String, Boolean) -> String?,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var attach by remember { mutableStateOf(!canPublishText && songTitle != null) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val length = commentCodePointLength(text)
    val hasAttachment = attach && songTitle != null
    val canSubmit = !pending && length <= 140 && (hasAttachment || (canPublishText && text.isNotBlank()))

    LegacyModalBottomSheet(
        onDismissRequest = { if (!pending) onDismiss() },
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        "发布动态",
                        style = CpExpTitle.section("发布动态"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CpText(
                        "分享此刻正在听的旋律或心情",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalIconButton(
                    onClick = { if (!pending) onDismiss() },
                    enabled = !pending,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = cpStrings().common.close)
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                enabled = !pending,
                placeholder = { CpText("说点什么…", style = MaterialTheme.typography.bodyLarge) },
                minLines = 3,
                maxLines = 6,
                isError = length > 140,
                shape = cp.player.app.ui.theme.rememberCpCornerShape(20.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpLinearProgress(
                    progress = (length / 140f).coerceIn(0f, 1f),
                    color = if (length > 140) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                CpText(
                    "$length/140",
                    style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                    color = if (length > 140) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (songTitle != null) {
                Surface(
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(20.dp),
                    color = if (hasAttachment) MaterialTheme.colorScheme.secondaryContainer else cpSheetInnerSurface(),
                    contentColor = if (hasAttachment) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(cp.player.app.ui.theme.rememberCpCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 10.dp)
                            if (!songCoverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(songCoverUrl, targetSizeDp = 44.dp),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CpText(
                                "附上当前曲目",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasAttachment) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            CpText(
                                listOfNotNull(songTitle, songArtist?.takeIf { it.isNotBlank() }).joinToString(" · "),
                                style = CpTextStyles.titleSmallEmphasized,
                                maxLines = 1,
                            )
                        }
                        Switch(
                            checked = hasAttachment,
                            onCheckedChange = { attach = it },
                            enabled = !pending && canPublishText,
                            thumbContent = cpSwitchThumbContent(hasAttachment),
                        )
                    }
                }
            } else if (!canPublishText) {
                Surface(
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(16.dp),
                    color = cpSheetInnerSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        "先播放一首当前音源的歌曲，即可分享到动态。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            error?.let {
                CpText(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !pending,
                    shapes = ButtonDefaults.shapes(),
                ) { CpText("取消") }
                Button(
                    enabled = canSubmit,
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        pending = true
                        error = null
                        scope.launch {
                            try {
                                error = onPublish(text.trim(), hasAttachment)
                                if (error == null) onDismiss()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "发布失败，请先查看动态确认发布结果"
                            } finally {
                                pending = false
                            }
                        }
                    },
                ) {
                    if (pending) {
                        CpLoadingIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    CpText(if (pending) "发布中…" else "发布")
                }
            }
        }
    }
}

@Composable
internal fun ForwardDialog(
    target: DynamicPost,
    pending: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText("转发动态", style = CpExpTitle.section("转发动态")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(16.dp),
                    color = cpSheetInnerSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        CpText(
                            "@${target.userName.ifBlank { "未知用户" }}",
                            style = CpTextStyles.labelLargeEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        CpText(
                            target.text.ifBlank { "这条动态没有正文" },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 200) text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { CpText("说点什么…") },
                    maxLines = 4,
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(16.dp),
                    supportingText = {
                        CpText(
                            "${text.length}/200",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        )
                    },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim()) },
                enabled = !pending,
                shapes = ButtonDefaults.shapes(),
            ) { CpText("转发") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { CpText("取消") }
        },
    )
}

@Composable
internal fun ImagePreviewDialog(url: String, onDismiss: () -> Unit) {
    CpDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.Black,
        modifier = Modifier
            .padding(16.dp)
            .fillMaxWidth(0.92f)
            .fillMaxHeight(0.86f),
    ) {
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            FilledTonalIconButton(
                onClick = onDismiss,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = cpStrings().common.close)
            }
        }
    }
}
