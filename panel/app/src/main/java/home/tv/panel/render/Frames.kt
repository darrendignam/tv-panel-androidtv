package home.tv.panel.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import home.tv.panel.panel.Departures
import home.tv.panel.panel.Cycle
import home.tv.panel.panel.LiveBoard
import home.tv.panel.panel.PanelData
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import org.json.JSONException
import org.json.JSONObject

/**
 * The widget's size in pixels, as the launcher gave it, on a screen of [density]. The news column and the gap before
 * it are fixed in dp by panel_news.xml, so the pictures fill those views exactly; what is drawn in them is designed
 * 540 px tall and scaled to [height].
 */
data class PanelSize(val width: Int, val height: Int, val density: Float) {
    val scale: Float get() = height / DESIGN_HEIGHT
    val newsWidth: Int get() = Math.round(NEWS_DP * density)
    val frameWidth: Int get() = width - newsWidth - Math.round(NEWS_GAP_DP * density)

    companion object {
        const val DESIGN_HEIGHT = 540f
        /** Between the forecast column and the map, in design pixels. */
        const val GAP = 28f
        const val NEWS_DP = 190
        const val NEWS_GAP_DP = 14
        /** The band between the clock and the dock on a 1920 x 1080 Home. */
        val DEFAULT = PanelSize(1776, 540, 2f)
    }
}

/** One picture of the news column: a page of headlines, or the departures page. */
sealed interface ColumnItem {
    data class News(val page: Int) : ColumnItem
    data object Departures : ColumnItem
}

/**
 * What is on disk: [version] changes with every render, so the launcher never shows a cached old picture.
 * [departures] says the departures page is there, to show after every news page, and [pan] how many quarter pages
 * it runs past one ([DeparturesPainter.pan]).
 */
data class FrameSet(val version: Long, val frames: Int, val pages: Int, val departures: Boolean = false, val pan: Int = 0) {
    val column: List<ColumnItem>
        get() = when {
            !departures -> List(pages) { ColumnItem.News(it) }
            pages == 0 -> listOf(ColumnItem.Departures)
            else -> (0 until pages).flatMap { listOf(ColumnItem.News(it), ColumnItem.Departures) }
        }

    /**
     * Whether the news column needs new views: only a different order or layout does. New pictures in the same
     * places are read afresh each time a page comes round, so the page on screen is left to finish its turn.
     */
    fun columnChanged(from: FrameSet?): Boolean = from == null || from.column != column || from.pan != pan
}

/** The rendered PNGs and their manifest, written whole and renamed into place so a reader never sees half a file. */
class FrameStore(private val dir: File) {
    fun frame(index: Int) = File(dir, "frame-$index.png")
    fun page(index: Int) = File(dir, "news-$index.png")
    fun departures() = File(dir, "departures.png")

    fun read(): FrameSet? {
        val file = File(dir, MANIFEST)
        if (!file.isFile) return null
        return try {
            val json = JSONObject(file.readText())
            FrameSet(json.getLong("version"), json.getInt("frames"), json.getInt("pages"), json.optBoolean("departures", false), json.optInt("pan", 0))
        } catch (unreadable: IOException) {
            null
        } catch (broken: JSONException) {
            null
        }
    }

    /** News pages from [count] on are left from a longer earlier round: nothing shows them any more. */
    fun dropPagesFrom(count: Int) {
        var index = count
        while (page(index).delete()) index++
    }

    fun write(set: FrameSet) = replace(File(dir, MANIFEST)) {
        val json = JSONObject().put("version", set.version).put("frames", set.frames).put("pages", set.pages)
        it.writeText(json.put("departures", set.departures).put("pan", set.pan).toString())
    }

    fun save(bitmap: Bitmap, file: File) = replace(file) { target ->
        target.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG encoding failed for ${file.name}") }
    }

    private fun replace(file: File, write: (File) -> Unit) {
        dir.mkdirs()
        val temporary = File(dir, "${file.name}.tmp")
        write(temporary)
        if (!temporary.renameTo(file)) throw IOException("could not replace ${file.name} in $dir")
    }

    private companion object {
        const val MANIFEST = "manifest.json"
    }
}

/**
 * Draws every frame of the cycle, every news page and the departures page for [PanelData], one bitmap at a time to
 * keep memory low.
 */
class Renderer(assets: AssetManager, private val zone: ZoneId) {
    private val ink = Ink(assets)
    private val maps = MapPainter(assets, ink, zone)
    private val forecasts = ForecastPainter(ink)
    private val news = NewsPainter(ink)
    private val departures = DeparturesPainter(ink, zone)

    fun render(data: PanelData, size: PanelSize, store: FrameStore): FrameSet {
        val scale = size.scale
        val specs = Cycle.frames(data.views.size)
        for ((index, spec) in specs.withIndex()) {
            draw(size.frameWidth, size.height, scale, store.frame(index), store) { canvas, width ->
                val view = data.views[spec.level]
                val mapLeft = width - view.level.width
                canvas.save()
                canvas.translate(mapLeft, 0f)
                maps.draw(canvas, view, spec.level, data.views.size)
                canvas.restore()
                forecasts.draw(canvas, data.forecasts[spec.level], data.places[spec.level].name, spec.phase, mapLeft - PanelSize.GAP, PanelSize.DESIGN_HEIGHT, data.now)
            }
        }
        val pages = news.pages(data.headlines, size.newsWidth / scale, PanelSize.DESIGN_HEIGHT)
        for ((index, page) in pages.withIndex()) {
            draw(size.newsWidth, size.height, scale, store.page(index), store) { canvas, width -> news.drawPage(canvas, page, width, data.now) }
        }
        val pan = data.board?.let { renderDepartures(it, size, store, data.now) }
        if (pan == null) store.departures().delete()
        val set = FrameSet((store.read()?.version ?: 0) + 1, specs.size, pages.size, pan != null, pan ?: 0)
        store.write(set)
        store.dropPagesFrom(pages.size)
        return set
    }

    /**
     * The departures page alone, as it is also redrawn every minute between full renders: as tall as its list
     * needs, in quarter pages. Returns those quarter pages, for the layout that pans it.
     */
    fun renderDepartures(live: LiveBoard, size: PanelSize, store: FrameStore, now: Instant): Int {
        val directions = Departures.directions(live.board, now)
        val pan = DeparturesPainter.pan(directions.size, PanelSize.DESIGN_HEIGHT)
        draw(size.newsWidth, Math.round(size.height * (4 + pan) / 4f), size.scale, store.departures(), store) { canvas, width ->
            departures.draw(canvas, live, directions, width, DeparturesPainter.height(PanelSize.DESIGN_HEIGHT, pan), now)
        }
        return pan
    }

    /** A black bitmap of [width] x [height] pixels whose canvas works in design units; [block] gets the width in them. */
    private fun draw(width: Int, height: Int, scale: Float, file: File, store: FrameStore, block: (Canvas, Float) -> Unit) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            canvas.scale(scale, scale)
            block(canvas, width / scale)
            store.save(bitmap, file)
        } finally {
            bitmap.recycle()
        }
    }
}
