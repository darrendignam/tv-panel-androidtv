package home.tv.panel.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    private val levels = Level.parseAll(asset("maps/levels.json"))
    private val city = levels.single { it.key == "basel-city" }
    private val europe = levels.single { it.key == "europe" }

    @Test
    fun levelsAreReadFromTheShippedAsset() {
        println(levels.joinToString { "${it.key} ${it.heightKm} km ${it.projection}" })
        assertEquals(listOf("basel-city", "greater-basel", "three-countries", "switzerland", "europe"), levels.map { it.key })
        assertEquals(Projection.LAEA, europe.projection)
        assertTrue(levels.all { it.width == 960 && it.height == 540 })
        assertEquals(540 / 6.5, city.pixelsPerKm, 1e-9)
    }

    @Test
    fun theCentreLandsMidMapAndNorthIsUp() {
        val centre = city.pixel(city.centre)
        assertEquals(480.0, centre.x, 1e-9)
        assertEquals(270.0, centre.y, 1e-9)
        val north = city.pixel(Point(city.centre.latitude + 0.01, city.centre.longitude))
        val east = city.pixel(Point(city.centre.latitude, city.centre.longitude + 0.01))
        println("0.01° north is at $north, 0.01° east at $east")
        assertTrue(north.y < centre.y)
        assertTrue(east.x > centre.x)
        assertEquals(1.112 * city.pixelsPerKm, centre.y - north.y, 0.5)
    }

    @Test
    fun locationInvertsPixelOnLocalLevels() {
        val corner = Pixel(0.0, 540.0)
        val point = city.location(corner)
        val back = city.pixel(point)
        println("south-west corner $point back at $back")
        assertEquals(corner.x, back.x, 1e-6)
        assertEquals(corner.y, back.y, 1e-6)
        assertThrows(IllegalStateException::class.java) { europe.location(corner) }
    }

    @Test
    fun containsHonoursTheMargin() {
        val binningen = Point(47.5413, 7.5836)
        val london = Point(51.5072, -0.1276)
        val moscow = Point(55.7558, 37.6173)
        println("London on Europe at ${europe.pixel(london)}, Moscow at ${europe.pixel(moscow)}")
        assertTrue(city.contains(binningen, 50.0))
        assertFalse(city.contains(london))
        assertTrue(europe.contains(london, 36.0))
        val edge = city.location(Pixel(20.0, 270.0))
        assertTrue(city.contains(edge))
        assertFalse(city.contains(edge, 50.0))
    }

    @Test
    fun lv95RoundTripsWithinAMetre() {
        val binningen = Point(47.5413, 7.5836)
        val lv95 = Lv95.of(binningen)
        val back = lv95.toWgs84()
        println("Binningen LV95 $lv95, back $back")
        assertEquals(2_610_915.0, lv95.east, 5.0)
        assertEquals(1_265_629.0, lv95.north, 5.0)
        assertEquals(0.0, distanceKm(binningen, back) * 1000, 1.0)
    }

    @Test
    fun distanceIsCloseEnoughForSorting() {
        val basel = Point(47.5596, 7.5886)
        val zurich = Point(47.3769, 8.5417)
        val distance = distanceKm(basel, zurich)
        println("Basel to Zurich $distance km")
        assertEquals(74.0, distance, 2.0)
    }
}
