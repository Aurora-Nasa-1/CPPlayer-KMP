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
    val ACTION = ActionParameters.Key<String>("cp_widget_action")
    val QUEUE_INDEX = ActionParameters.Key<Int>("cp_widget_queue_index")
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
}
