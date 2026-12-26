package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.ShizukuState
import cp.player.app.platform.canPostMessageNotifications
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.openUrl
import cp.player.app.platform.permissionRevision
import cp.player.app.platform.requestNotificationPermissionWithResult
import cp.player.app.platform.requestShizukuPermission
import cp.player.app.platform.shizukuState
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteGroup
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.core.lyricpush.LiveUpdateDisplayMode
import cp.player.core.lyricpush.LiveUpdateSecondaryMode
import cp.player.core.lyricpush.LyricContentMode
import cp.player.core.lyricpush.LyricPushConfig
import cp.player.core.lyricpush.LyricSecondaryMode
import cp.player.core.lyricpush.OPlusLyricMode
import cp.player.core.lyricpush.XiaomiSuperIslandConfig
import cp.player.app.platform.lyricpush.isSuperIslandSupported
import kotlin.math.roundToInt

/**
 * 「歌词投放」—— CPPlayer 把歌词交给系统 / 第三方歌词应用的**唯一一页**。
 *
 * ### 为什么是一页而不是八页
 * 这八个渠道共用同一份配置对象（[LyricPushConfig]），并且**互相排斥地竞争同一块屏幕
 * 区域**：状态栏只能显示一份歌词，超级岛、实时活动、浮动通知都在抢它。分成八页之后，
 * 用户在上面三页都打开了开关、回到播放界面发现只有一个生效，却没有任何地方能看出
 * 「它们会互相覆盖」。放在一页里，至少「同时开着这么多」这件事是可见的。
 *
 * ### 为什么没有「全部开启」按钮
 * 每个开关都是**向外写数据**（正在听什么、听到哪一句）。提供一键全开等于鼓励用户
 * 在不知道后果的情况下把所有出口都打开，与 `ExternalAccessSettingsScreen`
 * 默认全关的理由一致。
 *
 * ### 桌面端
 * 这些渠道依赖 Android 能力，桌面实现是空转 —— 而且两端**不共用设置存储**，
 * 在桌面打开这里不会影响 Android 端。因此本页在桌面上根本不可达
 * （`SettingsRegistry` 里标了 `androidOnly`），而不是显示一堆永远不生效的开关。
 */
class LyricPushSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val config by AppModel.lyricPushConfigFlow.collectAsState()
        val permRev by permissionRevision.collectAsState()
        val notificationsAllowed = remember(permRev) { canPostMessageNotifications() }

        CpRouteScaffold(
            title = s.lyricPush.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsHeroCard(
                    title = s.lyricPush.screenTitle,
                    subtitle = s.lyricPush.entrySubtitle,
                    icon = Icons.Filled.Subtitles,
                )
                if (isAndroidPlatform() && !notificationsAllowed) {
                    SettingsSection(s.messageNotify.permissionMissing) {
                        SettingsClickItem(
                            title = s.messageNotify.grantPermission,
                            index = 0,
                            total = 1,
                            onClick = {
                                requestNotificationPermissionWithResult(openSettingsIfBlocked = true)
                            },
                        )
                    }
                }
                SettingsNoteGroup(
                    notes = listOf(
                        s.lyricPush.note,
                        s.lyricPush.androidOnlyNote,
                    ),
                )

                channelsSection(s, config)
                colorOsSection(s, config)
                if (config.xiaomiSuperIslandEnabled) {
                    superIslandSection(s, config)
                    if (config.xiaomiSuperIsland.xmsfMode != XiaomiSuperIslandConfig.XmsfIsolationMode.OFF) {
                        SettingsNote(s.lyricPush.islandShizukuNote)
                    }
                }
                liveUpdateSection(s, config)
            }
        }
    }
}

private fun toggleWithNotificationPermission(enabled: Boolean, setter: (Boolean) -> Unit) {
    if (enabled && !canPostMessageNotifications()) {
        requestNotificationPermissionWithResult(openSettingsIfBlocked = false)
    }
    setter(enabled)
}

// ============ 1. 渠道总开关 ============

