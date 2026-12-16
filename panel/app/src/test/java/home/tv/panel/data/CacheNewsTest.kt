package home.tv.panel.data

import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.kxml2.io.KXmlParser

/** A clock the test moves by hand. */
class ManualClock(var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): Clock = this
}

class CacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val url = "https://example.test/data.json"
    private val clock = ManualClock(Instant.parse("2026-12-16T10:00:00Z"))

    @Test
    fun aFreshCopyIsServedWithoutFetching() = runTest {
        val http = FakeHttp.texts(mapOf(url to "first"))
        val cache = Cache(folder.root, http, clock)
        assertEquals("first", cache.get(url, Duration.ofMinutes(10)).text())
        clock.now = clock.now.plusSeconds(300)
        val again = cache.get(url, Duration.ofMinutes(10))
        println("requests ${http.requested}, second copy fetched ${again.fetched}")
        assertEquals(1, http.requested.size)
        assertTrue(again.fresh)
        assertEquals(Instant.parse("2026-12-16T10:00:00Z"), again.fetched)
    }

    @Test
    fun anOldCopyIsFetchedAgain() = runTest {
        val http = FakeHttp.texts(mapOf(url to "first"))
        val cache = Cache(folder.root, http, clock)
        cache.get(url, Duration.ofMinutes(10))
        clock.now = clock.now.plusSeconds(601)
        cache.get(url, Duration.ofMinutes(10))
        assertEquals(2, http.requested.size)
    }

    @Test
    fun aFailedFetchFallsBackToTheOldCopy() = runTest {
        val http = FakeHttp.texts(mapOf(url to "first"))
        val cache = Cache(folder.root, http, clock)
        cache.get(url, Duration.ofMinutes(10))
        clock.now = clock.now.plusSeconds(3600)
        http.failing = { FetchException.HttpStatus(it, 503) }
        val stale = cache.get(url, Duration.ofMinutes(10))
        println("stale copy from ${stale.fetched}, fresh=${stale.fresh}")
        assertFalse(stale.fresh)
        assertEquals("first", stale.text())
        assertEquals(Instant.parse("2026-12-16T10:00:00Z"), stale.fetched)
    }

    @Test
    fun aFailureWithNoCopyIsReported() = runTest {
        val cache = Cache(folder.root, FakeHttp.texts(emptyMap()), clock)
        val failure = runCatching { cache.get(url, Duration.ofMinutes(10)) }.exceptionOrNull()
        println(failure)
        assertTrue(failure is FetchException.Unreachable)
    }

    @Test
    fun theSizeLimitReachesTheFetch() = runTest {
        val cache = Cache(folder.root, FakeHttp(mapOf(url to ByteArray(2048))), clock)
        assertTrue(runCatching { cache.get(url, Duration.ofMinutes(10), limit = 1024) }.exceptionOrNull() is FetchException.TooLarge)
        assertArrayEquals(ByteArray(2048), cache.get(url, Duration.ofMinutes(10), limit = 4096).bytes)
    }

    @Test
    fun pruneDropsWhatOutlivedItsKeep() = runTest {
        val other = "https://example.test/other.json"
        val cache = Cache(folder.root, FakeHttp.texts(mapOf(url to "a", other to "b")), clock, keep = Duration.ofHours(1))
        cache.get(url, Duration.ofMinutes(10))
        clock.now = clock.now.plusSeconds(3000)
        cache.get(other, Duration.ofMinutes(10))
        clock.now = clock.now.plusSeconds(1200)
        cache.prune()
        val left = folder.root.listFiles()!!.map(File::getName)
        println("left after prune: $left")
        assertEquals(1, left.size)
    }
}

class NewsTest {
    private val bbc = Feed("BBC", "Europe", "https://feeds.bbci.co.uk/news/world/europe/rss.xml")
    private val bz = Feed("bz Basel", "Basel", "https://www.bzbasel.ch/basel.rss")
    private val kyiv = Feed("Kyiv Independent", "Ukraine", "https://kyivindependent.com/news-archive/rss/")
    private val now = Instant.parse("2026-12-16T10:30:00Z")

    private fun parse(name: String, feed: Feed) = News.parse(fixture(name), feed, KXmlParser())

    @Test
    fun rssDatesInBothFormsAreRead() {
        val europe = parse("rss_bbc_europe.xml", bbc)
        val basel = parse("rss_bz_basel.xml", bz)
        (europe + basel).forEach { println("${it.source} ${it.published} ${it.title}") }
        assertEquals(4, europe.size)
        assertEquals("Trump closes G20 summit saying Putin wants a deal, but Zelensky does not", europe[0].title)
        assertEquals(Instant.parse("2026-12-16T10:02:36Z"), europe[0].published)
        assertEquals(4, basel.size)
        assertEquals("Familienausflug zum Tatort: 60 Jahre «Blow-up»", basel[0].title)
        assertEquals(Instant.parse("2026-12-16T10:06:03.268Z"), basel[0].published)
        assertEquals("Basel", basel[0].topic)
    }

    @Test
    fun theChannelTitleIsNotAHeadline() {
        assertFalse(parse("rss_bbc_europe.xml", bbc).any { it.title == "BBC News" })
    }

    @Test
    fun mixTakesTheNewestOfEachFeedAndDropsStaleOnes() {
        val mixed = News.mix(listOf(parse("rss_bz_basel.xml", bz), parse("rss_bbc_europe.xml", bbc), parse("rss_kyiv.xml", kyiv)), now, perFeed = 2)
        mixed.forEach { println("${it.published} ${it.source}: ${it.title}") }
        assertEquals(6, mixed.size)
        assertEquals(mixed.sortedByDescending { it.published }, mixed)
        assertEquals(2, mixed.count { it.source == "bz Basel" })
        assertFalse(mixed.any { it.published.isBefore(now.minus(News.MAX_AGE)) })
        val withTicker = News.mix(listOf(parse("rss_bz_basel.xml", bz)), now, perFeed = 10)
        assertEquals(3, withTicker.size)
    }

    @Test
    fun aRepeatedHeadlineShowsOnce() {
        val europe = parse("rss_bbc_europe.xml", bbc)
        val world = europe.map { it.copy(topic = "World") }
        assertEquals(3, News.mix(listOf(europe, world), now, perFeed = 3).size)
    }

    @Test
    fun brokenXmlNamesTheFeed() {
        val error = assertThrows(IllegalArgumentException::class.java) { News.parse("<rss><channel><item><title>x</item>", bbc, KXmlParser()) }
        println(error.message)
        assertTrue(error.message!!.contains(bbc.url))
    }

    @Test
    fun agoReadsNaturally() {
        assertEquals("now", News.ago(now.minusSeconds(30), now))
        assertEquals("now", News.ago(now.plusSeconds(120), now))
        assertEquals("12 min ago", News.ago(now.minusSeconds(12 * 60), now))
        assertEquals("3 h ago", News.ago(now.minusSeconds(3 * 3600 + 59 * 60), now))
        assertEquals("2 days ago", News.ago(now.minusSeconds(50 * 3600), now))
    }

    @Test
    fun datesInOtherFormsAreNull() {
        assertEquals(Instant.parse("2026-12-16T10:02:47Z"), News.parseDate("Wed, 16 Dec 2026 10:02:47 +0000"))
        assertEquals(Instant.parse("2026-12-16T05:26:09Z"), News.parseDate(" 2026-12-16T05:26:09.000Z "))
        assertNull(News.parseDate("yesterday"))
    }
}
