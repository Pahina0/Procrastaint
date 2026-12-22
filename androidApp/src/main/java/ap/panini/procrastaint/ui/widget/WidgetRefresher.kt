package ap.panini.procrastaint.ui.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val RefreshDebounceMillis = 300L
private const val LogTag = "WidgetRefresher"

/**
 * Single entry point for bringing the Upcoming widget up to date. Any number of triggers
 * (database writes, settings changes, clock changes, midnight) collapse into one redraw.
 */
@OptIn(FlowPreview::class)
class WidgetRefresher(
    private val context: Context,
    private val viewModel: UpcomingWidgetViewModel
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val mutex = Mutex()

    init {
        requests
            .debounce(RefreshDebounceMillis)
            .onEach { refreshNow() }
            .launchIn(scope)
    }

    /** Non-blocking; safe to call from any thread, as often as needed. */
    fun requestRefresh() {
        requests.tryEmit(Unit)
    }

    /** Refreshes immediately, for callers (receivers, actions) that must finish before returning. */
    suspend fun refreshNow() {
        mutex.withLock {
            runCatching {
                val hasWidgets = GlanceAppWidgetManager(context)
                    .getGlanceIds(UpcomingWidget::class.java)
                    .isNotEmpty()

                if (!hasWidgets) {
                    WidgetMidnightScheduler.cancel(context)
                    return@runCatching
                }

                viewModel.refresh()
                UpcomingWidget(viewModel).updateAll(context)
                WidgetMidnightScheduler.schedule(context)
            }.onFailure { Log.w(LogTag, "Widget refresh failed", it) }
        }
    }
}
