package home.tv.panel.panel

import home.tv.panel.data.Cache
import home.tv.panel.data.FakeHttp
import home.tv.panel.data.FetchException
import home.tv.panel.data.ManualClock
import home.tv.panel.data.Transit
import home.tv.panel.data.fixture
import home.tv.panel.data.fixtureBytes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Bern, Ostring at 14:37: the 40 both ways, toward Schosshalde with short turns to Papiermühle and toward Sonnenhof on
 * two branches, and the 7, which ends here, one way only.
 */
class DeparturesTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private val board = Transit.parse(fixture("transit_bern_ostring.json"))

    private fun at(time: String) = Instant.parse("2026-12-16T${time}Z")

    private fun show(now: Instant, directions: List<Direction>) = directions.forEach {
        println("${it.category} ${it.line} ${it.destination} (via ${it.toward}): ${Departures.countdown(it.departures.first().expected, now, zone)} | ${Departures.detail(it, now, zone)}")
    }

    private fun bus40(directions: List<Direction>, toward: String) = directions.single { it.line == "40" && it.toward == toward }

    @Test
    fun eachLineAndWayIsOneRowTheSoonestFirst() {
        val now = at("13:40:00")
        val directions = Departures.directions(board, now)
        show(now, directions)
        assertEquals(
            "the tram and the bus leave together: the lower line first",
            listOf("7" to "Bern, Sonnenhof", "40" to "Bern, Sonnenhof", "40" to "Bern, Schosshalde"),
            directions.map { it.line to it.toward },
        )
        assertEquals(listOf(Kind.TRAM, Kind.BUS, Kind.BUS), directions.map { it.kind })
        assertEquals(listOf("7", "40", "40"), directions.map { it.badge })
        assertEquals(listOf("Bern, Bümpliz", "Gümligen, Sonnenfeld", "Ittigen, Kappelisacker"), directions.map { it.destination })
        assertEquals(listOf("3 min", "3 min", "10 min"), directions.map { Departures.countdown(it.departures.first().expected, now, zone) })
        assertEquals(
            listOf(
                "14:43  ·  platform A  ·  then 14:51",
                "14:43  ·  platform B  ·  1 min late  ·  then 14:57",
                "14:50  ·  platform C  ·  then 15:05",
            ),
            directions.map { Departures.detail(it, now, zone) },
        )
        val later = Departures.directions(board, at("13:44:00"))
        show(at("13:44:00"), later)
        assertEquals("both have left, so the Schosshalde bus leads", listOf("40", "7", "40"), later.map { it.line })
        assertEquals(listOf("Bern, Schosshalde", "Bern, Sonnenhof", "Bern, Sonnenhof"), later.map { it.toward })
    }

    @Test
    fun aBusDueThisMinuteShowsAsNowThenMakesWayForTheNext() {
        val due = bus40(Departures.directions(board, at("13:43:20")), "Bern, Sonnenhof")
        assertEquals("now", Departures.countdown(due.departures.first().expected, at("13:43:20"), zone))
        assertEquals("Gümligen, Sonnenfeld", due.destination)

        val gone = bus40(Departures.directions(board, at("13:43:31")), "Bern, Sonnenhof")
        show(at("13:43:31"), listOf(gone))
        assertEquals("Allmendingen b. B., Käserei", gone.destination)
        assertEquals("13 min", Departures.countdown(gone.departures.first().expected, at("13:43:31"), zone))
    }

    @Test
    fun shortTurnsAndBranchesShareTheirRow() {
        val directions = Departures.directions(board, at("14:40:00"))
        show(at("14:40:00"), directions)
        assertEquals(3, directions.size)
        assertEquals(
            listOf("Ittigen, Kappelisacker", "Papiermühle, Bahnhof"),
            bus40(directions, "Bern, Schosshalde").departures.map { it.destination },
        )
        assertEquals(
            listOf("Allmendingen b. B., Käserei", "Gümligen, Sonnenfeld"),
            bus40(directions, "Bern, Sonnenhof").departures.map { it.destination },
        )
    }

    @Test
    fun anOldCopyRunsOutRowByRowAndPastTheHourShowsTheClock() {
        val late = Departures.directions(board, at("15:29:00"))
        show(at("15:29:00"), late)
        assertEquals(1, late.size)
        assertEquals(1, late.single().departures.size)
        assertEquals("16:30  ·  platform B", Departures.detail(late.single(), at("15:29:00"), zone))
        assertEquals(emptyList<Direction>(), Departures.directions(board, at("15:31:00")))
        assertEquals("16:30", Departures.countdown(at("15:30:00"), at("14:30:00"), zone))
        assertEquals("59 min", Departures.countdown(at("15:29:59"), at("14:30:00"), zone))
    }

    @Test
    fun theStampSaysWhenTimesAreNoLongerLive() {
        val fetched = at("12:16:00")
        assertEquals("live 13:16", Departures.stamp(fetched, at("12:17:00"), zone))
        assertEquals("live 13:16", Departures.stamp(fetched, at("12:21:00"), zone))
        assertEquals("as of 13:16", Departures.stamp(fetched, at("12:21:01"), zone))
    }

    @Test
    fun theStopIsKeptWhileItsDeparturesAreOff() {
        assertEquals(Transit.DEFAULT, StopChoice(true, Transit.DEFAULT).shown)
        assertNull(StopChoice(false, Transit.DEFAULT).shown)
    }
}

