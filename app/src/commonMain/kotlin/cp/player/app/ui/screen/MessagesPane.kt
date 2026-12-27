@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialFeature
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpContactListSkeleton
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.MessageNotifyGuideSheet
import cp.player.app.ui.component.rememberMessageNotifyGuide
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.socialFeatureAvailability
import cp.player.app.ui.navigation.statusText
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.core.model.Contact
import kotlinx.coroutines.launch

/**
 * 桌面消息双栏：**左栏会话列表 + 右栏对话**。
 */
@Composable
fun MessagesPane(
    onChatOpenChanged: (Boolean) -> Unit = {},
) {
    val navigator = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val model = remember(scope) { MessagesModel(requestScope = scope) }
    val chatModel = remember(scope) { ChatModel(requestScope = scope) }
    val observedState by model.state.collectAsState()
    val profile by AppModel.userProfileFlow.collectAsState()
    val loggedIn = profile != null
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val availability = socialFeatureAvailability(activeProvider, SocialFeature.Inbox)
    val providerId = activeProvider?.id ?: AppModel.activeProviderId()
    val sourceGeneration by AppModel.sourceGeneration.collectAsState()
    val sessionKey = MessagesSessionKey(providerId, sourceGeneration, profile?.uid)
    val state = model.stateFor(sessionKey, observedState)
    val strings = cpStrings()

    var selected by remember { mutableStateOf<Contact?>(null) }
    val visibleSelected = if (availability == SocialAvailability.Available && loggedIn &&
        model.isCurrentSession(sessionKey)) selected else null

    LaunchedEffect(visibleSelected) { onChatOpenChanged(visibleSelected != null) }
    DisposableEffect(Unit) { onDispose { onChatOpenChanged(false) } }

    LaunchedEffect(sessionKey, availability) {
        selected = null
        if (loggedIn && availability == SocialAvailability.Available) {
            model.load(strings = strings, sessionKey = sessionKey)
            AppModel.refreshUnreadMessages()
        } else {
            model.reset()
        }
    }

    val (guideVisible, dismissGuide) = rememberMessageNotifyGuide(
        eligible = loggedIn && state.contacts.isNotEmpty(),
    )
    MessageNotifyGuideSheet(visible = guideVisible, onDismiss = dismissGuide)

    val adaptiveNavigator = rememberListDetailPaneScaffoldNavigator<Unit>()
    val openContact: (Contact, Boolean) -> Unit = { contact, detailVisible ->
        model.markReadLocally(contact.userId)
        scope.launch { AppModel.socialRepository.markRead(contact.userId) }
        AppModel.refreshUnreadMessages()
        if (detailVisible) selected = contact
        else navigator.push(AppRoute.Chat(contact.userId, contact.nickname))
    }

    CpAdaptiveListDetailScaffold(
        navigator = adaptiveNavigator,
        listPane = { detailVisible ->
            ContactList(
                loggedIn = loggedIn,
                availability = availability,
                state = state,
                selectedUserId = visibleSelected?.userId,
                onOpenContact = { contact -> openContact(contact, detailVisible) },
                onSetNotify = { uid, enabled -> model.setNotifySubscribed(uid, enabled) },
                onRetry = { model.load(strings = strings, sessionKey = sessionKey) },
                modifier = Modifier.fillMaxSize(),
            )
        },
        detailPane = {
            val contact = visibleSelected
            if (contact == null) {
                MessagesDetailEmptyHero(
                    title = strings.social.messages.selectConversation,
                    message = strings.social.messages.selectConversationNote,
                    unreadCount = state.contacts.sumOf { it.unreadCount },
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                )
            } else {
                ChatContent(
                    peerUid = contact.userId,
                    peerName = contact.nickname,
                    peerAvatarUrl = contact.avatarUrl,
                    model = chatModel,
                    onBack = { selected = null },
                    embedded = true,
                    clearGlobalUnread = false,
                )
            }
        },
    )
}