@Composable
private fun channelsSection(s: CpStrings, config: LyricPushConfig) {
    // 能力检测只与设备有关、与配置无关，一次组合判一次即可（读系统属性，很便宜，
    // 但没有必要每帧都读）。
    val superIslandSupported = remember { isSuperIslandSupported() }
    SettingsDynamicSection(s.lyricPush.sectionChannels) {
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.lyricon,
                subtitle = s.lyricPush.lyriconNote,
                checked = config.lyriconEnabled,
                onCheckedChange = AppModel::setLyriconEnabled,
                icon = Icons.Filled.Lyrics,
                index = index,
                total = total,
            )
        }
        if (config.lyriconEnabled) {
            item { index, total ->
                SettingsSecondaryItem(
                    mode = config.lyriconSecondary,
                    onChange = AppModel::setLyriconSecondary,
                    enabled = true,
                    index = index,
                    total = total,
                )
            }
        }

        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.superLyric,
                subtitle = s.lyricPush.superLyricNote,
                checked = config.superLyricEnabled,
                onCheckedChange = AppModel::setSuperLyricEnabled,
                icon = Icons.Filled.Bolt,
                index = index,
                total = total,
            )
        }
        if (config.superLyricEnabled) {
            item { index, total ->
                SettingsSecondaryItem(
                    mode = config.superLyricSecondary,
                    onChange = AppModel::setSuperLyricSecondary,
                    enabled = true,
                    index = index,
                    total = total,
                )
            }
        }

        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.lyricGetter,
                subtitle = s.lyricPush.lyricGetterNote,
                checked = config.lyricGetterEnabled,
                onCheckedChange = AppModel::setLyricGetterEnabled,
                icon = Icons.Filled.TextFields,
                index = index,
                total = total,
            )
        }

        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.superIsland,
                subtitle = if (config.xiaomiSuperIslandEnabled && !superIslandSupported) {
                    s.lyricPush.superIslandUnsupported
                } else {
                    s.lyricPush.superIslandNote
                },
                checked = config.xiaomiSuperIslandEnabled,
                onCheckedChange = { toggleWithNotificationPermission(it, AppModel::setXiaomiSuperIslandEnabled) },
                icon = Icons.Filled.PhoneAndroid,
                index = index,
                total = total,
            )
        }

        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.statusBar,
                subtitle = s.lyricPush.statusBarNote,
                checked = config.statusBarLyricEnabled,
                onCheckedChange = { toggleWithNotificationPermission(it, AppModel::setStatusBarLyricEnabled) },
                icon = Icons.Filled.Subtitles,
                index = index,
                total = total,
            )
        }
        if (config.statusBarLyricEnabled) {
            item { index, total ->
                SettingsSecondaryItem(
                    mode = config.statusBarSecondary,
                    onChange = AppModel::setStatusBarSecondary,
                    enabled = true,
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSwitchItem(
                    title = s.lyricPush.headsUp,
                    subtitle = s.lyricPush.headsUpNote,
                    checked = config.headsUpLyricEnabled,
                    onCheckedChange = { toggleWithNotificationPermission(it, AppModel::setHeadsUpLyricEnabled) },
                    icon = Icons.Filled.NotificationsActive,
                    index = index,
                    total = total,
                )
            }
        }

        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.mediaNotification,
                subtitle = s.lyricPush.mediaNotificationNote,
                checked = config.mediaNotificationLyricEnabled,
                onCheckedChange = { toggleWithNotificationPermission(it, AppModel::setMediaNotificationLyricEnabled) },
                icon = Icons.Filled.Cast,
                index = index,
                total = total,
            )
        }
        if (config.mediaNotificationLyricEnabled) {
            item { index, total ->
                SettingsSecondaryItem(
                    mode = config.mediaNotificationSecondary,
                    onChange = AppModel::setMediaNotificationSecondary,
                    enabled = true,
                    index = index,
                    total = total,
                )
            }
        }
    }
}

