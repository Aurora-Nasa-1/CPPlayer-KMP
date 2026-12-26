package cp.player.app.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import cp.player.app.ui.navigation.pageModel
import androidx.lifecycle.viewModelScope
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.PlatformCloseBehaviorSetting
import cp.player.app.platform.canPostMessageNotifications
import cp.player.app.platform.messageNotificationsSupported
import cp.player.app.platform.permissionRevision
import cp.player.app.platform.requestNotificationPermissionWithResult
import cp.player.app.presentation.messagenotify.MessageNotifyContract
import cp.player.app.presentation.messagenotify.MessageNotifyPresenter
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.navigation.LocalAppNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * 消息通知设置页。
 *
 * ## 它解决什么
 *
 * 「谁开了推送」在消息页能右键/长按逐个改，但**没有地方能看到全貌**，
 * 也没有地方能一键关掉总开关。而且桌面端「关窗后还能不能收」这个前置条件
 * （必须最小化到托盘）也需要一个解释的地方 —— 否则用户关窗后收不到通知，
 * 只会认为是功能坏了。
 *
 * ## 文案里必须说清的两件事
 *
 * 1. **只在应用运行时有效**（没有服务端推送）；
 * 2. **系统通知权限**可能被用户在系统里关掉 —— 那时应用侧开关是开的但一条也收不到，
 *    所以这里要如实提示并提供「去授权」。
 */
class MessageNotifySettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val model = pageModel { MessageNotifySettingsModel() }
        val state by model.state.collectAsState()
        val permRev by permissionRevision.collectAsState()
        val notificationsAllowed = androidx.compose.runtime.remember(permRev) {
            canPostMessageNotifications()
        }
        val allStrings = cpStrings()
        val strings = allStrings.messageNotify

        LaunchedEffect(Unit) { model.load() }

        CpRouteScaffold(title = strings.settingsTitle, onBack = { navigator.pop() }) { pageModifier ->
            SettingsPage(pageModifier) {
                if (!messageNotificationsSupported()) {
                    SettingsSection(strings.settingsTitle) {
                        SettingsNote(strings.unsupportedPlatform)
                    }
                } else {
                    SettingsSection(strings.settingsTitle) {
                        SettingsSwitchItem(
                            title = strings.masterLabel,
                            subtitle = strings.masterHint,
                            checked = state.master,
                            onCheckedChange = { enabled ->
                                if (enabled && !canPostMessageNotifications()) {
                                    requestNotificationPermissionWithResult(openSettingsIfBlocked = false)
                                }
                                model.setMaster(enabled)
                            },
                            index = 0,
                            total = 1,
                        )
                    }

                    // 权限被系统关掉时**必须**明说：否则用户开了开关却一条都收不到，
                    // 只会以为功能坏了（应用层看不到系统层的拦截）。
                    if (!notificationsAllowed) {
                        SettingsSection(strings.permissionMissing) {
                            SettingsClickItem(
                                title = strings.grantPermission,
                                index = 0,
                                total = 1,
                                onClick = {
                                    requestNotificationPermissionWithResult(openSettingsIfBlocked = true)
                                },
                            )
                        }
                    }

                    SettingsSection(strings.subscribedSection) {
                        val followed = state.contacts.filter { it.userId in state.subscribed }
                        if (followed.isEmpty()) {
                            SettingsNote(strings.subscribedEmpty)
                        } else {
                            followed.forEachIndexed { index, contact ->
                                SettingsSwitchItem(
                                    title = contact.nickname.ifBlank { allStrings.account.unknownUser },
                                    subtitle = contact.lastMessage,
                                    checked = true,
                                    onCheckedChange = { on ->
                                        if (on && !canPostMessageNotifications()) {
                                            requestNotificationPermissionWithResult(openSettingsIfBlocked = false)
                                        }
                                        model.setSubscribed(contact.userId, on)
                                    },
                                    index = index,
                                    total = followed.size,
                                )
                            }
                        }
                    }

                    // 桌面专属：关窗去向。Android 端是空实现（那里没有「关窗」这回事）。
                    PlatformCloseBehaviorSetting(index = 0, total = 1)
                }
            }
        }
    }
}

internal typealias MessageNotifySettingsState =
    cp.player.app.presentation.messagenotify.MessageNotifySettingsState

internal class MessageNotifySettingsModel : ViewModel(), MessageNotifyContract {
    private val presenter = MessageNotifyPresenter(scope = viewModelScope)

    override val state: StateFlow<MessageNotifySettingsState> get() = presenter.state
    override val scope: CoroutineScope get() = presenter.scope

    override fun load() = presenter.load()
    override fun setMaster(enabled: Boolean) = presenter.setMaster(enabled)
    override fun setSubscribed(uid: Long, enabled: Boolean) = presenter.setSubscribed(uid, enabled)
}
