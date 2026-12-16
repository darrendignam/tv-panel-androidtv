package home.tv.panel.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MeteoSwissTest {
    @Test
    fun stationsComeWithPlaceAltitudeAndTime() {
        val readings = MeteoSwiss.parse(fixture("meteoswiss_temperature.json"))
        readings.forEach { println("${it.station.code} ${it.station.name} ${it.station.altitude} m ${it.value} at ${it.time}") }
        assertEquals(6, readings.size)
        val basel = readings.single { it.station.code == "BAS" }
        assertEquals(4.4, basel.value!!, 1e-9)
        assertEquals(Instant.parse("2026-12-16T10:20:00Z"), basel.time)
        assertEquals(0.0, distanceKm(basel.station.point, Point(47.5413, 7.5836)), 0.3)
        assertTrue(basel.station.altitude in 300..330)
    }

    @Test
    fun theMissingMarkerIsDropped() {
        val json = fixture("meteoswiss_temperature.json").replace("\"value\": 4.4", "\"value\": 99999")
        val basel = MeteoSwiss.parse(json).single { it.station.code == "BAS" }
        assertNull(basel.value)
    }

    @Test
    fun layersMergeIntoOneStationEach() {
        val stations = MeteoSwiss.merge(
            mapOf(
                MeteoSwiss.Layer.TEMPERATURE to MeteoSwiss.parse(fixture("meteoswiss_temperature.json")),
                MeteoSwiss.Layer.RAIN to MeteoSwiss.parse(fixture("meteoswiss_rain.json")),
            ),
        )
        println(stations.values.joinToString("\n"))
        assertEquals(6, stations.size)
        val bern = stations.getValue("BER")
        assertEquals(2.3, bern.temperature!!, 1e-9)
        assertEquals(0.0, bern.rain!!, 1e-9)
        assertNull(bern.snowDepth)
        assertEquals(Instant.parse("2026-12-16T10:20:00Z"), bern.measuredAt)
    }

    @Test
    fun urlsAndNames() {
        assertEquals(
            "https://data.geo.admin.ch/ch.meteoschweiz.messwerte-gesamtschnee-1d/ch.meteoschweiz.messwerte-gesamtschnee-1d_en.json",
            MeteoSwiss.url(MeteoSwiss.Layer.SNOW),
        )
        assertEquals("Basel", MeteoSwiss.shortName("Basel / Binningen"))
        assertEquals("Lugano", MeteoSwiss.shortName("Lugano"))
    }
}

class DwdTest {
    @Test
    fun theNewestHourIsReadWithItsSnow() {
        val feldberg = Dwd.parse(fixture("dwd_feldberg.csv"))!!
        println(feldberg)
        assertEquals(Instant.parse("2026-12-16T09:00:00Z"), feldberg.time)
        assertEquals(5.2, feldberg.temperature, 1e-9)
        assertEquals(0, feldberg.code)
        assertEquals(28.0, feldberg.snowDepth!!, 1e-9)
    }

    @Test
    fun aThreeHourlyStationGivesItsLatestReport() {
        val kyiv = Dwd.parse(fixture("dwd_kyiv.csv"))!!
        println(kyiv)
        assertEquals(Instant.parse("2026-12-16T06:00:00Z"), kyiv.time)
        assertEquals(-2.7, kyiv.temperature, 1e-9)
        assertEquals(3, kyiv.code)
        assertEquals(7.0, kyiv.snowDepth!!, 1e-9)
    }

    @Test
    fun rowsWithoutTemperatureAreSkipped() {
        val lines = fixture("dwd_feldberg.csv").lines()
        val blanked = lines[3].split(';').toMutableList()
        val header = lines[0].split(';')
        blanked[header.indexOf("dry_bulb_temperature_at_2_meter_above_ground")] = "---"
        val csv = (lines.take(3) + blanked.joinToString(";") + lines.drop(4)).joinToString("\n")
        val observation = Dwd.parse(csv)!!
        assertEquals(Instant.parse("2026-12-16T08:00:00Z"), observation.time)
        assertNull(Dwd.parse(lines.take(3).joinToString("\n")))
        assertThrows(IllegalArgumentException::class.java) { Dwd.parse("no;header\n") }
    }

    @Test
    fun weatherCodesFallBackOnCloudCover() {
        assertEquals(63, Dwd.wmoCode(8.0, 100.0))
        assertEquals(75, Dwd.wmoCode(16.0, null))
        assertEquals(95, Dwd.wmoCode(26.0, 100.0))
        assertEquals(45, Dwd.wmoCode(null, 113.0))
        assertEquals(0, Dwd.wmoCode(null, 0.0))
        assertEquals(2, Dwd.wmoCode(null, 50.0))
        assertEquals(3, Dwd.wmoCode(31.0, 90.0))
        assertNull(Dwd.wmoCode(null, null))
    }
}

