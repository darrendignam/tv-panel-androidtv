package home.tv.panel.panel

import home.tv.panel.data.Point
import org.json.JSONArray
import org.json.JSONObject

/** Who measures a place: none means the model's values stand in. */
sealed class Source {
    data class MeteoSwiss(val code: String) : Source()
    data class Dwd(val code: String) : Source()
    data class Slf(val code: String) : Source()

    companion object {
        fun parse(text: String): Source {
            val (kind, code) = text.split(':', limit = 2).also { require(it.size == 2) { "bad source $text" } }
            return when (kind) {
                "meteoswiss" -> MeteoSwiss(code)
                "dwd" -> Dwd(code)
                "slf" -> Slf(code)
                else -> throw IllegalArgumentException("unknown source $text")
            }
        }
    }
}

data class Site(val name: String, val point: Point, val altitude: Int? = null, val source: Source? = null)

/** Every place the panel can show, as tools/catalogue.py resolved them into assets/catalogue.json. */
data class Catalogue(
    val basel: Site,
    val landmarks: List<Site>,
    val capitals: List<Site>,
    val peaks: List<Site>,
    val resorts: List<Site>,
    val swissAnchors: List<String>,
    val foreignTowns: List<Site>,
    val dwdRegion: List<Site>,
    val dwdAirport: Site,
    val cityNames: List<Site>,
    val townNames: List<Site>,
) {
    companion object {
        fun parse(json: String): Catalogue {
            val root = JSONObject(json)
            fun sites(name: String) = root.getJSONArray(name).let { array -> List(array.length()) { site(array.getJSONObject(it)) } }
            return Catalogue(
                basel = site(root.getJSONObject("basel")),
                landmarks = sites("landmarks"),
                capitals = sites("capitals"),
                peaks = sites("peaks"),
                resorts = sites("resorts"),
                swissAnchors = root.getJSONArray("swissAnchors").strings(),
                foreignTowns = sites("foreignTowns"),
                dwdRegion = sites("dwdRegion"),
                dwdAirport = site(root.getJSONObject("dwdAirport")),
                cityNames = sites("cityNames"),
                townNames = sites("townNames"),
            )
        }

        private fun site(json: JSONObject) = Site(
            name = json.getString("name"),
            point = Point(json.getDouble("latitude"), json.getDouble("longitude")),
            altitude = if (json.has("altitude")) json.getInt("altitude") else null,
            source = json.optString("source").takeIf { it.isNotEmpty() }?.let(Source::parse),
        )

        private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
    }
}
