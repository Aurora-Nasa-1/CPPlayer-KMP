@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ArtistAvatar
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpChatBubblesSkeleton
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSmoothCornerShape
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.ProvideCpTextFullDisplay
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatChatTime
import cp.player.core.BackendResult
import cp.player.core.model.Message
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * 一对一私信页（M3 Expressive 对话气泡簇 + 浮动药丸输入坞）。
 */
class ChatScreen(
    private val peerUid: Long,
    private val peerName: String? = null,
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        ChatContent(
            peerUid = peerUid,
            peerName = peerName,
            model = pageModel { ChatModel() },
            onBack = { navigator.pop() },
        )
    }
}

internal typealias ChatUiState = cp.player.app.presentation.chat.ChatUiState

/** 私信页的 Voyager 适配层（Thin Adapter）。 */
internal class ChatModel(
    fetchMessages: suspend (peerUid: Long, myUid: Long) -> BackendResult<List<Message>> =
        { peerUid, myUid -> AppModel.socialRepository.getMessages(peerUid, myUid) },
    sendText: suspend (peerUid: Long, text: String) -> Boolean =
        { peerUid, text -> AppModel.socialRepository.sendMessage(peerUid, text) },
    requestScope: CoroutineScope? = null,
) : ViewModel() {
    private val presenter = cp.player.app.presentation.chat.ChatPresenter(
        scope = requestScope ?: viewModelScope,
        fetchMessages = fetchMessages,
        sendText = sendText,
    )

    val state: StateFlow<ChatUiState> get() = presenter.state

    fun stateFor(session: ChatSessionIdentity, observedState: ChatUiState): ChatUiState =
        presenter.stateFor(session, observedState)

    fun load(
        peerUid: Long,
        myUid: Long,
        force: Boolean = false,
        strings: CpStrings,
        providerId: String = AppModel.activeProviderId(),
        sourceGeneration: Int = AppModel.sourceGeneration.value,
    ) = presenter.load(peerUid, myUid, force, strings, providerId, sourceGeneration)

    fun reset() = presenter.reset()

    fun send(
        peerUid: Long,
        myUid: Long,
        text: String,
        strings: CpStrings,
        providerId: String = AppModel.activeProviderId(),
        sourceGeneration: Int = AppModel.sourceGeneration.value,
        onResult: (Boolean) -> Unit,
    ) = presenter.send(peerUid, myUid, text, strings, providerId, sourceGeneration, onResult)
}

private const val ClusterTimeGapMs = 10 * 60_000L

/**
 * 对话区正文。窄屏整页（[ChatScreen]）与桌面双栏右栏（`MessagesPane`）共用。
 */
