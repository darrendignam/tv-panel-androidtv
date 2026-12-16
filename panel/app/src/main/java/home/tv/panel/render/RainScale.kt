package home.tv.panel.render

import home.tv.panel.data.RadarWindow
import kotlin.math.log10

/**
 * The radar's colours: blues for drizzle, through green and yellow, to red and violet. Rates are interpolated on a
 * log scale and only then sorted into classes, so the classes meet in clean contours rather than 1 km blocks.
 */
object RainScale {
    /** mm/h from which each colour applies, as 0xRRGGBB. */
    val STEPS = listOf(
        0.1 to 0x4678EB, 0.5 to 0x1EAAFF, 1.0 to 0x00D7E6, 2.0 to 0x00DC6E, 4.0 to 0xAAE600,
        6.0 to 0xFFE100, 10.0 to 0xFF8C00, 20.0 to 0xFF2800, 40.0 to 0xE60096, 70.0 to 0xAA46FF,
    )
    /** Streets stay visible under the rain. */
    const val ALPHA = 175
    const val DRY = 0.1
    private const val PER_DECADE = 60.0

    /** 0 for dry or unknown, then 1 at 0.1 mm/h and [PER_DECADE] more for each tenfold. */
    fun level(rate: Float): Double = if (rate.isNaN() || rate < DRY) 0.0 else 1 + PER_DECADE * log10(rate / DRY)

    /** ARGB for an interpolated level; transparent below the first class. */
    fun colour(level: Double): Int {
        if (level < 1) return 0
        val rate = DRY * Math.pow(10.0, (level - 1) / PER_DECADE)
        val rgb = STEPS.last { rate >= it.first }.second
        return (ALPHA shl 24) or rgb
    }

    /**
     * ARGB pixels, [width] x [height], for a map area whose top-left corner sits at cell coordinates
     * ([left], [top]) with [cellsPerPixel] cells per pixel: bilinear between cell centres, clamped at the edges.
     */
    fun pixels(window: RadarWindow, left: Double, top: Double, cellsPerPixelX: Double, cellsPerPixelY: Double, width: Int, height: Int): IntArray {
        if (window.columns < 2 || window.rows < 2) return IntArray(width * height)
        val levels = DoubleArray(window.columns * window.rows) { level(window.rate(it % window.columns, it / window.columns)) }
        fun at(column: Int, row: Int) = levels[row * window.columns + column]
        val maxColumn = window.columns - 1.001
        val maxRow = window.rows - 1.001
        return IntArray(width * height) { index ->
            val column = (left + (index % width + 0.5) * cellsPerPixelX - 0.5).coerceIn(0.0, maxColumn)
            val row = (top + (index / width + 0.5) * cellsPerPixelY - 0.5).coerceIn(0.0, maxRow)
            val c = column.toInt()
            val r = row.toInt()
            val fc = column - c
            val fr = row - r
            val upper = at(c, r) * (1 - fc) + at(c + 1, r) * fc
            val lower = at(c, r + 1) * (1 - fc) + at(c + 1, r + 1) * fc
            colour(upper * (1 - fr) + lower * fr)
        }
    }
}
