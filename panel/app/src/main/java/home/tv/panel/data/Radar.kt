package home.tv.panel.data

import java.io.IOException
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.math.ceil
import kotlin.math.floor

class RadarFormatException(message: String) : IOException(message)

/** Rain rates in mm/h for a box of 1 km cells, rows north to south; NaN outside the radars' reach. */
class RadarWindow(
    val time: Instant,
    val westEast: Double,
    val northNorth: Double,
    val columns: Int,
    val rows: Int,
    private val rates: FloatArray,
) {
    init {
        require(rates.size == columns * rows) { "${rates.size} rates for $columns x $rows cells" }
    }

    fun rate(column: Int, row: Int): Float = rates[row * columns + column]

    fun wettest(): Float = rates.filterNot { it.isNaN() }.maxOrNull() ?: 0f
}

/**
 * MeteoSwiss PRECIP (RZC): the radar composite of rain rate every 5 minutes, 1 km cells on the Swiss LV95 grid,
 * open data under CC BY 4.0.
 *
 * The files are ODIM HDF5 whose one gzip chunk holds the whole 640 x 710 grid as big-endian float64 mm/h. No
 * HDF5 library is small enough for a TV app, so [gridBytes] finds that chunk by trying each zlib header in the file
 * and keeping the stream that inflates to exactly the grid's size. A change in MeteoSwiss's layout fails that check
 * with a [RadarFormatException] instead of drawing the wrong rain.
 */
class Radar(private val fetch: suspend (url: String) -> ByteArray) {
    /** The newest published file's cells covering [box], trying a few slots back while the newest is not out yet. */
    suspend fun latest(now: Instant, box: Lv95Box): RadarWindow {
        val failures = mutableListOf<String>()
        for (slot in latestSlots(now)) {
            try {
                return window(fetch(fileUrl(slot)), slot, box)
            } catch (missing: FetchException.HttpStatus) {
                failures += "${slot}: HTTP ${missing.code}"
            }
        }
        throw RadarFormatException("no radar file in the last $TRIES slots: ${failures.joinToString("; ")}")
    }

    companion object {
        const val COLUMNS = 710
        const val ROWS = 640
        const val CELL_M = 1000.0
        /** LV95 of the grid's north-west corner; row 0 is the north edge. */
        const val WEST_EAST = 2_255_000.0
        const val NORTH_NORTH = 1_480_000.0
        const val GRID_BYTES = COLUMNS * ROWS * 8
        const val BASE_URL = "https://data.geo.admin.ch/ch.meteoschweiz.ogd-radar-precip"
        const val CREDIT = "MeteoSwiss"
        private const val PUBLISH_DELAY_MINUTES = 3L
        private const val TRIES = 4
        const val MAX_FILE_BYTES = 2 shl 20
        private val STAMP = DateTimeFormatter.ofPattern("yyDDDHHmm").withZone(ZoneOffset.UTC)
        private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

        fun fileUrl(time: Instant): String = "$BASE_URL/${DAY.format(time)}-ch/rzc${STAMP.format(time)}vl.001.h5"

        /** The newest five-minute slots that may be published by [now], newest first. */
        fun latestSlots(now: Instant): List<Instant> {
            val ready = now.minus(PUBLISH_DELAY_MINUTES, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
            val slot = ready.minus(ready.atZone(ZoneOffset.UTC).minute % 5L, ChronoUnit.MINUTES)
            return List(TRIES) { slot.minus(5L * it, ChronoUnit.MINUTES) }
        }

        fun gridBytes(h5: ByteArray): ByteArray {
            val grid = ByteArray(GRID_BYTES)
            for (start in 0 until h5.size - 1) {
                val first = h5[start].toInt() and 0xFF
                val second = h5[start + 1].toInt() and 0xFF
                if (first != 0x78 || (first shl 8 or second) % 31 != 0) continue
                val inflater = Inflater()
                try {
                    inflater.setInput(h5, start, h5.size - start)
                    val count = inflater.inflate(grid)
                    if (count == GRID_BYTES && inflater.finished()) return grid
                } catch (notZlib: DataFormatException) {
                    continue
                } finally {
                    inflater.end()
                }
            }
            throw RadarFormatException("no zlib stream of $GRID_BYTES bytes in a ${h5.size} byte file")
        }

        /** The cells covering [box], with one cell to spare on each side so the edges blend. */
        fun window(h5: ByteArray, time: Instant, box: Lv95Box): RadarWindow {
            val grid = ByteBuffer.wrap(gridBytes(h5))
            val firstColumn = maxOf(0, floor((box.west - WEST_EAST) / CELL_M).toInt() - 1)
            val lastColumn = minOf(COLUMNS - 1, ceil((box.east - WEST_EAST) / CELL_M).toInt() + 1)
            val firstRow = maxOf(0, floor((NORTH_NORTH - box.north) / CELL_M).toInt() - 1)
            val lastRow = minOf(ROWS - 1, ceil((NORTH_NORTH - box.south) / CELL_M).toInt() + 1)
            val columns = lastColumn - firstColumn + 1
            val rows = lastRow - firstRow + 1
            val rates = FloatArray(columns * rows)
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val value = grid.getDouble(((firstRow + row) * COLUMNS + firstColumn + column) * 8)
                    if (value < 0) throw RadarFormatException("negative rain rate at row ${firstRow + row}")
                    rates[row * columns + column] = value.toFloat()
                }
            }
            return RadarWindow(time, WEST_EAST + firstColumn * CELL_M, NORTH_NORTH - firstRow * CELL_M, columns, rows, rates)
        }
    }
}

/** An LV95 box in metres. */
data class Lv95Box(val west: Double, val south: Double, val east: Double, val north: Double) {
    companion object {
        /** The box a local map level shows. */
        fun of(level: Level): Lv95Box {
            val southWest = Lv95.of(level.location(Pixel(0.0, level.height.toDouble())))
            val northEast = Lv95.of(level.location(Pixel(level.width.toDouble(), 0.0)))
            return Lv95Box(southWest.east, southWest.north, northEast.east, northEast.north)
        }
    }
}
