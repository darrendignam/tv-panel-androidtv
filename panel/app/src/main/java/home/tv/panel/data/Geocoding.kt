package home.tv.panel.data

import java.net.URLEncoder
import org.json.JSONObject

/** A place found by name: [label] says enough to tell two Freiburgs apart. */
data class Found(val name: String, val label: String, val point: Point)

/** Open-Meteo's geocoding API, for the settings page's "another place". */
object Geocoding {
    fun url(query: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(query.trim(), "UTF-8")}&count=6&language=en&format=json"

    /** No match is an empty list: the API then leaves "results" out. */
    fun parse(json: String): List<Found> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return List(results.length()) { index ->
            val result = results.getJSONObject(index)
            val name = result.getString("name")
            val where = listOf(result.optString("admin1"), result.optString("country")).filter { it.isNotEmpty() && it != name }
            Found(name, (listOf(name) + where).joinToString(", "), Point(result.getDouble("latitude"), result.getDouble("longitude")))
        }
    }
}