class SlfTest {
    @Test
    fun theNewestSnowDepthWins() {
        val depth = Slf.parse(fixture("slf_csl2.json"))!!
        println(depth)
        assertEquals(Instant.parse("2026-12-16T10:00:00Z"), depth.time)
        assertEquals(35.482, depth.centimetres, 1e-9)
    }

    @Test
    fun noSnowDepthIsNull() {
        assertNull(Slf.parse("""[{"measure_date":"2026-12-16T10:00:00Z","HS":null},{"measure_date":"2026-12-16T10:30:00Z"}]"""))
        assertNull(Slf.parse("[]"))
    }
}

class OpenMeteoTest {
    private val forecast = OpenMeteo.parseForecast(fixture("open_meteo_basel.json"), "Basel")

    @Test
    fun theForecastIsReadInLocalTime() {
        println("${forecast.hours.size} hours, ${forecast.days.size} days, offset ${forecast.offset}")
        assertEquals(192, forecast.hours.size)
        assertEquals(8, forecast.days.size)
        assertEquals(ZoneOffset.ofHours(1), forecast.offset)
        val midnight = forecast.hours.single { it.time == LocalDateTime.parse("2026-12-15T00:00") }
        assertEquals(8.1, midnight.temperature, 1e-9)
        assertEquals(3, midnight.code)
        assertFalse(midnight.day)
        assertEquals(0, midnight.rainChance)
        val rainy = forecast.days.single { it.date == LocalDate.parse("2026-12-20") }
        assertEquals(12.2, rainy.precipitation, 1e-9)
        assertEquals(75, rainy.rainChance)
        assertEquals(3.1, rainy.low, 1e-9)
    }

    @Test
    fun theNextHoursStartAfterNow() {
        val hours = forecast.nextHours(LocalDateTime.parse("2026-12-14T23:20"))
        println(hours.joinToString { "${it.time.toLocalTime()} ${it.temperature}°" })
        assertEquals(8, hours.size)
        assertEquals(LocalDateTime.parse("2026-12-15T00:00"), hours.first().time)
        assertEquals(LocalDateTime.parse("2026-12-15T07:00"), hours.last().time)
    }

    @Test
    fun daysStartToday() {
        val days = forecast.daysFrom(LocalDate.parse("2026-12-16"))
        assertEquals(5, days.size)
        assertEquals(LocalDate.parse("2026-12-16"), days.first().date)
    }

    @Test
    fun currentValuesComeBackInTheOrderAsked() {
        val current = OpenMeteo.parseCurrent(fixture("open_meteo_current.json"), 3)
        println(current)
        assertEquals(listOf(5.1, 3.8, 7.5), current.map { it.temperature })
        assertEquals(18.0, current[1].snowDepth!!, 1e-9)
        assertTrue(current.all { it.day && it.code == 0 })
        assertThrows(IllegalArgumentException::class.java) { OpenMeteo.parseCurrent(fixture("open_meteo_current.json"), 4) }
    }

    @Test
    fun aSinglePlaceAnswersWithAnObject() {
        val single = """{"current":{"temperature_2m":-1.5,"weather_code":null,"is_day":0}}"""
        val current = OpenMeteo.parseCurrent(single, 1).single()
        assertEquals(-1.5, current.temperature!!, 1e-9)
        assertNull(current.code)
        assertFalse(current.day)
        assertNull(current.snowDepth)
    }

    @Test
    fun theCurrentUrlBatchesThePlaces() {
        val url = OpenMeteo.currentUrl(listOf(Point(47.5413, 7.5836), Point(46.9387, 8.4757)), OpenMeteo.SWISS_MODEL, snow = true)
        println(url)
        assertEquals(
            "https://api.open-meteo.com/v1/forecast?latitude=47.5413,46.9387&longitude=7.5836,8.4757" +
                "&current=temperature_2m,weather_code,is_day,snow_depth&timezone=auto&models=meteoswiss_icon_ch1",
            url,
        )
        assertFalse(OpenMeteo.currentUrl(listOf(Point(1.0, 2.0)), null, snow = false).contains("models"))
        assertThrows(IllegalArgumentException::class.java) { OpenMeteo.currentUrl(emptyList(), null, false) }
    }
}

class GeocodingTest {
    @Test
    fun resultsSayWhereTheyAre() {
        val found = Geocoding.parse(fixture("geocoding_freiburg.json"))
        found.forEach(::println)
        assertEquals(6, found.size)
        assertEquals("Freiburg im Breisgau", found[0].name)
        assertEquals("Freiburg im Breisgau, Baden-Wurttemberg, Germany", found[0].label)
        assertEquals(47.9959, found[0].point.latitude, 1e-9)
    }

    @Test
    fun noMatchIsEmpty() {
        assertTrue(Geocoding.parse("""{"generationtime_ms":0.2}""").isEmpty())
        assertEquals(
            "https://geocoding-api.open-meteo.com/v1/search?name=St.+Gallen&count=6&language=en&format=json",
            Geocoding.url(" St. Gallen "),
        )
    }
}
