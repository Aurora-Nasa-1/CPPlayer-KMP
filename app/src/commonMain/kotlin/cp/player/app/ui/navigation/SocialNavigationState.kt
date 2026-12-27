package cp.player.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalInspectionMode
import cp.player.app.AppModel
import cp.player.app.i18n.NavigationStrings
import cp.player.app.i18n.NavigationStringsZh
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialFeature
import cp.player.app.presentation.SocialNavigation
import cp.player.core.provider.BackendProvider

internal fun SocialAvailability.statusText(
    feature: String,
    navigation: NavigationStrings = NavigationStringsZh,
): String = when (this) {
    SocialAvailability.Loading -> navigation.providerStatusLoading
    SocialAvailability.NoProvider -> navigation.providerStatusNoProvider
    SocialAvailability.ProviderError -> navigation.providerStatusError
    SocialAvailability.Unsupported -> navigation.providerStatusUnsupported(feature)
    SocialAvailability.Available -> navigation.providerStatusAvailable(feature)
}

@Composable
internal fun socialFeatureAvailability(provider: BackendProvider?, feature: SocialFeature): SocialAvailability {
    if (LocalInspectionMode.current) return SocialAvailability.NoProvider
    val backendState by AppModel.backendState.collectAsState()
    val capabilities by AppModel.socialCapabilities.collectAsState()
    val sourceGeneration by AppModel.sourceGeneration.collectAsState()
    val accountGeneration by AppModel.accountGeneration.collectAsState()
    val sessionRevision by AppModel.sdkSessionChanges.collectAsState()
    return feature.availability(provider, backendState, capabilities, sourceGeneration, accountGeneration, sessionRevision)
}

@Composable
internal fun socialNavigationState(provider: BackendProvider?): SocialNavigation {
    val replaceSearch by AppModel.dynamicReplacesSearchFlow.collectAsState()
    val hideDynamic by AppModel.hideDynamicEntryFlow.collectAsState()
    val hideMessages by AppModel.hideMessagesEntryFlow.collectAsState()
    return SocialNavigation(
        feed = socialFeatureAvailability(provider, SocialFeature.Feed),
        inbox = socialFeatureAvailability(provider, SocialFeature.Inbox),
        replaceSearch = replaceSearch,
        hideDynamic = hideDynamic,
        hideMessages = hideMessages,
    )
}