/** Trains at Basel SBB, trams and buses outside it, and boats on Lake Lucerne, at 13:57 on 16 Dec 2026. */
class DepartureKindsTest {
    private val zone = ZoneId.of("Europe/Zurich")
    private val now = Instant.parse("2026-12-16T12:57:00Z")

    private fun directions(name: String) = Departures.directions(Transit.parse(fixture(name)), now).also { list ->
        println("== $name: ${list.size} directions")
        list.forEach { println("  ${it.kind} [${it.badge}] ${it.destination}: ${Departures.countdown(it.departures.first().expected, now, zone)} | ${Departures.detail(it, now, zone)}") }
    }

    @Test
    fun kindsFollowTheTimetablesCategories() {
        assertEquals(Kind.BUS, Departures.kind("B"))
        assertEquals(Kind.BUS, Departures.kind("BN"))
        assertEquals(Kind.TRAM, Departures.kind("T"))
        assertEquals(Kind.BOAT, Departures.kind("BAT"))
        assertEquals(Kind.CABLEWAY, Departures.kind("PB"))
        assertEquals(Kind.CABLEWAY, Departures.kind("GB"))
        listOf("S", "IR", "IC", "ICE", "EC", "TGV", "TER", "RE").forEach { assertEquals(it, Kind.TRAIN, Departures.kind(it)) }
    }

    @Test
    fun badgesReadAsOnTheStationsDisplays() {
        assertEquals("33", Departures.badge("B", "33"))
        assertEquals("S3", Departures.badge("S", "3"))
        assertEquals("IC 61", Departures.badge("IC", "61"))
        assertEquals("a train number is no line", "ICE", Departures.badge("ICE", "000279"))
        assertEquals("EC", Departures.badge("EC", "000004"))
        assertEquals("TER K200", Departures.badge("TER", "K200"))
        assertEquals("3602", Departures.badge("BAT", "3602"))
        assertEquals("T", Departures.badge("T", ""))
    }

    @Test
    fun aMainStationListsTrainsWithTheirPlatforms() {
        val trains = directions("transit_basel_sbb.json")
        assertEquals(setOf(Kind.TRAIN), trains.map { it.kind }.toSet())
        val first = trains.first()
        assertEquals("ICE", first.badge)
        assertEquals("1 min", Departures.countdown(first.departures.first().expected, now, zone))
        assertEquals("13:58  ·  platform 4", Departures.detail(first, now, zone))
        assertTrue(trains.any { it.badge == "S3" && it.destination == "Olten" })
        assertTrue(trains.any { it.badge == "S3" && it.destination == "Laufen" })
        assertTrue("more than a page: the widget pans", trains.size > 4)
    }

