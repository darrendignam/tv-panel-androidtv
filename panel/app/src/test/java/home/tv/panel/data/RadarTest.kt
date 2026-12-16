package home.tv.panel.data

import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** radar_rzc_wet.h5 is the RZC file of 10 Dec 2026 12:00 UTC, rain over Basel; values checked against h5py. */
class RadarTest {
    private val wet = fixtureBytes("radar_rzc_wet.h5")
    private val noon = Instant.parse("2026-12-10T12:00:00Z")
    private val baselBox = Lv95Box(2_608_000.0, 1_263_000.0, 2_615_000.0, 1_270_000.0)

    @Test
    fun theGridInflatesToTheWholeCompositeAsH5pyReadsIt() {
        val grid = java.nio.ByteBuffer.wrap(Radar.gridBytes(wet))
        val values = DoubleArray(Radar.COLUMNS * Radar.ROWS) { grid.getDouble(it * 8) }
        val missing = values.count { it.isNaN() }
        val wetCells = values.count { it >= 0.1 }
        println("$missing cells outside coverage, $wetCells wet, wettest ${values.filterNot { it.isNaN() }.max()} mm/h")
        assertEquals(101_510, missing)
        assertEquals(66_519, wetCells)
        assertEquals(18.97, values.filterNot { it.isNaN() }.max(), 1e-6)
        assertTrue(values[0].isNaN())
    }

    @Test
    fun aWindowKeepsOneSpareCellOnEachSide() {
        val window = Radar.window(wet, noon, baselBox)
        println("window ${window.columns}x${window.rows} from E ${window.westEast} N ${window.northNorth}, wettest ${window.wettest()}")
        assertEquals(10, window.columns)
        assertEquals(10, window.rows)
        assertEquals(2_607_000.0, window.westEast, 0.0)
        assertEquals(1_271_000.0, window.northNorth, 0.0)
        assertEquals(3.45f, window.wettest(), 1e-4f)
        assertEquals(0.34f, window.rate(3, 5), 1e-4f)
        assertSame(noon, window.time)
    }

    @Test
    fun theCityLevelsBoxCoversItsMap() {
        val city = Level.parseAll(asset("maps/levels.json")).single { it.key == "basel-city" }
        val box = Lv95Box.of(city)
        val window = Radar.window(wet, noon, box)
        println("city box $box gives ${window.columns}x${window.rows} cells")
        assertEquals(960 / 540.0 * 6.5, (box.east - box.west) / 1000, 0.1)
        assertEquals(6.5, (box.north - box.south) / 1000, 0.1)
        assertTrue(window.columns in 13..16)
        assertTrue(window.rows in 8..10)
    }

    @Test
    fun somethingElseThanRzcIsRefused() {
        val error = assertThrows(RadarFormatException::class.java) { Radar.gridBytes(ByteArray(4096) { (it * 7).toByte() }) }
        println(error.message)
    }

    @Test
    fun fileNamesUseTheDayOfYearInUtc() {
        assertEquals(
            "https://data.geo.admin.ch/ch.meteoschweiz.ogd-radar-precip/20261210-ch/rzc263441200vl.001.h5",
            Radar.fileUrl(noon),
        )
        assertEquals(
            "https://data.geo.admin.ch/ch.meteoschweiz.ogd-radar-precip/20260101-ch/rzc260010005vl.001.h5",
            Radar.fileUrl(Instant.parse("2026-01-01T00:05:00Z")),
        )
    }

    @Test
    fun theNewestSlotsAllowForThePublishingDelay() {
        val slots = Radar.latestSlots(Instant.parse("2026-12-10T12:07:30Z"))
        println(slots)
        assertEquals(listOf("12:00", "11:55", "11:50", "11:45"), slots.map { it.toString().substring(11, 16) })
        assertEquals(Instant.parse("2026-12-10T12:05:00Z"), Radar.latestSlots(Instant.parse("2026-12-10T12:08:00Z")).first())
    }

    @Test
    fun latestFallsBackWhileTheNewestIsNotOut() = runTest {
        val asked = mutableListOf<String>()
        val radar = Radar { url ->
            asked += url
            if (url.endsWith("rzc263441205vl.001.h5")) throw FetchException.HttpStatus(url, 404)
            wet
        }
        val window = radar.latest(Instant.parse("2026-12-10T12:09:00Z"), baselBox)
        println(asked)
        assertEquals(2, asked.size)
        assertEquals(noon, window.time)
    }

    @Test
    fun latestGivesUpAfterFourMissingSlots() = runTest {
        val radar = Radar { url -> throw FetchException.HttpStatus(url, 404) }
        val error = runCatching { radar.latest(noon, baselBox) }.exceptionOrNull()
        println(error)
        assertTrue(error is RadarFormatException)
        assertTrue(error!!.message!!.contains("HTTP 404"))
    }

    @Test
    fun anUnreachableServerIsNotMistakenForAMissingSlot() = runTest {
        val radar = Radar { url -> throw FetchException.Unreachable(url, java.io.IOException("no route")) }
        val error = runCatching { radar.latest(noon, baselBox) }.exceptionOrNull()
        println(error)
        assertTrue(error is FetchException.Unreachable)
    }
}