/**
 * 副行内容选择。
 *
 * 抽成一个共用控件而不是在每个渠道下各写一遍三段式：一共有 **5 个渠道**要选副行，
 * 各写一遍意味着「不显示 / 翻译 / 注音」这三个词有 5 份调用点，改词要改 5 处；
 * 更麻烦的是下标映射（枚举 → 第几段）会散落 5 份，加一档就要全改。
 */
@Composable
private fun SettingsSecondaryItem(
    mode: LyricSecondaryMode,
    onChange: (LyricSecondaryMode) -> Unit,
    enabled: Boolean,
    index: Int,
    total: Int,
) {
    val s = cpStrings()
    SettingsSegmentedItem(
        title = s.lyricPush.sectionSecondary,
        options = listOf(
            s.lyricPush.secondaryOff,
            s.lyricPush.secondaryTranslation,
            s.lyricPush.secondaryPronunciation,
        ),
        selectedIndex = mode.ordinal,
        onSelect = { onChange(LyricSecondaryMode.entries[it]) },
        index = index,
        total = total,
        enabled = enabled,
    )
}

// ============ 2. ColorOS 锁屏岛 ============

@Composable
private fun colorOsSection(s: CpStrings, config: LyricPushConfig) {
    SettingsDynamicSection(s.lyricPush.sectionColorOs) {
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.colorOs,
                subtitle = s.lyricPush.colorOsNote,
                checked = config.colorOsEnabled,
                onCheckedChange = AppModel::setColorOsEnabled,
                icon = Icons.Filled.Subtitles,
                index = index,
                total = total,
            )
        }
        if (config.colorOsEnabled) {
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.colorOsMode,
                    subtitle = if (config.colorOsMode == OPlusLyricMode.MODULE) {
                        s.lyricPush.colorOsModeModuleNote
                    } else {
                        s.lyricPush.colorOsModeSystemNote
                    },
                    options = listOf(s.lyricPush.colorOsModeSystem, s.lyricPush.colorOsModeModule),
                    selectedIndex = if (config.colorOsMode == OPlusLyricMode.MODULE) 1 else 0,
                    onSelect = {
                        AppModel.setColorOsMode(if (it == 1) OPlusLyricMode.MODULE else OPlusLyricMode.SYSTEM)
                    },
                    index = index,
                    total = total,
                )
            }
        }
    }
}

// ============ 3. 超级岛外观 ============

