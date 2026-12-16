package home.tv.panel.panel

import home.tv.panel.data.Current
import home.tv.panel.data.DwdObservation
import home.tv.panel.data.Pixel
import home.tv.panel.data.Point
import home.tv.panel.data.SnowDepth
import home.tv.panel.data.SwissStation
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingsTest {
    private val now = Instant.parse("2026-12-16T10:30:00Z")
    private val here = Point(47.5, 7.6)
    private val model = Current(temperature = 3.0, code = 61, day = true, snowDepth = 12.0)
    private val basel = SwissStation("BAS", "Basel / Binningen", here, 316, temperature = 4.4, rain = 0.0, sunshine = 10.0, measuredAt = now)
    private val measurements = Measurements(
        swiss = mapOf("BAS" to basel),
        dwd = mapOf(
            "10908" to DwdObservation(now.minusSeconds(5400), -2.0, 71, 28.0),
            "33345" to DwdObservation(now.minusSeconds(5 * 3600), -2.7, 3, 7.0),
        ),
        slf = mapOf("CSL2" to SnowDepth(now, 35.5)),
        now = now,
    )

    private fun site(source: Source?) = Site("Somewhere", here, 1000, source)

    @Test
    fun meteoSwissTemperatureWithTheSkyItsRainAndSunSay() {
        val reading = Readings.weather(site(Source.MeteoSwiss("BAS")), model.copy(code = 2), measurements)
        println(reading)
        assertTrue(reading.measured)
        assertEquals(4.4, reading.temperature!!, 1e-9)
        assertEquals(0, reading.code)
    }

    @Test
    fun aFreshDwdReportIsUsedAndAStaleOneIsNot() {
        val fresh = Readings.weather(site(Source.Dwd("10908")), model, measurements)
        val stale = Readings.weather(site(Source.Dwd("33345")), model, measurements)
        println("fresh $fresh\nstale $stale")
        assertTrue(fresh.measured)
        assertEquals(71, fresh.code)
        assertFalse(stale.measured)
        assertEquals(3.0, stale.temperature!!, 1e-9)
        assertEquals(61, stale.code)
    }

    @Test
    fun noStationMeansTheModel() {
        val reading = Readings.weather(site(null), model, measurements)
        assertFalse(reading.measured)
        assertEquals(61, reading.code)
        val nothing = Readings.weather(site(Source.MeteoSwiss("XXX")), null, measurements)
        assertNull(nothing.temperature)
        assertTrue(nothing.day)
    }

    @Test
    fun snowFromEachSourceAndTheModelBehind() {
        assertEquals(28.0, Readings.snow(site(Source.Dwd("10908")), model, measurements).snowDepth!!, 1e-9)
        assertEquals(35.5, Readings.snow(site(Source.Slf("CSL2")), model, measurements).snowDepth!!, 1e-9)
        val klewenalp = Readings.snow(site(null), model, measurements)
        println("Klewenalp $klewenalp")
        assertFalse(klewenalp.measured)
        assertEquals(12.0, klewenalp.snowDepth!!, 1e-9)
        assertFalse(Readings.snow(site(Source.Slf("NONE")), null, measurements).measured)
    }

    @Test
    fun measuredRainAndSunOverruleTheModel() {
        fun code(rain: Double, temperature: Double, sunshine: Double?, modelCode: Int?, day: Boolean = true) =
            Readings.measuredCode(basel.copy(rain = rain, temperature = temperature, sunshine = sunshine), modelCode, day)
        assertEquals(61, code(0.2, 6.0, 0.0, 0))
        assertEquals(63, code(0.8, 6.0, 0.0, 0))
        assertEquals(66, code(0.3, 1.5, 0.0, 3))
        assertEquals(73, code(0.3, 0.0, 0.0, 3))
        assertEquals(3, code(0.0, 6.0, 0.0, 61))
        assertEquals(0, code(0.0, 6.0, 10.0, 2))
        assertEquals(45, code(0.0, 6.0, 10.0, 45))
        assertEquals(2, code(0.0, 6.0, 3.0, 3))
        assertEquals(2, code(0.0, 6.0, 0.0, 0))
        assertEquals(0, code(0.0, 6.0, null, 0, day = false))
        assertNull(code(0.0, 6.0, null, null))
    }

    @Test
    fun winterIsNovemberToApril() {
        assertTrue(Readings.isWinter(LocalDate.parse("2026-12-16")))
        assertTrue(Readings.isWinter(LocalDate.parse("2027-04-30")))
        assertFalse(Readings.isWinter(LocalDate.parse("2027-05-01")))
        assertFalse(Readings.isWinter(LocalDate.parse("2026-10-31")))
    }

    @Test
    fun shownKeepsItsMarker() {
        val marker = Marker(site(null), Pixel(1.0, 2.0))
        assertEquals(marker, Shown(marker, Readings.weather(marker.site, model, measurements)).marker)
    }
}
