package ap.panini.procrastaint.di

import ap.panini.procrastaint.ui.widget.WidgetRefresher
import kotlin.test.Test
import kotlin.test.assertFalse

class WidgetUpdaterCallbackTest {

    @Test
    fun testConstructionDoesNotResolveRefresher() {
        // TaskRepository builds this callback while it is itself being created; resolving the
        // refresher here would recurse back into TaskRepository (StackOverflowError at startup).
        val refresher = lazy<WidgetRefresher> { error("refresher must not be resolved during construction") }

        WidgetUpdaterCallback(refresher)

        assertFalse(refresher.isInitialized())
    }
}
