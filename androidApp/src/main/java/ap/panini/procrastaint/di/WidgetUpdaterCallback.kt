package ap.panini.procrastaint.di

import ap.panini.procrastaint.data.repositories.RepositoryCallback
import ap.panini.procrastaint.ui.widget.WidgetRefresher

class WidgetUpdaterCallback(private val refresher: WidgetRefresher) : RepositoryCallback {

    override fun onDataChanged() {
        refresher.requestRefresh()
    }
}
