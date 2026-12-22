package ap.panini.procrastaint.di

import ap.panini.procrastaint.data.repositories.RepositoryCallback
import ap.panini.procrastaint.ui.widget.WidgetRefresher

/**
 * Forwards repository changes to the widget. The refresher is resolved lazily on first use:
 * TaskRepository depends on this callback, and the refresher (through the widget view model)
 * depends on TaskRepository, so resolving it eagerly would recurse forever.
 */
class WidgetUpdaterCallback(private val refresher: Lazy<WidgetRefresher>) : RepositoryCallback {

    override fun onDataChanged() {
        refresher.value.requestRefresh()
    }
}