@Composable
private fun superIslandSection(s: CpStrings, config: LyricPushConfig) {
    val island = config.xiaomiSuperIsland
    SettingsDynamicSection(s.lyricPush.sectionSuperIsland) {
        item { index, total ->
            SettingsSegmentedItem(
                title = s.lyricPush.islandContent,
                options = listOf(
                    s.lyricPush.contentOriginal,
                    s.lyricPush.contentTranslation,
                    s.lyricPush.contentPronunciation,
                ),
                selectedIndex = island.content.ordinal,
                onSelect = { AppModel.setXiaomiSuperIsland(island.copy(content = LyricContentMode.entries[it])) },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsSegmentedItem(
                title = s.lyricPush.islandLayout,
                options = listOf(s.lyricPush.islandLayoutStandard, s.lyricPush.islandLayoutFull),
                selectedIndex = if (island.lyricMode == XiaomiSuperIslandConfig.LyricMode.FULL) 1 else 0,
                onSelect = {
                    AppModel.setXiaomiSuperIsland(
                        island.copy(
                            lyricMode = if (it == 1) {
                                XiaomiSuperIslandConfig.LyricMode.FULL
                            } else {
                                XiaomiSuperIslandConfig.LyricMode.STANDARD
                            },
                        ),
                    )
                },
                index = index,
                total = total,
            )
        }
        if (island.lyricMode == XiaomiSuperIslandConfig.LyricMode.FULL) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.lyricPush.islandShowCover,
                    subtitle = s.lyricPush.islandShowCoverNote,
                    checked = island.fullLyricShowLeftCover,
                    onCheckedChange = { AppModel.setXiaomiSuperIsland(island.copy(fullLyricShowLeftCover = it)) },
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.islandScrolling,
                subtitle = s.lyricPush.islandScrollingNote,
                checked = island.scrollingEnabled,
                onCheckedChange = { AppModel.setXiaomiSuperIsland(island.copy(scrollingEnabled = it)) },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            IslandCharSlider(
                title = s.lyricPush.islandRightChars,
                value = island.rightTextChars,
                range = XiaomiSuperIslandConfig.RIGHT_CHARS_RANGE,
                enabled = true,
                index = index,
                total = total,
            ) { AppModel.setXiaomiSuperIsland(island.copy(rightTextChars = it)) }
        }
        item { index, total ->
            IslandCharSlider(
                title = s.lyricPush.islandLeftCoverChars,
                value = island.leftWithCoverTextChars,
                range = XiaomiSuperIslandConfig.LEFT_WITH_COVER_RANGE,
                enabled = true,
                index = index,
                total = total,
            ) { AppModel.setXiaomiSuperIsland(island.copy(leftWithCoverTextChars = it)) }
        }
        item { index, total ->
            IslandCharSlider(
                title = s.lyricPush.islandLeftChars,
                value = island.leftWithoutCoverTextChars,
                range = XiaomiSuperIslandConfig.LEFT_WITHOUT_COVER_RANGE,
                enabled = true,
                index = index,
                total = total,
            ) { AppModel.setXiaomiSuperIsland(island.copy(leftWithoutCoverTextChars = it)) }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.islandTextColor,
                subtitle = s.lyricPush.islandTextColorNote,
                checked = island.textColorEnabled,
                onCheckedChange = { AppModel.setXiaomiSuperIsland(island.copy(textColorEnabled = it)) },
                index = index,
                total = total,
            )
        }
        if (island.textColorEnabled) {
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.islandColorSource,
                    options = listOf(s.lyricPush.islandColorSourceAlbum, s.lyricPush.islandColorSourceCustom),
                    selectedIndex = if (island.colorSource == XiaomiSuperIslandConfig.IslandColorSource.CUSTOM) 1 else 0,
                    onSelect = {
                        AppModel.setXiaomiSuperIsland(
                            island.copy(
                                colorSource = if (it == 1) {
                                    XiaomiSuperIslandConfig.IslandColorSource.CUSTOM
                                } else {
                                    XiaomiSuperIslandConfig.IslandColorSource.ALBUM
                                },
                            ),
                        )
                    },
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.islandProgressColor,
                subtitle = s.lyricPush.islandProgressColorNote,
                checked = island.progressColorEnabled,
                onCheckedChange = { AppModel.setXiaomiSuperIsland(island.copy(progressColorEnabled = it)) },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsSegmentedItem(
                title = s.lyricPush.islandDismissDelay,
                options = XiaomiSuperIslandConfig.DISMISS_DELAYS_MS.sorted().map { delayMs ->
                    if (delayMs == 0) s.lyricPush.islandDismissImmediately else s.lyricPush.islandDismissAfter(delayMs / 1000)
                },
                selectedIndex = XiaomiSuperIslandConfig.DISMISS_DELAYS_MS
                    .sorted()
                    .indexOf(island.dismissDelayMs)
                    .coerceAtLeast(0),
                onSelect = { AppModel.setXiaomiSuperIsland(island.copy(dismissDelayMs = DISMISS_ORDER[it])) },
                index = index,
                total = total,
            )
        }
        // —— 网络隔离（XMSF / Shizuku）——
        // 三档的语义见 XiaomiSuperIslandConfig.XmsfIsolationMode 与移植指南 §5.4。
        item { index, total ->
            SettingsSegmentedItem(
                title = s.lyricPush.islandXmsf,
                subtitle = when (island.xmsfMode) {
                    XiaomiSuperIslandConfig.XmsfIsolationMode.OFF -> s.lyricPush.islandXmsfOffNote
                    XiaomiSuperIslandConfig.XmsfIsolationMode.STANDARD -> s.lyricPush.islandXmsfStandardNote
                    XiaomiSuperIslandConfig.XmsfIsolationMode.ENHANCED -> s.lyricPush.islandXmsfEnhancedNote
                },
                options = listOf(
                    s.lyricPush.islandXmsfOff,
                    s.lyricPush.islandXmsfStandard,
                    s.lyricPush.islandXmsfEnhanced,
                ),
                selectedIndex = island.xmsfMode.ordinal,
                onSelect = {
                    val nextMode = XiaomiSuperIslandConfig.XmsfIsolationMode.entries[it]
                    val wasOff = island.xmsfMode == XiaomiSuperIslandConfig.XmsfIsolationMode.OFF
                    AppModel.setXiaomiSuperIsland(island.copy(xmsfMode = nextMode))
                    if (wasOff && nextMode != XiaomiSuperIslandConfig.XmsfIsolationMode.OFF &&
                        shizukuState() == ShizukuState.UNAUTHORIZED
                    ) {
                        requestShizukuPermission { }
                    }
                },
                index = index,
                total = total,
            )
        }
        if (island.xmsfMode == XiaomiSuperIslandConfig.XmsfIsolationMode.STANDARD) {
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.islandXmsfDuration,
                    options = XMSF_BLOCK_PRESETS.map { s.lyricPush.islandXmsfDurationValue(it) },
                    selectedIndex = XMSF_BLOCK_PRESETS.indexOf(island.xmsfBlockDurationMs).coerceAtLeast(0),
                    onSelect = {
                        AppModel.setXiaomiSuperIsland(island.copy(xmsfBlockDurationMs = XMSF_BLOCK_PRESETS[it]))
                    },
                    index = index,
                    total = total,
                )
            }
        }
        if (island.xmsfMode != XiaomiSuperIslandConfig.XmsfIsolationMode.OFF) {
            item { index, total ->
                ShizukuGrantItem(
                    enabled = true,
                    index = index,
                    total = total,
                )
            }
        }
    }
}

