package home.tv.panel.panel

import home.tv.panel.data.Cache
import home.tv.panel.data.Current
import home.tv.panel.data.Dwd
import home.tv.panel.data.DwdObservation
import home.tv.panel.data.Forecast
import home.tv.panel.data.Headline
import home.tv.panel.data.Level
import home.tv.panel.data.Lv95Box
import home.tv.panel.data.MeteoSwiss
import home.tv.panel.data.News
import home.tv.panel.data.OpenMeteo
import home.tv.panel.data.Projection
import home.tv.panel.data.Radar
import home.tv.panel.data.RadarWindow
import home.tv.panel.data.Slf
import home.tv.panel.data.SnowDepth
import home.tv.panel.data.Stop
import home.tv.panel.data.SwissStation
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.xmlpull.v1.XmlPullParser

/** One map level, ready to draw. */
class LevelView(val plan: Plan, val weather: List<Shown>, val snow: List<Shown>, val rain: RadarWindow?, val measuredAt: Instant?) {
    val level: Level get() = plan.level
}

/**
 * Everything a render needs, per level where it varies: the forecast column's [places] and their [forecasts].
 * [board] is null when departures are off or their stop never answered. [problems] names the sources that failed
 * with no older copy to fall back on.
 */
class PanelData(
    val views: List<LevelView>,
    val places: List<Site>,
    val forecasts: List<Forecast?>,
    val headlines: List<Headline>,
    val board: LiveBoard?,
    val problems: List<String>,
    val now: Instant,
)

data class ForecastChoice(val mode: ForecastMode, val place: Site?)

/** The failures of one round, each costing only its own part of the panel. */
private class Problems {
    private val failures = Collections.synchronizedList(mutableListOf<String>())

    suspend fun <T> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        failures += "$what: ${failure.message}"
        null
    }

    fun all(): List<String> = failures.toList()
}

/**
 * One round of fetching: each source through [cache] at its own pace, independent sources in parallel, a failed
 * source costing only its own part of the panel. Radar files go to [radarCache]: a new one every five minutes,
 * worth keeping only until the next.
 */
