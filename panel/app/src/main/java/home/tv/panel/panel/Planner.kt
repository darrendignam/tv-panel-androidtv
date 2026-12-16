package home.tv.panel.panel

import home.tv.panel.data.Level
import home.tv.panel.data.MeteoSwiss
import home.tv.panel.data.SwissStation

/** What one map level shows, before any values: weather symbols, snow depths, plain names, and the radar. */
data class Plan(val level: Level, val weather: List<Marker>, val snow: List<Marker>, val names: List<Marker>, val radar: Boolean)

/**
 * The candidates each level offers, most wanted first. Measured places lead: MeteoSwiss in Switzerland, DWD over
 * the borders and across Europe; towns and landmarks without a station of their own follow with model values, and
 * fill a map whose stations are missing.
 */
class Planner(private val catalogue: Catalogue) {
    fun plan(level: Level, stations: Map<String, SwissStation>, winter: Boolean): Plan {
        val swiss = stations.values.filter { it.temperature != null }.associate { it.code to site(it) }
        val anchors = catalogue.swissAnchors.mapNotNull { swiss[it] }
        val lowland = swiss.values.filter { (it.altitude ?: 0) < LOWLAND_M }.sortedBy { it.altitude ?: 0 }
        val basel = listOfNotNull(swiss[BASEL_STATION]).ifEmpty { listOf(catalogue.basel) }
        val taken = mutableListOf<Box>()
        fun snow(sites: List<Site>) = if (winter) Placement.place(level, sites, Placement::snow, SNOW_LIMIT, taken) else emptyList()
        fun weather(sites: List<Site>, limit: Int) = Placement.place(level, sites, Placement::weather, limit, taken)
        return when (level.key) {
            BASEL_CITY -> {
                val weather = weather(basel + catalogue.dwdAirport, 2)
                Plan(level, weather, emptyList(), Placement.place(level, catalogue.cityNames, Placement::name, NAME_LIMIT, taken), radar = true)
            }
            GREATER_BASEL -> Plan(level, weather(basel + catalogue.dwdAirport + lowland + catalogue.townNames, 11), emptyList(), emptyList(), false)
            THREE_COUNTRIES -> {
                val snow = snow(catalogue.peaks)
                val sites = anchors.take(1) + catalogue.dwdRegion.take(1) + anchors.drop(1).take(3) + catalogue.dwdRegion.drop(1) +
                    catalogue.foreignTowns + lowland
                Plan(level, weather(sites, 12), snow, emptyList(), false)
            }
            SWITZERLAND -> {
                val snow = snow(catalogue.resorts)
                Plan(level, weather(anchors + lowland + catalogue.landmarks, 16), snow, emptyList(), false)
            }
            else -> Plan(level, weather(catalogue.capitals, 30), emptyList(), emptyList(), false)
        }
    }

    private fun site(station: SwissStation) =
        Site(MeteoSwiss.shortName(station.name), station.point, station.altitude, Source.MeteoSwiss(station.code))

    companion object {
        const val BASEL_CITY = "basel-city"
        const val GREATER_BASEL = "greater-basel"
        const val THREE_COUNTRIES = "three-countries"
        const val SWITZERLAND = "switzerland"
        const val BASEL_STATION = "BAS"
        /** Above this a station tells about its mountain, not about the towns people live in. */
        const val LOWLAND_M = 1300
        const val SNOW_LIMIT = 10
        const val NAME_LIMIT = 12
    }
}
