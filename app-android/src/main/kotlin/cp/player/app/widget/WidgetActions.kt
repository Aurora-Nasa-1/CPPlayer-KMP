package cp.player.app.widget

import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import cp.player.app.AppModel
import cp.player.app.CPPlayerApplication
import cp.player.app.PlaybackMediaSessionService

internal object WidgetActionKeys {
    const val BROADCAST_ACTION = "cp.player.app.widget.ACTION_CONTROL"
    const val EXTRA_ACTION = "cp_widget_action"
    const val EXTRA_QUEUE_INDEX = "cp_widget_queue_index"

    val ACTION = ActionParameters.Key<String>(EXTRA_ACTION)
    val QUEUE_INDEX = ActionParameters.Key<Int>(EXTRA_QUEUE_INDEX)
}

internal suspend fun handleWidgetAction(
    context: Context,
    action: WidgetAction,
    queueIndex: Int = -1,
) {
    val app = context.applicationContext as? CPPlayerApplication
    runCatching {
        app?.backend
        AppModel.markInitialized()
        NowPlayingWidgetCoordinator.start()
    }

    if (action == WidgetAction.TOGGLE_PLAY_PAUSE ||
        action == WidgetAction.SKIP_NEXT ||
        action == WidgetAction.SKIP_PREVIOUS ||
        action == WidgetAction.PLAY_QUEUE_ITEM
    ) {
        runCatching {
            context.startService(Intent(context, PlaybackMediaSessionService::class.java))
        }
    }

    WidgetActionDispatcher.dispatch(action, queueIndex)
    NowPlayingWidgetCoordinator.refreshNow()
    AndroidWidgetBridge.refreshAll(context)
}

class CpWidgetActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val actionName = parameters[WidgetActionKeys.ACTION] ?: return
        val action = runCatching { WidgetAction.valueOf(actionName) }.getOrNull() ?: return
        val queueIndex = parameters[WidgetActionKeys.QUEUE_INDEX] ?: -1
        handleWidgetAction(context, action, queueIndex)
    }
}
