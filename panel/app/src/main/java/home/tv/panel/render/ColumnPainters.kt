package home.tv.panel.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import home.tv.panel.data.Forecast
import home.tv.panel.data.Headline
import home.tv.panel.data.News
import home.tv.panel.panel.Departures
import home.tv.panel.panel.Direction
import home.tv.panel.panel.LiveBoard
import home.tv.panel.panel.Phase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Each news column page's own heading: it slides in with the page, as news and departures take turns. */
private const val HEADING = 58f

private fun Ink.heading(canvas: Canvas, text: String, width: Float) {
    val paint = paint(30f, 500)
    text(canvas, wrap(text, paint, width, 1).firstOrNull() ?: text, 0f, 4f, paint, down = Down.TOP)
}

/** The forecast column: the place, then the next 8 hours or the next 5 days, in the place's own time. */
class ForecastPainter(private val ink: Ink) {
    fun draw(canvas: Canvas, forecast: Forecast?, place: String, phase: Phase, width: Float, height: Float, now: Instant) {
        val title = ink.paint(30f, 500)
        ink.text(canvas, ink.wrap(place, title, width, 1).firstOrNull() ?: place, 0f, 4f, title, down = Down.TOP)
        ink.text(canvas, if (phase == Phase.DAYS) "Next 5 days" else "Next 8 hours", 0f, 44f, ink.paint(19f, 400, Shade.DIM), down = Down.TOP)
        if (forecast == null) {
            ink.text(canvas, "No forecast right now", 0f, HEADER + 20, ink.paint(22f, 400, Shade.DIM), down = Down.TOP)
            return
        }
        val local = now.atOffset(forecast.offset)
        if (phase == Phase.DAYS) drawDays(canvas, forecast, width, height, local.toLocalDate())
        else drawHours(canvas, forecast, width, height, local.toLocalDateTime())
    }

    private fun drawHours(canvas: Canvas, forecast: Forecast, width: Float, height: Float, now: java.time.LocalDateTime) {
        val hours = forecast.nextHours(now)
        val row = (height - HEADER) / HOURS
        val time = ink.paint(24f, 400, Shade.SOFT)
        val degrees = ink.paint(28f, 500)
        for ((index, hour) in hours.withIndex()) {
            val cy = HEADER + index * row + row / 2
            ink.text(canvas, hour.time.format(CLOCK), 0f, cy, time, down = Down.MIDDLE)
            ink.drawIcon(canvas, Ink.iconFor(hour.code, hour.day), 118f, cy, 44f)
            ink.text(canvas, Ink.degrees(hour.temperature), 170f, cy, degrees, down = Down.MIDDLE)
            val chance = hour.rainChance ?: 0
            if (chance > 0) {
                val text = "$chance%" + if (hour.precipitation > 0) "  %.1f mm".format(Locale.ROOT, hour.precipitation) else ""
                ink.text(canvas, text, width, cy, ink.paint(19f, 400, if (chance >= 30) Shade.SOFT else Shade.DIM), Across.RIGHT, Down.MIDDLE)
            }
        }
    }

    private fun drawDays(canvas: Canvas, forecast: Forecast, width: Float, height: Float, today: java.time.LocalDate) {
        val days = forecast.daysFrom(today)
        val row = (height - HEADER) / DAYS
        val name = ink.paint(26f, 400)
        val high = ink.paint(30f, 500)
        val low = ink.paint(26f, 400, Shade.DIM)
        val rain = ink.paint(19f, 400, Shade.SOFT)
        for ((index, day) in days.withIndex()) {
            val cy = HEADER + index * row + row / 2
            ink.text(canvas, if (day.date == today) "Today" else day.date.format(WEEKDAY), 0f, cy, name, down = Down.MIDDLE)
            ink.drawIcon(canvas, Ink.iconFor(day.code, true), 123f, cy, 62f)
            ink.text(canvas, Ink.degrees(day.high), 176f, cy, high, down = Down.MIDDLE)
            ink.text(canvas, Ink.degrees(day.low), 236f, cy, low, down = Down.MIDDLE)
            if (day.precipitation >= 0.1) {
                val amount = if (day.precipitation >= 1) "${Math.round(day.precipitation)} mm" else "%.1f mm".format(Locale.ROOT, day.precipitation)
                ink.text(canvas, amount, width, cy, rain, Across.RIGHT, Down.MIDDLE)
            }
        }
    }

    private companion object {
        const val HEADER = 86f
        const val HOURS = 8
        const val DAYS = 5
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
    }
}

/** The news column's headline pages, each under its "News" heading, sliding past one after another. */
class NewsPainter(private val ink: Ink) {
    private val title: Paint get() = ink.paint(22f, 400)
    private val meta: Paint get() = ink.paint(16f, 400, Shade.DIM)

    /** Splits [headlines] into pages that each fit [height] under the heading: every headline appears once, in order. */
    fun pages(headlines: List<Headline>, width: Float, height: Float): List<List<Headline>> {
        val pages = mutableListOf<MutableList<Headline>>()
        val room = height - HEADING
        var used = room
        for (headline in headlines) {
            val itemHeight = itemHeight(headline, width)
            if (used + itemHeight > room) {
                pages += mutableListOf<Headline>()
                used = 0f
            }
            pages.last() += headline
            used += itemHeight
        }
        return pages
    }

