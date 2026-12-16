package home.tv.panel.panel

import home.tv.panel.data.Current
import home.tv.panel.data.DwdObservation
import home.tv.panel.data.SnowDepth
import home.tv.panel.data.SwissStation
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** What a marker says; [measured] is false where a model stands in, which the map marks with "~". */
data class Reading(val temperature: Double?, val code: Int?, val day: Boolean, val snowDepth: Double?, val measured: Boolean)

data class Shown(val marker: Marker, val reading: Reading)

/** Everything measured this round, by source code. */
data class Measurements(
    val swiss: Map<String, SwissStation>,
    val dwd: Map<String, DwdObservation>,
    val slf: Map<String, SnowDepth>,
    val now: Instant,
)

/** Measurements first, the model where nothing measures or the measurement is too old. */
object Readings {
    /** DWD's hourly reports arrive late and some stations report every 3 hours. */
    val OBSERVATION_MAX_AGE: Duration = Duration.ofHours(4)
    private val WINTER = setOf(11, 12, 1, 2, 3, 4)

    fun isWinter(date: LocalDate): Boolean = date.monthValue in WINTER

    fun weather(site: Site, model: Current?, measurements: Measurements): Reading {
        val modelled = Reading(model?.temperature, model?.code, model?.day ?: true, null, measured = false)
        return when (val source = site.source) {
            is Source.MeteoSwiss -> {
                val station = measurements.swiss[source.code]?.takeIf { it.temperature != null } ?: return modelled
                modelled.copy(temperature = station.temperature, code = measuredCode(station, model?.code, modelled.day), measured = true)
            }
            is Source.Dwd -> {
                val observation = measurements.dwd[source.code]
                    ?.takeIf { Duration.between(it.time, measurements.now) <= OBSERVATION_MAX_AGE } ?: return modelled
                modelled.copy(temperature = observation.temperature, code = observation.code ?: model?.code, measured = true)
            }
            is Source.Slf, null -> modelled
        }
    }

    fun snow(site: Site, model: Current?, measurements: Measurements): Reading {
        val measured = when (val source = site.source) {
            is Source.Dwd -> measurements.dwd[source.code]?.snowDepth
            is Source.Slf -> measurements.slf[source.code]?.centimetres
            is Source.MeteoSwiss -> measurements.swiss[source.code]?.snowDepth
            null -> null
        }
        return Reading(null, null, true, measured ?: model?.snowDepth, measured = measured != null)
    }

    /**
     * MeteoSwiss measures rain and sunshine, not the sky: let the measurements overrule the model where they can.
     * Rain in the last 10 minutes wins; a dry station is not shown raining; sunshine during the day means sun.
     */
    fun measuredCode(station: SwissStation, modelCode: Int?, day: Boolean): Int? {
        val rain = station.rain ?: 0.0
        val temperature = station.temperature ?: 5.0
        if (rain >= 0.1) {
            return when {
                temperature <= 0.5 -> 73
                temperature <= 2 -> 66
                rain >= 0.5 -> 63
                else -> 61
            }
        }
        if (modelCode != null && modelCode >= 51) return 3
        val sunshine = station.sunshine
        if (day && sunshine != null) {
            if (sunshine >= 6) return if (modelCode == null || modelCode <= 3) 0 else modelCode
            if (sunshine >= 1) return 2
            if (modelCode == 0 || modelCode == 1) return 2
        }
        return modelCode
    }
}
