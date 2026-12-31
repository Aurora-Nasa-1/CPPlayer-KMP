package cp.player.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.entryProvider
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.LocalMainBottomBarActive
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.screen.AboutScreen
import cp.player.app.ui.screen.AccountScreen
import cp.player.app.ui.screen.AiAssistantScreen
import cp.player.app.ui.screen.AiSettingsScreen
import cp.player.app.ui.screen.AlbumDetailScreen
import cp.player.app.ui.screen.AlbumWallScreen
import cp.player.app.ui.screen.AnnualReportScreen
import cp.player.app.ui.screen.AppearanceSettingsScreen
import cp.player.app.ui.screen.AudioEffectSettingsScreen
import cp.player.app.ui.screen.AudioEngineSettingsScreen
import cp.player.app.ui.screen.BackendErrorScreen
import cp.player.app.ui.screen.BackupRestoreSettingsScreen
import cp.player.app.ui.screen.ChatScreen
import cp.player.app.ui.screen.CommentScreen
import cp.player.app.ui.screen.DeviceCapabilitiesScreen
import cp.player.app.ui.screen.DislikeListScreen
import cp.player.app.ui.screen.DownloadsScreen
import cp.player.app.ui.screen.DynamicScreen
import cp.player.app.ui.screen.ExternalAccessSettingsScreen
import cp.player.app.ui.screen.FeatureFlagsSettingsScreen
import cp.player.app.ui.screen.HealthScreen
import cp.player.app.ui.screen.HomeGeneratedPlaylistScreen
import cp.player.app.ui.screen.HomeScreen
import cp.player.app.ui.screen.ImportPlaylistScreen
import cp.player.app.ui.screen.InsightsScreen
import cp.player.app.ui.screen.InsightsSettingsScreen
import cp.player.app.ui.screen.LibraryScreen
import cp.player.app.ui.screen.LibrarySearchScreen
import cp.player.app.ui.screen.ListenTogetherScreen
import cp.player.app.ui.screen.LocalLibraryScreen
import cp.player.app.ui.screen.LyricPushSettingsScreen
import cp.player.app.ui.screen.LyricSyncStudioScreen
import cp.player.app.ui.screen.LyricsPluginSettingsScreen
import cp.player.app.ui.screen.MainScreen
import cp.player.app.ui.screen.MessageNotifySettingsScreen
import cp.player.app.ui.screen.MessagesPane
import cp.player.app.ui.screen.MessagesScreen
import cp.player.app.ui.screen.MobilePlayerSettingsScreen
import cp.player.app.ui.screen.OnboardingScreen
import cp.player.app.ui.screen.PersonalFmScreen
import cp.player.app.ui.screen.PlaybackSettingsScreen
import cp.player.app.ui.screen.PlayerScreen
import cp.player.app.ui.screen.PlaylistDetailScreen
import cp.player.app.ui.screen.PluginHubScreen
import cp.player.app.ui.screen.PluginHubView
import cp.player.app.ui.screen.PluginRepositoryScreen
import cp.player.app.ui.screen.ProviderCustomSettingsScreen
import cp.player.app.ui.screen.ProviderManagementScreen
import cp.player.app.ui.screen.RecentPlaysScreen
import cp.player.app.ui.screen.RenderTuningSettingsScreen
import cp.player.app.ui.screen.ScrobbleSettingsScreen
import cp.player.app.ui.screen.SearchScreen
import cp.player.app.ui.screen.SongRecognitionScreen
import cp.player.app.ui.screen.SettingsScreen
import cp.player.app.ui.screen.ShortcutSettingsScreen
import cp.player.app.ui.screen.SongCacheScreen
import cp.player.app.ui.screen.StandbySettingsScreen
import cp.player.app.ui.screen.StartupScreen
import cp.player.app.ui.screen.StorageSettingsScreen
import cp.player.app.ui.screen.UserProfileScreen
import cp.player.app.ui.screen.VideoPlayerScreen
import cp.player.app.ui.screen.settingsEntries

/**
 * 构建全应用共享的 Nav3 `entryProvider`。
 *
 * 将 [AppNavKey] 懒惰映射到具体页面内容与转场元数据，取代先前的 `toRoutePage()`
 * 预实例化及 `PageEntry` 包装。
 */
