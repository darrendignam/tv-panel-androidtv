package home.tv.panel.panel

import home.tv.panel.data.Level
import home.tv.panel.data.MeteoSwiss
import home.tv.panel.data.Pixel
import home.tv.panel.data.Point
import home.tv.panel.data.asset
import home.tv.panel.data.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

val LEVELS = Level.parseAll(asset("maps/levels.json"))
val CATALOGUE = Catalogue.parse(asset("catalogue.json"))
fun level(key: String) = LEVELS.single { it.key == key }

/** The six stations of the MeteoSwiss fixtures, as one refresh merges them. */
fun fixtureStations() = MeteoSwiss.merge(
    mapOf(
        MeteoSwiss.Layer.TEMPERATURE to MeteoSwiss.parse(fixture("meteoswiss_temperature.json")),
        MeteoSwiss.Layer.RAIN to MeteoSwiss.parse(fixture("meteoswiss_rain.json")),
    ),
)

class CatalogueTest {
    @Test
    fun theShippedCatalogueReads() {
        println("${CATALOGUE.landmarks.size} landmarks, ${CATALOGUE.capitals.size} capitals, peaks ${CATALOGUE.peaks.map { it.name }}")
        assertEquals("Basel", CATALOGUE.basel.name)
        assertEquals(Source.Dwd("07299"), CATALOGUE.dwdAirport.source)
        assertEquals("BAS", CATALOGUE.swissAnchors.first())
        assertEquals(Source.Dwd("10908"), CATALOGUE.peaks.single { it.name == "Feldberg" }.source)
        assertEquals(null, CATALOGUE.peaks.single { it.name == "Klewenalp" }.source)
        assertTrue(CATALOGUE.resorts.all { it.source is Source.Slf && it.altitude != null })
        assertTrue(CATALOGUE.capitals.size >= 30)
    }

    @Test
    fun sourcesNameTheirKind() {
        assertEquals(Source.MeteoSwiss("BER"), Source.parse("meteoswiss:BER"))
        assertEquals(Source.Slf("CSL2"), Source.parse("slf:CSL2"))
        assertThrows(IllegalArgumentException::class.java) { Source.parse("metar:LFSB") }
        assertThrows(IllegalArgumentException::class.java) { Source.parse("BER") }
    }
}

class PlacementTest {
    private val site = Site("Liestal", Point(47.4839, 7.7347))

    @Test
    fun boxesOverlapWithPadding() {
        val a = Box(0.0, 0.0, 10.0, 10.0)
        assertTrue(a.overlaps(Box(15.0, 0.0, 20.0, 10.0)))
        assertFalse(a.overlaps(Box(15.0, 0.0, 20.0, 10.0), pad = 0.0))
        assertFalse(a.overlaps(Box(30.0, 30.0, 40.0, 40.0)))
    }

    @Test
    fun footprintsCoverTheirSideAndScale() {
        val right = Placement.weather(site, Pixel(400.0, 200.0), Side.RIGHT, 1.0)
        val left = Placement.weather(site, Pixel(400.0, 200.0), Side.LEFT, 1.0)
        val compact = Placement.weather(site, Pixel(400.0, 200.0), Side.RIGHT, Placement.COMPACT)
        println("right $right, left $left, compact $compact")
        assertEquals(Box(370.0, 170.0, 400.0 + 34 + 75, 228.0), right)
        assertEquals(Box(400.0 - 34 - 75, 170.0, 430.0, 228.0), left)
        assertEquals((right.right - right.left) * Placement.COMPACT, compact.right - compact.left, 1e-9)
        assertEquals(Placement.name(site, Pixel(1.0, 1.0), Side.LEFT, 1.0), Placement.name(site, Pixel(1.0, 1.0), Side.RIGHT, 1.0))
        assertEquals(910.0, Placement.snow(site, Pixel(900.0, 200.0), Side.LEFT, 1.0).right, 1e-9)
    }

    @Test
    fun aLabelGoesLeftAtTheEdgeOrWhereTheRightIsTaken() {
        val three = level("three-countries")
        val east = Site("East", three.location(Pixel(900.0, 270.0)))
        val placed = Placement.place(three, listOf(east), Placement::weather, 5, mutableListOf())
        assertEquals(Side.LEFT, placed.single().side)
        val first = Site("First", three.location(Pixel(500.0, 270.0)))
        val beside = Site("Beside", three.location(Pixel(400.0, 290.0)))
        val both = Placement.place(three, listOf(first, beside), Placement::weather, 5, mutableListOf())
        println(both)
        assertEquals(listOf(Side.RIGHT, Side.LEFT), both.map { it.side })
    }

    @Test
    fun theEarlierSiteWinsAndCornersStayClear() {
        val greater = level("greater-basel")
        val liestal = Site("Liestal", Point(47.4839, 7.7347))
        val nextDoor = Site("Lausen", Point(47.4714, 7.7603))
        val corner = Site("Corner", greater.location(Pixel(30.0, 20.0)))
        val far = Site("Zurich", Point(47.3769, 8.5417))
        val taken = mutableListOf<Box>()
        val placed = Placement.place(greater, listOf(liestal, nextDoor, corner, far), Placement::weather, 10, taken)
        println(placed.map { "${it.site.name} at ${it.at}" })
        assertEquals(listOf("Liestal"), placed.map { it.site.name })
        assertEquals(1, taken.size)
    }

