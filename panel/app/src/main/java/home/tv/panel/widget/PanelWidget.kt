package home.tv.panel.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.widget.RemoteViews
import home.tv.panel.R
import home.tv.panel.render.PanelSize

/**
 * The Home panel as an app widget. The launcher only hosts it; the cycling is the host's own AdapterViewFlippers,
 * so between refreshes this app does nothing but hand out the PNGs it drew.
 */
class PanelWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
        Refresher.request(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        val density = context.resources.displayMetrics.density
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        if (width <= 0 || height <= 0) return
        val size = PanelSize(Math.round(width * density), Math.round(height * density), density)
        val settings = PanelSettings(context)
        if (size == settings.size) return
        settings.size = size
        Refresher.request(context, force = true)
    }

    companion object {
        fun views(context: Context): RemoteViews = RemoteViews(context.packageName, PanelSettings(context).layout).apply {
            setRemoteAdapter(R.id.frames, PanelService.intent(context, PanelService.FRAMES))
            setRemoteAdapter(R.id.news, PanelService.intent(context, PanelService.NEWS))
            setEmptyView(R.id.frames, R.id.empty)
        }

        private fun ids(context: Context, manager: AppWidgetManager): IntArray =
            manager.getAppWidgetIds(ComponentName(context, PanelWidget::class.java))

        /** A new layout, for a new map time. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            ids(context, manager).forEach { manager.updateAppWidget(it, views(context)) }
        }

        /**
         * New pictures on disk: the maps ask for theirs again where they are, and the news column too when its
         * layout changed ([home.tv.panel.render.FrameSet.columnChanged]). A full update instead would put both back
         * to their first picture every refresh.
         */
        fun framesChanged(context: Context, columnChanged: Boolean) =
            if (columnChanged) notify(context, R.id.frames, R.id.news) else notify(context, R.id.frames)

        /** A departures page that pans differently or is new: only the news column asks again. */
        fun columnChanged(context: Context) = notify(context, R.id.news)

        private fun notify(context: Context, vararg flippers: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = ids(context, manager)
            if (ids.isEmpty()) return
            flippers.forEach { manager.notifyAppWidgetViewDataChanged(ids, it) }
        }
    }
}
