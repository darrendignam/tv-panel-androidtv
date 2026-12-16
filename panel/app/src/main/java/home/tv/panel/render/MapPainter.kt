package home.tv.panel.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import home.tv.panel.data.Level
import home.tv.panel.data.Lv95
import home.tv.panel.data.Pixel
import home.tv.panel.data.Radar
import home.tv.panel.data.RadarWindow
import home.tv.panel.panel.LevelView
import home.tv.panel.panel.Placement
import home.tv.panel.panel.Planner
import home.tv.panel.panel.Shown
import home.tv.panel.panel.Side
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One map level in its design pixels (levels.json's width x height): the black-and-white base map, the radar on
 * Basel, snow depths, weather symbols with temperatures, and the map's title, time, level dots and credits, in the
 * corners Placement keeps clear of markers.
 */
class MapPainter(private val assets: AssetManager, private val ink: Ink, private val zone: ZoneId) {
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)

    fun draw(canvas: Canvas, view: LevelView, levelIndex: Int, levelCount: Int) {
        val level = view.level
        val base = assets.open("maps/${level.key}.png").use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalStateException("base map ${level.key} does not decode")
        canvas.drawBitmap(base, null, RectF(0f, 0f, level.width.toFloat(), level.height.toFloat()), filtered)
        base.recycle()
        view.rain?.let { drawRain(canvas, level, it) }
        val scale = Placement.scale(level).toFloat()
        val names = ink.paint(18f * scale, 400, Shade.SOFT)
        for (marker in view.plan.names) ink.text(canvas, marker.site.name, marker.at.x.toFloat(), marker.at.y.toFloat(), names, Across.CENTER, Down.MIDDLE)
        view.snow.forEach { drawSnow(canvas, it, scale) }
        view.weather.forEach { drawWeather(canvas, it, scale) }
        drawTitle(canvas, view)
        drawDots(canvas, level, levelIndex, levelCount)
        if (view.rain != null) drawLegend(canvas, level)
        ink.text(canvas, credits(view), 12f, level.height - 8f, ink.paint(14f, 400, Shade.DIM), Across.LEFT, Down.BOTTOM)
    }

    private fun drawRain(canvas: Canvas, level: Level, window: RadarWindow) {
        val topLeft = level.pixel(Lv95(window.westEast, window.northNorth).toWgs84())
        val bottomRight = level.pixel(
            Lv95(window.westEast + window.columns * Radar.CELL_M, window.northNorth - window.rows * Radar.CELL_M).toWgs84(),
        )
        val cellWidth = (bottomRight.x - topLeft.x) / window.columns
        val cellHeight = (bottomRight.y - topLeft.y) / window.rows
        val width = level.width / RAIN_STEP
        val height = level.height / RAIN_STEP
        val pixels = RainScale.pixels(window, -topLeft.x / cellWidth, -topLeft.y / cellHeight, RAIN_STEP / cellWidth, RAIN_STEP / cellHeight, width, height)
        val rain = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(rain, null, RectF(0f, 0f, level.width.toFloat(), level.height.toFloat()), filtered)
        rain.recycle()
    }

    /** The symbol on the place, the temperature and the name beside it, on the side placement chose. */
    private fun drawWeather(canvas: Canvas, shown: Shown, scale: Float) {
        val (x, y) = shown.marker.at.floats()
        val reading = shown.reading
        val iconWidth = ink.drawIcon(canvas, Ink.iconFor(reading.code, reading.day), x, y, 54f * scale)
        val name = if (reading.measured) shown.marker.site.name else "${shown.marker.site.name} ~"
        val gap = iconWidth / 2 + 4 * scale
        val (textX, across) = beside(shown.marker.side, x, gap)
        ink.text(canvas, Ink.degrees(reading.temperature), textX, y - 4 * scale, ink.paint(30f * scale, 500), across, Down.BASELINE)
        ink.text(canvas, name, textX, y + 2 * scale, ink.paint(17f * scale, 400, Shade.SOFT), across, Down.TOP)
    }

    /** A peak's triangle on the place, the snowflake and depth beside it, and the name with its altitude below. */
    private fun drawSnow(canvas: Canvas, shown: Shown, scale: Float) {
        val (x, y) = shown.marker.at.floats()
        val reading = shown.reading
        val site = shown.marker.site
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * scale
            color = Shade.WHITE
        }
        canvas.drawPath(Path().apply {
            moveTo(x, y - 7 * scale)
            lineTo(x + 7 * scale, y + 5 * scale)
            lineTo(x - 7 * scale, y + 5 * scale)
            close()
        }, outline)
        val depth = reading.snowDepth?.let { "${if (reading.measured) "" else "~"}${Math.round(it)} cm" } ?: "–"
        val name = site.name + (site.altitude?.let { " $it m" } ?: "")
        val flake = 30f * scale
        val (textX, across) = beside(shown.marker.side, x, 12 * scale)
        val direction = if (shown.marker.side == Side.RIGHT) 1 else -1
        ink.drawIcon(canvas, "snowflake", textX + direction * flake / 2, y - 15 * scale, flake)
        ink.text(canvas, depth, textX + direction * (flake + 4 * scale), y - 15 * scale, ink.paint(26f * scale, 500), across, Down.MIDDLE)
        ink.text(canvas, name, textX, y + 2 * scale, ink.paint(17f * scale, 400, Shade.SOFT), across, Down.TOP)
    }

    /** Where text beside a symbol at [x] starts, [gap] away on [side], and which way it runs. */
    private fun beside(side: Side, x: Float, gap: Float): Pair<Float, Across> =
        if (side == Side.RIGHT) Pair(x + gap, Across.LEFT) else Pair(x - gap, Across.RIGHT)

    private fun drawTitle(canvas: Canvas, view: LevelView) {
        val title = ink.paint(28f, 500)
        ink.text(canvas, view.level.title, 14f, 38f, title)
        val parts = mutableListOf<String>()
        view.measuredAt?.let { parts += "Measured ${clock(it)}" }
        view.rain?.let { parts += radarStamp(it) }
        if (view.rain == null && (view.weather + view.snow).any { !it.reading.measured }) parts += "~ model"
        if (parts.isEmpty()) return
        ink.text(canvas, parts.joinToString("  ·  "), 14f + title.measureText(view.level.title) + 18, 38f, ink.paint(17f, 400, Shade.DIM))
    }

    private fun radarStamp(window: RadarWindow): String {
        val local = window.time.atZone(zone)
        val stamp = if (local.toLocalDate() == LocalDate.now(zone)) clock(window.time) else local.format(DAY_STAMP)
        return "Radar $stamp" + if (window.wettest() >= RainScale.DRY) "" else ": no rain"
    }

    private fun drawDots(canvas: Canvas, level: Level, current: Int, count: Int) {
        val filled = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Shade.WHITE }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Shade.DIM
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        for (index in 0 until count) {
            val cx = level.width - 20f - (count - 1 - index) * 18f
            canvas.drawCircle(cx, 27f, 5f, if (index == current) filled else ring)
        }
    }

    private fun drawLegend(canvas: Canvas, level: Level) {
        val font = ink.paint(15f, 400, Shade.SOFT)
        val unit = ink.paint(15f, 400, Shade.DIM)
        val y = level.height - 12f
        var x = level.width - 14f
        ink.text(canvas, "mm/h", x, y, unit, Across.RIGHT)
        x -= unit.measureText("mm/h") + 10
        val swatch = Paint()
        for ((threshold, label) in LEGEND.reversed()) {
            val width = font.measureText(label)
            ink.text(canvas, label, x, y, font, Across.RIGHT)
            swatch.color = (0xFF shl 24) or RainScale.STEPS.first { it.first == threshold }.second
            canvas.drawRect(x - width - 20, y - 13, x - width - 6, y - 1, swatch)
            x -= width + 34
        }
    }

    private fun credits(view: LevelView): String = when (view.level.key) {
        Planner.BASEL_CITY -> "Data: MeteoSwiss   Map: © OpenStreetMap contributors"
        Planner.GREATER_BASEL -> "Data: MeteoSwiss, DWD, Open-Meteo   Map: © OpenStreetMap contributors"
        Planner.THREE_COUNTRIES -> "Data: MeteoSwiss, DWD, SLF, Open-Meteo   Map: Natural Earth"
        Planner.SWITZERLAND -> "Data: MeteoSwiss, SLF, Open-Meteo   Map: Natural Earth"
        else -> "Data: DWD, MeteoSwiss, Open-Meteo   Map: Natural Earth"
    }

    private fun clock(time: Instant): String = time.atZone(zone).format(CLOCK)

    private fun Pixel.floats(): Pair<Float, Float> = Pair(x.toFloat(), y.toFloat())

    companion object {
        /** Map pixels per radar sample: half resolution, smoothed up when drawn. */
        private const val RAIN_STEP = 2
        private val LEGEND = listOf(0.1 to "0.1", 1.0 to "1", 4.0 to "4", 10.0 to "10", 40.0 to "40")
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        private val DAY_STAMP = DateTimeFormatter.ofPattern("HH:mm, d MMM", Locale.ENGLISH)
    }
}