    fun drawPage(canvas: Canvas, page: List<Headline>, width: Float, now: Instant) {
        ink.heading(canvas, "News", width)
        var y = HEADING
        val rule = Paint().apply { color = Shade.RULE }
        for (headline in page) {
            val lines = ink.wrap(headline.title, title, width, TITLE_LINES)
            ink.text(canvas, "${headline.topic.uppercase(Locale.ROOT)}  ·  ${headline.source}  ·  ${News.ago(headline.published, now)}", 0f, y, meta, down = Down.TOP)
            lines.forEachIndexed { index, line -> ink.text(canvas, line, 0f, y + META + index * LINE, title, down = Down.TOP) }
            y += itemHeight(lines.size)
            canvas.drawRect(0f, y - 8, width, y - 7, rule)
        }
    }

    private fun itemHeight(headline: Headline, width: Float): Float = itemHeight(ink.wrap(headline.title, title, width, TITLE_LINES).size)

    private fun itemHeight(lines: Int): Float = META + lines * LINE + 14

    private companion object {
        const val TITLE_LINES = 3
        const val META = 24f
        const val LINE = 28f
    }
}

/**
 * The departures page: the stop, then a row per direction with its line and what runs it, where it goes next, how
 * soon it leaves, and the clock times behind that countdown. A list longer than a page is drawn on a taller one that
 * the widget pans down ([pan]); rows past [MAX_PAN] are left out, the latest first.
 */
class DeparturesPainter(private val ink: Ink, private val zone: ZoneId) {
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Shade.WHITE }
    private val rule = Paint().apply { color = Shade.RULE }
    private val symbols = TransitSymbols(Shade.SOFT)

    fun draw(canvas: Canvas, live: LiveBoard, directions: List<Direction>, width: Float, height: Float, now: Instant) {
        val stop = live.board.stop
        ink.heading(canvas, stop.shortName, width)
        ink.text(canvas, "DEPARTURES  ·  ${Departures.stamp(live.fetched, now, zone)}", 0f, HEADING, ink.paint(16f, 400, Shade.DIM), down = Down.TOP)
        if (directions.isEmpty()) {
            ink.text(canvas, "No departures right now", 0f, TOP, ink.paint(22f, 400, Shade.DIM), down = Down.TOP)
            return
        }
        val shown = directions.take(rows(height))
        val number = ink.paint(22f, 500, Color.BLACK)
        val textLeft = shown.maxOf { plateWidth(it.badge, number) } + GAP
        val place = ink.paint(22f, 400)
        val soon = ink.paint(30f, 500)
        val detail = ink.paint(17f, 400, Shade.SOFT)
        for ((index, direction) in shown.withIndex()) {
            val top = TOP + index * ROW
            val middle = top + LINE_MIDDLE
            val plateRight = plateWidth(direction.badge, number)
            canvas.drawRoundRect(RectF(0f, middle - BADGE_HEIGHT / 2, plateRight, middle + BADGE_HEIGHT / 2), 6f, 6f, plate)
            ink.text(canvas, direction.badge, plateRight / 2, middle, number, Across.CENTER, Down.MIDDLE)
            symbols.draw(canvas, direction.kind, plateRight / 2, top + SYMBOL_MIDDLE, SYMBOL)
            val countdown = Departures.countdown(direction.departures.first().expected, now, zone)
            ink.text(canvas, countdown, width, middle, soon, Across.RIGHT, Down.MIDDLE)
            val room = width - textLeft - soon.measureText(countdown) - GAP
            ink.text(canvas, ink.wrap(stop.local(direction.destination), place, room, 1).firstOrNull().orEmpty(), textLeft, middle, place, down = Down.MIDDLE)
            ink.text(canvas, ink.wrap(Departures.detail(direction, now, zone), detail, width - textLeft, 1).firstOrNull().orEmpty(), textLeft, top + DETAIL, detail, down = Down.TOP)
            canvas.drawRect(0f, top + ROW - 14, width, top + ROW - 13, rule)
        }
    }

    /** The line number in black on a white plate, as on the stop's own display, at least as wide as a two-digit bus's. */
    private fun plateWidth(badge: String, number: Paint): Float = maxOf(BADGE_WIDTH, number.measureText(badge) + 16)

    companion object {
        /**
         * Quarter pages the list may run past the first: the widget has a panning layout for each (panel_pan_N).
         * Quarters, so a list a row too long does not end on half a page of black.
         */
        const val MAX_PAN = 8
        private const val TOP = HEADING + 40
        private const val ROW = 96f
        private const val LINE_MIDDLE = 18f
        private const val DETAIL = 42f
        private const val SYMBOL_MIDDLE = 58f
        private const val SYMBOL = 26f
        private const val BADGE_WIDTH = 50f
        private const val BADGE_HEIGHT = 34f
        private const val GAP = 14f

        /** How many direction rows fit a page [height] tall, under the heading and the stamp. */
        fun rows(height: Float): Int = ((height - TOP) / ROW).toInt().coerceAtLeast(0)

        /** The quarter pages [directions] rows run past one page [page] tall, at most [MAX_PAN]. */
        fun pan(directions: Int, page: Float): Int {
            val past = TOP + directions * ROW - page
            return if (past <= 0) 0 else Math.ceil((past / (page / 4)).toDouble()).toInt().coerceAtMost(MAX_PAN)
        }

        /** The page drawn for [pan] quarter pages more than one [page]. */
        fun height(page: Float, pan: Int): Float = page * (4 + pan) / 4
    }
}
