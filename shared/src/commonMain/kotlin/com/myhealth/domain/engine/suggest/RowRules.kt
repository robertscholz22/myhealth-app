package com.myhealth.domain.engine.suggest

import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportGroup

/**
 * The rowing half of the suggester (P32): low-impact cardio for an athlete with a rowing machine.
 *
 * | Rule | Effect |
 * |---|---|
 * | gating | the three rowing catalog rows are candidates only with a `ROW` cap above zero |
 * | low impact | the day after a match, a hard run or a hard leg day, a row beats the run it stands in for |
 *
 * Everything is inert at cap 0 (and for profiles from before P32), which keeps those weeks
 * byte-identical (`row01`).
 */
object RowRules {

    /**
     * Added to the score of a row on a day after impact. Larger than what a longer run can gain
     * there through `loadFit` and `prefFit` (at most about 0.18), so the row always comes first.
     */
    const val LOW_IMPACT_BONUS: Double = 0.20

    /** The run each easy row stands in for: on a low-impact day it also takes that run's `goalFit`. */
    val RUN_COUNTERPART: Map<SessionType, SessionType> = mapOf(
        SessionType.EASY_ROW to SessionType.EASY_RUN,
        SessionType.RECOVERY_ROW to SessionType.RECOVERY_RUN,
    )

    private val IMPACT_GROUPS: Set<SportGroup> = setOf(SportGroup.RUN, SportGroup.SOCCER)

    fun isRowEnabled(preferredSportsJson: String): Boolean =
        (SportPreferences.capsOf(preferredSportsJson)[SportGroup.ROW] ?: 0) > 0

    /** True when the day before [day] ended with the legs beaten up: see [RowContext.impactDays]. */
    fun isAfterImpact(day: Long, grid: SuggestionGrid, ctx: RowContext): Boolean {
        if (!ctx.enabled) return false
        val previous = day - 1
        return previous in ctx.impactDays || grid.itemsOn(previous).any { item ->
            item.isKeyEvent ||
                (item.isHard && (item.sportGroup in IMPACT_GROUPS || item.sessionType == SessionType.STRENGTH_LOWER))
        }
    }

    /** True when [candidate] is an easy row on a day that asks for low-impact work. */
    fun isLowImpactPick(candidate: Candidate, grid: SuggestionGrid, ctx: RowContext): Boolean =
        candidate.sessionType in RUN_COUNTERPART && isAfterImpact(candidate.day, grid, ctx)

    internal fun impactDaysOf(input: SuggestionInput): Set<Long> {
        val completed = input.recentActivities
            .filter { it.sportGroup in IMPACT_GROUPS && (it.trimp ?: 0.0) >= StrengthRules.HARD_LEG_TRIMP }
            .map { it.day }
        val events = input.events
            .filter { it.type == EventType.SOCCER_MATCH || it.type == EventType.RACE }
            .map { it.occurrenceDay }
        return (completed + events).toSet()
    }
}

/** Whether this athlete rows at all, and the days the low-impact rule hangs off. */
data class RowContext(
    val enabled: Boolean = false,
    /** Completed ≥ 150 AU runs and soccer days, plus match and race days. */
    val impactDays: Set<Long> = emptySet(),
) {
    companion object {
        val NONE: RowContext = RowContext()

        fun of(input: SuggestionInput): RowContext =
            if (RowRules.isRowEnabled(input.profile.preferredSportsJson)) {
                RowContext(enabled = true, impactDays = RowRules.impactDaysOf(input))
            } else {
                NONE
            }
    }
}