@Composable
private fun MessagesDetailEmptyHero(
    title: String,
    message: String,
    unreadCount: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            shape = cp.player.app.ui.theme.rememberCpCornerShape(32.dp),
            color = cpCardSurface(),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CpShapeBadge(
                    icon = Icons.Rounded.Forum,
                    polygon = MaterialShapes.Cookie12Sided,
                    size = 92.dp,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.height(18.dp))
                CpText(
                    text = title,
                    style = CpExpTitle.section(title),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                CpText(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = Int.MAX_VALUE,
                )
                if (unreadCount > 0) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        CpText(
                            text = "还有 $unreadCount 条未读私信等待查看",
                            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 会话列表（左栏 / 窄屏单栏共用）。
 */
@Composable
private fun ContactList(
    loggedIn: Boolean,
    availability: SocialAvailability,
    state: MessagesUiState,
    selectedUserId: Long?,
    onOpenContact: (Contact) -> Unit,
    onSetNotify: (Long, Boolean) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val messages = s.social.messages
    var filter by remember { mutableStateOf(InboxFilter.ALL) }

    when {
        availability != SocialAvailability.Available || state.unsupported -> ContentState(
            title = (if (availability == SocialAvailability.Available) SocialAvailability.Unsupported
                else availability).statusText("会话列表"),
            loading = availability == SocialAvailability.Loading,
            modifier = modifier.padding(top = 24.dp),
        )
        !loggedIn -> ContentState(
            title = messages.loginRequired,
            message = messages.accountBound,
            modifier = modifier.padding(top = 24.dp),
        )
        state.loading && state.contacts.isEmpty() -> LazyScrollColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = CpSpacing.formHorizontal,
                end = CpSpacing.formHorizontal,
                top = CpSpacing.formVertical,
                bottom = CpSpacing.formBottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
        ) {
            item { CpSkeletonCaption(messages.loadingNote) }
            item { CpContactListSkeleton(rows = 8) }
        }
        state.contacts.isEmpty() -> ContentState(
            title = if (state.error != null) messages.loadFailed else messages.empty,
            message = state.error ?: messages.emptyHint,
            error = state.error != null,
            actionLabel = if (state.error != null) s.player.retry else null,
            onAction = if (state.error != null) onRetry else null,
            modifier = modifier.padding(top = 24.dp),
        )
        else -> {
            val totalUnread = remember(state.contacts) { state.contacts.sumOf { it.unreadCount } }
            val visibleContacts = remember(state.contacts, filter) {
                when (filter) {
                    InboxFilter.ALL -> state.contacts
                    InboxFilter.UNREAD -> state.contacts.filter { it.unreadCount > 0 }
                }
            }
            val smartScroll = rememberSmartLazyListState(
                routeKey = "messages:pane:${filter.name}",
                itemKeys = visibleContacts.map { it.userId.toString() },
                headerCount = 1,
                isContentReady = !state.loading && visibleContacts.isNotEmpty(),
            )
            LazyScrollColumn(
                state = smartScroll.listState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.formHorizontal,
                    end = CpSpacing.formHorizontal,
                    top = CpSpacing.formVertical,
                    bottom = CpSpacing.formBottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                item {
                    MessagesFilterSwitcher(
                        filter = filter,
                        totalUnread = totalUnread,
                        totalCount = state.contacts.size,
                        onSelect = { filter = it },
                        compact = true,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (visibleContacts.isEmpty()) {
                    item {
                        ContentState(
                            title = "没有未读消息",
                            message = "所有对话都已阅读。",
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                } else {
                    val contactKeys = uniqueLazyKeys(visibleContacts) { it.userId.toString() }
                    items(visibleContacts.size, key = { contactKeys[it] }) { index ->
                        val contact = visibleContacts[index]
                        val isSelected = contact.userId == selectedUserId
                        ContactRowItem(
                            contact = contact,
                            index = index,
                            total = visibleContacts.size,
                            selected = isSelected,
                            notifyEnabled = contact.userId in state.subscribedUids,
                            modifier = Modifier.animateItem(),
                            onOpen = {
                                smartScroll.markNavigateForward(contact.userId.toString())
                                onOpenContact(contact)
                            },
                            onSetNotify = { enabled -> onSetNotify(contact.userId, enabled) },
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                cpCardSurface()
                            },
                            contentColor = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            secondaryContentColor = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}
