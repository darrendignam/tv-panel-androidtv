package home.tv.panel.data

import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import org.json.JSONObject

/** A stop as the Swiss timetable names it, town first: "Basel, Bahnhof SBB". */
data class Stop(val id: String, val name: String) {
    /** "Basel"; null for a name without a town, such as "Zürich HB". */
    val town: String? get() = name.substringBefore(", ", "").ifEmpty { null }

    /** "Bahnhof SBB". */
    val shortName: String get() = name.substringAfter(", ")

    /** A destination in this stop's own town without the town: "Basel, Schifflände" is "Schifflände". */
    fun local(place: String): String = town?.let { place.removePrefix("$it, ") } ?: place
}

/**
 * One bus, tram, train or boat leaving the stop. [category] is the timetable's kind of service ("B", "T", "IC",
 * "BAT"); [line] its number, or a train's own number for trains without a line. [expected] is the live prognosis,
 * [scheduled] when there is none. [next] is the stop it calls at after this one, which is what tells its direction
 * apart; [platform] is null at stops without platforms.
 */
data class Departure(
    val category: String,
    val line: String,
    val destination: String,
    val next: String?,
    val platform: String?,
    val scheduled: Instant,
    val expected: Instant,
)

data class Board(val stop: Stop, val departures: List<Departure>)

/** opendata.ch's Transport API over SBB's open data: live departures for every Swiss stop, keyless. */
object Transit {
    /** Until another is chosen: the main station of the city the maps centre on. */
    val DEFAULT = Stop("8500010", "Basel SBB")
    /** About two hours of a two-line stop by day, and the next half hour of a main station. */
    const val LIMIT = 30
    private const val API = "https://transport.opendata.ch/v1"
    /** Only what the page uses: a whole board with every trip's stops and coordinates is ten times larger. */
    private val FIELDS = listOf(
        "station/id",
        "station/name",
        "stationboard/category",
        "stationboard/number",
        "stationboard/to",
        "stationboard/stop/departure",
        "stationboard/stop/platform",
        "stationboard/stop/prognosis/departure",
        "stationboard/passList/station/name",
    )
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXX")
    /** Stop numbers have seven digits ("8500010"); the API finds none for the zero-padded form some lists print. */
    private val STOP_ID = Regex("0*([1-9]\\d{6})")

    fun boardUrl(stop: Stop): String =
        "$API/stationboard?id=${encode(stop.id)}&limit=$LIMIT" + FIELDS.joinToString("") { "&fields%5B%5D=$it" }

    fun stopsUrl(query: String): String = "$API/locations?query=${encode(query.trim())}&type=station"

    /** Typed into the stop search, a number is a stop's ID rather than part of its name: the ID as the API takes it. */
    fun stopId(text: String): String? = STOP_ID.matchEntire(text.trim())?.groupValues?.get(1)

    /** The stop an ID names, through the board with nothing but the station asked for. */
    fun stopUrl(id: String): String = "$API/stationboard?id=${encode(id)}&limit=1&fields%5B%5D=station/id&fields%5B%5D=station/name"

    /** Null for an ID no stop has: the API then answers with a null station. */
    fun parseStop(json: String): Stop? = JSONObject(json).optJSONObject("station")?.let { Stop(it.getString("id"), it.getString("name")) }

    /** Trips without a departure time (ending here) are left out. */
    fun parse(json: String): Board {
        val root = JSONObject(json)
        val station = root.getJSONObject("station")
        val entries = root.getJSONArray("stationboard")
        val departures = (0 until entries.length()).mapNotNull { index ->
            val entry = entries.getJSONObject(index)
            val stop = entry.getJSONObject("stop")
            val scheduled = time(stop.optString("departure")) ?: return@mapNotNull null
            val expected = stop.optJSONObject("prognosis")?.optString("departure")?.let(::time) ?: scheduled
            val calls = entry.optJSONArray("passList")
            val next = calls?.takeIf { it.length() > 1 }?.getJSONObject(1)?.optJSONObject("station")?.optString("name")?.ifEmpty { null }
            val platform = stop.optString("platform").takeUnless { it.isEmpty() || it == "null" }
            Departure(entry.optString("category"), entry.getString("number"), entry.getString("to"), next, platform, scheduled, expected)
        }
        return Board(Stop(station.getString("id"), station.getString("name")), departures)
    }

    /** Stations, stops and stations only: addresses and points of interest have no departures. */
    fun parseStops(json: String): List<Stop> {
        val stations = JSONObject(json).optJSONArray("stations") ?: return emptyList()
        return (0 until stations.length()).mapNotNull { index ->
            val station = stations.getJSONObject(index)
            val id = station.optString("id").takeUnless { station.isNull("id") || it.isEmpty() } ?: return@mapNotNull null
            Stop(id, station.getString("name"))
        }
    }

    private fun time(text: String?): Instant? =
        text?.takeUnless { it.isEmpty() || it == "null" }?.let { OffsetDateTime.parse(it, TIME).toInstant() }

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")
}
