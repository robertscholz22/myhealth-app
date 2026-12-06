package com.myhealth.domain.engine.suggest

import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.OverrideKind
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.model.TrainingPhase
import kotlin.math.ceil

/** One week on the multi-week macrocycle roadmap (Plan 05, Task 5.2). */
data class RoadmapWeek(
    val weekIndex: Int,
    val startDay: Long,
    val endDay: Long,
    val phase: TrainingPhase,
    val projectedTargetAu: Int,
    val daysToRace: Long?,
    val keyEvents: List<EventOccurrence>,
    val overrides: List<TrainingOverride>,
    val isPlannedDeload: Boolean,
)

/**
 * Pure multi-week roadmap projection from today to the primary race goal (or 12 weeks ahead).
 */
object MacrocyclePlanner {

    private const val DEFAULT_WEEKS = 12
    private const val MAX_WEEKS = 24
    private const val DELOAD_INTERVAL_WEEKS = 4

    fun build(
        todayDay: Long,
        currentCtl: Double,
        goals: List<Goal>,
        events: List<EventOccurrence>,
        overrides: List<TrainingOverride>,
    ): List<RoadmapWeek> {
        val primaryRace = Periodization.primaryRaceGoal(goals, todayDay)
        val raceDay = primaryRace?.targetDay
        val totalWeeks = if (raceDay != null && raceDay >= todayDay) {
            ceil((raceDay - todayDay + 1) / 7.0).toInt().coerceIn(4, MAX_WEEKS)
        } else {
            DEFAULT_WEEKS
        }

        // Align week 0 to Monday of the current week or todayDay.
        var rollingCtl = currentCtl.coerceAtLeast(Periodization.STARTER_CTL_THRESHOLD)
        return (0 until totalWeeks).map { idx ->
            val start = todayDay + idx * 7L
            val end = start + 6L
            val weekOverrides = overrides.filter { it.overlaps(start, end) }
            val weekEvents = events.filter { it.occurrenceDay in start..end && it.isKeyEvent }
            val daysToRace = raceDay?.let { it - start }?.takeIf { it >= 0 }
            val matchIn21 = Periodization.matchWithinWindow(events, start)
            val manualDeload = weekOverrides.any { it.kind == OverrideKind.MANUAL_DELOAD }
            val sickWeek = weekOverrides.any { it.kind == OverrideKind.SICK }
            val periodicDeload = idx > 0 && (idx + 1) % DELOAD_INTERVAL_WEEKS == 0
            val basePhase = Periodization.phase(daysToRace, matchIn21, downWeek = false)
            val protected = basePhase == TrainingPhase.TAPER || basePhase == TrainingPhase.RACE_WEEK
            val phase = when {
                manualDeload -> TrainingPhase.RECOVERY_WEEK
                periodicDeload && !protected -> TrainingPhase.RECOVERY_WEEK
                else -> basePhase
            }
            val factor = if (sickWeek) 0.25 else Periodization.factorFor(phase)
            val targetAu = (rollingCtl * 7.0 * factor).toInt().coerceAtLeast(0)
            // Simple weekly CTL drift estimate for visual progression across the roadmap.
            val weeklyDailyAvg = targetAu / 7.0
            rollingCtl = rollingCtl + (weeklyDailyAvg - rollingCtl) * 0.22
            RoadmapWeek(
                weekIndex = idx,
                startDay = start,
                endDay = end,
                phase = phase,
                projectedTargetAu = targetAu,
                daysToRace = daysToRace,
                keyEvents = weekEvents,
                overrides = weekOverrides,
                isPlannedDeload = phase == TrainingPhase.RECOVERY_WEEK,
            )
        }
    }
}
