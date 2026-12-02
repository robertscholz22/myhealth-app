package com.myhealth.domain.engine.load

import com.myhealth.domain.engine.suggest.SessionCatalog
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MovementPattern
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise

/**
 * Training load of a strength session from its sets (P31, owner decision 2026-12-01): a watch's
 * heart rate badly under-reads strength work (the owner's first AI-planned upper-body session got
 * about a third of its planned AU by heart rate), so a strength session counts what was lifted.
 *
 * Every set is session-RPE (§3.2.2, the same `0.30 × effort × minutes` scale as runs and soccer)
 * worked out for that set alone:
 *
 * ```
 * AU(set) = 0.30 × effort × (work seconds + rest after the set) / 60 × patternFactor
 * ```
 *
 * - **work**: the logged seconds of a timed set, else reps × [StrengthWorkout.SEC_PER_REP].
 * - **rest**: the workout row's rest ([StrengthWorkout.DEFAULT_REST_SEC] when it names none).
 * - **effort** of a working set: the effort the plan asked for ([baseEffort]) moved by how the
 *   exercise felt — "Hard" is the intended effort, Easy −1, Too easy −2, Too hard +2. An exercise
 *   not rated yet is compared with the row it was planned as (estimated one-rep max, Epley):
 *   10 % more than planned is +1, at most ±[MAX_ADJUST]. An effort the owner typed on the
 *   activity replaces all of that. Warm-ups count [WARMUP_EFFORT].
 * - **patternFactor**: squats, hinges and lunges cost more than presses and pulls, isolation and
 *   trunk work less ([patternFactor]).
 *
 * A planned workout is estimated with the same formula at [baseEffort], so a session done as
 * planned and rated "Hard" lands on its planned AU. Weight in kilograms only enters through the
 * comparison with the plan: kilograms have no common scale with running load, and body-weight
 * moves would count nothing.
 */
object StrengthLoad {

    /** Effort of a warm-up set. */
    const val WARMUP_EFFORT: Double = 3.0

    /** The most an unrated exercise's logged numbers move its effort away from the plan's. */
    const val MAX_ADJUST: Double = 2.0

    /** Effort points per unit of (logged / planned − 1): 10 % more than planned is +1. */
    private const val ADJUST_PER_RATIO: Double = 10.0

    /** Timed sets move half as much: holding 10 % longer is +0.5. */
    private const val TIMED_DAMPING: Double = 0.5

    /** Epley: `1RM = load × (1 + reps / 30)`. */
    private const val EPLEY_REPS: Double = 30.0

    private const val MIN_EFFORT: Double = 1.0
    private const val MAX_EFFORT: Double = 10.0

    /** How much a set of this movement costs compared with a press or a pull. */
    fun patternFactor(pattern: MovementPattern?): Double = when (pattern) {
        MovementPattern.SQUAT, MovementPattern.HINGE, MovementPattern.LUNGE -> 1.2
        MovementPattern.ISOLATION, MovementPattern.CORE -> 0.8
        MovementPattern.MOBILITY -> 0.5
        else -> 1.0
    }

    /**
     * The effort the plan asks for: the session type's own at its intensity, else the intensity's,
     * else the strength default. Without a session, the strength default.
     */
    fun baseEffort(session: PlannedSession?): Double =
        session?.let { baseEffort(it.sessionType, it.intensity) } ?: sportDefault()

    fun baseEffort(sessionType: SessionType, intensity: Intensity): Double =
        SessionCatalog.entryFor(sessionType)?.rpeAt(intensity)
            ?: SessionCatalog.RPE_BY_INTENSITY[intensity]
            ?: sportDefault()

    /**
     * The planned AU of a session of [sportType] that runs [workout], or `null` when the workout's
     * sets don't decide it and the duration estimate stays: not a strength session, no workout, a
     * video workout (its duration is the video's) or a workout without rows.
     */
    fun plannedFor(
        sportType: SportType,
        sessionType: SessionType,
        intensity: Intensity,
        workout: StrengthWorkout?,
        exercise: (String) -> Exercise?,
    ): Double? {
        if (sportType != SportType.STRENGTH || workout == null || workout.isVideo || workout.exercises.isEmpty()) return null
        return planned(workout, exercise, baseEffort(sessionType, intensity))
    }

    private fun sportDefault(): Double = TrimpDefaults.defaultRpeFor(SportType.STRENGTH) ?: TrimpDefaults.FALLBACK_RPE

    /** "Hard" is the effort that was planned; the other ratings move it. */
    fun effortFor(feedback: Feedback, base: Double): Double = clampEffort(
        base + when (feedback) {
            Feedback.TOO_EASY -> -2.0
            Feedback.EASY -> -1.0
            Feedback.HARD -> 0.0
            Feedback.TOO_HARD -> 2.0
        },
    )

