package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberTextFilePicker
import cp.player.app.platform.rememberTextFileSaver
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.UiEvents
import cp.player.core.insights.AnnualPromptMode

/**
 * 听歌记录采集、无痕模式、备份导入与「年度总结触发时机」设置页。
 */
class InsightsSettingsScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val ins = s.insights
        val confirm = rememberConfirmState()

        val recordingEnabled by AppModel.listeningRecordingEnabledFlow.collectAsState()
        val incognito by AppModel.listeningIncognitoFlow.collectAsState()
        val minSeconds by AppModel.listeningMinRecordSecondsFlow.collectAsState()
        val promptMode by AppModel.annualPromptModeFlow.collectAsState()
        val records by AppModel.listeningRecordsFlow.collectAsState()
        val availableYears by AppModel.availableReportYearsFlow.collectAsState()
        val targetYear = AppModel.defaultAnnualReportYear()

        val minOptions = listOf(1, 5, 15, 30)
        val minIndex = minOptions.indexOf(minSeconds).let { if (it >= 0) it else 1 }
        val promptModes = listOf(
            AnnualPromptMode.YEAR_END_WINDOW,
            AnnualPromptMode.ALWAYS_BANNER,
            AnnualPromptMode.MANUAL_ONLY,
        )
        val promptIndex = promptModes.indexOf(promptMode).coerceAtLeast(0)

        val exportRecords = rememberTextFileSaver(
            fileName = "cpplayer-listening-history-$targetYear.jsonl",
            provideContent = { AppModel.exportListeningRecordsJsonl() },
            onFinished = { ok ->
                UiEvents.notify(
                    if (ok) ins.exportHistorySuccess(records.size) else ins.exportHistoryFailed,
                )
            },
        )
        val importRecords = rememberTextFilePicker { content ->
            if (content == null) return@rememberTextFilePicker
            if (content.isBlank()) {
                UiEvents.notify(ins.importHistoryFailed)
                return@rememberTextFilePicker
            }
            val (added, skipped) = AppModel.importListeningRecordsJsonl(content)
            UiEvents.notify(ins.importHistorySuccess(added, skipped))
        }

        CpRouteScaffold(
            title = ins.insightsSettingsTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsNote(text = ins.insightsSettingsSubtitle)

                SettingsSection(title = ins.sectionRecording) {
                    SettingsSwitchItem(
                        title = ins.recordingEnabledTitle,
                        subtitle = ins.recordingEnabledNote,
                        icon = Icons.Filled.History,
                        checked = recordingEnabled,
                        onCheckedChange = { AppModel.setListeningRecordingEnabled(it) },
                        index = 0,
                        total = 3,
                    )
                    SettingsSwitchItem(
                        title = ins.incognitoTitle,
                        subtitle = ins.incognitoNote,
                        icon = Icons.Filled.VisibilityOff,
                        checked = incognito,
                        onCheckedChange = { AppModel.setListeningIncognito(it) },
                        enabled = recordingEnabled,
                        index = 1,
                        total = 3,
                    )
                    SettingsSegmentedItem(
                        title = ins.minDurationTitle,
                        subtitle = ins.minDurationNote,
                        icon = Icons.Filled.Timer,
                        options = minOptions.map { ins.secondsLabel(it) },
                        selectedIndex = minIndex,
                        onSelect = { idx ->
                            minOptions.getOrNull(idx)?.let { AppModel.setListeningMinRecordSeconds(it) }
                        },
                        enabled = recordingEnabled,
                        index = 2,
                        total = 3,
                    )
                }

                SettingsSection(title = ins.sectionAnnualTiming) {
                    SettingsSegmentedItem(
                        title = ins.annualTimingModeTitle,
                        subtitle = ins.annualTimingModeNote,
                        icon = Icons.Filled.EventAvailable,
                        options = listOf(
                            ins.annualModeWindow,
                            ins.annualModeAlways,
                            ins.annualModeManual,
                        ),
                        selectedIndex = promptIndex,
                        onSelect = { idx ->
                            promptModes.getOrNull(idx)?.let { AppModel.setAnnualPromptMode(it) }
                        },
                        index = 0,
                        total = 3,
                    )
                    SettingsClickItem(
                        title = ins.annualPreviewNowTitle,
                        subtitle = ins.annualPreviewNowNote,
                        icon = Icons.Filled.AutoAwesome,
                        showChevron = true,
                        index = 1,
                        total = 3,
                        onClick = { navigator.pushRoot(AppRoute.AnnualReport(targetYear)) },
                    )
                    SettingsClickItem(
                        title = ins.annualResetPromptTitle,
                        subtitle = ins.annualResetPromptNote,
                        icon = Icons.Filled.RestartAlt,
                        index = 2,
                        total = 3,
                        onClick = {
                            AppModel.resetAnnualPromptTiming()
                            UiEvents.notify(ins.annualResetPromptDone)
                        },
                    )
                }

                val hasYearClear = targetYear in availableYears
                val backupTotal = 3 + if (hasYearClear) 1 else 0
                SettingsSection(title = ins.sectionBackup) {
                    SettingsClickItem(
                        title = ins.exportHistoryTitle,
                        subtitle = ins.exportHistoryNote,
                        icon = Icons.Filled.Upload,
                        enabled = records.isNotEmpty(),
                        index = 0,
                        total = backupTotal,
                        onClick = { exportRecords() },
                    )
                    SettingsClickItem(
                        title = ins.importHistoryTitle,
                        subtitle = ins.importHistoryNote,
                        icon = Icons.Filled.Download,
                        index = 1,
                        total = backupTotal,
                        onClick = { importRecords() },
                    )
                    var nextIdx = 2
                    if (hasYearClear) {
                        SettingsClickItem(
                            title = ins.clearYearTitle(targetYear),
                            subtitle = ins.clearYearConfirmMessage(targetYear),
                            icon = Icons.Filled.DeleteOutline,
                            index = nextIdx++,
                            total = backupTotal,
                            onClick = {
                                confirm.request(
                                    title = ins.clearYearTitle(targetYear),
                                    message = ins.clearYearConfirmMessage(targetYear),
                                    confirmLabel = ins.clearConfirmLabel,
                                    destructive = true,
                                    onConfirm = { AppModel.clearListeningYear(targetYear) },
                                )
                            },
                        )
                    }
                    SettingsClickItem(
                        title = ins.clearTitle,
                        subtitle = ins.clearMessage,
                        icon = Icons.Filled.DeleteSweep,
                        enabled = records.isNotEmpty(),
                        index = nextIdx,
                        total = backupTotal,
                        onClick = {
                            confirm.request(
                                title = ins.clearTitle,
                                message = ins.clearMessage,
                                confirmLabel = ins.clearConfirmLabel,
                                destructive = true,
                                onConfirm = { AppModel.clearListeningRecords() },
                            )
                        },
                    )
                }

                SettingsSection(title = ins.dislikeListTitle) {
                    SettingsClickItem(
                        title = ins.dislikeListTitle,
                        subtitle = ins.dislikeListNote,
                        icon = Icons.Filled.ThumbDownOffAlt,
                        index = 0,
                        total = 1,
                        onClick = { navigator.push(AppRoute.DislikeList) },
                    )
                }
            }
        }
        CpConfirmHost(confirm)
    }
}