/**
 * Shizuku 授权行。
 *
 * ### 为什么状态要每次进页面重读
 * `shizukuState()` 读的是**进程内**的 binder / 权限状态，用户在 Shizuku Manager 里
 * 授权或重启 Shizuku 都不会给本应用发通知。进页面时重读一次是最省事且不会漏的做法
 * （点授权走的是回调，不依赖这里）。
 *
 * ### 未安装时点它是「去下载」
 * 未装 Shizuku 的点击没有可请求的权限对象，跳下载页比弹一句 Toast 有用。
 */
@Composable
private fun ShizukuGrantItem(enabled: Boolean, index: Int, total: Int) {
    val s = cpStrings()
    val permRev by permissionRevision.collectAsState()
    var state by remember { mutableStateOf(shizukuState()) }
    LaunchedEffect(permRev) { state = shizukuState() }
    SettingsClickItem(
        title = s.lyricPush.islandShizuku,
        subtitle = when (state) {
            ShizukuState.NOT_INSTALLED -> s.lyricPush.islandShizukuNotInstalled
            ShizukuState.UNAUTHORIZED -> s.lyricPush.islandShizukuUnauthorized
            ShizukuState.READY -> s.lyricPush.islandShizukuReady
        },
        icon = Icons.Filled.Lock,
        index = index,
        total = total,
        enabled = enabled,
        onClick = {
            if (state == ShizukuState.NOT_INSTALLED) {
                openUrl("https://shizuku.rikka.app/download/")
            } else {
                requestShizukuPermission { state = it }
            }
        },
    )
}

/**
 * 岛内两列的字数滑杆。
 *
 * ### 为什么需要本地状态
 * [SettingsSliderItem] 只给 `onValueChange`（拖动中，连续触发）与
 * `onValueChangeFinished`（松手）两个口，**没有独立的值槽**。若在 `onValueChange` 里
 * 直接落盘，拖一次会写几十次 `SettingsStorage` 并触发几十次 `applyConfig` ——
 * 每次 `applyConfig` 都会重发歌词。所以拖动期间只更新本地状态，松手才提交。
 *
 * `remember(value)` 的 key 用**已提交的值**：外部（换歌 / 恢复配置）改了值之后，
 * 本地状态会跟着重置，不会出现「滑杆停在旧位置、实际值是新的」。
 */
