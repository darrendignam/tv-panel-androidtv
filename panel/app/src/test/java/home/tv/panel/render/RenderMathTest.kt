package home.tv.panel.render

import home.tv.panel.data.RadarWindow
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelSizeTest {
    @Test
    fun theDesignSizeSplitsAsTheLayoutDoes() {
        val size = PanelSize.DEFAULT
        println("frame ${size.frameWidth} x ${size.height}, news ${size.newsWidth}, scale ${size.scale}")
        assertEquals(1f, size.scale, 0f)
        assertEquals(1368, size.frameWidth)
        assertEquals(380, size.newsWidth)
    }

    @Test
    fun aShorterBandScalesTheDrawingButNotTheNewsColumn() {
        val band = PanelSize(1776, 532, 2f)
        println("scale ${band.scale}, frame ${band.frameWidth}")
        assertEquals(532 / 540f, band.scale, 1e-6f)
        assertEquals(380, band.newsWidth)
        assertEquals(1368, band.frameWidth)
    }

    @Test
    fun anotherDensityKeepsTheDpColumns() {
        val hd = PanelSize(1184, 360, 1.3333334f)
        assertEquals(253, hd.newsWidth)
        assertEquals(1184 - 253 - 19, hd.frameWidth)
    }
}

class RainScaleTest {
    @Test
    fun dryAndMissingAreClear() {
        assertEquals(0.0, RainScale.level(Float.NaN), 0.0)
        assertEquals(0.0, RainScale.level(0.05f), 0.0)
        assertEquals(0, RainScale.colour(0.0))
        assertEquals(0, RainScale.colour(0.99))
    }

    @Test
    fun eachTenfoldIsSixtyLevelsAndClassesFollowTheLegend() {
        assertEquals(1.0, RainScale.level(0.1f), 1e-6)
        assertEquals(61.0, RainScale.level(1f), 1e-5)
        assertEquals(121.0, RainScale.level(10f), 1e-5)
        fun rgb(rate: Float) = RainScale.colour(RainScale.level(rate)) and 0xFFFFFF
        assertEquals(0x4678EB, rgb(0.2f))
        assertEquals(0x00D7E6, rgb(1.5f))
        assertEquals(0xFF8C00, rgb(12f))
        assertEquals(0xAA46FF, rgb(100f))
        assertEquals(RainScale.ALPHA, RainScale.colour(RainScale.level(3f)) ushr 24)
    }

    @Test
    fun pixelsBlendBetweenCellCentres() {
        val window = RadarWindow(Instant.EPOCH, 0.0, 0.0, 2, 2, floatArrayOf(0f, 20f, 0f, 20f))
        val pixels = RainScale.pixels(window, 0.0, 0.0, 0.5, 0.5, 4, 1)
        println(pixels.joinToString { "%08x".format(it) })
        assertEquals(0, pixels[0])
        assertTrue(pixels[3] != 0)
        assertEquals(0xFF8C00, pixels[3] and 0xFFFFFF)
        assertTrue("the middle is between dry and 10 mm/h", pixels[2] != pixels[3])
    }

    @Test
    fun aDegenerateWindowDrawsNothing() {
        val single = RadarWindow(Instant.EPOCH, 0.0, 0.0, 1, 1, floatArrayOf(50f))
        assertTrue(RainScale.pixels(single, 0.0, 0.0, 1.0, 1.0, 3, 3).all { it == 0 })
    }
}

class IconTest {
    @Test
    fun weatherCodesPickTheirIcon() {
        assertEquals("clear-day", Ink.iconFor(0, true))
        assertEquals("clear-night", Ink.iconFor(0, false))
        assertEquals("partly-cloudy-night", Ink.iconFor(2, false))
        assertEquals("overcast-day", Ink.iconFor(3, true))
        assertEquals("fog-day", Ink.iconFor(48, true))
        assertEquals("drizzle", Ink.iconFor(53, true))
        assertEquals("sleet", Ink.iconFor(66, true))
        assertEquals("rain", Ink.iconFor(63, false))
        assertEquals("partly-cloudy-day-rain", Ink.iconFor(81, true))
        assertEquals("snow", Ink.iconFor(73, true))
        assertEquals("partly-cloudy-night-snow", Ink.iconFor(85, false))
        assertEquals("thunderstorms-rain", Ink.iconFor(99, true))
        assertEquals("cloudy", Ink.iconFor(null, true))
        assertEquals("cloudy", Ink.iconFor(4, true))
    }

    @Test
    fun everyIconTheMappingNamesShips() {
        val names = (listOf(null) + (0..99).toList()).flatMap { listOf(Ink.iconFor(it, true), Ink.iconFor(it, false)) }.toSet() + "snowflake"
        val missing = names.filterNot { java.io.File("src/main/assets/icons/$it.png").isFile }
        println("${names.size} icons used, missing: $missing")
        assertTrue(missing.isEmpty())
    }

    @Test
    fun degreesRound() {
        assertEquals("-3°", Ink.degrees(-2.6))
        assertEquals("0°", Ink.degrees(-0.4))
        assertEquals("–", Ink.degrees(null))
    }
}

class FrameStoreTest {
    @get:org.junit.Rule
    val folder = org.junit.rules.TemporaryFolder()

