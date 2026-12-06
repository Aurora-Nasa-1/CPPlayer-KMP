package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.openUrl
import cp.player.app.platform.shareText
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsConfirmItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsFieldGroup
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsNoteGroup
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.SettingsTextInputItem
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.OutputMode
import cp.player.core.control.PushResult
import cp.player.core.control.resolveAdvertisedHost
import cp.player.app.ui.component.CpText

/**
 * 外部访问与本地服务设置页面：本地 HTTP 流媒体服务、访问令牌与外部推送集成。
 */
class ExternalAccessSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val config by AppModel.localServerConfigFlow.collectAsState()
        val status by AppModel.localServerStatus.collectAsState()
        val lastPush by AppModel.lastPushResult.collectAsState()
        var probing by remember { mutableStateOf(false) }
        var probeResult by remember { mutableStateOf<PushResult?>(null) }
        var stageThemeIndex by remember { mutableIntStateOf(0) }
        var showStageQr by remember { mutableStateOf(false) }
        var showWebQr by remember { mutableStateOf(false) }

        val body: @Composable (Modifier) -> Unit = { pageModifier ->
            SettingsPage(pageModifier) {
                val heroSubtitle = when {
                    !config.enabled -> s.externalAccess.statusDisabled
                    status.error != null -> s.externalAccess.statusStartFailed(status.error.orEmpty())
                    status.running -> s.externalAccess.statusRunning(status.streamUrl)
                    else -> s.externalAccess.statusStarting
                }
                SettingsHeroCard(
                    title = s.externalAccess.screenTitle,
                    subtitle = heroSubtitle,
                    icon = Icons.Filled.SettingsEthernet,
                    badgeText = if (config.enabled && status.running) {
                        if (config.boundToLoopback) s.externalAccess.scopeLocalhost else s.externalAccess.scopeLan
                    } else {
                        null
                    },
                )

                // ---- 1. 对外服务（总开关关闭时折叠输出模式与绑定范围） ----
                SettingsDynamicSection(s.externalAccess.sectionService) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.externalAccess.enabled,
                            subtitle = s.externalAccess.enabledNote,
                            checked = config.enabled,
                            onCheckedChange = AppModel::setLocalServerEnabled,
                            icon = Icons.Filled.Dns,
                            index = index,
                            total = total,
                        )
                    }
                    if (config.enabled) {
                        item { index, total ->
                            SettingsSegmentedItem(
                                title = s.externalAccess.audioOutput,
                                subtitle = s.externalAccess.outputNote(config.silentLocalOutput),
                                options = listOf(
                                    s.externalAccess.outputLocal,
                                    s.externalAccess.outputRemoteOnly,
                                ),
                                selectedIndex = if (config.outputMode == OutputMode.SERVER_ONLY) 1 else 0,
                                onSelect = { selected ->
                                    AppModel.setOutputMode(
                                        if (selected == 1) OutputMode.SERVER_ONLY else OutputMode.SPEAKER,
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSegmentedItem(
                                title = s.externalAccess.bindScope,
                                subtitle = s.externalAccess.bindScopeNote,
                                options = listOf(s.externalAccess.scopeLocalhost, s.externalAccess.scopeLan),
                                selectedIndex = if (config.bindAddress == LocalServerConfig.BIND_ALL) 1 else 0,
                                onSelect = { selected ->
                                    AppModel.setLocalServerBind(
                                        if (selected == 1) LocalServerConfig.BIND_ALL else LocalServerConfig.BIND_LOOPBACK,
                                    )
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                }

                if (!config.enabled) {
                    SettingsNote(
                        text = s.externalAccess.serviceDisabledNote,
                        emphasis = SettingsNoteEmphasis.INFO,
                    )
                    return@SettingsPage
                }

                status.error?.let { err ->
                    SettingsNote(
                        text = s.externalAccess.statusStartFailed(err),
                        emphasis = SettingsNoteEmphasis.ERROR,
                    )
                }
                // 只在这一条真正的坏状态下告警：绑定局域网且没有令牌 = 两个面都会拒绝所有请求
                // （见 isTokenSatisfied 的第三条分支）。有令牌时暴露局域网是用户的显式选择，不必再喊。
                if (!config.boundToLoopback && config.accessToken.isBlank()) {
                    SettingsNote(
                        text = s.externalAccess.warningLanNoToken,
                        emphasis = SettingsNoteEmphasis.ERROR,
                    )
                }

                // ---- 2. 端口 ----
                SettingsSection(s.externalAccess.sectionPort) {
                    SettingsTextInputItem(
                        title = s.externalAccess.port,
                        subtitle = s.externalAccess.portNote,
                        value = config.streamPort.toString(),
                        placeholder = LocalServerConfig.DEFAULT_STREAM_PORT.toString(),
                        keyboardType = KeyboardType.Number,
                        validate = { text -> validateStreamPort(text, s) },
                        onCommit = { text ->
                            text.trim().toIntOrNull()?.let(AppModel::setLocalServerStreamPort)
                        },
                        index = 0,
                        total = 1,
                    )
                }
                SettingsNote(s.externalAccess.portRestartNote)

                // ---- 3. 访问令牌 ----
                SettingsSection(s.externalAccess.sectionToken) {
                    SettingsConfirmItem(
                        title = s.externalAccess.regenerateToken,
                        subtitle = s.externalAccess.regenerateTokenNote,
                        confirmTitle = s.externalAccess.regenerateConfirmTitle,
                        confirmMessage = s.externalAccess.regenerateConfirmMessage,
                        confirmLabel = s.externalAccess.regenerateLabel,
                        icon = Icons.Filled.Lock,
                        index = 0,
                        total = 1,
                        onConfirm = {
                            AppModel.regenerateLocalServerToken()
                            UiEvents.notify(s.externalAccess.tokenRegenerated)
                        },
                    )
                }
                TokenPanel(s, config.accessToken)
                SettingsNote(s.externalAccess.tokenStorageNote)

                // ---- 4. 允许第三方访问 ----
                SettingsSection(s.externalAccess.sectionThirdParty) {
                    SettingsSwitchItem(
                        title = s.externalAccess.allowStream,
                        subtitle = s.externalAccess.allowStreamNote,
                        checked = config.exposeStream,
                        onCheckedChange = AppModel::setExposeStream,
                        icon = Icons.Filled.SettingsEthernet,
                        index = 0,
                        total = 2,
                    )
                    SettingsSwitchItem(
                        title = s.externalAccess.allowApi,
                        subtitle = s.externalAccess.allowApiNote,
                        checked = config.exposeDataApi,
                        onCheckedChange = AppModel::setExposeDataApi,
                        icon = Icons.Filled.Api,
                        index = 1,
                        total = 2,
                    )
                }
                SettingsNote(s.externalAccess.apiSwitchNote)

                // 未开启「读取音源数据」时折叠舞台画框与网页遥控面板，仅保留简明提示
                if (config.exposeDataApi) {
                    // ---- 4.5 无线艺术画框 & OBS 舞台 ----
                    StageOverlaySection(
                        s = s,
                        config = config,
                        selectedThemeIndex = stageThemeIndex,
                        onSelectThemeIndex = { stageThemeIndex = it },
                        showQr = showStageQr,
                        onToggleQr = { showStageQr = !showStageQr },
                    )

                    // ---- 4.6 手机遥控 / 网页播放 ----
                    WebClientSection(
                        s = s,
                        config = config,
                        showQr = showWebQr,
                        onToggleQr = { showWebQr = !showWebQr },
                    )
                } else {
                    SettingsNote(
                        text = s.externalAccess.stageNeedApiNote,
                        emphasis = SettingsNoteEmphasis.INFO,
                    )
                }

                // ---- 5. 推送到接收端 ----
                SettingsDynamicSection(s.externalAccess.sectionPush) {
                    item { index, total ->
                        SettingsTextInputItem(
                            title = s.externalAccess.receiverAddress,
                            subtitle = s.externalAccess.receiverAddressNote,
                            value = config.receiverBaseUrl,
                            placeholder = LocalServerConfig.DEFAULT_RECEIVER_BASE_URL,
                            keyboardType = KeyboardType.Uri,
                            validate = { text -> validateReceiverUrl(text, s) },
                            onCommit = { text -> AppModel.setReceiverBaseUrl(text.trim()) },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.externalAccess.autoPush,
                            subtitle = s.externalAccess.autoPushNote,
                            checked = config.pushEnabled,
                            onCheckedChange = AppModel::setPushEnabled,
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.externalAccess.testConnection,
                            subtitle = when {
                                probing -> s.externalAccess.testProbing()
                                probeResult != null -> describePush(s, probeResult)
                                else -> s.externalAccess.testIdle("/api/health")
                            },
                            icon = Icons.Filled.Wifi,
                            index = index,
                            total = total,
                            enabled = !probing,
                            onClick = {
                                probing = true
                                AppModel.probeReceiver { result ->
                                    probeResult = result
                                    probing = false
                                }
                            },
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.externalAccess.pushCurrentTrack,
                            subtitle = s.externalAccess.pushCurrentTrackNote,
                            icon = Icons.AutoMirrored.Filled.Send,
                            index = index,
                            total = total,
                            onClick = { AppModel.pushCurrentTrack { } },
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.externalAccess.pushCurrentQueue,
                            subtitle = s.externalAccess.pushCurrentQueueNote,
                            icon = Icons.AutoMirrored.Filled.Send,
                            index = index,
                            total = total,
                            onClick = { AppModel.pushQueueToReceiver { } },
                        )
                    }
                }
                SettingsNoteGroup(
                    notes = listOf(
                        describePush(s, lastPush),
                        s.externalAccess.configFileNote,
                    ),
                )

                // ---- 6. 接口地址 ----
                SettingsSection(s.externalAccess.sectionEndpoint) {
                    SettingsFieldGroup {
                        SelectionContainer {
                            CpText(
                                text = config.baseUrl(resolveAdvertisedHost(config.bindAddress)),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        CpText(
                            text = s.externalAccess.endpointNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        CpRouteScaffold(
            title = s.externalAccess.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier -> body(pageModifier) }
    }
}

/**
 * 端口校验。
 *
 * 与旧版的关键差别：旧版在 `onValueChange` 里就 `toIntOrNull()?.let(setLocalServerStreamPort)`，
 * 输入 `8080` 会依次提交 `8 / 80 / 808 / 8080` —— 每次都是全量文件回写 + 服务器重绑。
 * 现在校验只作用于草稿，「应用」按钮在通过后才可用。
 *
 * 收 [CpStrings] 而不是无参：这是**顶层函数**（不是 composable），拿不到组合里的语言。
 * 三条错误说明都是文案，调用方（组合内）把 `s` 传进来。
 */
private fun validateStreamPort(text: String, s: CpStrings): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return s.externalAccess.portEmpty()
    val value = trimmed.toIntOrNull() ?: return s.externalAccess.portNotNumber()
    if (value !in LocalServerConfig.PORT_RANGE) {
        return s.externalAccess.portOutOfRange(
            LocalServerConfig.PORT_RANGE.first,
            LocalServerConfig.PORT_RANGE.last,
        )
    }
    return null
}

/**
 * 接收端地址校验。
 *
 * 只做「是不是一个能连的 http(s) 地址」这一档检查 —— 比不校验强得多（旧版完全不校验，
 * 打错的地址会一路静默到推送时才失败），又不至于把用户挡在门外。
 *
 * 收 [CpStrings]：顶层函数（非 composable）拿不到组合里的语言，三条错误说明都是文案。
 */
private fun validateReceiverUrl(text: String, s: CpStrings): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return s.externalAccess.addressEmpty()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
        return s.externalAccess.addressScheme()
    }
    val rest = trimmed.substringAfter("://")
    if (rest.isBlank() || rest.startsWith("/") || rest.startsWith(":")) {
        return s.externalAccess.addressNoHost(LocalServerConfig.DEFAULT_RECEIVER_BASE_URL)
    }
    return null
}

/**
 * 令牌展示。
 *
 * 旧版把令牌塞在一行 `SettingsNote` 里，**没有** `SelectionContainer` —— 同一页里
 * 拉流地址是可选的，令牌却选不中，用户没法复制，只能手抄 32 位十六进制。
 */
@Composable
private fun TokenPanel(s: CpStrings, token: String) {
    SettingsFieldGroup {
        CpText(
            text = s.externalAccess.currentToken,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        if (token.isBlank()) {
            CpText(
                text = s.externalAccess.tokenAutoGenerated,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SelectionContainer {
                CpText(
                    text = token,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * 推送结果文案。
 *
 * ⚠️ [PushResult.Failed.message] 是**接收端返回的原始串**（跨设备、可能还是对方语言），
 * 原样透出 —— 它是诊断信息，不参与本地化。
 */
private fun describePush(s: CpStrings, result: PushResult?): String = when (result) {
    null -> s.externalAccess.pushNever
    is PushResult.Ok -> s.externalAccess.pushOk
    is PushResult.Failed -> s.externalAccess.pushFailed(result.message)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageOverlaySection(
    s: CpStrings,
    config: LocalServerConfig,
    selectedThemeIndex: Int,
    onSelectThemeIndex: (Int) -> Unit,
    showQr: Boolean,
    onToggleQr: () -> Unit,
) {
    val themes = listOf("ambient", "vinyl", "obs")
    val themeSlug = themes.getOrElse(selectedThemeIndex) { "ambient" }
    val host = resolveAdvertisedHost(config.bindAddress)
    val stageUrl = buildStageUrl(
        baseUrl = config.baseUrl(host),
        theme = themeSlug,
        token = config.accessToken,
    )
    val stageReady = config.enabled && config.exposeDataApi

    SettingsSection(s.externalAccess.sectionStage) {
        SettingsSegmentedItem(
            title = s.externalAccess.stageTheme,
            subtitle = s.externalAccess.stageThemeNote,
            options = listOf(
                s.externalAccess.stageThemeAmbient,
                s.externalAccess.stageThemeVinyl,
                s.externalAccess.stageThemeObs,
            ),
            selectedIndex = selectedThemeIndex,
            onSelect = onSelectThemeIndex,
            index = 0,
            total = 1,
        )
    }

    SettingsFieldGroup {
        SelectionContainer {
            CpText(
                text = stageUrl,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = { openUrl(stageUrl) },
                enabled = stageReady,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpText(s.externalAccess.stageOpenBrowser, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    shareText(stageUrl)
                    UiEvents.notify(s.externalAccess.stageUrlCopied)
                },
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpText(s.externalAccess.stageCopyUrl, maxLines = 1)
            }
            OutlinedButton(onClick = onToggleQr) {
                Icon(
                    imageVector = Icons.Filled.QrCode2,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpText(
                    text = if (showQr) s.externalAccess.stageHideQr else s.externalAccess.stageShowQr,
                    maxLines = 1,
                )
            }
        }

        AnimatedVisibility(visible = showQr) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = Color.White,
                ) {
                    QrCodeImage(
                        url = stageUrl,
                        modifier = Modifier.padding(10.dp).size(172.dp),
                    )
                }
                CpText(
                    text = s.externalAccess.stageQrHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }

    if (!stageReady) {
        SettingsNote(
            text = s.externalAccess.stageNeedApiNote,
            emphasis = SettingsNoteEmphasis.WARNING,
        )
    }
}

/**
 * 网页客户端（遥控器 / 本机播放终端）的配对入口。
 *
 * 链接形如 `http://192.168.1.7:8080/web/#token=<32hex>`：
 * - 路径 `/web/` 由原生服务托管，页面与 `/api/v1`、`/stream` **同源**，没有 CORS 与混合内容问题；
 * - 令牌放在 **fragment**（`#` 之后）——片段不随请求发出，也不会进访问日志 / 反向代理日志。
 *   放 query 的话令牌会以明文落到每一层日志里，这是刻意不提供的选项。
 *
 * 扫描 = 发现：浏览器拿不到局域网广播，所以「配对」只能是「把地址与令牌一次性递给它」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebClientSection(
    s: CpStrings,
    config: LocalServerConfig,
    showQr: Boolean,
    onToggleQr: () -> Unit,
) {
    val host = resolveAdvertisedHost(config.bindAddress)
    val url = buildWebClientUrl(config.baseUrl(host), config.accessToken)
    // 页面本体是静态文件（无需令牌），但没有数据面就读不到任何东西；
    // 没有远程播控则只能看、不能切歌 —— 两个前提分开说，用户才知道该拧哪个开关。
    val ready = config.enabled && config.exposeDataApi

    SettingsSection(s.externalAccess.sectionWeb) {
        SettingsFieldGroup {
            SelectionContainer {
                CpText(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                )
            }
            CpText(
                text = s.externalAccess.webNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { openUrl(url) }, enabled = ready) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    CpText(s.externalAccess.webOpenBrowser, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        shareText(url)
                        UiEvents.notify(s.externalAccess.webUrlCopied)
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    CpText(s.externalAccess.webCopyUrl, maxLines = 1)
                }
                OutlinedButton(onClick = onToggleQr) {
                    Icon(
                        imageVector = Icons.Filled.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    CpText(
                        text = if (showQr) s.externalAccess.webHideQr else s.externalAccess.webShowQr,
                        maxLines = 1,
                    )
                }
            }

            AnimatedVisibility(visible = showQr) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Color.White,
                    ) {
                        QrCodeImage(
                            url = url,
                            modifier = Modifier.padding(10.dp).size(172.dp),
                        )
                    }
                    CpText(
                        text = s.externalAccess.webQrHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
        }
    }

    if (!ready) {
        SettingsNote(
            text = s.externalAccess.webNeedApiNote,
            emphasis = SettingsNoteEmphasis.WARNING,
        )
    }
}

/**
 * 网页客户端地址。
 *
 * 令牌为空时不带 `#`：有些浏览器会把「空片段」当成用户已定位到某锚点，刷新时行为不一致。
 */
private fun buildWebClientUrl(baseUrl: String, token: String): String {
    val root = baseUrl.trimEnd('/') + "/web/"
    return if (token.isBlank()) root else "$root#token=${encodeUriComponentSimple(token)}"
}

private fun buildStageUrl(baseUrl: String, theme: String, token: String): String = buildString {
    append(baseUrl.trimEnd('/'))
    append("/stage?theme=")
    append(theme)
    if (token.isNotBlank()) {
        append("&token=")
        append(encodeUriComponentSimple(token))
    }
}

private fun encodeUriComponentSimple(value: String): String = buildString(value.length) {
    val bytes = value.encodeToByteArray()
    val hex = "0123456789ABCDEF"
    for (b in bytes) {
        val c = b.toInt() and 0xFF
        val isUnreserved = c in 'a'.code..'z'.code ||
            c in 'A'.code..'Z'.code ||
            c in '0'.code..'9'.code ||
            c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
        if (isUnreserved) {
            append(c.toChar())
        } else {
            append('%')
            append(hex[(c shr 4) and 0xF])
            append(hex[c and 0xF])
        }
    }
}
