package ap.panini.procrastaint.ui.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class ToggleTaskAction : ActionCallback, KoinComponent {
    private val viewModel: UpcomingWidgetViewModel by inject()
    private val refresher: WidgetRefresher by inject()

    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val taskId = parameters[taskIdKey] ?: return
        val eventTime = parameters[eventTimeKey]

        viewModel.toggleTaskCompletion(taskId, eventTime)

        // Redraw right away so the optimistic check mark shows; the delayed database write
        // triggers another refresh through the invalidation observer.
        refresher.refreshNow()
    }
}
