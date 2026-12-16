package home.tv.panel.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boards as the Transport API answered on 16 Dec 2026: Basel SBB, Basel, Bahnhof SBB and Luzern Bahnhofquai at 13:57,
 * Bern, Ostring at 14:37; each trip's call list is cut to this stop and the next, all the page reads. The search for
 * "Basel SBB" is as answered at 14:45.
 */
class TransitTest {
    @Test
    fun theBoardUrlAsksForTheStopAndOnlyTheFieldsThePageUses() {
        val url = Transit.boardUrl(Transit.DEFAULT)
        println(url)
        assertTrue(url.startsWith("https://transport.opendata.ch/v1/stationboard?id=8500010&limit=30&"))
        assertTrue(url.contains("&fields%5B%5D=stationboard/stop/prognosis/departure"))
        assertTrue(url.contains("&fields%5B%5D=stationboard/passList/station/name"))
        assertEquals("https://transport.opendata.ch/v1/locations?query=Bern%2C+Ostring&type=station", Transit.stopsUrl("  Bern, Ostring "))
    }

    @Test
    fun aBoardReadsLiveTimesAndTheNextStop() {
        val board = Transit.parse(fixture("transit_bern_ostring.json"))
        board.departures.forEach { println("${it.category} ${it.line} -> ${it.destination} via ${it.next}: ${it.scheduled} / ${it.expected}, platform ${it.platform}") }
        assertEquals(Stop("8587480", "Bern, Ostring"), board.stop)
        assertEquals(30, board.departures.size)
        assertEquals(
            Departure("B", "40", "Gümligen, Sonnenfeld", "Bern, Sonnenhof", "B", Instant.parse("2026-12-16T13:42:00Z"), Instant.parse("2026-12-16T13:43:00Z")),
            board.departures.first(),
        )
        assertEquals("Bern, Schosshalde", board.departures[2].next)
        assertEquals(setOf("B" to "40", "T" to "7"), board.departures.map { it.category to it.line }.toSet())
        val last = board.departures.last()
        assertEquals("no prognosis yet: the timetable time stands", last.scheduled, last.expected)
    }

    @Test
    fun trainsCarryTheirCategoryNumberAndPlatform() {
        val board = Transit.parse(fixture("transit_basel_sbb.json"))
        board.departures.take(5).forEach { println("${it.category} ${it.line} -> ${it.destination}, platform ${it.platform}") }
        assertEquals(Stop("8500010", "Basel SBB"), board.stop)
        assertEquals(30, board.departures.size)
        val first = board.departures.first()
        assertEquals(listOf("ICE", "000279", "Interlaken Ost", "Liestal", "4"), listOf(first.category, first.line, first.destination, first.next, first.platform))
        assertEquals("no prognosis: the timetable time stands", first.scheduled, first.expected)
        assertEquals(setOf("EC", "IC", "ICE", "IR", "S", "TER", "TGV"), board.departures.map { it.category }.toSet())
    }

    @Test
    fun tripsEndingHereAndShortCallListsAreHandled() {
        val json = """
            {"station": {"id": "8500010", "name": "Basel SBB"}, "stationboard": [
              {"number": "1", "to": "Basel SBB", "stop": {"departure": null}, "passList": [{"station": {"name": "Basel SBB"}}]},
              {"number": "2", "to": "Basel, Badischer Bahnhof", "stop": {"departure": "2026-12-16T13:20:00+0100", "prognosis": null}, "passList": [{"station": {"name": "Basel SBB"}}]}
            ]}
        """.trimIndent()
        val board = Transit.parse(json)
        assertEquals(1, board.departures.size)
        val only = board.departures.single()
        assertEquals("2", only.line)
        assertNull(only.next)
        assertEquals(only.scheduled, only.expected)
        assertNull("a station without a town", board.stop.town)
        assertEquals("Basel SBB", board.stop.shortName)
    }

    @Test(expected = org.json.JSONException::class)
    fun anAnswerWithoutABoardIsAnError() {
        Transit.parse("""{"errors": [{"message": "Station not found"}]}""")
    }

    @Test
    fun stopsAreFoundByNameAndAddressesWithoutIdsLeftOut() {
        val stops = Transit.parseStops(fixture("transit_stops.json"))
        println(stops)
        assertEquals(Transit.DEFAULT, stops.first())
        assertEquals(Stop("8578143", "Basel, Bahnhof SBB"), stops[1])
        assertTrue(stops.size >= 5)
        assertEquals(
            listOf(Stop("1", "Bern")),
            Transit.parseStops("""{"stations": [{"id": null, "name": "Bernstrasse 3, Basel"}, {"id": "1", "name": "Bern"}]}"""),
        )
        assertEquals(emptyList<Stop>(), Transit.parseStops("{}"))
    }

    @Test
    fun aNumberTypedIntoTheSearchIsAStopId() {
        listOf("8500010", " 8500010 ", "008500010").forEach { assertEquals(it, "8500010", Transit.stopId(it)) }
        listOf("Basel SBB", "Tram 8", "850001", "85000101", "0850001", "8500010a", "").forEach { assertNull(it, Transit.stopId(it)) }
        val url = Transit.stopUrl("8500010")
        println(url)
        assertEquals("https://transport.opendata.ch/v1/stationboard?id=8500010&limit=1&fields%5B%5D=station/id&fields%5B%5D=station/name", url)
    }

    @Test
    fun anIdNamesItsStopOrNone() {
        assertEquals(Transit.DEFAULT, Transit.parseStop("""{"station":{"id":"8500010","name":"Basel SBB"}}"""))
        assertNull("the API's answer to an ID no stop has", Transit.parseStop("""{"station":null}"""))
        assertNull(Transit.parseStop("{}"))
    }

    @Test
    fun aStopNamesItsOwnTownsDestinationsShort() {
        val stop = Stop("8587480", "Bern, Ostring")
        assertEquals("Bern", stop.town)
        assertEquals("Ostring", stop.shortName)
        assertEquals("Bümpliz", stop.local("Bern, Bümpliz"))
        assertEquals("Ittigen, Kappelisacker", stop.local("Ittigen, Kappelisacker"))
        assertEquals("Bern Wankdorf, Bahnhof", stop.local("Bern Wankdorf, Bahnhof"))
    }
}
