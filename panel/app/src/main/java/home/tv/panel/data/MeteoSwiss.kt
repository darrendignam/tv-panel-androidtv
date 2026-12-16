package home.tv.panel.data

import java.time.Instant
import org.json.JSONObject

/** A SwissMetNet station with its latest values; null where the station does not measure that or it is missing. */
data class SwissStation(
    val code: String,
    val name: String,
    val point: Point,
    val altitude: Int,
    val temperature: Double? = null,
    /** mm in the last 10 minutes. */
    val rain: Double? = null,
    /** Minutes of sunshine in the last 10 minutes. */
    val sunshine: Double? = null,
    /** Total snow depth in cm, read once a day. */
    val snowDepth: Double? = null,
    val measuredAt: Instant? = null,
)

/**
 * MeteoSwiss's current measurements, as the GeoJSON layers geo.admin.ch publishes every 10 minutes (open data,
 * CC BY 4.0). Coordinates are LV95.
 */
object MeteoSwiss {
    enum class Layer(val id: String) {
        TEMPERATURE("lufttemperatur-10min"),
        RAIN("niederschlag-10min"),
        SUNSHINE("sonnenscheindauer-10min"),
        SNOW("gesamtschnee-1d"),
    }

    const val CREDIT = "MeteoSwiss"
    private const val MISSING = 99999.0

    fun url(layer: Layer): String {
        val name = "ch.meteoschweiz.messwerte-${layer.id}"
        return "https://data.geo.admin.ch/$name/${name}_en.json"
    }

    /** One value per station code, with the stations' names and places; missing values are left out. */
    data class Reading(val station: SwissStation, val value: Double?, val time: Instant?)

    fun parse(json: String): List<Reading> {
        val features = JSONObject(json).getJSONArray("features")
        return List(features.length()) { index ->
            val feature = features.getJSONObject(index)
            val properties = feature.getJSONObject("properties")
            val coordinates = feature.getJSONObject("geometry").getJSONArray("coordinates")
            val value = properties.optDouble("value", Double.NaN).takeUnless { it.isNaN() || it == MISSING }
            val time = properties.optString("reference_ts").takeIf { it.endsWith("Z") }?.let(Instant::parse)
            Reading(
                SwissStation(
                    code = feature.getString("id"),
                    name = properties.getString("station_name"),
                    point = Lv95(coordinates.getDouble(0), coordinates.getDouble(1)).toWgs84(),
                    altitude = properties.optString("altitude").toDoubleOrNull()?.toInt() ?: 0,
                ),
                value,
                time,
            )
        }
    }

    /** All stations of all layers, each with whatever values the layers had for it. */
    fun merge(layers: Map<Layer, List<Reading>>): Map<String, SwissStation> {
        val stations = mutableMapOf<String, SwissStation>()
        for ((layer, readings) in layers) {
            for (reading in readings) {
                val known = stations[reading.station.code] ?: reading.station
                stations[reading.station.code] = when (layer) {
                    Layer.TEMPERATURE -> known.copy(temperature = reading.value, measuredAt = reading.time.takeIf { reading.value != null })
                    Layer.RAIN -> known.copy(rain = reading.value)
                    Layer.SUNSHINE -> known.copy(sunshine = reading.value)
                    Layer.SNOW -> known.copy(snowDepth = reading.value)
                }
            }
        }
        return stations
    }

    /** The town a station stands for: "Basel / Binningen" is Basel. */
    fun shortName(name: String): String = name.substringBefore(" / ")
}
