package com.myhealth.domain.engine.suggest

import com.myhealth.domain.engine.load.TrimpDefaults
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import kotlin.math.max

/**
 * The session catalog of PLAN §3.5.4: the sixteen session shapes the suggester may propose, each
 * with its sport, intensity, default duration and RPE. The last four are the P12.3 cycling rows,
 * which only [SessionCatalog.suggestableFor] lets through.
 *
 * `estTrimp` is **computed**, never tabulated: `0.30 * rpe * minutes`, with the `0.30` taken from
 * [TrimpDefaults.RPE_TO_TRIMP] so the suggester's budget arithmetic and the load engine's sRPE
 * rung can never drift apart (test `cat01_est_trimp_matches_trimp_formula`).
 */
data class CatalogEntry(
    val sessionType: SessionType,
    val sportType: SportType,
    val intensity: Intensity,
    val defaultMin: Int,
    val rpe: Double,
) {
    val sportGroup: SportGroup get() = sportType.group

    /** `0.30 * rpe * minutes` — the §3.2.2 sRPE formula, so budgets stay consistent (§3.5.4). */
    fun estTrimpFor(minutes: Int): Double = TrimpDefaults.RPE_TO_TRIMP * rpe * minutes

    /**
     * The effort when the session is done at [intensity]: the row's own at its usual intensity
     * (or `null`), otherwise the typical effort of that level ([SessionCatalog.RPE_BY_INTENSITY]).
     */
    fun rpeAt(intensity: Intensity?): Double =
        if (intensity == null || intensity == this.intensity) rpe else SessionCatalog.RPE_BY_INTENSITY.getValue(intensity)

    /** [estTrimpFor] at a chosen [intensity]. */
    fun estTrimpFor(minutes: Int, intensity: Intensity?): Double =
        TrimpDefaults.RPE_TO_TRIMP * rpeAt(intensity) * minutes

    /** Estimated load at the default duration. */
    val estTrimp: Double get() = estTrimpFor(defaultMin)

    val isHard: Boolean get() = intensity == Intensity.HIGH || intensity == Intensity.MAX
}

object SessionCatalog {

    /**
     * Typical effort (sRPE) per intensity level, used when a session or event is set to another
     * intensity than its catalog row's. Each value lies between the catalog rows of the levels
     * around it, so raising the intensity never lowers the estimate.
     */
    val RPE_BY_INTENSITY: Map<Intensity, Double> = mapOf(
        Intensity.RECOVERY to 3.0,
        Intensity.LOW to 4.0,
        Intensity.MODERATE to 6.0,
        Intensity.HIGH to 8.0,
        Intensity.MAX to 9.0,
    )

    /** The §3.5.4 table, in the plan's row order. */
    val ALL: List<CatalogEntry> = listOf(
        CatalogEntry(SessionType.RECOVERY_RUN, SportType.RUN_OUTDOOR, Intensity.RECOVERY, 30, 3.0),
        CatalogEntry(SessionType.EASY_RUN, SportType.RUN_OUTDOOR, Intensity.LOW, 45, 4.0),
        CatalogEntry(SessionType.LONG_RUN, SportType.RUN_OUTDOOR, Intensity.MODERATE, 80, 5.0),
        CatalogEntry(SessionType.TEMPO_RUN, SportType.RUN_OUTDOOR, Intensity.HIGH, 50, 7.0),
        CatalogEntry(SessionType.INTERVAL_RUN, SportType.RUN_OUTDOOR, Intensity.HIGH, 55, 8.0),
        CatalogEntry(SessionType.STRENGTH_FULL, SportType.STRENGTH, Intensity.MODERATE, 55, 6.0),
        CatalogEntry(SessionType.STRENGTH_UPPER, SportType.STRENGTH, Intensity.MODERATE, 45, 6.0),
        CatalogEntry(SessionType.STRENGTH_LOWER, SportType.STRENGTH, Intensity.HIGH, 55, 7.0),
        CatalogEntry(SessionType.MOBILITY, SportType.MOBILITY, Intensity.RECOVERY, 20, 2.0),
        CatalogEntry(SessionType.CROSS_TRAINING, SportType.CYCLING, Intensity.LOW, 60, 4.0),
        CatalogEntry(SessionType.SOCCER_TRAINING, SportType.SOCCER_TRAINING, Intensity.MODERATE, 90, 6.5),
        CatalogEntry(SessionType.SOCCER_MATCH, SportType.SOCCER_MATCH, Intensity.HIGH, 90, 8.5),

        // P12.3 cycling rows, appended so the twelve rows above keep their order.
        CatalogEntry(SessionType.ENDURANCE_RIDE, SportType.CYCLING, Intensity.LOW, 90, 4.0),
        CatalogEntry(SessionType.BIKE_INTERVALS, SportType.CYCLING, Intensity.HIGH, 60, 8.0),
        CatalogEntry(SessionType.TRAINER_SESSION, SportType.CYCLING_INDOOR, Intensity.MODERATE, 45, 6.0),
        CatalogEntry(SessionType.RECOVERY_SPIN, SportType.CYCLING_INDOOR, Intensity.RECOVERY, 30, 2.0),

        // P19: the benchmark run — placed only by `GoalRules`' pre-pass, never by the greedy loop.
        CatalogEntry(SessionType.TIME_TRIAL, SportType.RUN_OUTDOOR, Intensity.HIGH, 40, 8.0),

        // P32: indoor rowing, suggested only with a rowing cap above zero (`RowRules`).
        CatalogEntry(SessionType.EASY_ROW, SportType.ROWING, Intensity.LOW, 30, 4.0),
        CatalogEntry(SessionType.STEADY_ROW, SportType.ROWING, Intensity.MODERATE, 40, 6.0),
        CatalogEntry(SessionType.RECOVERY_ROW, SportType.ROWING, Intensity.RECOVERY, 20, 2.0),
    )

