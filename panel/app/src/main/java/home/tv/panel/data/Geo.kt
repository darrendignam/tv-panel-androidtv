package home.tv.panel.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray

data class Point(val latitude: Double, val longitude: Double)

/** A position on a map, in the map's own pixels: x to the right, y down. */
data class Pixel(val x: Double, val y: Double)

enum class Projection {
    /** Equirectangular around the centre: plenty for a few hundred km. */
    LOCAL,

    /** Lambert azimuthal equal-area, for a continent. */
    LAEA,
}

/**
 * One zoom level of the map, as tools/geo.py defines it and tools/basemaps.py writes into assets/maps/levels.json:
 * the base map was drawn for exactly these numbers, so a station lands on the pixel the map expects.
 */
data class Level(
    val key: String,
    val title: String,
    val centre: Point,
    val heightKm: Double,
    val projection: Projection,
    val width: Int,
    val height: Int,
) {
    val pixelsPerKm: Double get() = height / heightKm

    /** East and north of the centre, in km. */
    fun projectKm(point: Point): Pair<Double, Double> = when (projection) {
        Projection.LOCAL -> Pair(
            (point.longitude - centre.longitude) * cos(radians(centre.latitude)) * KM_PER_DEGREE,
            (point.latitude - centre.latitude) * KM_PER_DEGREE,
        )
        Projection.LAEA -> {
            val phi0 = radians(centre.latitude)
            val lambda0 = radians(centre.longitude)
            val phi = radians(point.latitude)
            val lambda = radians(point.longitude)
            val cosC = sin(phi0) * sin(phi) + cos(phi0) * cos(phi) * cos(lambda - lambda0)
            val k = sqrt(2 / max(1e-9, 1 + cosC))
            Pair(
                EARTH_RADIUS_KM * k * cos(phi) * sin(lambda - lambda0),
                EARTH_RADIUS_KM * k * (cos(phi0) * sin(phi) - sin(phi0) * cos(phi) * cos(lambda - lambda0)),
            )
        }
    }

    fun pixel(point: Point): Pixel {
        val (east, north) = projectKm(point)
        return Pixel(width / 2.0 + east * pixelsPerKm, height / 2.0 - north * pixelsPerKm)
    }

    fun contains(point: Point, margin: Double = 0.0): Boolean {
        val (x, y) = pixel(point)
        return x in margin..(width - margin) && y in margin..(height - margin)
    }

    /** Where a pixel lies on the earth; only the local projection needs this (for the radar's box). */
    fun location(pixel: Pixel): Point {
        check(projection == Projection.LOCAL) { "no inverse for $projection" }
        val east = (pixel.x - width / 2.0) / pixelsPerKm
        val north = (height / 2.0 - pixel.y) / pixelsPerKm
        return Point(
            centre.latitude + north / KM_PER_DEGREE,
            centre.longitude + east / (KM_PER_DEGREE * cos(radians(centre.latitude))),
        )
    }

    companion object {
        const val EARTH_RADIUS_KM = 6371.0088
        val KM_PER_DEGREE = PI * EARTH_RADIUS_KM / 180

        fun parseAll(json: String): List<Level> {
            val array = JSONArray(json)
            return List(array.length()) { index ->
                val level = array.getJSONObject(index)
                Level(
                    key = level.getString("key"),
                    title = level.getString("title"),
                    centre = Point(level.getDouble("latitude"), level.getDouble("longitude")),
                    heightKm = level.getDouble("heightKm"),
                    projection = Projection.valueOf(level.getString("projection").uppercase()),
                    width = level.getInt("width"),
                    height = level.getInt("height"),
                )
            }
        }
    }
}

private fun radians(degrees: Double): Double = degrees * PI / 180

fun distanceKm(a: Point, b: Point): Double =
    hypot((b.latitude - a.latitude) * 111.2, (b.longitude - a.longitude) * 111.2 * cos(radians((a.latitude + b.latitude) / 2)))

/** Swiss LV95 coordinates, in metres. swisstopo's approximate formulas: about a metre off, far finer than needed. */
data class Lv95(val east: Double, val north: Double) {
    fun toWgs84(): Point {
        val y = (east - 2_600_000) / 1e6
        val x = (north - 1_200_000) / 1e6
        val longitude = (2.6779094 + 4.728982 * y + 0.791484 * y * x + 0.1306 * y * x * x - 0.0436 * y * y * y) * 100 / 36
        val latitude = (16.9023892 + 3.238272 * x - 0.270978 * y * y - 0.002528 * x * x - 0.0447 * y * y * x - 0.0140 * x * x * x) * 100 / 36
        return Point(latitude, longitude)
    }

    companion object {
        fun of(point: Point): Lv95 {
            val phi = (point.latitude * 3600 - 169028.66) / 10000
            val lambda = (point.longitude * 3600 - 26782.5) / 10000
            return Lv95(
                2600072.37 + 211455.93 * lambda - 10938.51 * lambda * phi - 0.36 * lambda * phi * phi - 44.54 * lambda * lambda * lambda,
                1200147.07 + 308807.95 * phi + 3745.25 * lambda * lambda + 76.63 * phi * phi - 194.56 * lambda * lambda * phi +
                    119.79 * phi * phi * phi,
            )
        }
    }
}
