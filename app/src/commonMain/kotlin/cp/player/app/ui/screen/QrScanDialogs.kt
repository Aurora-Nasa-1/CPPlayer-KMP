package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.presentation.account.PendingQrAuthorization
import cp.player.app.presentation.account.QrScanCoordinator
import cp.player.app.presentation.account.WebWaitState
import cp.player.app.ui.component.CpIconSize
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.cpNestedSurface

/** 受控「进入网页等待」状态卡片（账号页内嵌展示）。 */
@Composable
internal fun AuthorizedWebWaitCard(
    state: WebWaitState,
    onReopen: () -> Unit,
    onComplete: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(CpSpacing.formRowHorizontal),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Filled.Language,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(CpIconSize.inline),
                )
                CpText(
                    text = state.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (state.host.isNotBlank()) {
                CpText(
                    text = "目标域: ${state.host}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                )
            }
            CpText(
                text = state.statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = onComplete) {
                    CpText("我已完成")
                }
                OutlinedButton(onClick = onReopen) {
                    CpText(if (state.fallbackBrowserOnly) "打开浏览器" else "重新打开")
                }
                TextButton(onClick = onCancel) {
                    CpText("取消")
                }
            }
        }
    }
}

/** 扫码动作选择弹窗（相机扫码 / 选择图片 / 粘贴二维码链接或文本）。 */
@Composable
internal fun QrScanActionDialog(
    canCameraScan: Boolean,
    onCameraScan: () -> Unit,
    onPickImage: () -> Unit,
    onSubmitText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pasted by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText("扫一扫授权") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canCameraScan) {
                    Button(onClick = onCameraScan, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(CpIconSize.inline))
                        Spacer(Modifier.width(8.dp))
                        CpText("使用相机扫码")
                    }
                }
                OutlinedButton(onClick = onPickImage, modifier = Modifier.fillMaxWidth()) {
                    CpText(if (canCameraScan) "从相册选择二维码图片" else "选择本地二维码图片")
                }
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    label = { CpText("或粘贴二维码链接 / 文本") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmitText(pasted) },
                enabled = pasted.isNotBlank(),
            ) {
                CpText("解析")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                CpText("取消")
            }
        },
    )
}

/** 扫码结果二次确认弹窗（严格隔离未知内容，仅白名单受信任域名才允许携带登录态）。 */
@Composable
internal fun PendingQrAuthDialog(
    pending: PendingQrAuthorization,
    currentAccountName: String,
    onConfirm: () -> Unit,
    onCopyRaw: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(pending.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pending.isUnknown) {
                    CpText("该二维码不在受信任授权白名单中，不会自动跳转或携带登录态。")
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = cpNestedSurface(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        CpText(
                            text = pending.rawPayload,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                } else {
                    CpText("目标域名：${pending.targetHost}")
                    if (currentAccountName.isNotBlank()) {
                        CpText("当前账号：$currentAccountName")
                    }
                    CpText(
                        text = if (pending.injectCookie) {
                            "点击确认后将在受控网页中临时携带当前账号登录态，由你在官方页面完成确认；关闭后立即清理。"
                        } else {
                            "点击确认后将打开官方确认页等待完成（当前未注入登录 Cookie，可在页面中手动核验）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (pending.isUnknown) {
                TextButton(onClick = onCopyRaw) { CpText("复制内容") }
            } else {
                Button(onClick = onConfirm) { CpText("进入网页确认") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(if (pending.isUnknown) "关闭" else "取消") }
        },
    )
}

/**
 * 壳层扫码弹窗宿主（供手机侧栏等非账号页入口复用）。
 *
 * 挂载在 `MobileSideSheet` 的 `Popup` 之外，抽屉关闭动画结束并移出组合后，
 * 扫码选项弹窗、二次确认弹窗与浏览器兜底弹窗仍能正常保持交互。
 */
@Composable
internal fun QrScanOverlays(
    coordinator: QrScanCoordinator,
    currentAccountName: String,
    onMessage: (String) -> Unit,
) {
    val showScanSheet by coordinator.showScanSheet.collectAsState()
    val pendingQrAuth by coordinator.pendingQrAuth.collectAsState()
    val webWaitState by coordinator.webWaitState.collectAsState()
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    if (showScanSheet) {
        QrScanActionDialog(
            canCameraScan = coordinator.canCameraScan,
            onCameraScan = { coordinator.startCameraQrScan() },
            onPickImage = { coordinator.pickQrImageAndScan() },
            onSubmitText = { coordinator.submitPastedQrPayload(it) },
            onDismiss = { coordinator.closeScanSheet() },
        )
    }

    pendingQrAuth?.let { pending ->
        PendingQrAuthDialog(
            pending = pending,
            currentAccountName = currentAccountName,
            onConfirm = { coordinator.confirmPendingQrAuth() },
            onCopyRaw = {
                clipboardManager.setText(AnnotatedString(pending.rawPayload))
                onMessage("已复制二维码内容")
            },
            onDismiss = { coordinator.dismissPendingQrAuth() },
        )
    }

    // 仅在受控 WebView 不可用需要回退浏览器时弹窗，避免在启动 Activity 期间遮挡过渡。
    webWaitState?.takeIf { it.fallbackBrowserOnly }?.let { wait ->
        AlertDialog(
            onDismissRequest = { coordinator.cancelWebWait() },
            title = { CpText(wait.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (wait.host.isNotBlank()) {
                        CpText(
                            text = "目标域: ${wait.host}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    CpText(
                        text = wait.statusText,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { coordinator.reopenWebWaitInBrowser() }) {
                    CpText("打开浏览器")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { coordinator.completeWebWaitManually() }) {
                        CpText("我已完成")
                    }
                    TextButton(onClick = { coordinator.cancelWebWait() }) {
                        CpText("取消")
                    }
                }
            },
        )
    }
}