internal fun createAppEntryProvider(
    onEmbeddedPlaylistBack: (() -> Unit)? = null,
    onMessagesChatOpenChanged: ((Boolean) -> Unit)? = null,
): (AppNavKey) -> NavEntry<AppNavKey> = entryProvider {
    entry<AppNavKey.Startup>(
        clazzContentKey = { it.contentKey },
        metadata = { motionMetadata.getValue(it.motion) },
    ) { key ->
        StartupScreen(key.message).Content()
    }

    entry<AppNavKey.BackendError>(
        clazzContentKey = { it.contentKey },
        metadata = { motionMetadata.getValue(it.motion) },
    ) { key ->
        BackendErrorScreen(key.message).Content()
    }

    entry<AppNavKey.TabHome>(
        clazzContentKey = { it.contentKey },
        metadata = { motionMetadata.getValue(it.motion) },
    ) {
        CompositionLocalProvider(
            LocalMainBottomBarActive provides (LocalMobileTabChrome.current != null),
        ) {
            HomeScreen().Content()
        }
    }

    entry<AppNavKey.MessagesPane>(
        clazzContentKey = { it.contentKey },
        metadata = { motionMetadata.getValue(it.motion) },
    ) {
        val hasOuterChrome = LocalWindowChromeActive.current || LocalShellTopBarHost.current != null
        CompositionLocalProvider(
            LocalMainBottomBarActive provides (LocalMobileTabChrome.current != null),
        ) {
            if (hasOuterChrome) {
                MessagesPane(onChatOpenChanged = onMessagesChatOpenChanged ?: {})
            } else {
                MessagesScreen().Content()
            }
        }
    }

    entry<AppNavKey.Route>(
        clazzContentKey = { it.contentKey },
        metadata = { motionMetadata.getValue(it.motion) },
    ) { key ->
        val hasOuterChrome = LocalWindowChromeActive.current || LocalShellTopBarHost.current != null
        val showsBottomBar = key.embedded && key.route !is AppRoute.Settings
        val routeEmbedded = if (hasOuterChrome) {
            key.embedded
        } else {
            key.embedded && key.route.isPrimaryTabRoute()
        }
        CompositionLocalProvider(
            LocalMainBottomBarActive provides (LocalMobileTabChrome.current != null && showsBottomBar),
        ) {
            RenderAppRoute(
                route = key.route,
                embedded = routeEmbedded,
                hasOuterChrome = hasOuterChrome,
                onEmbeddedPlaylistBack = onEmbeddedPlaylistBack,
            )
        }
    }
}

private fun AppRoute.isPrimaryTabRoute(): Boolean =
    this is AppRoute.Search || this is AppRoute.Dynamic || this is AppRoute.Library