    @Test
    fun theTramStopOutsideListsTramsAndBuses() {
        val stop = directions("transit_basel_bahnhof_sbb.json")
        assertEquals(setOf(Kind.TRAM, Kind.BUS), stop.map { it.kind }.toSet())
        assertTrue(stop.any { it.kind == Kind.TRAM && it.badge == "10" })
        assertTrue(Departures.detail(stop.first(), now, zone).contains("platform "))
    }

    @Test
    fun aLakeStopListsItsBoats() {
        val boats = directions("transit_luzern_bahnhofquai.json")
        assertEquals(setOf(Kind.BOAT), boats.map { it.kind }.toSet())
        assertTrue("the evening boats call elsewhere first", boats.size >= 2)
        assertEquals("Kehrsiten-Bürgenstock", boats.first().destination)
        assertEquals("10 min", Departures.countdown(boats.first().departures.first().expected, now, zone))
        assertEquals("14:07  ·  platform 3  ·  then 15:07", Departures.detail(boats.first(), now, zone))
        val early = boats.single { Departures.clock(it.departures.first().expected, zone) == "06:20" }
        assertEquals("a boat tomorrow says so", "tomorrow 06:20  ·  platform 2", Departures.detail(early, now, zone))
        assertEquals("seen from Tuesday, Thursday's boat", "Thu 06:20  ·  platform 2", Departures.detail(early, Instant.parse("2026-12-15T12:00:00Z"), zone))
    }
}

class DeparturesFetchTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theBoardIsAskedAgainOnlyOnceItsAnswerIsOlderThanAMinutePage() = runTest {
        val clock = ManualClock(Instant.parse("2026-12-16T13:40:00Z"))
        val http = FakeHttp(mapOf("https://transport.opendata.ch/v1/stationboard" to fixtureBytes("transit_bern_ostring.json")))
        val cache = Cache(folder.newFolder(), http, clock)
        val ostring = home.tv.panel.data.Stop("8587480", "Bern, Ostring")
        val first = Departures.fetch(cache, ostring)
        clock.now = clock.now.plusSeconds(30)
        Departures.fetch(cache, ostring)
        clock.now = clock.now.plusSeconds(20)
        http.failing = { FetchException.HttpStatus(it, 503) }
        val fallback = Departures.fetch(cache, ostring)
        println("requests ${http.requested.size}; first fetched ${first.fetched}, fallback fetched ${fallback.fetched}")
        assertEquals(2, http.requested.size)
        assertEquals(first.fetched, fallback.fetched)
        assertEquals(30, fallback.board.departures.size)
    }
}

class PaceTest {
    private val now = Instant.parse("2026-12-16T12:16:00Z")
    private fun ago(seconds: Long) = now.minus(Duration.ofSeconds(seconds))

    @Test
    fun theWholePanelEveryFiveMinutes() {
        assertEquals(Work.FULL, Pace.due(now, null, null, true))
        assertEquals(Work.FULL, Pace.due(now, ago(300), ago(10), true))
        assertEquals(Work.FULL, Pace.due(now, ago(10), ago(10), false, force = true))
    }

    @Test
    fun theDeparturesPageAloneEveryMinuteBetween() {
        assertEquals(Work.DEPARTURES, Pace.due(now, ago(120), null, true))
        assertEquals(Work.DEPARTURES, Pace.due(now, ago(120), ago(60), true))
        assertNull(Pace.due(now, ago(120), ago(59), true))
    }

    @Test
    fun nothingBetweenWhenDeparturesAreOff() {
        assertNull(Pace.due(now, ago(120), null, false))
        assertFalse(Pace.due(now, ago(299), ago(120), false) == Work.DEPARTURES)
    }
}
