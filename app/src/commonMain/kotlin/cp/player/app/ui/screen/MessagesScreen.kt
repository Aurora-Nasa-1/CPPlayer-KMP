@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.rounded.AllInbox
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.SocialAvailability
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.presentation.SocialFeature
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ArtistAvatar
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpContactListSkeleton
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpRefreshablePage
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LegacyListItem
import cp.player.app.ui.component.MessageNotifyGuideSheet
import cp.player.app.ui.component.MessageNotifySheet
import cp.player.app.ui.component.NotifyBellIndicator
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.rememberMessageNotifyGuide
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.socialFeatureAvailability
import cp.player.app.ui.navigation.statusText
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.formatChatListTime
import cp.player.core.BackendResult
import cp.player.core.model.Contact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 消息与私信列表页面（M3 Expressive 分段卡片栈 + 未读筛选）。
 */
class MessagesScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        MessagesContent(
            model = pageModel { MessagesModel() },
            onBack = { navigator.pop() },
            onOpenChat = { contact -> navigator.push(AppRoute.Chat(contact.userId, contact.nickname)) },
        )
    }
}

internal typealias MessagesUiState = cp.player.app.presentation.messages.MessagesUiState
internal typealias MessagesSessionKey = cp.player.app.presentation.messages.MessagesSessionKey

/** 会话列表局部筛选：全部会话 / 仅看未读。 */
internal enum class InboxFilter { ALL, UNREAD }

/**
 * 会话列表的数据源。
 *
 * ⚠️ **刻意是 `ScreenModel` 但被两处共用**：`MessagesScreen`（窄屏整页）与
 * `MessagesPane`（桌面双栏左栏）各 `pageModel { }` 一份。
 */
internal class MessagesModel(
    fetchContacts: suspend () -> BackendResult<List<Contact>> = {
        AppModel.socialRepository.getContacts()
    },
    subscribedUids: () -> Set<Long> = { AppModel.messageNotifySubscribedUids() },
    requestScope: CoroutineScope? = null,
) : ViewModel() {
    private val presenter = cp.player.app.presentation.messages.MessagesPresenter(
        scope = requestScope ?: viewModelScope,
        fetchContacts = fetchContacts,
        subscribedUids = subscribedUids,
    )

    val state: StateFlow<MessagesUiState> get() = presenter.state

    fun isCurrentSession(sessionKey: MessagesSessionKey): Boolean =
        presenter.isCurrentSession(sessionKey)

    fun stateFor(sessionKey: MessagesSessionKey, observedState: MessagesUiState): MessagesUiState =
        presenter.stateFor(sessionKey, observedState)

    fun load(strings: CpStrings, sessionKey: MessagesSessionKey) =
        presenter.load(strings, sessionKey)

    fun reset() = presenter.reset()

    fun setNotifySubscribed(uid: Long, enabled: Boolean) =
        presenter.setNotifySubscribed(uid, enabled)

    fun markReadLocally(userId: Long) = presenter.markReadLocally(userId)
}

