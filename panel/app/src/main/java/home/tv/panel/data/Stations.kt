package home.tv.panel.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.json.JSONArray

/** A DWD station's newest hour with a temperature. [code] is a WMO weather code, as Open-Meteo uses. */
data class DwdObservation(val time: Instant, val temperature: Double, val code: Int?, val snowDepth: Double?)

/**
 * DWD's POI observations: one semicolon CSV per station, newest hour first, about 970 stations across Europe
 * (open data, credit "Deutscher Wetterdienst"). Three header rows: English names, units, German names. Decimal
 * commas, "---" for missing.
 */
object Dwd {
    const val CREDIT = "DWD"

    fun url(code: String): String = "https://opendata.dwd.de/weather/weather_reports/poi/$code-BEOB.csv"

    private val TIME = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm")

    /** DWD's own present-weather code (1 clear .. 31 gusts) to the WMO code it means. */
    private val CODES = mapOf(
        1 to 0, 2 to 1, 3 to 2, 4 to 3, 5 to 45, 6 to 48, 7 to 61, 8 to 63, 9 to 65, 10 to 66, 11 to 67, 12 to 66,
        13 to 67, 14 to 71, 15 to 73, 16 to 75, 17 to 77, 18 to 80, 19 to 81, 20 to 66, 21 to 67, 22 to 85, 23 to 86,
        24 to 77, 25 to 77, 26 to 95, 27 to 95, 28 to 95, 29 to 96, 30 to 99,
    )

    /** Null when no row has a temperature: some stations report only every three hours, some not at all. */
    fun parse(csv: String): DwdObservation? {
        val rows = csv.lineSequence().filter { it.isNotBlank() }.map { it.split(';') }.toList()
        require(rows.size >= 3) { "no header" }
        val header = rows[0]
        fun column(name: String): Int = header.indexOf(name).also { require(it >= 0) { "no column $name" } }
        val temperature = column("dry_bulb_temperature_at_2_meter_above_ground")
        val weather = column("present_weather")
        val cloud = column("cloud_cover_total")
        val snow = column("total_snow_depth")
        fun List<String>.number(index: Int): Double? = getOrNull(index)?.takeUnless { it == "---" || it.isBlank() }?.replace(',', '.')?.toDouble()
        val row = rows.drop(3).firstOrNull { it.number(temperature) != null } ?: return null
        return DwdObservation(
            time = LocalDateTime.parse("${row[0]} ${row[1]}", TIME).toInstant(ZoneOffset.UTC),
            temperature = row.number(temperature)!!,
            code = wmoCode(row.number(weather), row.number(cloud)),
            snowDepth = row.number(snow),
        )
    }

    fun wmoCode(weather: Double?, cloudPercent: Double?): Int? {
        weather?.toInt()?.let { CODES[it] }?.let { return it }
        val cloud = cloudPercent ?: return null
        return when {
            cloud > 100 -> 45 // 113 %: sky obscured, which is fog
            cloud < 13 -> 0
            cloud < 40 -> 1
            cloud < 80 -> 2
            else -> 3
        }
    }
}

/** An SLF IMIS station's snow depth, measured every half hour. */
data class SnowDepth(val time: Instant, val centimetres: Double)

/** The SLF's IMIS measurement API (open data, credit "WSL Institute for Snow and Avalanche Research SLF"). */
object Slf {
    const val CREDIT = "SLF"

    fun url(code: String): String = "https://measurement-api.slf.ch/public/api/imis/station/$code/measurements"

    /** The newest half hour with a snow depth, or null. */
    fun parse(json: String): SnowDepth? {
        val records = JSONArray(json)
        return (0 until records.length()).map { records.getJSONObject(it) }
            .filter { !it.isNull("HS") && it.has("HS") }
            .maxByOrNull { it.getString("measure_date") }
            ?.let { SnowDepth(Instant.parse(it.getString("measure_date")), it.getDouble("HS")) }
    }
}
