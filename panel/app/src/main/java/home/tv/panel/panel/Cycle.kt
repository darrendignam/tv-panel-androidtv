package home.tv.panel.panel

import home.tv.panel.data.Level
import kotlin.random.Random

enum class Phase { HOURS, DAYS }

/** One frame of the cycle: a map level with the first or second half of its forecast. */
data class FrameSpec(val level: Int, val phase: Phase)

enum class ForecastMode { FOLLOW, BASEL, PLACE }

object Cycle {
    /** Each level stays for two frames: the next 8 hours, then the next 5 days. */
    fun frames(levels: Int): List<FrameSpec> = (0 until levels).flatMap { listOf(FrameSpec(it, Phase.HOURS), FrameSpec(it, Phase.DAYS)) }

    /**
     * The forecast column's place for each level. FOLLOW: Basel while the map shows Basel, then a landmark this
     * level shows and the closer level did not, so each zoom-out moves the forecast outward. It is picked anew each
     * [hour], which also paces the forecasts fetched for it.
     */
    fun forecastPlaces(levels: List<Level>, catalogue: Catalogue, mode: ForecastMode, place: Site?, hour: Long): List<Site> =
        levels.mapIndexed { index, level ->
            when {
                mode == ForecastMode.PLACE && place != null -> place
                mode != ForecastMode.FOLLOW || index < BASEL_LEVELS -> catalogue.basel
                else -> {
                    val visible = catalogue.landmarks.filter { level.contains(it.point, LANDMARK_MARGIN) }
                    val new = visible.filterNot { levels[index - 1].contains(it.point, LANDMARK_MARGIN) }
                    new.ifEmpty { visible }.ifEmpty { listOf(catalogue.basel) }.random(Random(hour * 31 + index))
                }
            }
        }

    private const val BASEL_LEVELS = 2
    private const val LANDMARK_MARGIN = 40.0
}