class Refresh(
    private val cache: Cache,
    private val radarCache: Cache,
    private val levels: List<Level>,
    private val catalogue: Catalogue,
    private val newParser: () -> XmlPullParser,
    private val clock: Clock,
) {
    private val planner = Planner(catalogue)

    suspend fun run(choice: ForecastChoice, stop: Stop?): PanelData = coroutineScope {
        val now = clock.instant()
        val problems = Problems()
        val stationsJob = async { swissStations(problems) }
        val newsJob = async { headlines(problems, now) }
        val boardJob = async { stop?.let { problems.attempt("departures ${it.shortName}") { Departures.fetch(cache, it) } } }
        val forecastPlaces = Cycle.forecastPlaces(levels, catalogue, choice.mode, choice.place, now.epochSecond / 3600)
        val forecastsJob = async {
            forecastPlaces.distinct().map { site ->
                async { site to problems.attempt("forecast ${site.name}") { OpenMeteo.parseForecast(cache.get(OpenMeteo.forecastUrl(site.point), FORECAST_AGE).text(), site.name) } }
            }.awaitAll().toMap()
        }
        val city = levels.firstOrNull { it.key == Planner.BASEL_CITY }
        val radarJob = async { city?.let { level -> problems.attempt("radar") { Radar { radarCache.get(it, RADAR_FILE_AGE, Radar.MAX_FILE_BYTES).bytes }.latest(now, Lv95Box.of(level)) } } }

        val stations = stationsJob.await()
        val winter = Readings.isWinter(LocalDate.now(clock))
        val plans = levels.map { planner.plan(it, stations, winter) }
        val sites = plans.flatMap { it.weather + it.snow }.map { it.site }
        val dwdJobs = sites.mapNotNull { (it.source as? Source.Dwd)?.code }.distinct().map { code ->
            async { problems.attempt("DWD $code") { Dwd.parse(cache.get(Dwd.url(code), DWD_AGE).text()) }?.let { code to it } }
        }
        val slfJobs = plans.flatMap { it.snow }.mapNotNull { (it.site.source as? Source.Slf)?.code }.distinct().map { code ->
            async { problems.attempt("SLF $code") { Slf.parse(cache.get(Slf.url(code), SLF_AGE).text()) }?.let { code to it } }
        }
        val models = async { modelValues(plans, problems) }
        val measurements = Measurements(
            swiss = stations,
            dwd = dwdJobs.awaitAll().filterNotNull().toMap<String, DwdObservation>(),
            slf = slfJobs.awaitAll().filterNotNull().toMap<String, SnowDepth>(),
            now = now,
        )
        val current = models.await()
        val rain = radarJob.await()
        val measuredAt = stations[Planner.BASEL_STATION]?.measuredAt
        val views = plans.map { plan ->
            LevelView(
                plan,
                plan.weather.map { Shown(it, Readings.weather(it.site, current[it.site], measurements)) },
                plan.snow.map { Shown(it, Readings.snow(it.site, current[it.site], measurements)) },
                rain.takeIf { plan.radar },
                measuredAt,
            )
        }
        val forecasts = forecastsJob.await()
        cache.prune()
        radarCache.prune()
        PanelData(views, forecastPlaces, forecastPlaces.map { forecasts[it] }, newsJob.await(), boardJob.await(), problems.all(), now)
    }

    /** Each layer on its own: without the snow layer the temperatures still show. */
    private suspend fun swissStations(problems: Problems): Map<String, SwissStation> = coroutineScope {
        MeteoSwiss.Layer.entries.map { layer ->
            async {
                val age = if (layer == MeteoSwiss.Layer.SNOW) SNOW_LAYER_AGE else STATION_AGE
                problems.attempt("MeteoSwiss ${layer.id}") { MeteoSwiss.parse(cache.get(MeteoSwiss.url(layer), age).text()) }?.let { layer to it }
            }
        }.awaitAll().filterNotNull().toMap().let(MeteoSwiss::merge)
    }

    /** The model's weather at every marked place: one request for the Swiss model's area, one for Europe. */
    private suspend fun modelValues(plans: List<Plan>, problems: Problems): Map<Site, Current> =
        coroutineScope {
            plans.groupBy { it.level.projection }.map { (projection, group) ->
                async {
                    val sites = group.flatMap { it.weather + it.snow }.map { it.site }.distinct()
                    if (sites.isEmpty()) return@async emptyList()
                    val swiss = projection == Projection.LOCAL
                    val url = OpenMeteo.currentUrl(sites.map { it.point }, if (swiss) OpenMeteo.SWISS_MODEL else null, snow = swiss)
                    val values = problems.attempt("model $projection") { OpenMeteo.parseCurrent(cache.get(url, MODEL_AGE).text(), sites.size) }
                    values?.let { sites.zip(it) } ?: emptyList()
                }
            }.awaitAll().flatten().toMap()
        }

    private suspend fun headlines(problems: Problems, now: Instant): List<Headline> = coroutineScope {
        News.FEEDS.map { feed ->
            async { problems.attempt("news ${feed.source} ${feed.topic}") { News.parse(cache.get(feed.url, NEWS_AGE).text(), feed, newParser()) } ?: emptyList() }
        }.awaitAll().let { News.mix(it, now) }
    }

    companion object {
        val STATION_AGE: Duration = Duration.ofMinutes(10)
        val SNOW_LAYER_AGE: Duration = Duration.ofHours(1)
        /** A radar file never changes once out; the latest slot is found by name. */
        val RADAR_FILE_AGE: Duration = Duration.ofDays(1)
        val RADAR_KEEP: Duration = Duration.ofHours(1)
        val DWD_AGE: Duration = Duration.ofMinutes(20)
        val SLF_AGE: Duration = Duration.ofMinutes(30)
        val MODEL_AGE: Duration = Duration.ofMinutes(15)
        val FORECAST_AGE: Duration = Duration.ofHours(1)
        val NEWS_AGE: Duration = Duration.ofMinutes(10)
    }
}
