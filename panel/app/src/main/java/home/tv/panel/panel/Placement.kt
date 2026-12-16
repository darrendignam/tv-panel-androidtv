package home.tv.panel.panel

import home.tv.panel.data.Level
import home.tv.panel.data.Pixel
import home.tv.panel.data.Projection

/** A rectangle in map pixels. */
data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun overlaps(other: Box, pad: Double = 6.0): Boolean =
        left < other.right + pad && other.left < right + pad && top < other.bottom + pad && other.top < bottom + pad
}

/** Which side of its symbol a marker's text goes. */
enum class Side { RIGHT, LEFT }

data class Marker(val site: Site, val at: Pixel, val side: Side = Side.RIGHT)

/**
 * Where markers go on a map, in the map's design pixels (levels.json's width and height): greedy, the earlier site
 * in a list wins. A label goes right of its symbol, or left where the right is taken or runs off the map; a site
 * with neither side free, or whose label would cover a corner the map's own text owns, is left off. The footprints
 * estimate the drawn text from its length, at the [scale] the painter draws that level's markers.
 */
object Placement {
    /** Europe is dense: its markers are drawn smaller so neighbouring capitals both fit. */
    const val COMPACT = 0.85
    private const val EDGE = 6.0

    fun scale(level: Level): Double = if (level.projection == Projection.LAEA) COMPACT else 1.0

    fun weather(site: Site, at: Pixel, side: Side, scale: Double): Box {
        val label = maxOf(52.0, 9.0 * site.name.length + 12) * scale
        return if (side == Side.LEFT) Box(at.x - 34 * scale - label, at.y - 30 * scale, at.x + 30 * scale, at.y + 28 * scale)
        else Box(at.x - 30 * scale, at.y - 30 * scale, at.x + 34 * scale + label, at.y + 28 * scale)
    }

    fun snow(site: Site, at: Pixel, side: Side, scale: Double): Box {
        val label = maxOf(130.0, 8.0 * (site.name.length + 7)) * scale
        return if (side == Side.LEFT) Box(at.x - 12 * scale - label, at.y - 34 * scale, at.x + 10 * scale, at.y + 26 * scale)
        else Box(at.x - 10 * scale, at.y - 34 * scale, at.x + 12 * scale + label, at.y + 26 * scale)
    }

    /** Names are centred on their place, so either side is the same box. */
    fun name(site: Site, at: Pixel, @Suppress("UNUSED_PARAMETER") side: Side, scale: Double): Box {
        val half = (5.0 * site.name.length + 6) * scale
        return Box(at.x - half, at.y - 13 * scale, at.x + half, at.y + 13 * scale)
    }

    /** The title line, the level dots, the credits and the rain legend own these corners. */
    fun corners(level: Level): List<Box> {
        val w = level.width.toDouble()
        val h = level.height.toDouble()
        return listOf(Box(0.0, 0.0, 480.0, 50.0), Box(w - 130, 0.0, w, 50.0), Box(0.0, h - 30, 470.0, h), Box(w - 300, h - 30, w, h))
    }

    fun margin(level: Level): Double = if (level.projection == Projection.LAEA) 36.0 else 50.0

    fun place(
        level: Level,
        sites: List<Site>,
        footprint: (Site, Pixel, Side, Double) -> Box,
        limit: Int,
        taken: MutableList<Box>,
    ): List<Marker> {
        val corners = corners(level)
        val scale = scale(level)
        val chosen = mutableListOf<Marker>()
        for (site in sites) {
            if (chosen.size == limit) break
            if (!level.contains(site.point, margin(level))) continue
            val at = level.pixel(site.point)
            for (side in Side.entries) {
                val box = footprint(site, at, side, scale)
                if (box.left < EDGE || box.right > level.width - EDGE) continue
                if (corners.any { box.overlaps(it, pad = 0.0) } || taken.any { box.overlaps(it) }) continue
                chosen += Marker(site, at, side)
                taken += box
                break
            }
        }
        return chosen
    }
}
