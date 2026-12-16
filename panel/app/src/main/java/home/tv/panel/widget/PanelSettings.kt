package home.tv.panel.widget

import android.content.Context
import home.tv.panel.R
import home.tv.panel.data.Point
import home.tv.panel.data.Stop
import home.tv.panel.data.Transit
import home.tv.panel.panel.ForecastChoice
import home.tv.panel.panel.ForecastMode
import home.tv.panel.panel.Site
import home.tv.panel.panel.StopChoice
import home.tv.panel.render.PanelSize
import java.time.Instant

/** The settings page's choices and the widget's size, kept in one SharedPreferences file. */
class PanelSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density

    /** Seconds each map level stays: half with the 8-hour forecast, half with the 5-day one. */
    var mapSeconds: Int
        get() = prefs.getInt(MAP_SECONDS, DEFAULT_MAP_SECONDS).takeIf { it in LAYOUTS } ?: DEFAULT_MAP_SECONDS
        set(value) {
            require(value in LAYOUTS) { "no layout for $value s" }
            prefs.edit().putInt(MAP_SECONDS, value).apply()
        }

    val layout: Int get() = LAYOUTS.getValue(mapSeconds)

    var forecast: ForecastChoice
        get() {
            val mode = prefs.getString(MODE, null)?.let { runCatching { ForecastMode.valueOf(it) }.getOrNull() } ?: ForecastMode.FOLLOW
            val name = prefs.getString(PLACE_NAME, null)
            val place = name?.let { Site(it, Point(prefs.getFloat(PLACE_LATITUDE, 0f).toDouble(), prefs.getFloat(PLACE_LONGITUDE, 0f).toDouble())) }
            return ForecastChoice(if (mode == ForecastMode.PLACE && place == null) ForecastMode.FOLLOW else mode, place)
        }
        set(value) {
            prefs.edit().putString(MODE, value.mode.name).apply {
                value.place?.let {
                    putString(PLACE_NAME, it.name)
                    putFloat(PLACE_LATITUDE, it.point.latitude.toFloat())
                    putFloat(PLACE_LONGITUDE, it.point.longitude.toFloat())
                }
            }.apply()
        }

    /** The stop whose departures take turns with the news: [Transit.DEFAULT] until another is chosen. */
    var departures: StopChoice
        get() {
            val id = prefs.getString(STOP_ID, null)
            val stop = id?.let { Stop(it, prefs.getString(STOP_NAME, null) ?: it) } ?: Transit.DEFAULT
            return StopChoice(prefs.getBoolean(STOP_ON, true), stop)
        }
        set(value) = prefs.edit().putBoolean(STOP_ON, value.on).putString(STOP_ID, value.stop.id).putString(STOP_NAME, value.stop.name).apply()

    var size: PanelSize
        get() = PanelSize(prefs.getInt(WIDTH, PanelSize.DEFAULT.width), prefs.getInt(HEIGHT, PanelSize.DEFAULT.height), density)
        set(value) = prefs.edit().putInt(WIDTH, value.width).putInt(HEIGHT, value.height).apply()

    /** When the frames were last drawn, and what failed then: the settings page shows both. */
    var lastRender: Instant?
        get() = prefs.getLong(LAST_RENDER, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit().putLong(LAST_RENDER, value?.toEpochMilli() ?: 0).apply()

    /** When the departures page was last drawn, by a full render or on its own. */
    var lastDepartures: Instant?
        get() = prefs.getLong(LAST_DEPARTURES, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit().putLong(LAST_DEPARTURES, value?.toEpochMilli() ?: 0).apply()

    var problems: List<String>
        get() = prefs.getString(PROBLEMS, "").orEmpty().lines().filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(PROBLEMS, value.joinToString("\n")).apply()

    companion object {
        private const val FILE = "panel"
        private const val MAP_SECONDS = "map_seconds"
        private const val MODE = "forecast_mode"
        private const val PLACE_NAME = "place_name"
        private const val PLACE_LATITUDE = "place_latitude"
        private const val PLACE_LONGITUDE = "place_longitude"
        private const val WIDTH = "width_px"
        private const val HEIGHT = "height_px"
        private const val LAST_RENDER = "last_render"
        private const val LAST_DEPARTURES = "last_departures"
        private const val STOP_ON = "departures_on"
        private const val STOP_ID = "stop_id"
        private const val STOP_NAME = "stop_name"
        private const val PROBLEMS = "problems"
        const val DEFAULT_MAP_SECONDS = 30

        /**
         * One widget layout per map time: AdapterViewFlipper's interval cannot be set through RemoteViews on
         * Android 9, so each layout carries its own (half the map time, one flip per forecast half).
         */
        val LAYOUTS: Map<Int, Int> = linkedMapOf(
            20 to R.layout.widget_20,
            30 to R.layout.widget_30,
            40 to R.layout.widget_40,
            60 to R.layout.widget_60,
            90 to R.layout.widget_90,
        )
    }
}
