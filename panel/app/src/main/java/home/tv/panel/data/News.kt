package home.tv.panel.data

import java.io.StringReader
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

data class Feed(val source: String, val topic: String, val url: String)

data class Headline(val source: String, val topic: String, val title: String, val published: Instant)

/** RSS 2.0 headlines: Basel in German, the rest in English, as the panel's settings were agreed. */
object News {
    val FEEDS = listOf(
        Feed("bz Basel", "Basel", "https://www.bzbasel.ch/basel.rss"),
        Feed("BaZ", "Basel", "https://partner-feeds.publishing.tamedia.ch/rss/bazonline/basel"),
        Feed("BBC", "Europe", "https://feeds.bbci.co.uk/news/world/europe/rss.xml"),
        Feed("BBC", "UK", "https://feeds.bbci.co.uk/news/uk/rss.xml"),
        Feed("BBC", "World", "https://feeds.bbci.co.uk/news/world/rss.xml"),
        Feed("Kyiv Independent", "Ukraine", "https://kyivindependent.com/news-archive/rss/"),
        Feed("Al Jazeera", "Conflicts", "https://www.aljazeera.com/xml/rss/all.xml"),
    )
    const val PER_FEED = 3
    /** Older items are a feed's pinned or ticker pages that keep their first date, not news. */
    val MAX_AGE: Duration = Duration.ofDays(2)

    /** Items with a title and a date it can read; others are skipped rather than shown undated. */
    fun parse(xml: String, feed: Feed, parser: XmlPullParser): List<Headline> {
        parser.setInput(StringReader(xml))
        val headlines = mutableListOf<Headline>()
        var inItem = false
        var title: String? = null
        var date: String? = null
        try {
            while (true) {
                when (parser.next()) {
                    XmlPullParser.END_DOCUMENT -> return headlines
                    XmlPullParser.START_TAG -> when {
                        parser.name == "item" -> { inItem = true; title = null; date = null }
                        inItem && parser.name == "title" -> title = parser.nextText()
                        inItem && (parser.name == "pubDate" || parser.name == "dc:date" || parser.name == "date") -> date = parser.nextText()
                    }
                    XmlPullParser.END_TAG -> if (parser.name == "item") {
                        inItem = false
                        val text = title?.let(::clean)
                        val published = date?.let(::parseDate)
                        if (!text.isNullOrEmpty() && published != null) headlines += Headline(feed.source, feed.topic, text, published)
                    }
                }
            }
        } catch (broken: XmlPullParserException) {
            throw IllegalArgumentException("unreadable RSS from ${feed.url}: ${broken.message}", broken)
        }
    }

    /** The newest [perFeed] recent items of each feed, newest first overall, so no single feed fills the column. */
    fun mix(feeds: List<List<Headline>>, now: Instant, perFeed: Int = PER_FEED): List<Headline> {
        val seen = mutableSetOf<String>()
        val oldest = now.minus(MAX_AGE)
        return feeds.flatMap { items ->
            items.filter { it.published.isAfter(oldest) }.sortedByDescending { it.published }.filter { seen.add(it.title) }.take(perFeed)
        }.sortedByDescending { it.published }
    }

    /** "now", "12 min ago", "3 h ago", "2 days ago". */
    fun ago(then: Instant, now: Instant): String {
        val minutes = Duration.between(then, now).toMinutes().coerceAtLeast(0)
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "$minutes min ago"
            minutes < 48 * 60 -> "${minutes / 60} h ago"
            else -> "${minutes / 1440} days ago"
        }
    }

    fun parseDate(text: String): Instant? {
        val trimmed = text.trim()
        return try {
            ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        } catch (notRfc: DateTimeParseException) {
            try {
                OffsetDateTime.parse(trimmed).toInstant()
            } catch (notIso: DateTimeParseException) {
                null
            }
        }
    }

    private fun clean(title: String): String = title.replace(Regex("\\s+"), " ").trim()
}