    @Test
    fun theManifestRoundTripsAndABrokenOneReadsAsNone() {
        val store = FrameStore(java.io.File(folder.root, "frames"))
        assertEquals(null, store.read())
        store.write(FrameSet(7, 10, 4, departures = true, pan = 3))
        assertEquals(FrameSet(7, 10, 4, departures = true, pan = 3), store.read())
        java.io.File(folder.root, "frames/manifest.json").writeText("{\"version\":3,\"frames\":10,\"pages\":2}")
        assertEquals("a manifest from before departures has none", FrameSet(3, 10, 2, departures = false), store.read())
        java.io.File(folder.root, "frames/manifest.json").writeText("{\"version\":")
        assertEquals(null, store.read())
        assertTrue(java.io.File(folder.root, "frames").list()!!.none { it.endsWith(".tmp") })
    }

    @Test
    fun pagesBeyondTheCountAreDropped() {
        val dir = folder.newFolder("frames")
        val store = FrameStore(dir)
        (0 until 6).forEach { store.page(it).writeText("page $it") }
        store.frame(0).writeText("frame")
        store.dropPagesFrom(4)
        println(dir.list()!!.sorted())
        assertEquals(listOf("frame-0.png", "news-0.png", "news-1.png", "news-2.png", "news-3.png"), dir.list()!!.sorted())
    }
}

class ColumnTest {
    @Test
    fun departuresFollowEveryNewsPage() {
        val column = FrameSet(1, 10, 3, departures = true).column
        println(column)
        assertEquals(
            listOf(ColumnItem.News(0), ColumnItem.Departures, ColumnItem.News(1), ColumnItem.Departures, ColumnItem.News(2), ColumnItem.Departures),
            column,
        )
    }

    @Test
    fun withoutDeparturesTheColumnIsTheNewsPages() {
        assertEquals(listOf(ColumnItem.News(0), ColumnItem.News(1)), FrameSet(1, 10, 2).column)
    }

    @Test
    fun onlyANewOrderOrPanNeedsNewViews() {
        val set = FrameSet(4, 10, 3, departures = true, pan = 1)
        assertTrue(set.columnChanged(null))
        assertFalse("new pictures in the same places", set.copy(version = 5).columnChanged(set))
        assertTrue(set.copy(pan = 2).columnChanged(set))
        assertTrue(set.copy(pages = 4).columnChanged(set))
        assertTrue(set.copy(departures = false).columnChanged(set))
    }

    @Test
    fun withoutNewsTheDeparturesStandAlone() {
        assertEquals(listOf(ColumnItem.Departures), FrameSet(1, 10, 0, departures = true).column)
        assertEquals(emptyList<ColumnItem>(), FrameSet(1, 10, 0).column)
    }
}

class DeparturesLayoutTest {
    private val page = PanelSize.DESIGN_HEIGHT

    @Test
    fun aFullHeightPageHoldsFourDirections() {
        println("rows on 540: ${DeparturesPainter.rows(page)}, on 300: ${DeparturesPainter.rows(300f)}")
        assertEquals("48 both ways again plus the 33 both ways", 4, DeparturesPainter.rows(page))
        assertEquals(2, DeparturesPainter.rows(300f))
        assertEquals(0, DeparturesPainter.rows(50f))
    }

    @Test
    fun aLongerListPansInHalfPagesUpToTheLimit() {
        val pans = (0..20).associateWith { DeparturesPainter.pan(it, page) }
        println(pans)
        assertEquals(0, pans[4])
        assertEquals("a row too many pans a quarter page, not half", 1, pans[5])
        assertEquals(3, pans[8])
        assertEquals(DeparturesPainter.MAX_PAN, pans[20])
        assertEquals(1080f, DeparturesPainter.height(page, 4))
        for (rows in 1..20) {
            val pan = DeparturesPainter.pan(rows, page)
            val shown = DeparturesPainter.rows(DeparturesPainter.height(page, pan))
            assertTrue("$rows rows on $pan half pages show $shown", shown >= minOf(rows, 15))
        }
    }

    @Test
    fun everyPanHasALayoutThatEndsWithinTheColumnsTurn() {
        val turn = Regex("flipInterval=\"(\\d+)\"").find(home.tv.panel.data.res("layout/panel_news.xml"))!!.groupValues[1].toLong()
        for (pan in 1..DeparturesPainter.MAX_PAN) {
            val layout = home.tv.panel.data.res("layout/panel_pan_$pan.xml")
            val animation = home.tv.panel.data.res("anim/pan_$pan.xml")
            val offset = Regex("startOffset=\"(\\d+)\"").find(animation)!!.groupValues[1].toLong()
            val duration = Regex("duration=\"(\\d+)\"").find(animation)!!.groupValues[1].toLong()
            println("pan $pan: ${offset + duration} ms of $turn")
            assertTrue(layout.contains("@anim/pan_${pan}_layout"))
            assertTrue(home.tv.panel.data.res("anim/pan_${pan}_layout.xml").contains("@anim/pan_$pan\""))
            assertTrue("moves $pan quarter pages", animation.contains("android:toYDelta=\"-${pan * 25}%p\""))
            assertTrue("pan $pan ends before the next page", offset + duration < turn)
        }
    }
}