@Composable
private fun RenderAppRoute(
    route: AppRoute,
    embedded: Boolean,
    hasOuterChrome: Boolean,
    onEmbeddedPlaylistBack: (() -> Unit)?,
) {
    when (route) {
        is AppRoute.Search -> SearchScreen(route.initialQuery, embedded = embedded).Content()
        AppRoute.SongRecognition -> SongRecognitionScreen().Content()
        is AppRoute.PlaylistDetail -> PlaylistDetailScreen(
            playlist = route.playlist,
            embedded = embedded,
            onEmbeddedBack = if (embedded) onEmbeddedPlaylistBack else null,
        ).Content()
        is AppRoute.AlbumDetail -> AlbumDetailScreen(route.albumId, route.fallback).Content()
        is AppRoute.UserProfile -> UserProfileScreen(route.uid, route.displayName, route.resourceId).Content()
        is AppRoute.VideoPlayer -> VideoPlayerScreen(route.mediaId, route.title).Content()
        is AppRoute.Chat -> ChatScreen(route.peerUid, route.peerName).Content()
        is AppRoute.HomeGeneratedPlaylist -> HomeGeneratedPlaylistScreen(
            playlist = route.playlist,
            initialTracks = route.tracks,
            startIndex = route.startIndex,
            kind = route.kind,
            seedTrackId = route.seedTrackId,
            seedPlaylistId = route.seedPlaylistId,
            instanceToken = route.instanceToken,
        ).Content()
        is AppRoute.Library -> LibraryScreen(route.initialPlaylistId).Content()
        is AppRoute.LibrarySearch -> LibrarySearchScreen(route.initialQuery).Content()
        AppRoute.ImportPlaylist -> ImportPlaylistScreen().Content()
        is AppRoute.Insights -> InsightsScreen(
            if (route.recent) InsightsScreen.TAB_RECENT else InsightsScreen.TAB_OVERVIEW,
        ).Content()
        AppRoute.InsightsSettings -> InsightsSettingsScreen().Content()
        AppRoute.DislikeList -> DislikeListScreen().Content()
        is AppRoute.AnnualReport -> AnnualReportScreen(route.year).Content()
        is AppRoute.Downloads -> DownloadsScreen(if (hasOuterChrome) (embedded || route.embedded) else false).Content()
        is AppRoute.LocalLibrary -> LocalLibraryScreen(if (hasOuterChrome) (embedded || route.embedded) else false, route.initialTab).Content()
        is AppRoute.AlbumWall -> AlbumWallScreen(route.initialSource).Content()
        is AppRoute.RecentPlays -> RecentPlaysScreen(if (hasOuterChrome) (embedded || route.embedded) else false).Content()
        AppRoute.ScrobbleSettings -> ScrobbleSettingsScreen().Content()
        AppRoute.AudioEngineSettings -> AudioEngineSettingsScreen().Content()
        AppRoute.DeviceCapabilities -> DeviceCapabilitiesScreen().Content()
        AppRoute.AudioEffectSettings -> AudioEffectSettingsScreen().Content()
        AppRoute.StorageSettings -> StorageSettingsScreen().Content()
        AppRoute.BackupRestoreSettings -> BackupRestoreSettingsScreen().Content()
        AppRoute.SongCache -> SongCacheScreen().Content()
        is AppRoute.PluginHub -> PluginHubScreen(
            when (route.section) {
                AppRoute.PluginHubSection.Installed -> PluginHubView.INSTALLED
                AppRoute.PluginHubSection.Discover -> PluginHubView.DISCOVER
                AppRoute.PluginHubSection.Updates -> PluginHubView.UPDATES
                AppRoute.PluginHubSection.Repositories -> PluginHubView.REPOSITORIES
            },
        ).Content()
        AppRoute.PluginRepository -> PluginRepositoryScreen().Content()
        is AppRoute.ProviderManagement -> ProviderManagementScreen(route.initialTab).Content()
        is AppRoute.ProviderCustomSettings -> ProviderCustomSettingsScreen(
            route.providerId,
            route.providerName,
            route.schemas,
        ).Content()
        AppRoute.LyricsPluginSettings -> LyricsPluginSettingsScreen().Content()
        AppRoute.LyricSyncStudio -> LyricSyncStudioScreen().Content()
        is AppRoute.MobilePlayerSettings -> MobilePlayerSettingsScreen(route.targetSettingId).Content()
        AppRoute.ListenTogether -> ListenTogetherScreen().Content()
        is AppRoute.Dynamic -> DynamicScreen(route.userId, route.userName, embedded = embedded).Content()
        AppRoute.Settings -> SettingsScreen(embedded = embedded).Content()
        is AppRoute.SettingsEntry -> (
            settingsEntries(hasHardwareKeyboard = true)
                .firstOrNull { it.id == route.entryId }
                ?.screen(route.targetSettingId)
                ?: error("未知设置入口: ${route.entryId}")
            ).Content()
        is AppRoute.AppearanceSettings -> AppearanceSettingsScreen(route.targetSettingId).Content()
        is AppRoute.PlaybackSettings -> PlaybackSettingsScreen(route.targetSettingId).Content()
        AppRoute.AiSettings -> AiSettingsScreen().Content()
        is AppRoute.AiAssistant -> AiAssistantScreen(
            initialPrompt = route.initialPrompt,
            sessionId = route.sessionId,
            embedded = embedded,
        ).Content()
        AppRoute.ExternalAccessSettings -> ExternalAccessSettingsScreen().Content()
        AppRoute.LyricPushSettings -> LyricPushSettingsScreen().Content()
        AppRoute.StandbySettings -> StandbySettingsScreen().Content()
        AppRoute.MessageNotifySettings -> MessageNotifySettingsScreen().Content()
        AppRoute.About -> AboutScreen().Content()
        AppRoute.Health -> HealthScreen().Content()
        AppRoute.RenderTuningSettings -> RenderTuningSettingsScreen().Content()
        AppRoute.ShortcutSettings -> ShortcutSettingsScreen().Content()
        AppRoute.FeatureFlagsSettings -> FeatureFlagsSettingsScreen().Content()
        is AppRoute.Onboarding -> OnboardingScreen(route.replay).Content()
        AppRoute.Main -> MainScreen().Content()
        AppRoute.Account -> AccountScreen().Content()
        AppRoute.Messages -> MessagesScreen().Content()
        AppRoute.Player -> PlayerScreen().Content()
        AppRoute.PersonalFm -> PersonalFmScreen().Content()
        is AppRoute.Comment -> CommentScreen(route.resourceId, route.resourceType).Content()
    }
}