    /** One set's AU. */
    fun setAu(workSec: Int, restSec: Int, effort: Double, factor: Double): Double =
        TrimpDefaults.RPE_TO_TRIMP * effort * (workSec.coerceAtLeast(0) + restSec.coerceAtLeast(0)) / 60.0 * factor

    /** The planned AU of [workout] at [baseEffort]: every set of every row, warm-ups at [WARMUP_EFFORT]. */
    fun planned(workout: StrengthWorkout, exercise: (String) -> Exercise?, baseEffort: Double): Double =
        workout.rows().sumOf { row ->
            val effort = if (row.isWarmup) WARMUP_EFFORT else clampEffort(baseEffort)
            row.sets.coerceAtLeast(0) *
                setAu(plannedWorkSec(row), restOf(row), effort, patternFactor(exercise(row.exerciseId)?.pattern))
        }

    /**
     * The AU of a session's logged sets, or `null` when nothing was logged. [workout] supplies each
     * set's rest and planned numbers (a log goes to the row holding its slot, see `sessionCards`);
     * a set the workout has no row for any more rests [StrengthWorkout.DEFAULT_REST_SEC].
     * [sessionRpe] is an effort the owner typed on the activity: it replaces every working set's.
     */
    fun logged(
        logs: List<StrengthSetLog>,
        workout: StrengthWorkout?,
        exercise: (String) -> Exercise?,
        baseEffort: Double,
        sessionRpe: Int? = null,
    ): Double? {
        if (logs.isEmpty()) return null
        val rows = workout?.rows().orEmpty()
        return logs.sumOf { log ->
            val row = rowForSlot(rows, log.exerciseId, log.setIndex)
            val effort = when {
                log.isWarmup -> WARMUP_EFFORT
                sessionRpe != null -> clampEffort(sessionRpe.toDouble())
                log.feedback != null -> effortFor(log.feedback, baseEffort)
                else -> adjusted(baseEffort, log, row)
            }
            val workSec = log.seconds ?: log.reps?.let { it * StrengthWorkout.SEC_PER_REP } ?: row?.let(::plannedWorkSec) ?: 0
            val restSec = row?.let(::restOf) ?: StrengthWorkout.DEFAULT_REST_SEC
            setAu(workSec, restSec, effort, patternFactor(exercise(log.exerciseId)?.pattern))
        }
    }

    /**
     * The row of [exerciseId] that holds [slot] — slots count that exercise's sets across the whole
     * workout. A slot past the last one belongs to the exercise's last row; `null` when the workout
     * no longer has the exercise.
     */
    fun rowForSlot(rows: List<StrengthWorkoutExercise>, exerciseId: String, slot: Int): StrengthWorkoutExercise? {
        var first = 0
        var last: StrengthWorkoutExercise? = null
        for (row in rows) {
            if (row.exerciseId != exerciseId) continue
            if (slot < first + row.sets) return row
            first += row.sets
            last = row
        }
        return last
    }

    /** An unrated set: the plan's effort moved by how far the logged numbers went past the planned ones. */
    private fun adjusted(base: Double, log: StrengthSetLog, row: StrengthWorkoutExercise?): Double {
        val ratio = row?.let { loggedToPlanned(log, it) } ?: return clampEffort(base)
        val change = ((ratio - 1.0) * ADJUST_PER_RATIO).coerceIn(-MAX_ADJUST, MAX_ADJUST)
        return clampEffort(base + change)
    }

    private fun loggedToPlanned(log: StrengthSetLog, row: StrengthWorkoutExercise): Double? {
        val loggedSec = log.seconds
        val plannedSec = row.seconds
        if (loggedSec != null && plannedSec != null && plannedSec > 0) {
            return 1.0 + (loggedSec.toDouble() / plannedSec - 1.0) * TIMED_DAMPING
        }
        val loggedReps = log.reps ?: return null
        val plannedReps = row.reps?.takeIf { it > 0 } ?: return null
        val loggedKg = log.loadKg?.takeIf { it > 0.0 }
        val plannedKg = row.loadKg?.takeIf { it > 0.0 }
        // Kilograms only count when both sides have them; otherwise the reps alone compare.
        val withLoad = loggedKg != null && plannedKg != null
        val logged = (if (withLoad) loggedKg!! else 1.0) * (1.0 + loggedReps / EPLEY_REPS)
        val planned = (if (withLoad) plannedKg!! else 1.0) * (1.0 + plannedReps / EPLEY_REPS)
        return logged / planned
    }

    private fun plannedWorkSec(row: StrengthWorkoutExercise): Int =
        row.seconds ?: ((row.reps ?: 0) * StrengthWorkout.SEC_PER_REP)

    private fun restOf(row: StrengthWorkoutExercise): Int = row.restSec ?: StrengthWorkout.DEFAULT_REST_SEC

    private fun StrengthWorkout.rows(): List<StrengthWorkoutExercise> = exercises.sortedBy { it.orderIndex }

    private fun clampEffort(effort: Double): Double = effort.coerceIn(MIN_EFFORT, MAX_EFFORT)
}
