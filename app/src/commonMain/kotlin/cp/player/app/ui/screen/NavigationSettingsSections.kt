package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.SocialAvailability
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsFieldGroup
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteGroup
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.navigation.socialNavigationState
import cp.player.app.ui.navigation.statusText
import cp.player.core.provider.ProviderCapability

@Composable
internal fun NavigationSettingsSections(targetSettingId: String?) {
    val provider by AppModel.activeProviderFlow.collectAsState()
    val navigation = socialNavigationState(provider)
    val navStrings = cpStrings().navigation

    val showReplaceSearch = !navigation.hideDynamic || targetSettingId == "navigation_dynamic_tab"

    SettingsDynamicSection(navStrings.settingsSectionVisibility) {
        item { index, total ->
            SettingsSwitchItem(
                title = navStrings.settingsHideDynamicTitle,
                subtitle = navigation.feed.statusText(navStrings.settingsFeatureMainDynamic, navStrings),
                checked = navigation.hideDynamic,
                onCheckedChange = AppModel::setHideDynamicEntry,
                modifier = Modifier.settingsSearchTarget("navigation_hide_dynamic", targetSettingId),
                icon = Icons.Filled.DynamicFeed,
                index = index,
                total = total,
            )
        }
        if (showReplaceSearch) {
            item { index, total ->
                SettingsSwitchItem(
                    title = navStrings.settingsReplaceSearchTitle,
                    subtitle = when {
                        !navigation.replaceSearch -> navStrings.settingsReplaceSearchOff
                        navigation.dynamicAsTab -> navStrings.settingsReplaceSearchOn
                        navigation.hideDynamic -> navStrings.settingsReplaceSearchHidden
                        else -> navStrings.settingsReplaceSearchPending(
                            navigation.feed.statusText(navStrings.settingsFeatureMainDynamic, navStrings),
                        )
                    },
                    checked = navigation.replaceSearch,
                    onCheckedChange = AppModel::setDynamicReplacesSearch,
                    enabled = !navigation.hideDynamic,
                    modifier = Modifier.settingsSearchTarget("navigation_dynamic_tab", targetSettingId),
                    icon = Icons.Filled.Search,
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsSwitchItem(
                title = navStrings.settingsHideMessagesTitle,
                subtitle = navigation.inbox.statusText(navStrings.settingsFeatureConversationList, navStrings),
                checked = navigation.hideMessages,
                onCheckedChange = AppModel::setHideMessagesEntry,
                modifier = Modifier.settingsSearchTarget("navigation_hide_messages", targetSettingId),
                icon = Icons.Filled.Forum,
                index = index,
                total = total,
            )
        }
    }

    SettingsSection(
        title = navStrings.settingsSectionProviderSupport,
        modifier = Modifier.settingsSearchTarget("navigation_provider_support", targetSettingId),
    ) {
        SettingsFieldGroup {
            ProviderFeatureRow(
                icon = Icons.Filled.DynamicFeed,
                title = navStrings.settingsFeatureDynamic,
                availability = navigation.feed,
            )
            ProviderFeatureRow(
                icon = Icons.Filled.Forum,
                title = navStrings.settingsFeatureMessages,
                availability = navigation.inbox,
            )
            ProviderFeatureRow(
                icon = Icons.Filled.Search,
                title = navStrings.settingsFeatureSearch,
                availability = when (provider?.isFeatureAvailable(ProviderCapability.SEARCH)) {
                    true -> SocialAvailability.Available
                    false -> SocialAvailability.Unsupported
                    null -> navigation.feed
                },
            )
        }
    }
    SettingsNoteGroup(
        notes = listOf(
            navStrings.settingsVisibilityNote,
            navStrings.settingsProviderSupportNote,
        ),
    )
}

@Composable
private fun ProviderFeatureRow(
    icon: ImageVector,
    title: String,
    availability: SocialAvailability,
) {
    val navStrings = cpStrings().navigation
    val supported = availability == SocialAvailability.Available
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CpSpacing.formRowGap),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            CpText(title, style = MaterialTheme.typography.bodyMedium)
            CpText(
                text = availability.statusText(title, navStrings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = if (supported) Icons.Filled.CheckCircle else Icons.Filled.Info,
            contentDescription = null,
            tint = if (supported) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
        )
    }
}