@Composable
private fun MessagesContent(
    model: MessagesModel,
    onBack: () -> Unit,
    onOpenChat: (Contact) -> Unit,
) {
    val observedState by model.state.collectAsState()
    val profile by AppModel.userProfileFlow.collectAsState()
    val loggedIn = profile != null
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val availability = socialFeatureAvailability(activeProvider, SocialFeature.Inbox)
    val providerId = activeProvider?.id ?: AppModel.activeProviderId()
    val sourceGeneration by AppModel.sourceGeneration.collectAsState()
    val sessionKey = MessagesSessionKey(providerId, sourceGeneration, profile?.uid)
    val state = model.stateFor(sessionKey, observedState)
    val scope = rememberCoroutineScope()
    val s = cpStrings()
    val messages = s.social.messages
    var filter by remember { mutableStateOf(InboxFilter.ALL) }

    LaunchedEffect(sessionKey, availability) {
        if (loggedIn && availability == SocialAvailability.Available) {
            model.load(strings = s, sessionKey = sessionKey)
            AppModel.refreshUnreadMessages()
        } else {
            model.reset()
        }
    }

    val refreshAction: () -> Unit = {
        if (loggedIn && availability == SocialAvailability.Available) {
            model.load(strings = s, sessionKey = sessionKey)
            AppModel.refreshUnreadMessages()
        }
    }

    CpRouteScaffold(title = messages.title, onBack = onBack) { pageModifier ->
        val canRefresh = loggedIn && availability == SocialAvailability.Available && !state.unsupported
        val inboxBody: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                    when {
                        availability != SocialAvailability.Available || state.unsupported -> ContentState(
                            title = (if (state.unsupported && availability == SocialAvailability.Available)
                                SocialAvailability.Unsupported else availability).statusText("会话列表"),
                            loading = availability == SocialAvailability.Loading,
                            modifier = Modifier.padding(top = 32.dp),
                        )
                        !loggedIn -> StateSurface(Modifier.padding(CpSpacing.pageHorizontal, CpSpacing.pageTop)) {
                            ContentState(
                                title = messages.loginRequired,
                                message = messages.loginRequiredNote,
                            )
                        }
                        state.loading && state.contacts.isEmpty() -> LazyScrollColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = CpSpacing.pageTop,
                                bottom = CpSpacing.formBottomInset,
                            ),
                            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                        ) {
                            item { CpSkeletonCaption(messages.loadingNote) }
                            item { CpContactListSkeleton(rows = 8) }
                        }
                        state.contacts.isEmpty() -> StateSurface(Modifier.padding(CpSpacing.pageHorizontal, CpSpacing.pageTop)) {
                            ContentState(
                                title = if (state.error != null) messages.loadFailed else messages.empty,
                                message = state.error ?: messages.emptyHint,
                                error = state.error != null,
                                actionLabel = if (state.error != null) s.player.retry else null,
                                onAction = if (state.error != null) refreshAction else null,
                            )
                        }
                        else -> {
                            val totalUnread = remember(state.contacts) { state.contacts.sumOf { it.unreadCount } }
                            val visibleContacts = remember(state.contacts, filter) {
                                when (filter) {
                                    InboxFilter.ALL -> state.contacts
                                    InboxFilter.UNREAD -> state.contacts.filter { it.unreadCount > 0 }
                                }
                            }
                            val smartScroll = rememberSmartLazyListState(
                                routeKey = "messages:${filter.name}",
                                itemKeys = visibleContacts.map { it.userId.toString() },
                                headerCount = 1,
                                isContentReady = !state.loading && visibleContacts.isNotEmpty(),
                            )
                            LazyScrollColumn(
                                state = smartScroll.listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = CpSpacing.pageHorizontal,
                                    end = CpSpacing.pageHorizontal,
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
                                        compact = false,
                                        modifier = Modifier.padding(bottom = 10.dp),
                                    )
                                }
                                if (visibleContacts.isEmpty()) {
                                    item {
                                        StateSurface(Modifier.padding(top = 8.dp)) {
                                            ContentState(
                                                title = "没有未读消息",
                                                message = "所有私信对话都已阅读。",
                                            )
                                        }
                                    }
                                } else {
                                    val contactKeys = uniqueLazyKeys(visibleContacts) { it.userId.toString() }
                                    items(visibleContacts.size, key = { contactKeys[it] }) { index ->
                                        val contact = visibleContacts[index]
                                        ContactRowItem(
                                            contact = contact,
                                            index = index,
                                            total = visibleContacts.size,
                                            notifyEnabled = contact.userId in state.subscribedUids,
                                            modifier = Modifier.animateItem(),
                                            onOpen = {
                                                smartScroll.markNavigateForward(contact.userId.toString())
                                                model.markReadLocally(contact.userId)
                                                scope.launch { AppModel.socialRepository.markRead(contact.userId) }
                                                AppModel.refreshUnreadMessages()
                                                onOpenChat(contact)
                                            },
                                            onSetNotify = { enabled -> model.setNotifySubscribed(contact.userId, enabled) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (canRefresh) {
            CpRefreshablePage(
                isRefreshing = state.loading,
                onRefresh = refreshAction,
                modifier = pageModifier.fillMaxSize(),
            ) {
                inboxBody()
            }
        } else {
            Box(pageModifier.fillMaxSize()) {
                inboxBody()
            }
        }

        val (guideVisible, dismissGuide) = rememberMessageNotifyGuide(
            eligible = loggedIn && state.contacts.isNotEmpty(),
        )
        MessageNotifyGuideSheet(visible = guideVisible, onDismiss = dismissGuide)
    }
}

@Composable
internal fun MessagesFilterSwitcher(
    filter: InboxFilter,
    totalUnread: Int,
    totalCount: Int,
    onSelect: (InboxFilter) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    CpViewSwitcher(
        items = listOf(
            CpViewSwitcherItem(
                label = "全部",
                icon = Icons.Rounded.AllInbox,
                badge = totalCount.takeIf { it > 0 }?.toString(),
            ),
            CpViewSwitcherItem(
                label = "未读",
                icon = Icons.Rounded.MarkChatUnread,
                badge = totalUnread.takeIf { it > 0 }?.toString(),
            ),
        ),
        selectedIndex = if (filter == InboxFilter.ALL) 0 else 1,
        onSelect = { index -> onSelect(if (index == 0) InboxFilter.ALL else InboxFilter.UNREAD) },
        compact = compact,
        modifier = modifier,
    )
}

/**
 * 联系人行：参与 M3E 分段卡片栈（[index] / [total] 决定外圆角与内微缝，按压或选中时弹性形变）。
 */
@Composable
internal fun ContactRow(
    contact: Contact,
    index: Int,
    total: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    containerColor: Color = cpCardSurface(),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    secondaryContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    notifyEnabled: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val strings = cpStrings()
    val hasUnread = contact.unreadCount > 0
    val animatedBg by animateColorAsState(
        targetValue = containerColor,
        animationSpec = CpMotion.effectsFast(),
        label = "contactRowBg",
    )
    val animatedInk by animateColorAsState(
        targetValue = contentColor,
        animationSpec = CpMotion.effectsFast(),
        label = "contactRowInk",
    )
    val animatedSub by animateColorAsState(
        targetValue = secondaryContentColor,
        animationSpec = CpMotion.effectsFast(),
        label = "contactRowSub",
    )

    LegacyListItem(
        index = index,
        total = total,
        onClick = onClick,
        onLongClick = onLongClick,
        emphasized = selected,
        modifier = modifier.fillMaxWidth(),
        containerColor = animatedBg,
        leadingContent = {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .then(
                            if (hasUnread) {
                                Modifier.border(
                                    width = 2.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                                    else MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                )
                            } else Modifier,
                        )
                        .padding(if (hasUnread) 3.dp else 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ArtistAvatar(url = contact.avatarUrl, size = 48.dp)
                }
            }
        },
        headlineContent = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    contact.nickname.ifBlank { strings.social.messages.unknownUser },
                    style = if (hasUnread || selected) CpTextStyles.titleMediumEmphasized else MaterialTheme.typography.titleMedium,
                    fontWeight = if (hasUnread || selected) FontWeight.Bold else FontWeight.Medium,
                    color = animatedInk,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                val timeStr = contact.lastMessageTime?.let(::formatChatListTime).orEmpty()
                if (timeStr.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    CpText(
                        timeStr,
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = if (hasUnread && !selected) MaterialTheme.colorScheme.primary else animatedSub,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        },
        supportingContent = {
            CpText(
                contact.lastMessage.orEmpty().ifBlank { strings.social.messages.noPreview },
                style = MaterialTheme.typography.bodyMedium,
                color = if (hasUnread && !selected) animatedInk.copy(alpha = 0.85f) else animatedSub,
                maxLines = 1,
            )
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (notifyEnabled) {
                    NotifyBellIndicator(Modifier.size(16.dp))
                }
                if (hasUnread) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ) {
                        CpText(
                            if (contact.unreadCount > 99) "99+" else contact.unreadCount.toString(),
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        )
                    }
                }
                if (selected) {
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = animatedInk,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    )
}

/**
 * 联系人行 + 「新消息通知」开关入口（窄屏整页与桌面双栏左栏**共用**）。
 */
@Composable
internal fun ContactRowItem(
    contact: Contact,
    index: Int,
    total: Int,
    notifyEnabled: Boolean,
    onOpen: () -> Unit,
    onSetNotify: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    containerColor: Color = cpCardSurface(),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    secondaryContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val strings = cpStrings().messageNotify
    val desktop = !isAndroidPlatform()
    var sheetOpen by remember { mutableStateOf(false) }

    val row: @Composable () -> Unit = {
        ContactRow(
            contact = contact,
            index = index,
            total = total,
            selected = selected,
            onClick = onOpen,
            onLongClick = if (desktop) null else ({ sheetOpen = true }),
            notifyEnabled = notifyEnabled,
            modifier = Modifier.fillMaxWidth(),
            containerColor = containerColor,
            contentColor = contentColor,
            secondaryContentColor = secondaryContentColor,
        )
    }

    if (desktop) {
        CpContextMenu(
            items = listOf(
                CpContextMenuItem(
                    label = if (notifyEnabled) strings.menuDisable else strings.menuEnable,
                    icon = if (notifyEnabled) Icons.Filled.NotificationsOff else Icons.Filled.Notifications,
                    isSelected = notifyEnabled,
                    onClick = { onSetNotify(!notifyEnabled) },
                ),
            ),
            modifier = modifier,
        ) { row() }
    } else {
        Box(modifier) { row() }
        if (sheetOpen) {
            MessageNotifySheet(
                contactName = contact.nickname,
                enabled = notifyEnabled,
                onToggle = { onSetNotify(it) },
                onDismiss = { sheetOpen = false },
            )
        }
    }
}
