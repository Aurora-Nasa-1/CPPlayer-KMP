package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.UiEvents
import cp.player.app.version.AppVersion
import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags
import cp.player.core.flags.FlagResolutionSource
import cp.player.core.flags.FlagStage
import cp.player.core.flags.RemoteConfigManager
import cp.player.core.flags.RemoteConfigSyncStatus
import kotlinx.coroutines.launch

/**
 * Feature Flag 调试开关管理页（仅 debug 构建或本地运行可见）。
 *
 * 所有开关统一来自 [FeatureFlag] 注册表；覆写保存在 `cp_feature_flags_override`，
 * `stable` 正式构建会忽略这些覆写（见 `docs/dev/FEATURE_FLAGS.md`）。
 */
class FeatureFlagsSettingsScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val scope = rememberCoroutineScope()
        val remoteState by RemoteConfigManager.state.collectAsState()
        var revision by remember { mutableIntStateOf(0) }
        val snapshots = remember(revision, remoteState.revision, remoteState.evaluated) {
            FeatureFlags.snapshot()
        }
        val canOverride = FeatureFlags.canOverrideLocally()
        val sampleBucket = remember(remoteState.installId) {
            RemoteConfigManager.bucketFor("sample")
        }

        CpRouteScaffold(
            title = s.featureFlags.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsHeroCard(
                    title = s.featureFlags.heroTitle,
                    subtitle = s.featureFlags.heroSubtitle(
                        channel = AppVersion.releaseChannel,
                        count = snapshots.size,
                    ),
                    icon = Icons.Rounded.Flag,
                    badgeText = AppVersion.releaseChannel,
                )
                SettingsNote(s.featureFlags.introNote)

                SettingsSection(s.featureFlags.sectionRemoteConfig) {
                    val sourceLabel = when (val st = remoteState.status) {
                        is RemoteConfigSyncStatus.Idle -> "Idle"
                        is RemoteConfigSyncStatus.Syncing -> s.featureFlags.syncRemoteRunning
                        is RemoteConfigSyncStatus.UpToDate ->
                            st.sourceUrl?.substringAfter("://")?.substringBefore('/') ?: "cache"
                        is RemoteConfigSyncStatus.Failed -> st.message
                    }
                    val idPrefix = remoteState.installId.take(8).ifEmpty { "unset" }
                    SettingsClickItem(
                        title = s.featureFlags.remoteStatusTitle(remoteState.revision, remoteState.verifiedSignature),
                        subtitle = s.featureFlags.remoteStatusSubtitle(idPrefix, sampleBucket, sourceLabel),
                        enabled = false,
                        index = 0,
                        total = 2,
                    )
                    SettingsButtonItem(
                        text = s.featureFlags.syncRemoteTitle,
                        subtitle = if (remoteState.status is RemoteConfigSyncStatus.Syncing) {
                            s.featureFlags.syncRemoteRunning
                        } else {
                            s.featureFlags.syncRemoteSubtitle
                        },
                        icon = Icons.Rounded.CloudSync,
                        enabled = remoteState.status !is RemoteConfigSyncStatus.Syncing,
                        onClick = {
                            scope.launch {
                                val next = RemoteConfigManager.refresh(force = true)
                                revision++
                                when (val st = next.status) {
                                    is RemoteConfigSyncStatus.UpToDate ->
                                        UiEvents.notify(s.featureFlags.syncRemoteSuccess(st.revision))
                                    is RemoteConfigSyncStatus.Failed ->
                                        UiEvents.notify(s.featureFlags.syncRemoteFailed(st.message))
                                    else -> Unit
                                }
                            }
                        },
                        index = 1,
                        total = 2,
                    )
                }

                SettingsSection(s.featureFlags.sectionFlags) {
                    snapshots.forEachIndexed { index, item ->
                        val flag = item.flag
                        val effective by FeatureFlags.observe(flag).collectAsState()
                        val stateLabel = when (item.source) {
                            FlagResolutionSource.LOCAL_OVERRIDE ->
                                if (item.overrideValue == true) s.featureFlags.stateOverriddenOn
                                else s.featureFlags.stateOverriddenOff
                            FlagResolutionSource.REMOTE_KILL_SWITCH ->
                                s.featureFlags.stateRemoteKillSwitch
                            FlagResolutionSource.REMOTE_RULE ->
                                s.featureFlags.stateRemoteRule(
                                    ruleId = item.remoteDetail?.ruleId ?: "remote",
                                    bucket = item.remoteDetail?.bucket,
                                )
                            FlagResolutionSource.REMOTE_OVERRIDE ->
                                s.featureFlags.stateRemoteRule(ruleId = "override", bucket = null)
                            FlagResolutionSource.RETIRED,
                            FlagResolutionSource.STAGE_DEFAULT,
                            -> s.featureFlags.stateDefault
                        }
                        val meta = s.featureFlags.flagMeta(
                            key = flag.key,
                            stage = flag.stage.name,
                            owner = flag.owner,
                            expiresInVersion = flag.expiresInVersion,
                        )
                        val mutable = canOverride && flag.mutableAtRuntime && flag.stage != FlagStage.RETIRED
                        val subtitle = buildString {
                            append(flag.summary)
                            append('\n')
                            append(stateLabel)
                            append(" · ")
                            append(meta)
                            if (!mutable) {
                                append('\n')
                                append(s.featureFlags.readOnlyRuntime)
                            }
                        }

                        SettingsSwitchItem(
                            title = flag.name,
                            subtitle = subtitle,
                            checked = effective,
                            enabled = mutable,
                            onCheckedChange = { checked ->
                                FeatureFlags.setOverride(flag, checked)
                                revision++
                            },
                            index = index,
                            total = snapshots.size,
                        )
                    }
                }

                SettingsSection(s.featureFlags.sectionActions) {
                    SettingsButtonItem(
                        text = s.featureFlags.resetAllTitle,
                        subtitle = s.featureFlags.resetAllSubtitle,
                        icon = Icons.Rounded.RestartAlt,
                        enabled = canOverride && snapshots.any { it.overrideValue != null },
                        onClick = {
                            FeatureFlags.clearAllOverrides()
                            revision++
                            UiEvents.notify(s.featureFlags.resetAllDone)
                        },
                        index = 0,
                        total = 1,
                    )
                }
            }
        }
    }
}
