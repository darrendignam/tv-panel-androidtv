package home.tv.panel.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import home.tv.panel.R
import home.tv.panel.render.ColumnItem
import home.tv.panel.render.FrameSet
import home.tv.panel.render.FrameStore

/**
 * Feeds the widget's two flippers: the cycle's frames, and the news column's pages with the departures page after
 * each, each as a content URI to its PNG.
 */
class PanelService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext, intent.data?.host ?: FRAMES)

    private class Factory(private val context: Context, private val kind: String) : RemoteViewsFactory {
        private var set: FrameSet? = null
        private var column: List<ColumnItem> = emptyList()

        override fun onCreate() {
            load()
            Refresher.request(context)
        }

        override fun onDataSetChanged() = load()

        override fun onDestroy() = Unit

        override fun getCount(): Int = if (kind == FRAMES) set?.frames ?: 0 else column.size

        override fun getViewAt(position: Int): RemoteViews {
            val version = set?.version ?: 0
            val item = if (kind == FRAMES) null else column.getOrNull(position)
            val layout = if (item == ColumnItem.Departures) PAN_LAYOUTS.getOrElse(set?.pan ?: 0) { PAN_LAYOUTS.last() } else R.layout.panel_image
            val uri = when (item) {
                null -> FrameProvider.uri(kind, position, version)
                is ColumnItem.News -> FrameProvider.uri(NEWS, item.page, version)
                ColumnItem.Departures -> FrameProvider.departuresUri(version)
            }
            return RemoteViews(context.packageName, layout).apply { setImageViewUri(R.id.image, uri) }
        }

        /** Black while a picture loads: the platform's default is a "Loading…" text. */
        override fun getLoadingView(): RemoteViews = RemoteViews(context.packageName, R.layout.panel_loading)

        override fun getViewTypeCount(): Int = PAN_LAYOUTS.size

        override fun getItemId(position: Int): Long = position.toLong()

        /** Not stable: the same position shows a new picture after every refresh. */
        override fun hasStableIds(): Boolean = false

        private fun load() {
            set = FrameStore(Refresher.framesDir(context)).read()
            column = set?.column.orEmpty()
        }
    }

    companion object {
        const val FRAMES = "frames"
        const val NEWS = "news"

        /** The departures page's layout by how many quarter pages it pans ([home.tv.panel.render.DeparturesPainter.MAX_PAN] at most). */
        private val PAN_LAYOUTS = listOf(
            R.layout.panel_image,
            R.layout.panel_pan_1,
            R.layout.panel_pan_2,
            R.layout.panel_pan_3,
            R.layout.panel_pan_4,
            R.layout.panel_pan_5,
            R.layout.panel_pan_6,
            R.layout.panel_pan_7,
            R.layout.panel_pan_8,
        )

        /** The data URI tells the two adapters apart; without it the system would share one factory. */
        fun intent(context: Context, kind: String): Intent = Intent(context, PanelService::class.java).setData(Uri.parse("panel://$kind"))
    }
}
