package cp.player.app.ui.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import cp.player.app.presentation.navigation.AppRoute

internal enum class PageMotion { Default, Main, Player, Playlist }

internal const val PAGE_MOTION_METADATA_KEY = "cp.player.page.motion"
internal val motionMetadata: Map<PageMotion, Map<String, Any>> =
    PageMotion.entries.associateWith { mapOf(PAGE_MOTION_METADATA_KEY to it) }

/**
 * 当前展示路由的稳定名称（例如 `AppearanceSettings`、`PlaylistDetail`），
 * 供 `SettingsPage` / `SettingsLazyPage` 等组件推导位置记忆 key，不再依赖具体 `RoutePage` 实例类型。
 */
internal val LocalDisplayedRouteKey = staticCompositionLocalOf<String?> { null }

/**
 * Nav3 原生路由键（[NavKey]）。
 *
 * 将纯 Kotlin 业务契约 [AppRoute] 与壳层特殊端点（启动页、错误页、首页 Tab、桌面消息面板）
 * 统一映射为不可变值键，由 Nav3 的 `entryProvider` 与 `NavEntryDecorator` 懒惰构建页面并
 * 管理组合状态与 `ViewModelStore`。
 */
sealed interface AppNavKey : NavKey {
    val visitId: Long
    val routeKeyName: String
    val contentKey: String

    data class Route(
        val route: AppRoute,
        override val visitId: Long = 0L,
        val embedded: Boolean = false,
    ) : AppNavKey {
        override val routeKeyName: String
            get() = when (route) {
                is AppRoute.SettingsEntry -> "SettingsEntry:${route.entryId}"
                else -> route::class.simpleName ?: "Route"
            }

        override val contentKey: String
            get() = when (route) {
                is AppRoute.PlaylistDetail -> "route:PlaylistDetail:${route.playlist.resourceId}:$embedded:$visitId"
                is AppRoute.AlbumDetail -> "route:AlbumDetail:${route.albumId}:$visitId"
                is AppRoute.UserProfile -> "route:UserProfile:${route.resourceId}:$visitId"
                is AppRoute.LocalLibrary -> "route:LocalLibrary:${route.initialTab}:$embedded:$visitId"
                else -> "route:$routeKeyName:$embedded:$visitId"
            }
    }

    data class Startup(
        val message: String,
        override val visitId: Long = 0L,
    ) : AppNavKey {
        override val routeKeyName: String = "Startup"
        override val contentKey: String = "startup:$visitId"
    }

    data class BackendError(
        val message: String,
        override val visitId: Long = 0L,
    ) : AppNavKey {
        override val routeKeyName: String = "BackendError"
        override val contentKey: String = "backend-error:$visitId"
    }

    data class TabHome(
        override val visitId: Long = 0L,
    ) : AppNavKey {
        override val routeKeyName: String = "Home"
        override val contentKey: String = "tab:home:$visitId"
    }

    data class MessagesPane(
        override val visitId: Long = 0L,
    ) : AppNavKey {
        override val routeKeyName: String = "MessagesPane"
        override val contentKey: String = "pane:messages:$visitId"
    }
}

internal val AppNavKey.motion: PageMotion
    get() = when (this) {
        is AppNavKey.TabHome -> PageMotion.Main
        is AppNavKey.Route -> when (route) {
            AppRoute.Main -> PageMotion.Main
            AppRoute.Player -> PageMotion.Player
            is AppRoute.PlaylistDetail, is AppRoute.HomeGeneratedPlaylist -> PageMotion.Playlist
            else -> PageMotion.Default
        }
        else -> PageMotion.Default
    }

/**
 * 全局单调递增的导航条目访问序号（从 1 起），避免不同栈 / `start` / `rootKey`
 * 同时使用默认 `visitId = 0L` 时在 `SaveableStateHolder` 中撞键（Sentry CPPLAYER-KMP-K / M）。
 * 仅在主线程组合/导航回调中调用。
 */
private var appNavVisitIdCounter = 1L

internal fun nextAppNavVisitId(): Long = appNavVisitIdCounter++

fun AppRoute.toAppNavKey(
    visitId: Long = nextAppNavVisitId(),
    embedded: Boolean = false,
): AppNavKey = AppNavKey.Route(
    route = this,
    visitId = visitId,
    embedded = embedded,
)