    private val byType: Map<SessionType, CatalogEntry> = ALL.associateBy { it.sessionType }

    /** The four P12.3 rows, offered only to an athlete who actually rides ([suggestableFor]). */
    val BIKE_TYPES: Set<SessionType> = setOf(
        SessionType.ENDURANCE_RIDE,
        SessionType.BIKE_INTERVALS,
        SessionType.TRAINER_SESSION,
        SessionType.RECOVERY_SPIN,
    )

    /** The three P32 rows, offered only with a rowing cap above zero. */
    val ROW_TYPES: Set<SessionType> = setOf(
        SessionType.EASY_ROW,
        SessionType.STEADY_ROW,
        SessionType.RECOVERY_ROW,
    )

    /**
     * Everything except `SOCCER_MATCH` — a match is a fixed calendar event, never a suggestion —
     * and P19's `TIME_TRIAL`, which only the benchmark pre-pass (`GoalRules`) places.
     */
    val SUGGESTABLE: List<CatalogEntry> = ALL.filter {
        it.sessionType != SessionType.SOCCER_MATCH && it.sessionType != SessionType.TIME_TRIAL
    }

    /**
     * §3.5.8's gate: the catalog a run of the engine may choose from. Without cycling this is
     * exactly the pre-P12 list, in the pre-P12 order, so a bike-less week cannot change at all.
     * P32 gates the rowing rows the same way.
     */
    fun suggestableFor(bikeEnabled: Boolean, rowEnabled: Boolean = false): List<CatalogEntry> =
        SUGGESTABLE.filter {
            (bikeEnabled || it.sessionType !in BIKE_TYPES) && (rowEnabled || it.sessionType !in ROW_TYPES)
        }

    fun entryFor(sessionType: SessionType): CatalogEntry? = byType[sessionType]

    /**
     * The catalog row a fixed calendar event is seeded as (§3.5.6 step 1).
     *
     * §3.5.4 has no `RACE` row — a race is seeded as a `MAX`-intensity outdoor run at RPE 9.0, the
     * hardest thing the athlete will do that week, which is what C1/C4/C5 need it to be.
     */
    fun forEvent(eventType: EventType): CatalogEntry? = when (eventType) {
        EventType.SOCCER_MATCH -> byType[SessionType.SOCCER_MATCH]
        EventType.SOCCER_TRAINING -> byType[SessionType.SOCCER_TRAINING]
        EventType.RACE -> RACE_ENTRY
        else -> null
    }

    /**
     * The load a fixed event is expected to bring, exactly as the suggester seeds it: the catalog
     * row's RPE over the event's own length (the row's default when it has none). `null` for
     * events that are not training.
     */
    fun estTrimpForEvent(eventType: EventType, durationMin: Int?, intensity: Intensity? = null): Double? =
        forEvent(eventType)?.let { it.estTrimpFor(durationMin ?: it.defaultMin, intensity) }

    /** See [forEvent]: the synthetic race row (not part of [ALL], never suggested). */
    val RACE_ENTRY: CatalogEntry = CatalogEntry(
        sessionType = SessionType.TEMPO_RUN,
        sportType = SportType.RUN_OUTDOOR,
        intensity = Intensity.MAX,
        defaultMin = 60,
        rpe = 9.0,
    )

    const val MIN_DURATION_SCALE: Double = 0.7
    const val MAX_DURATION_SCALE: Double = 1.3

    /**
     * §3.5.4's `durationScale = clamp(remainingBudget / Σ(remaining planned defaults), 0.7, 1.3)`,
     * expressed in minutes on both sides of the ratio so the two are comparable: the budget is
     * converted to "minutes of this session type I can still afford".
     */
    fun durationScale(affordableMinutes: Double, remainingDefaultMinutes: Double): Double {
        if (remainingDefaultMinutes <= 0.0) return 1.0
        val raw = affordableMinutes / remainingDefaultMinutes
        return max(MIN_DURATION_SCALE, kotlin.math.min(raw, MAX_DURATION_SCALE))
    }

    /** `actualMin = round(defaultMin * durationScale)`, half-up, never below 10 minutes. */
    fun scaledMinutes(defaultMin: Int, scale: Double): Int =
        max(10, TrimpDefaults.roundHalfUp(defaultMin * scale))
}