@Composable
private fun IslandCharSlider(
    title: String,
    value: Int,
    range: IntRange,
    enabled: Boolean,
    index: Int,
    total: Int,
    onChange: (Int) -> Unit,
) {
    val s = cpStrings()
    var local by remember(value) { mutableStateOf(value.toFloat()) }
    SettingsSliderItem(
        title = title,
        value = local,
        onValueChange = { local = it },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChangeFinished = { onChange(local.roundToInt()) },
        // steps = 中间刻度数；两端各由 valueRange 提供，所以要减 1。
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        subtitle = s.lyricPush.sectionSuperIsland,
        valueLabel = s.lyricPush.islandCharsValue(local.roundToInt()),
        index = index,
        total = total,
        enabled = enabled,
    )
}

/** 与 [XiaomiSuperIslandConfig.DISMISS_DELAYS_MS] 同序（升序），供下标映射。 */
private val DISMISS_ORDER: List<Int> = XiaomiSuperIslandConfig.DISMISS_DELAYS_MS.sorted()

/** 与 [XiaomiSuperIslandConfig.XMSF_BLOCK_PRESETS_MS] 同序，供下标映射。 */
private val XMSF_BLOCK_PRESETS: List<Int> = XiaomiSuperIslandConfig.XMSF_BLOCK_PRESETS_MS

// ============ 4. 实时活动 ============

@Composable
private fun liveUpdateSection(s: CpStrings, config: LyricPushConfig) {
    val enabled = config.liveUpdateEnabled
    SettingsDynamicSection(s.lyricPush.sectionLiveUpdate) {
        item { index, total ->
            SettingsSwitchItem(
                title = s.lyricPush.liveUpdate,
                subtitle = s.lyricPush.liveUpdateNote,
                checked = enabled,
                onCheckedChange = { toggleWithNotificationPermission(it, AppModel::setLiveUpdateEnabled) },
                icon = Icons.Filled.NotificationsActive,
                index = index,
                total = total,
            )
        }
        if (enabled) {
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.liveUpdateContent,
                    options = listOf(
                        s.lyricPush.contentOriginal,
                        s.lyricPush.contentTranslation,
                        s.lyricPush.contentPronunciation,
                    ),
                    selectedIndex = config.liveUpdateContent.ordinal,
                    onSelect = { AppModel.setLiveUpdateContent(LyricContentMode.entries[it]) },
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.liveUpdateDisplay,
                    options = listOf(s.lyricPush.liveUpdateDisplayWord, s.lyricPush.liveUpdateDisplayFull),
                    selectedIndex = if (config.liveUpdateDisplay == LiveUpdateDisplayMode.FULL_LINE) 1 else 0,
                    onSelect = {
                        AppModel.setLiveUpdateDisplay(
                            if (it == 1) LiveUpdateDisplayMode.FULL_LINE else LiveUpdateDisplayMode.WORD_WINDOW,
                        )
                    },
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSegmentedItem(
                    title = s.lyricPush.liveUpdateSecondary,
                    options = listOf(
                        s.lyricPush.liveUpdateSecondarySong,
                        s.lyricPush.secondaryTranslation,
                        s.lyricPush.secondaryPronunciation,
                    ),
                    selectedIndex = when (config.liveUpdateSecondary) {
                        LiveUpdateSecondaryMode.SONG -> 0
                        LiveUpdateSecondaryMode.TRANSLATION -> 1
                        LiveUpdateSecondaryMode.PRONUNCIATION -> 2
                    },
                    onSelect = {
                        AppModel.setLiveUpdateSecondary(
                            when (it) {
                                1 -> LiveUpdateSecondaryMode.TRANSLATION
                                2 -> LiveUpdateSecondaryMode.PRONUNCIATION
                                else -> LiveUpdateSecondaryMode.SONG
                            },
                        )
                    },
                    index = index,
                    total = total,
                )
            }
        }
    }
}
