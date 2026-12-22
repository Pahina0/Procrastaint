package ap.panini.procrastaint.ui.widget

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidgetManager
import ap.panini.procrastaint.BuildConfig

/**
 * Publishes the generated widget picker preview (Android 15+). The platform rate-limits this, so it
 * runs once per app version and is retried on a later start if it did not succeed.
 */
object WidgetPreviewPublisher {
    private const val PrefsName = "widget_preview"
    private const val KeyPublishedVersion = "published_version"
    private const val LogTag = "WidgetPreview"

    suspend fun publishIfNeeded(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return

        val prefs = context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
        if (prefs.getInt(KeyPublishedVersion, -1) == BuildConfig.VERSION_CODE) return

        runCatching {
            GlanceAppWidgetManager(context).setWidgetPreviews(UpcomingWidgetReceiver::class)
        }.onSuccess { result ->
            if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
                prefs.edit().putInt(KeyPublishedVersion, BuildConfig.VERSION_CODE).apply()
            } else {
                Log.i(LogTag, "Widget preview not published (result $result); will retry next start")
            }
        }.onFailure { Log.w(LogTag, "Widget preview publish failed", it) }
    }
}
