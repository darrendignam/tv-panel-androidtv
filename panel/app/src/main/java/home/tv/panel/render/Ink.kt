package home.tv.panel.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** The panel's text colours: crisp on black, no shadows, as on the rest of Home. */
object Shade {
    val WHITE = Color.rgb(255, 255, 255)
    val SOFT = Color.rgb(200, 200, 200)
    val DIM = Color.rgb(140, 140, 140)
    val RULE = Color.rgb(55, 55, 55)
}

enum class Across { LEFT, CENTER, RIGHT }

/** Where y sits on the text: its baseline, the top of its ascenders, its middle, or the bottom of its descenders. */
enum class Down { BASELINE, TOP, MIDDLE, BOTTOM }

/** Outfit, the launcher's font, at any weight its variable axis allows (100 to 500), and the weather icons. */
class Ink(private val assets: AssetManager) {
    private val typefaces = mutableMapOf<Int, Typeface>()
    private val paints = mutableMapOf<Triple<Int, Float, Int>, Paint>()
    private val icons = mutableMapOf<String, Bitmap>()
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun paint(size: Float, weight: Int = 400, colour: Int = Shade.WHITE): Paint = paints.getOrPut(Triple(weight, size, colour)) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typefaces.getOrPut(weight) {
                Typeface.Builder(assets, FONT).setFontVariationSettings("'wght' $weight").build()
            }
            textSize = size
            color = colour
        }
    }

    fun icon(name: String): Bitmap = icons.getOrPut(name) {
        val known = runCatching { assets.open("icons/$name.png") }.getOrElse { assets.open("icons/$FALLBACK_ICON.png") }
        known.use { BitmapFactory.decodeStream(it) } ?: throw IllegalStateException("icon $name does not decode")
    }

    /** The icon fitted into a [size] square, centred on [cx], [cy]; returns its drawn width. */
    fun drawIcon(canvas: Canvas, name: String, cx: Float, cy: Float, size: Float): Float {
        val bitmap = icon(name)
        val scale = size / maxOf(bitmap.width, bitmap.height)
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        canvas.drawBitmap(bitmap, null, RectF(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2), iconPaint)
        return width
    }

    fun text(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, across: Across = Across.LEFT, down: Down = Down.BASELINE) {
        val metrics = paint.fontMetrics
        val baseline = when (down) {
            Down.BASELINE -> y
            Down.TOP -> y - metrics.ascent
            Down.MIDDLE -> y - (metrics.ascent + metrics.descent) / 2
            Down.BOTTOM -> y - metrics.descent
        }
        val left = when (across) {
            Across.LEFT -> x
            Across.CENTER -> x - paint.measureText(text) / 2
            Across.RIGHT -> x - paint.measureText(text)
        }
        canvas.drawText(text, left, baseline, paint)
    }

    /**
     * At most [lines] lines no wider than [width], the last one ending in an ellipsis when the text did not fit. A
     * word longer than a whole line ("Kehrsiten-Bürgenstock" in a narrow column) is cut short with an ellipsis.
     */
    fun wrap(text: String, paint: Paint, width: Float, lines: Int): List<String> {
        val words = text.split(' ').filter { it.isNotEmpty() }
        val result = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) <= width) {
                line = candidate
                continue
            }
            if (line.isNotEmpty()) result += line
            line = word
            if (result.size == lines) break
        }
        if (result.size < lines && line.isNotEmpty()) result += line
        if (result.isNotEmpty() && result.joinToString(" ") != words.joinToString(" ")) {
            var last = result.last()
            while (paint.measureText("$last…") > width && ' ' in last) last = last.substringBeforeLast(' ')
            result[result.size - 1] = "$last…"
        }
        return result.map { cut(it, paint, width) }
    }

    private fun cut(line: String, paint: Paint, width: Float): String {
        if (paint.measureText(line) <= width) return line
        var kept = line.removeSuffix("…")
        while (kept.isNotEmpty() && paint.measureText("$kept…") > width) kept = kept.dropLast(1)
        return "$kept…"
    }

    companion object {
        const val FONT = "fonts/outfit.ttf"
        private const val FALLBACK_ICON = "cloudy"

        /** A WMO weather code as a Meteocons icon name. */
        fun iconFor(code: Int?, day: Boolean): String {
            val time = if (day) "day" else "night"
            return when {
                code == null -> "cloudy"
                code == 0 -> "clear-$time"
                code == 1 || code == 2 -> "partly-cloudy-$time"
                code == 3 -> "overcast-$time"
                code == 45 || code == 48 -> "fog-$time"
                code in 51..57 -> "drizzle"
                code == 66 || code == 67 -> "sleet"
                code in 61..65 -> "rain"
                code in 80..82 -> "partly-cloudy-$time-rain"
                code in 71..77 -> "snow"
                code == 85 || code == 86 -> "partly-cloudy-$time-snow"
                code >= 95 -> "thunderstorms-rain"
                else -> "cloudy"
            }
        }

        fun degrees(value: Double?): String = value?.let { "${Math.round(it)}°" } ?: "–"
    }
}