    @Test
    fun theLimitStopsPlacing() {
        val europe = level("europe")
        val placed = Placement.place(europe, CATALOGUE.capitals, Placement::weather, 5, mutableListOf())
        assertEquals(5, placed.size)
    }
}

class PlannerTest {
    private val planner = Planner(CATALOGUE)
    private val stations = fixtureStations()

    @Test
    fun theCityShowsBaselTheAirportNamesAndRadar() {
        val plan = planner.plan(level(Planner.BASEL_CITY), stations, winter = true)
        println("weather ${plan.weather.map { it.site.name }}, names ${plan.names.map { it.site.name }}")
        assertTrue(plan.radar)
        assertEquals("Basel", plan.weather.first().site.name)
        assertEquals(Source.MeteoSwiss("BAS"), plan.weather.first().site.source)
        assertTrue(plan.weather.size <= 2)
        assertTrue(plan.names.size in 4..Planner.NAME_LIMIT)
        assertTrue(plan.snow.isEmpty())
    }

    @Test
    fun noOverlapsOnAnyLevel() {
        for (level in LEVELS) {
            val plan = planner.plan(level, stations, winter = true)
            val scale = Placement.scale(level)
            val boxes = plan.weather.map { Placement.weather(it.site, it.at, it.side, scale) } +
                plan.snow.map { Placement.snow(it.site, it.at, it.side, scale) } +
                plan.names.map { Placement.name(it.site, it.at, it.side, scale) }
            println("${level.key}: ${plan.weather.size} weather, ${plan.snow.size} snow, ${plan.names.size} names")
            for (i in boxes.indices) for (j in i + 1 until boxes.size) assertFalse("${level.key} $i/$j", boxes[i].overlaps(boxes[j], pad = 5.9))
            assertTrue(boxes.all { it.left >= 6 && it.right <= level.width - 6 })
            assertFalse(plan.weather.isEmpty())
        }
    }

    @Test
    fun snowShowsOnlyInWinter() {
        val three = level(Planner.THREE_COUNTRIES)
        val winter = planner.plan(three, stations, winter = true)
        val summer = planner.plan(three, stations, winter = false)
        println("winter snow ${winter.snow.map { it.site.name }}, summer weather ${summer.weather.size}")
        assertTrue(winter.snow.any { it.site.name == "Feldberg" })
        assertTrue(winter.snow.any { it.site.name == "Klewenalp" })
        assertTrue(summer.snow.isEmpty())
        assertTrue(planner.plan(level(Planner.SWITZERLAND), stations, winter = true).snow.isNotEmpty())
    }

    @Test
    fun europeShowsCapitals() {
        val plan = planner.plan(level("europe"), stations, winter = true)
        println(plan.weather.map { "${it.site.name}${if (it.side == Side.LEFT) " <" else ""}" })
        assertEquals("Bern", plan.weather.first().site.name)
        assertTrue(plan.weather.any { it.site.name == "Paris" })
        assertTrue(plan.weather.size >= 16)
        assertTrue(plan.weather.all { it.site in CATALOGUE.capitals })
        assertFalse(plan.radar)
    }

    @Test
    fun withoutMeteoSwissTheOthersStillShow() {
        val plan = planner.plan(level(Planner.GREATER_BASEL), emptyMap(), winter = false)
        println(plan.weather.map { it.site.name })
        assertEquals(CATALOGUE.basel, plan.weather.first().site)
        assertTrue(plan.weather.any { it.site.name == "EuroAirport" })
        assertTrue(plan.weather.size > 3)
        assertEquals(CATALOGUE.basel, planner.plan(level(Planner.BASEL_CITY), emptyMap(), winter = false).weather.single().site)
    }
}

class CycleTest {
    @Test
    fun eachLevelGetsHoursThenDays() {
        val frames = Cycle.frames(5)
        println(frames)
        assertEquals(10, frames.size)
        assertEquals(FrameSpec(0, Phase.HOURS), frames[0])
        assertEquals(FrameSpec(0, Phase.DAYS), frames[1])
        assertEquals(FrameSpec(4, Phase.DAYS), frames[9])
    }

    @Test
    fun followMovesOutwardFromBasel() {
        val places = Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.FOLLOW, null, hour = 493_000)
        println(places.map { it.name })
        assertEquals(CATALOGUE.basel, places[0])
        assertEquals(CATALOGUE.basel, places[1])
        for (index in 2 until LEVELS.size) {
            assertTrue(places[index] in CATALOGUE.landmarks)
            assertTrue(LEVELS[index].contains(places[index].point))
        }
        assertFalse(LEVELS[1].contains(places[2].point, 40.0))
    }

    @Test
    fun followIsSteadyWithinAnHourAndChangesAcrossHours() {
        val first = Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.FOLLOW, null, hour = 493_000)
        assertEquals(first, Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.FOLLOW, null, hour = 493_000))
        val day = (493_000L until 493_024L).map { Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.FOLLOW, null, it)[4] }.toSet()
        println("Europe's forecast places over a day: ${day.map { it.name }}")
        assertNotEquals(1, day.size)
    }

    @Test
    fun fixedChoicesStayPut() {
        val bern = Site("Bern", Point(46.948, 7.4474))
        assertTrue(Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.BASEL, bern, 1).all { it == CATALOGUE.basel })
        assertTrue(Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.PLACE, bern, 1).all { it == bern })
        assertTrue(Cycle.forecastPlaces(LEVELS, CATALOGUE, ForecastMode.PLACE, null, 1).all { it == CATALOGUE.basel })
    }
}
