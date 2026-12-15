package cp.player.app.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsFieldGroup
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.CpText

/**
 * 「渲染后端」设置页（仅桌面端）。
 *
 * 提供 Windows 渲染后端与 VSync 选择。Windows 未选择时默认 Direct3D 12，VSync 关闭；
 * 其它平台后端交给 Skiko AUTO、VSync 属性不干预。OpenGL 保留为诊断/手动选择项。
 * Skiko 0.150.2 的 VSync=false 仅设置 Present interval 0，不暴露 tearing 标志，不能保证
 * 或声称启用了 windowed VRR。
 *
 * 具体机制、取值来源与优先级见 [DesktopRenderTuning]。
 *
 * 版式走 [SettingsSection] / [SettingsClickItem]，与其他设置页一致
 * （原先的 `SettingsCard` 已被旧版分组体系取代）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
actual fun PlatformRenderTuningContent() {
    val navigator = LocalAppNavigator.current

    // 本地态只用于即时反馈；真正的持久化交给 DesktopRenderTuning。
    var backend by remember { mutableStateOf(DesktopRenderTuning.storedBackend()) }
    var vsync by remember { mutableStateOf(DesktopRenderTuning.storedVsyncOverride()) }
    var msaaMode by remember { mutableStateOf(DesktopRenderTuning.storedMsaaMode()) }

    // VRR 逐程序覆盖：默认「固定刷新率」，见 WindowsNvapiVrr。
    var vrrMode by remember { mutableStateOf(WindowsNvapiVrr.storedMode()) }
    var vrrStatus by remember { mutableStateOf(WindowsNvapiVrr.lastStatus()) }

    // 低延迟管线（NVIDIA Reflex / AMD Radeon Anti-Lag 2），见 WindowsLowLatency。
    var lowLatencyMode by remember { mutableStateOf(WindowsLowLatency.effectiveMode()) }
    var lowLatencyStatus by remember { mutableStateOf(WindowsLowLatency.statusSummary()) }
    var lowLatencyPcLatency by remember { mutableStateOf(WindowsLowLatency.pcLatencySummary()) }
    var lowLatencyTelemetry by remember { mutableStateOf(WindowsLowLatency.telemetrySummary()) }
    var telemetryWarmupPulse by remember { mutableLongStateOf(0L) }

    // 进入本设置页后若驱动延迟报告尚未填满（NVIDIA GetLatency 需约 90 帧），先连续轻量驱动满 96 帧，
    // 随后恢复事件驱动（零静止空转），并持续每 500ms 刷新显示。
    LaunchedEffect(lowLatencyMode) {
        if (lowLatencyMode != WindowsLowLatency.Mode.OFF &&
            WindowsLowLatency.activeVendor() == WindowsLowLatency.VendorBackend.NVIDIA_REFLEX
        ) {
            var guard = 0
            while (WindowsLowLatency.renderedFrameCount() < 96L && guard < 120) {
                withFrameNanos { telemetryWarmupPulse = it }
                guard++
            }
        }
    }

    LaunchedEffect(vrrMode, lowLatencyMode) {
        while (true) {
            vrrStatus = WindowsNvapiVrr.lastStatus()
            lowLatencyStatus = WindowsLowLatency.statusSummary()
            lowLatencyPcLatency = WindowsLowLatency.pcLatencySummary()
            lowLatencyTelemetry = WindowsLowLatency.telemetrySummary()
            delay(500)
        }
    }

    // 上次启动被安全模式自动回退掉的后端；null 表示没发生过。
    var reverted by remember { mutableStateOf(DesktopRenderTuning.lastRevertedBackend()) }

    // 以 backend 为 key：点击选项会同时改本地态与持久化值，需要重算。
    val restartPending = remember(backend) { DesktopRenderTuning.isRestartPending() }

    val body: @Composable (Modifier) -> Unit = { pageModifier ->
        SettingsPage(pageModifier) {
            // 只有真的发生过回退才出现。放在最上面，是因为用户多半正是为了「上次选了之后起不来」才进来的。
            reverted?.let { failed ->
                SettingsNote(
                    text = "上次以「${failed.label}」启动时未能正常出帧（崩溃、窗口不出现或渲染卡死），" +
                        "已自动改回「自动」，以免你进不来这一页。",
                    color = MaterialTheme.colorScheme.error,
                )
                SettingsNote(
                    text = "该后端在本机可能不受支持，建议先更新显卡驱动再试。" +
                        "外部启动参数（-Dskiko.renderApi=…）不受此机制影响。",
                )
            }

            SettingsNote(
                "当前桌面宿主（Nucleus Tao）在 Windows 上固定经由 ANGLE（OpenGL ES over D3D11）呈现；" +
                    "Skiko GPU 缓存上限（${DesktopRenderTuning.gpuCacheLimitBytes() / (1024L * 1024L)} MB）与逐程序 NVAPI 固定刷新率会直接生效，" +
                    "其余 Skiko 后端 / VSync / MSAA 属性仅在兼容 AWT 宿主路径下读取。",
            )
            if (restartPending) {
                SettingsNote("已保存，重启应用后生效。", color = MaterialTheme.colorScheme.primary)
            }

            SettingsSection("渲染后端") {
                val options = DesktopRenderTuning.Backend.entries
                options.forEachIndexed { index, option ->
                    SettingsClickItem(
                        title = option.label,
                        subtitle = option.note,
                        index = index,
                        total = options.size,
                        onClick = {
                            backend = option
                            DesktopRenderTuning.storeBackend(option)
                            // 用户已重新做出选择，旧的回退警告就此作废。
                            DesktopRenderTuning.clearRevertNote()
                            reverted = null
                        },
                        trailingContent = {
                            RadioButton(selected = backend == option, onClick = null)
                        },
                    )
                }
            }

            SettingsNote("Windows 未选择时默认 Direct3D 12；OpenGL 是诊断/手动选择项。其它平台交给 Skiko AUTO。")
            SettingsSection("垂直同步") {
                listOf(
                    Triple("不覆盖", null as Boolean?, if (DesktopRenderTuning.isWindows) "平台默认：关闭 VSync" else "平台默认：交给 Skiko 决定"),
                    Triple("强制开启", true, "skiko.vsync.enabled=true"),
                    Triple("强制关闭", false, "skiko.vsync.enabled=false"),
                ).forEachIndexed { index, (label, value, note) ->
                    SettingsClickItem(
                        title = label,
                        subtitle = note,
                        index = index,
                        total = 3,
                        onClick = {
                            vsync = value
                            DesktopRenderTuning.storeVsyncOverride(value)
                        },
                        trailingContent = {
                            RadioButton(selected = vsync == value, onClick = null)
                        },
                    )
                }
            }

            SettingsSection("抗锯齿（MSAA）") {
                DesktopRenderTuning.MsaaMode.entries.forEachIndexed { index, option ->
                    SettingsClickItem(
                        title = option.label,
                        subtitle = option.note,
                        index = index,
                        total = DesktopRenderTuning.MsaaMode.entries.size,
                        onClick = {
                            msaaMode = option
                            DesktopRenderTuning.storeMsaaMode(option)
                        },
                        trailingContent = {
                            RadioButton(selected = msaaMode == option, onClick = null)
                        },
                    )
                }
            }

            SettingsSection("VRR / G-SYNC（逐程序）") {
                WindowsNvapiVrr.Mode.entries.forEachIndexed { index, mode ->
                    SettingsClickItem(
                        title = mode.label,
                        subtitle = when (mode) {
                            WindowsNvapiVrr.Mode.FIXED_REFRESH ->
                                "写 NVIDIA 驱动配置：本程序「监视器技术 = 固定刷新率」，下次启动生效"
                            WindowsNvapiVrr.Mode.OFF ->
                                "完全不动驱动配置，保留 NVIDIA 控制面板里现有的选择"
                        },
                        index = index,
                        total = WindowsNvapiVrr.Mode.entries.size,
                        onClick = {
                            vrrMode = mode
                            WindowsNvapiVrr.storeMode(mode)
                            if (mode == WindowsNvapiVrr.Mode.FIXED_REFRESH) {
                                // 用户刚点「要关」，立刻写一次，省得还要再重启一遍才知道成没成。
                                WindowsNvapiVrr.applyInBackground()
                            }
                        },
                        trailingContent = {
                            RadioButton(selected = vrrMode == mode, onClick = null)
                        },
                    )
                }
            }

            SettingsSection("低延迟（NVIDIA Reflex / AMD Anti-Lag 2）") {
                WindowsLowLatency.Mode.entries.forEachIndexed { index, mode ->
                    SettingsClickItem(
                        title = mode.label,
                        subtitle = mode.note,
                        index = index,
                        total = WindowsLowLatency.Mode.entries.size,
                        onClick = {
                            lowLatencyMode = mode
                            WindowsLowLatency.storeMode(mode)
                        },
                        trailingContent = {
                            RadioButton(selected = lowLatencyMode == mode, onClick = null)
                        },
                    )
                }
            }

            SettingsSection("当前生效") {
                SettingsFieldGroup {
                    EffectiveLine("当前桌面宿主通道", DesktopRenderTuning.actualHostRenderPathSummary())
                    EffectiveLine("本次运行请求的后端", DesktopRenderTuning.requestedApiSummary())
                    EffectiveLine("Skiko 属性解析值", DesktopRenderTuning.resolvedSkikoApi())
                    EffectiveLine(
                        "垂直同步",
                        when (DesktopRenderTuning.effectiveVsyncOverride()) {
                            null -> if (DesktopRenderTuning.isWindows) "未覆盖（平台默认：关闭 VSync）" else "未覆盖（平台默认：Skiko 决定）"
                            else -> "skiko.vsync.enabled=${DesktopRenderTuning.effectiveVsyncOverride()}"
                        },
                    )
                    EffectiveLine("硬件 MSAA", DesktopRenderTuning.effectiveMsaaSummary())
                    EffectiveLine(
                        "Skia GPU 缓存上限",
                        "${DesktopRenderTuning.gpuCacheLimitBytes() / (1024L * 1024L)} MB（>5s 闲置自动清理）",
                    )
                    EffectiveLine("VRR（逐程序）", vrrStatus)
                    EffectiveLine("低延迟引擎", lowLatencyStatus)
                    EffectiveLine("PC 延迟", lowLatencyPcLatency)
                    EffectiveLine("低延迟遥测", lowLatencyTelemetry)
                    // 仅在设置页前 ~96 帧预热期内读一次脉冲以触发实际 Present 填满驱动延迟报告
                    Box(modifier = Modifier.size(0.dp).drawBehind { telemetryWarmupPulse })
                    CpText(
                        text = "低延迟引擎零外部 DLL 依赖：Windows 下直接经由 ANGLE 查询底层 ID3D11Device，" +
                            "命中 N 卡走 nvapi64.dll（NVIDIA Reflex Sleep + 6 阶段延迟标记），" +
                            "命中 A 卡走 amdxx64.dll（Radeon Anti-Lag 2 DX11 扩展）。切换后实时生效，无需重启。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CpText(
                        text = "「固定刷新率」是写进 NVIDIA 驱动配置的逐程序设置（管理 3D 设置 → 程序设置 → " +
                            "CPPlayer → 监视器技术），驱动只在进程启动时读它，所以改完要**下次启动**才生效；" +
                            "开发运行（JVM）不写，免得给 java.exe 建配置。拿不到 nvapi64.dll（非 N 卡）时自动跳过。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CpText(
                        text = "「实际采用」才是对照实验的依据：Skiko 在本机不支持所选后端时会静默回退，请求值不一定等于实际值。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CpText(
                        text = "安全模式：选了跑不起来的后端（启动即崩或窗口不出现）时，下次启动会自动改回「自动」，" +
                            "不会让你卡在进不去设置页的状态。若要手工干预，可用 " +
                            "-Dcp.player.renderApi=AUTO 启动，或删除下方文件里的 " +
                            "${DesktopRenderTuning.KEY_BACKEND} / ${DesktopRenderTuning.KEY_VSYNC} 两项。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CpText(
                        text = DesktopRenderTuning.storageHint(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    CpRouteScaffold(
        title = "渲染后端",
        onBack = { navigator.pop() },
    ) { pageModifier -> body(pageModifier) }
}

@Composable
private fun EffectiveLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CpText(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}