@Composable
internal fun ChatContent(
    peerUid: Long,
    peerName: String?,
    model: ChatModel,
    onBack: () -> Unit,
    peerAvatarUrl: String? = null,
    embedded: Boolean = false,
    clearGlobalUnread: Boolean = !embedded,
) {
    val observedState by model.state.collectAsState()
    val me by AppModel.userProfileFlow.collectAsState()
    val myUid = me?.uid ?: 0L
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val providerId = activeProvider?.id ?: AppModel.activeProviderId()
    val sourceGeneration by AppModel.sourceGeneration.collectAsState()
    val session = ChatSessionIdentity(providerId, sourceGeneration, myUid, peerUid)
    val state = model.stateFor(session, observedState)
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val s = cpStrings()
    val chat = s.social.chat
    val navigator = LocalAppNavigator.current
    val isDark = LocalIsDarkTheme.current
    val messageKeys = remember(state.messages) { stableChatMessageKeys(state.messages) }
    val previousMessageKeys = remember(peerUid, myUid, providerId, sourceGeneration) {
        mutableStateOf(emptyList<String>())
    }
    val resolvedPeerAvatar = remember(peerAvatarUrl, state.messages) {
        peerAvatarUrl?.takeIf { it.isNotBlank() }
            ?: state.messages.firstOrNull { !it.isMe && it.fromAvatarUrl.isNotBlank() }?.fromAvatarUrl
            ?: ""
    }
    val resolvedPeerName = peerName?.takeIf { it.isNotBlank() } ?: chat.titleFallback

    LaunchedEffect(peerUid, myUid, providerId, sourceGeneration) {
        if (myUid != 0L) {
            model.load(
                peerUid,
                myUid,
                force = true,
                strings = s,
                providerId = providerId,
                sourceGeneration = sourceGeneration,
            )
            AppModel.socialRepository.markRead(peerUid)
            if (clearGlobalUnread) AppModel.clearUnreadMessages()
            AppModel.refreshUnreadMessages()
            cp.player.app.platform.cancelMessageNotification(
                cp.player.app.notify.MessageNotification.keyOf(providerId, peerUid)
            )
        } else {
            model.reset()
        }
    }

    DisposableEffect(peerUid) {
        AppModel.setActiveChatPeer(peerUid)
        onDispose { AppModel.setActiveChatPeer(null) }
    }

    DisposableEffect(Unit) {
        cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = true
        onDispose {
            cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat = false
        }
    }

    LaunchedEffect(messageKeys, peerUid, myUid, providerId, sourceGeneration) {
        val previous = previousMessageKeys.value
        if (messageKeys.isNotEmpty() && messageKeys.size != previous.size) {
            if (isStrictlyAppendedChatList(previous, messageKeys)) {
                listState.animateScrollToItem(messageKeys.lastIndex)
            } else {
                listState.scrollToItem(messageKeys.lastIndex)
            }
        }
        previousMessageKeys.value = messageKeys
    }

    val submit: () -> Unit = {
        val body = draft
        if (body.isNotBlank()) {
            model.send(
                peerUid,
                myUid,
                body,
                strings = s,
                providerId = providerId,
                sourceGeneration = sourceGeneration,
            ) { ok ->
                if (ok) draft = "" else UiEvents.notify(chat.sendFailed)
            }
        }
    }

    val body: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(boxModifier, contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 880.dp).fillMaxSize()) {
                if (embedded) {
                    EmbeddedPeerHeader(
                        peerName = resolvedPeerName,
                        peerAvatarUrl = resolvedPeerAvatar,
                        messageCount = state.messages.size,
                        onOpenProfile = if (peerUid > 0L) ({
                            navigator.push(AppRoute.UserProfile(peerUid, resolvedPeerName))
                        }) else null,
                        onClose = onBack,
                    )
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        myUid == 0L -> ContentState(
                            title = chat.loginRequired,
                            message = chat.accountBound,
                        )
                        state.loading && state.messages.isEmpty() -> ScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = CpSpacing.pageHorizontal,
                                vertical = 14.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CpChatBubblesSkeleton(rows = 7)
                        }
                        state.messages.isEmpty() -> ContentState(
                            title = chat.empty,
                            message = state.error ?: chat.emptyHint,
                            error = state.error != null,
                            actionLabel = if (state.error != null) s.player.retry else null,
                            onAction = if (state.error != null) ({
                                model.load(
                                    peerUid,
                                    myUid,
                                    force = true,
                                    strings = s,
                                    providerId = providerId,
                                    sourceGeneration = sourceGeneration,
                                )
                            }) else null,
                        )
                        else -> LazyScrollColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = CpSpacing.pageHorizontal,
                                vertical = 14.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(state.messages.size, key = { index -> messageKeys[index] }) { index ->
                                val curr = state.messages[index]
                                val prev = state.messages.getOrNull(index - 1)
                                val next = state.messages.getOrNull(index + 1)
                                val showTimeDivider = prev == null || abs(curr.time - prev.time) > ClusterTimeGapMs
                                val sameAsPrev = !showTimeDivider && prev.isMe == curr.isMe
                                val sameAsNext = next != null &&
                                    abs(next.time - curr.time) <= ClusterTimeGapMs &&
                                    next.isMe == curr.isMe

                                Column(Modifier.fillMaxWidth()) {
                                    if (showTimeDivider) {
                                        val dividerTime = remember(curr.time) { formatChatTime(curr.time) }
                                        if (dividerTime.isNotEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = if (index == 0) 2.dp else 12.dp, bottom = 8.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = cpNestedSurface(),
                                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                ) {
                                                    CpText(
                                                        text = dividerTime,
                                                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                                    )
                                                }
                                            }
                                        }
                                    } else if (!sameAsPrev) {
                                        Spacer(Modifier.size(8.dp))
                                    }

                                    MessageBubble(
                                        message = curr,
                                        emptyText = chat.emptyMessage,
                                        sameAsPrev = sameAsPrev,
                                        sameAsNext = sameAsNext,
                                        onOpenUser = if (!curr.isMe && curr.fromUserId > 0L) ({
                                            navigator.push(AppRoute.UserProfile(curr.fromUserId, curr.fromNickname))
                                        }) else null,
                                    )
                                }
                            }
                        }
                    }
                }

                ChatFloatingComposer(
                    draft = draft,
                    onDraftChange = { draft = it },
                    placeholder = chat.inputPlaceholder,
                    sendContentDescription = chat.send,
                    canSend = draft.isNotBlank() && !state.sending && myUid != 0L,
                    sending = state.sending,
                    isDark = isDark,
                    onSubmit = submit,
                )
            }
        }
    }

    if (embedded) {
        body(Modifier.fillMaxSize())
        return
    }

    val messageCount = state.messages.size
    val chatSubtitle = if (messageCount > 0) "私信对话 · $messageCount 条消息" else "私信对话"
    CpRouteScaffold(
        title = resolvedPeerName,
        subtitle = chatSubtitle,
        appBarStyle = CpAppBarStyle.Small,
        onBack = onBack,
    ) { pageModifier ->
        body(pageModifier.fillMaxSize())
    }
}

