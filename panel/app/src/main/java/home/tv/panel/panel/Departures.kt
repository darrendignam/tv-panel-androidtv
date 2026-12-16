package home.tv.panel.panel

import home.tv.panel.data.Board
import home.tv.panel.data.Cache
import home.tv.panel.data.Departure
import home.tv.panel.data.Stop
import home.tv.panel.data.Transit
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The settings' stop, kept while its departures are switched off so switching back on brings it back. */
data class StopChoice(val on: Boolean, val stop: Stop) {
    val shown: Stop? get() = stop.takeIf { on }
}

/** A board and when it was fetched: an old copy, after a failed fetch, says so on the page. */
class LiveBoard(val board: Board, val fetched: Instant)

/** What leaves the stop, for the symbol under the line number. */
enum class Kind { BUS, TRAM, TRAIN, BOAT, CABLEWAY }

/**
 * One line one way, with its next [departures]. A direction is the line and the stop it calls at next, so short
 * turns ("Papiermühle, Bahnhof") and branches share a row with full runs ("Ittigen, Kappelisacker"), and a line
 * that serves the stop one way only, at its terminus or on diversion, simply has one row.
 */
data class Direction(val category: String, val line: String, val toward: String, val departures: List<Departure>) {
    val destination: String get() = departures.first().destination
    val kind: Kind get() = Departures.kind(category)
    val badge: String get() = Departures.badge(category, line)
}

object Departures {
    const val PER_DIRECTION = 2
    /** New live data is out every 30 s; a page drawn each minute should not reuse the last minute's answer. */
    val BOARD_AGE: Duration = Duration.ofSeconds(45)
    /** A bus due this minute is still at the stop. */
    val GRACE: Duration = Duration.ofSeconds(30)
    /** Older than this, the page says the times are not live. */
    val STALE: Duration = Duration.ofMinutes(5)
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
    /** The timetable's service categories that are not trains; anything else on rails is. */
    private val KINDS = mapOf(
        Kind.BUS to setOf("B", "BN", "BP", "BUS", "CAR", "EXB", "KB", "NFB", "RUB", "TX", "TAX"),
        Kind.TRAM to setOf("T", "TN", "NFT", "M"),
        Kind.BOAT to setOf("BAT", "BAV", "FAE", "KAT"),
        Kind.CABLEWAY to setOf("FUN", "GB", "PB", "SL", "LB", "ASC"),
    )

    suspend fun fetch(cache: Cache, stop: Stop): LiveBoard {
        val fetched = cache.get(Transit.boardUrl(stop), BOARD_AGE)
        return LiveBoard(Transit.parse(fetched.text()), fetched.fetched)
    }

    /** Every direction still to come at [now], the soonest first, as a departures board lists them. */
    fun directions(board: Board, now: Instant, perDirection: Int = PER_DIRECTION): List<Direction> {
        val oldest = now.minus(GRACE)
        return board.departures
            .filter { it.expected.isAfter(oldest) }
            .groupBy { Triple(it.category, it.line, it.next ?: it.destination) }
            .map { (key, departures) -> Direction(key.first, key.second, key.third, departures.sortedBy { it.expected }.take(perDirection)) }
            .sortedWith(compareBy<Direction>({ it.departures.first().expected }, { it.line.toIntOrNull() ?: Int.MAX_VALUE }, { it.line }))
    }

    fun kind(category: String): Kind = KINDS.entries.firstOrNull { category.uppercase(Locale.ROOT) in it.value }?.key ?: Kind.TRAIN

    /**
     * The line as the station's own display names it: a bus or tram by its number ("33"), a train by its category
     * and line ("IC 3", "S3"), and a long-distance train without a line, whose number is the train's own, by its
     * category alone ("ICE").
     */
    fun badge(category: String, line: String): String {
        if (kind(category) != Kind.TRAIN) return line.ifEmpty { category }
        val trainNumber = line.length >= 4 && line.all { it.isDigit() } || line.startsWith("0")
        return when {
            line.isEmpty() || trainNumber -> category
            category.length == 1 -> "$category$line"
            else -> "$category $line"
        }
    }

    /** "now", "7 min", or past the hour the clock time, as on the stop's own display. */
    fun countdown(departure: Instant, now: Instant, zone: ZoneId): String {
        val minutes = Duration.between(now, departure).toMinutes()
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "$minutes min"
            else -> clock(departure, zone)
        }
    }

    /**
     * "13:24 · platform 7 · 1 min late · then 13:38": the times behind the countdown, and the next one. A time on a
     * later day says which: "tomorrow 06:20", "Fri 06:20".
     */
    fun detail(direction: Direction, now: Instant, zone: ZoneId): String {
        val first = direction.departures.first()
        val late = Duration.between(first.scheduled, first.expected).toMinutes()
        return listOfNotNull(
            day(first.expected, now, zone),
            first.platform?.let { "platform $it" },
            "$late min late".takeIf { late >= 1 },
            direction.departures.getOrNull(1)?.let { "then ${day(it.expected, now, zone)}" },
        ).joinToString("  ·  ")
    }

    private fun day(time: Instant, now: Instant, zone: ZoneId): String {
        val date = time.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (date) {
            today -> clock(time, zone)
            today.plusDays(1) -> "tomorrow ${clock(time, zone)}"
            else -> "${date.format(WEEKDAY)} ${clock(time, zone)}"
        }
    }

    /** "live 13:16", or "as of 13:02" when the last fetch failed and this is an older copy. */
    fun stamp(fetched: Instant, now: Instant, zone: ZoneId): String =
        if (Duration.between(fetched, now) > STALE) "as of ${clock(fetched, zone)}" else "live ${clock(fetched, zone)}"

    fun clock(time: Instant, zone: ZoneId): String = time.atZone(zone).format(CLOCK)
}

enum class Work { FULL, DEPARTURES }

/**
 * What a look at the panel asks for: the whole panel every [FULL], and in between only the departures page every
 * [DEPARTURES], so its countdown stays right without drawing ten maps a minute.
 */
object Pace {
    val FULL: Duration = Duration.ofMinutes(5)
    val DEPARTURES: Duration = Duration.ofMinutes(1)

    fun due(now: Instant, lastRender: Instant?, lastDepartures: Instant?, departuresOn: Boolean, force: Boolean = false): Work? = when {
        force || lastRender == null || Duration.between(lastRender, now) >= FULL -> Work.FULL
        departuresOn && (lastDepartures == null || Duration.between(lastDepartures, now) >= DEPARTURES) -> Work.DEPARTURES
        else -> null
    }
}
