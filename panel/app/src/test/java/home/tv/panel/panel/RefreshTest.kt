package home.tv.panel.panel

import home.tv.panel.data.Cache
import home.tv.panel.data.FetchException
import home.tv.panel.data.Http
import home.tv.panel.data.ManualClock
import home.tv.panel.data.Transit
import home.tv.panel.data.fixtureBytes
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.kxml2.io.KXmlParser

/**
 * The sources as the fixtures captured them on 16 Dec 2026. The model answers each batch with as many places as
 * asked; all three BBC feeds give the Europe fixture, so UK and World repeat it and drop out; BaZ, Al Jazeera and
 * two MeteoSwiss layers are offline.
 */
private class Sources : Http {
    val requested = mutableListOf<String>()

    override suspend fun bytes(url: String, limit: Int): ByteArray {
        synchronized(requested) { requested += url }
        return when {
            "messwerte-lufttemperatur" in url -> fixtureBytes("meteoswiss_temperature.json")
            "messwerte-niederschlag" in url -> fixtureBytes("meteoswiss_rain.json")
            "ogd-radar-precip" in url -> fixtureBytes("radar_rzc_wet.h5")
            "opendata.dwd.de" in url -> fixtureBytes("dwd_feldberg.csv")
            "measurement-api.slf.ch" in url -> fixtureBytes("slf_csl2.json")
            "&hourly=" in url -> fixtureBytes("open_meteo_basel.json")
            "&current=" in url -> modelAnswer(url).toByteArray()
            "bzbasel" in url -> fixtureBytes("rss_bz_basel.xml")
            "bbci" in url -> fixtureBytes("rss_bbc_europe.xml")
            "kyivindependent" in url -> fixtureBytes("rss_kyiv.xml")
            "transport.opendata.ch/v1/stationboard" in url -> fixtureBytes("transit_basel_sbb.json")
            else -> throw FetchException.Unreachable(url, IOException("offline in test"))
        }
    }

    private fun modelAnswer(url: String): String {
        val places = url.substringAfter("latitude=").substringBefore('&').split(',').size
        val answers = List(places) {
            JSONObject().put("current", JSONObject().put("temperature_2m", 1.5).put("weather_code", 3).put("is_day", 1).put("snow_depth", 0.5))
        }
        return if (places == 1) answers.single().toString() else JSONArray(answers).toString()
    }
}

class RefreshTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clock = ManualClock(Instant.parse("2026-12-16T10:30:00Z"))
    private val sources = Sources()

    private fun refresh() = Refresh(
        Cache(folder.newFolder(), sources, clock),
        Cache(folder.newFolder(), sources, clock, Refresh.RADAR_KEEP),
        LEVELS,
        CATALOGUE,
        { KXmlParser() },
        clock,
    )

    @Test
    fun aRoundFillsEveryLevel() = runTest {
        val data = refresh().run(ForecastChoice(ForecastMode.FOLLOW, null), Transit.DEFAULT)
        data.problems.forEach { println("problem: $it") }
        data.views.forEach { view ->
            println("${view.level.key}: " + view.weather.joinToString { "${it.marker.site.name} ${it.reading.temperature}${if (it.reading.measured) "" else "~"}" })
            if (view.snow.isNotEmpty()) println("  snow: " + view.snow.joinToString { "${it.marker.site.name} ${it.reading.snowDepth}${if (it.reading.measured) "" else "~"}" })
        }
        println("forecasts for ${data.places.map { it.name }}, ${data.headlines.size} headlines")

        assertEquals(LEVELS.map { it.key }, data.views.map { it.level.key })
        val city = data.views.first()
        assertNotNull(city.rain)
        assertEquals(Instant.parse("2026-12-16T10:25:00Z"), city.rain!!.time)
        assertTrue(data.views.drop(1).all { it.rain == null })
        assertEquals(Instant.parse("2026-12-16T10:20:00Z"), city.measuredAt)

        val basel = city.weather.first()
        assertTrue(basel.reading.measured)
        assertEquals(4.4, basel.reading.temperature!!, 1e-9)

        val snow = data.views.single { it.level.key == Planner.THREE_COUNTRIES }.snow.associateBy { it.marker.site.name }
        assertEquals(28.0, snow.getValue("Feldberg").reading.snowDepth!!, 1e-9)
        assertTrue(snow.getValue("Feldberg").reading.measured)
        assertEquals(50.0, snow.getValue("Klewenalp").reading.snowDepth!!, 1e-9)
        assertFalse(snow.getValue("Klewenalp").reading.measured)

        assertEquals(LEVELS.size, data.forecasts.size)
        assertTrue(data.forecasts.all { it != null })
        assertEquals(CATALOGUE.basel, data.places[0])

        assertEquals(data.headlines.sortedByDescending { it.published }, data.headlines)
        assertEquals(setOf("Basel", "Europe", "Ukraine"), data.headlines.map { it.topic }.toSet())
        assertTrue(data.problems.any { it.startsWith("news BaZ") })
        assertTrue(data.problems.any { it.startsWith("news Al Jazeera") })
        assertTrue(data.problems.any { it.startsWith("MeteoSwiss gesamtschnee-1d") })
        assertFalse(data.problems.any { it.startsWith("radar") || it.startsWith("model") || it.startsWith("forecast") || it.startsWith("departures") })

        val board = requireNotNull(data.board) { "no departures in the round" }
        println("departures from ${board.board.stop.name}: ${board.board.departures.size}, fetched ${board.fetched}")
        assertEquals(Transit.DEFAULT, board.board.stop)
        assertEquals(30, board.board.departures.size)
        assertEquals(clock.now, board.fetched)
    }

    @Test
    fun departuresAreFetchedOnlyWhenAStopIsShownAndAnOfflineStopCostsOnlyItsPage() = runTest {
        val none = refresh().run(ForecastChoice(ForecastMode.BASEL, null), null)
        assertNull(none.board)
        assertTrue(sources.requested.none { "transport.opendata.ch" in it })

        val elsewhere = home.tv.panel.data.Stop("8587480", "Bern, Ostring")
        val offline = object : Http {
            override suspend fun bytes(url: String, limit: Int): ByteArray {
                if ("transport.opendata.ch" in url) throw FetchException.HttpStatus(url, 503)
                return sources.bytes(url, limit)
            }
        }
        val data = Refresh(Cache(folder.newFolder(), offline, clock), Cache(folder.newFolder(), offline, clock), LEVELS, CATALOGUE, { KXmlParser() }, clock)
            .run(ForecastChoice(ForecastMode.BASEL, null), elsewhere)
        data.problems.forEach(::println)
        assertNull(data.board)
        assertTrue(data.problems.any { it.startsWith("departures Ostring: HTTP 503") })
        assertTrue(data.views.all { it.weather.isNotEmpty() })
        assertTrue(data.headlines.isNotEmpty())
    }

    @Test
    fun aSecondRoundSoonAfterFetchesOnlyWhatIsDue() = runTest {
        val refresh = refresh()
        refresh.run(ForecastChoice(ForecastMode.BASEL, null), Transit.DEFAULT)
        val first = sources.requested.size
        clock.now = clock.now.plusSeconds(6 * 60)
        refresh.run(ForecastChoice(ForecastMode.BASEL, null), Transit.DEFAULT)
        val again = sources.requested.drop(first)
        println("first round $first requests, second round ${again.size}:\n" + again.joinToString("\n"))
        assertTrue(again.none { "&hourly=" in it || "lufttemperatur" in it || "slf.ch" in it })
        assertTrue(again.any { "ogd-radar-precip" in it })
        assertTrue(again.size < first / 2)
    }

    @Test
    fun noMeteoSwissStillDrawsTheRest() = runTest {
        val offline = object : Http {
            override suspend fun bytes(url: String, limit: Int): ByteArray {
                if ("data.geo.admin.ch" in url) throw FetchException.HttpStatus(url, 503)
                return sources.bytes(url, limit)
            }
        }
        val data = Refresh(Cache(folder.newFolder(), offline, clock), Cache(folder.newFolder(), offline, clock), LEVELS, CATALOGUE, { KXmlParser() }, clock)
            .run(ForecastChoice(ForecastMode.BASEL, null), null)
        data.problems.forEach(::println)
        assertNull(data.views.first().rain)
        assertNull(data.views.first().measuredAt)
        assertTrue(data.problems.any { it.startsWith("radar") })
        assertTrue(data.views.all { it.weather.isNotEmpty() })
        assertTrue(data.views.single { it.level.key == "europe" }.weather.any { it.reading.measured })
    }

    @Test
    fun aChosenPlaceIsForecastOnEveryLevel() = runTest {
        val bern = Site("Bern", home.tv.panel.data.Point(46.948, 7.4474))
        val data = refresh().run(ForecastChoice(ForecastMode.PLACE, bern), null)
        assertTrue(data.places.all { it == bern })
        assertEquals(1, sources.requested.count { "&hourly=" in it })
        assertEquals("Bern", data.forecasts.first()!!.place)
    }
}
