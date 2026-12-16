package home.tv.panel.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONObject

/** One hour: [code] is the WMO weather code, [rainChance] in percent (null past the models that give it). */
data class HourForecast(val time: LocalDateTime, val temperature: Double, val code: Int, val day: Boolean, val rainChance: Int?, val precipitation: Double)

data class DayForecast(val date: LocalDate, val high: Double, val low: Double, val code: Int, val precipitation: Double, val rainChance: Int?)

/** Hourly and daily forecasts for the place called [place], in its local time, which is [offset] from UTC. */
data class Forecast(val place: String, val offset: ZoneOffset, val hours: List<HourForecast>, val days: List<DayForecast>) {
    /** The [count] whole hours after [now]. */
    fun nextHours(now: LocalDateTime, count: Int = 8): List<HourForecast> = hours.filter { it.time.isAfter(now) }.take(count)

    fun daysFrom(today: LocalDate, count: Int = 5): List<DayForecast> = days.filter { !it.date.isBefore(today) }.take(count)
}

/** A model's weather now at a place; [snowDepth] in cm when asked for. */
data class Current(val temperature: Double?, val code: Int?, val day: Boolean, val snowDepth: Double?)

/**
 * Open-Meteo's forecast API: no key, free for non-commercial use, attribution required. Its best-match forecast
 * leans on MeteoSwiss's ICON-CH models for Switzerland; [SWISS_MODEL] asks for ICON-CH1 by name.
 */
object OpenMeteo {
    const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    const val CREDIT = "Open-Meteo"
    const val SWISS_MODEL = "meteoswiss_icon_ch1"

    fun forecastUrl(point: Point): String =
        "$FORECAST?latitude=${point.latitude}&longitude=${point.longitude}" +
            "&hourly=temperature_2m,weather_code,is_day,precipitation_probability,precipitation" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max" +
            "&timezone=auto&forecast_days=6"

    /** Many places in one request, answered in the order given. */
    fun currentUrl(points: List<Point>, model: String?, snow: Boolean): String {
        require(points.isNotEmpty()) { "no places" }
        val latitudes = points.joinToString(",") { "%.4f".format(java.util.Locale.ROOT, it.latitude) }
        val longitudes = points.joinToString(",") { "%.4f".format(java.util.Locale.ROOT, it.longitude) }
        val fields = "temperature_2m,weather_code,is_day" + if (snow) ",snow_depth" else ""
        return "$FORECAST?latitude=$latitudes&longitude=$longitudes&current=$fields&timezone=auto" + (model?.let { "&models=$it" } ?: "")
    }

    fun parseForecast(json: String, place: String): Forecast {
        val answer = JSONObject(json)
        val hourly = answer.getJSONObject("hourly")
        val hourTimes = hourly.getJSONArray("time")
        val temperatures = hourly.getJSONArray("temperature_2m")
        val hours = (0 until hourTimes.length()).filter { !temperatures.isNull(it) }.map { index ->
            HourForecast(
                time = LocalDateTime.parse(hourTimes.getString(index)),
                temperature = temperatures.getDouble(index),
                code = hourly.getJSONArray("weather_code").getInt(index),
                day = hourly.getJSONArray("is_day").getInt(index) == 1,
                rainChance = hourly.getJSONArray("precipitation_probability").intOrNull(index),
                precipitation = hourly.getJSONArray("precipitation").optDouble(index, 0.0).takeUnless(Double::isNaN) ?: 0.0,
            )
        }
        val daily = answer.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val highs = daily.getJSONArray("temperature_2m_max")
        val days = (0 until dates.length()).filter { !highs.isNull(it) }.map { index ->
            DayForecast(
                date = LocalDate.parse(dates.getString(index)),
                high = highs.getDouble(index),
                low = daily.getJSONArray("temperature_2m_min").getDouble(index),
                code = daily.getJSONArray("weather_code").getInt(index),
                precipitation = daily.getJSONArray("precipitation_sum").optDouble(index, 0.0).takeUnless(Double::isNaN) ?: 0.0,
                rainChance = daily.getJSONArray("precipitation_probability_max").intOrNull(index),
            )
        }
        require(hours.isNotEmpty() && days.isNotEmpty()) { "empty forecast" }
        return Forecast(place, ZoneOffset.ofTotalSeconds(answer.getInt("utc_offset_seconds")), hours, days)
    }

    /** One answer per place: an object for a single place, an array for several. */
    fun parseCurrent(json: String, expected: Int): List<Current> {
        val answers = if (expected == 1) listOf(JSONObject(json)) else JSONArray(json).let { array -> List(array.length()) { array.getJSONObject(it) } }
        require(answers.size == expected) { "${answers.size} answers for $expected places" }
        return answers.map { answer ->
            val current = answer.getJSONObject("current")
            Current(
                temperature = current.optDouble("temperature_2m").takeUnless(Double::isNaN),
                code = if (current.isNull("weather_code")) null else current.optInt("weather_code"),
                day = current.optInt("is_day", 1) == 1,
                snowDepth = current.optDouble("snow_depth").takeUnless(Double::isNaN)?.times(100),
            )
        }
    }

    private fun JSONArray.intOrNull(index: Int): Int? = if (isNull(index)) null else getInt(index)
}