@Composable
private fun EmbeddedPeerHeader(
    peerName: String,
    peerAvatarUrl: String,
    messageCount: Int,
    onOpenProfile: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val shape = remember { CpSmoothCornerShape(22.dp) }
    Surface(
        shape = shape,
        color = cpCardSurface(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CpSpacing.pageHorizontal, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = if (onOpenProfile != null) {
                    Modifier.clip(CircleShape).clickable(onClick = onOpenProfile)
                } else Modifier,
            ) {
                ArtistAvatar(url = peerAvatarUrl, size = 40.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = peerName,
                    style = CpTextStyles.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                CpText(
                    text = if (messageCount > 0) "私信对话 · $messageCount 条消息" else "私信对话",
                    style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (onOpenProfile != null) {
                Surface(
                    onClick = onOpenProfile,
                    shape = CircleShape,
                    color = cpNestedSurface(),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.cpPressScale(pressedScale = 0.95f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(15.dp))
                        CpText("主页", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            FilledTonalIconButton(
                onClick = onClose,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = cpStrings().common.close, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ChatFloatingComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    sendContentDescription: String,
    canSend: Boolean,
    sending: Boolean,
    isDark: Boolean,
    onSubmit: () -> Unit,
) {
    val borderColor by animateColorAsState(
        targetValue = if (draft.isNotBlank()) {
            MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.35f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.20f else 0.32f)
        },
        animationSpec = CpMotion.effectsFast(),
        label = "chatDockBorder",
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = MaterialTheme.shapes.extraExtraLarge,
        color = cpElevatedSurface(),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    CpText(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
            )
            val sendBg by animateColorAsState(
                targetValue = if (canSend) MaterialTheme.colorScheme.primary else Color.Transparent,
                animationSpec = CpMotion.effects(),
                label = "chatSendBg",
            )
            val sendTint by animateColorAsState(
                targetValue = if (canSend) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                animationSpec = CpMotion.effects(),
                label = "chatSendTint",
            )
            val sendScale by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (canSend) 1f else 0.9f,
                animationSpec = CpMotion.spatialFast(),
                label = "chatSendScale",
            )
            FilledIconButton(
                onClick = onSubmit,
                enabled = canSend,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = sendScale
                        scaleY = sendScale
                    },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = sendBg,
                    contentColor = sendTint,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                ),
            ) {
                if (sending) {
                    CpLoadingIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = sendContentDescription,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** 单条消息气泡：按相邻发送者聚类自适应圆角，自己发靠右 `primaryContainer`、对方靠左 `cpCardSurface`。 */
@Composable
internal fun MessageBubble(
    message: Message,
    emptyText: String,
    sameAsPrev: Boolean = false,
    sameAsNext: Boolean = false,
    onOpenUser: (() -> Unit)? = null,
) {
    val isMe = message.isMe
    val isDark = LocalIsDarkTheme.current
    val senderTop = if (sameAsPrev) 6.dp else 22.dp
    val senderBottom = if (sameAsNext) 6.dp else 4.dp
    val bubbleShape = if (isMe) {
        RoundedCornerShape(
            topStart = 22.dp,
            topEnd = senderTop,
            bottomEnd = senderBottom,
            bottomStart = 22.dp,
        )
    } else {
        RoundedCornerShape(
            topStart = senderTop,
            topEnd = 22.dp,
            bottomEnd = 22.dp,
            bottomStart = senderBottom,
        )
    }
    val bubbleColor = if (isMe) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        cpCardSurface()
    }
    val bubbleContent = if (isMe) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val peerBorder = if (!isMe && isDark) {
        BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
    } else {
        null
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!isMe) {
            if (!sameAsNext) {
                Box(
                    modifier = if (onOpenUser != null) {
                        Modifier.clip(CircleShape).clickable(onClick = onOpenUser)
                    } else Modifier,
                ) {
                    ArtistAvatar(url = message.fromAvatarUrl, size = 32.dp)
                }
            } else {
                Spacer(Modifier.size(32.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
        Column(
            modifier = Modifier.weight(1f, fill = false),
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
        ) {
            Surface(
                color = bubbleColor,
                shape = bubbleShape,
                border = peerBorder,
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                ProvideCpTextFullDisplay {
                    CpText(
                        message.text.ifBlank { emptyText },
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = bubbleContent,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
            if (!sameAsNext) {
                val timeStr = remember(message.time) { formatChatTime(message.time) }
                if (timeStr.isNotEmpty()) {
                    CpText(
                        timeStr,
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        if (isMe) {
            Spacer(Modifier.width(8.dp))
            if (!sameAsNext) {
                ArtistAvatar(url = message.fromAvatarUrl, size = 32.dp)
            } else {
                Spacer(Modifier.size(32.dp))
            }
        }
    }
}
