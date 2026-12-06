package com.myhealth.domain.engine.strength

import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Exercise
import kotlin.math.max
import kotlin.math.min

/**
 * Double progression from the owner's own feedback (PLAN §P16, P16.1) — pure functions over
 * [ExerciseProgress], so the UI can prescribe without a write and the repository can persist
 * without a rule of its own.
 *
 * **[initial]** seeds the state the first time an exercise is prescribed: a loaded lift starts at
 * `ratio × body weight` rounded **down** to the equipment increment, a bodyweight one carries no
 * load at all, and reps (or seconds) start at the **bottom** of the exercise's range. The state is
 * flagged [ExerciseProgress.isEstimated] until a feedback confirms it.
 *
 * **[next]** applies one feedback:
 *
 * | Feedback | Reps / seconds | Load |
 * |---|---|---|
 * | `TOO_EASY` | +2 reps (+10 s) | at the top of the range: +5 %, reps back to the bottom |
 * | `EASY` | +1 rep (+5 s) | at the top of the range: +2.5 %, reps back to the bottom |
 * | `HARD` | unchanged | unchanged |
 * | `TOO_HARD` | unchanged | −5 %, or −2 reps (−10 s) when there is no load |
 *
 * Every load step is **at least one increment** and never drops below one increment; reps never
 * drop below the bottom of the range. "There is no load" means `loadKg == null` — a bodyweight
 * exercise — which is also §P16's "bodyweight/timed at the top → stay at the top": a *loaded*
 * timed exercise (the farmer's carry) does have a load to add, so it gets the load step and its
 * hold goes back to the bottom. That reading is noted in §P16. Since P29.8 (owner, 2026-11-30) a
 * counted bodyweight exercise does not stop at the top: its reps go on past the range like at the
 * top of the weights, up to twice the range's top (push-ups 8–12 → up to 24); a bodyweight hold
 * still stays at the top of 30–60 s. An easy feedback never gives fewer reps or seconds than were
 * done.
 *
 * **P29 — a [LoadLadder].** Every function takes an optional ladder: the loads the owner's weights
 * can make at the workout's place. `null` is the fixed increment above, unchanged. With a ladder:
 * - the initial estimate is floored onto it, never below its lightest load;
 * - a load step goes to the ladder load nearest `load ± percentage`, but always at least one rung
 *   in that direction (a 16 kg kettlebell goes to 20), and reps go back to the bottom;
 * - at the **top** of the ladder there is no heavier load, so `TOO_EASY` / `EASY` keep adding reps
 *   (or seconds) past the range, up to twice its top; `TOO_HARD` first takes those extra reps
 *   back before it takes load off;
 * - a stored load heavier than the ladder's top is **capped**: the prescription is the top and is
 *   marked so, and a feedback on it changes nothing (the level belongs to another place).
 */
object ProgressionEngine {

    /**
     * The starting state for [exercise] at [bodyWeightKg], stamped [day].
     *
     * Bodyweight exercises keep `loadKg = null`; everything else starts at
     * `ProgressionDefaults.ratioFor(id) × bodyWeightKg` floored to the equipment increment, and at
     * least one increment (a 0.10 × 78 kg curl must not come out as 0 kg).
     */
    fun initial(
        exercise: Exercise,
        bodyWeightKg: Double,
        day: Long = 0L,
        ladder: LoadLadder? = null,
    ): ExerciseProgress {
        val timed = exercise.isTimed
        return ExerciseProgress(
            exerciseId = exercise.id,
            loadKg = initialLoad(exercise, bodyWeightKg, ladder),
            reps = if (timed) null else ProgressionDefaults.repRange(exercise).first,
            seconds = if (timed) ProgressionDefaults.secondsRange(exercise).first else null,
            lastFeedback = null,
            isEstimated = true,
            updatedDay = day,
        )
    }

    /**
     * [state] after one [feedback] on [exercise], stamped [day]. The state stops being an estimate
     * the moment a feedback lands on it, whatever the feedback was.
     */
    fun next(
        state: ExerciseProgress,
        feedback: Feedback,
        exercise: Exercise,
        day: Long = state.updatedDay,
        ladder: LoadLadder? = null,
        repRangeOverride: IntRange? = null,
    ): ExerciseProgress {
        val load = state.loadKg
        if (ladder != null && load != null && isCapped(load, ladder)) return state
        val start = if (ladder != null && load != null) state.copy(loadKg = ladder.floor(load)) else state
        val stepped = when (feedback) {
            Feedback.HARD -> start
            Feedback.TOO_HARD -> start.harder(exercise, ladder, repRangeOverride)
            Feedback.EASY -> start.easier(
                exercise,
                ProgressionDefaults.EASY_REPS,
                ProgressionDefaults.EASY_SECONDS,
                ProgressionDefaults.EASY_LOAD_FRACTION,
                ladder,
                repRangeOverride,
            )
            Feedback.TOO_EASY -> start.easier(
                exercise,
                ProgressionDefaults.TOO_EASY_REPS,
                ProgressionDefaults.TOO_EASY_SECONDS,
                ProgressionDefaults.TOO_EASY_LOAD_FRACTION,
                ladder,
                repRangeOverride,
            )
        }
        return stepped.copy(lastFeedback = feedback, isEstimated = false, updatedDay = day)
    }

    /**
     * What to prescribe for [exercise] today: [state] if there is one, otherwise [initial]'s
     * estimate from [bodyWeightKg]. Pure — the set-log sheet, the workout row and the planned
     * session card all call this without touching the database.
     */
    fun prescription(
        exercise: Exercise,
        state: ExerciseProgress?,
        bodyWeightKg: Double,
        ladder: LoadLadder? = null,
    ): ExercisePrescription {
        val effective = state ?: initial(exercise, bodyWeightKg, ladder = ladder)
        val stored = effective.loadKg
        val capped = ladder != null && stored != null && isCapped(stored, ladder)
        val load = when {
            ladder == null || stored == null -> stored
            capped -> ladder.max
            else -> ladder.floor(stored)
        }
        return ExercisePrescription(
            exerciseId = exercise.id,
            loadKg = load,
            reps = effective.reps,
            seconds = effective.seconds,
            isEstimated = effective.isEstimated,
            perHand = ProgressionDefaults.isPerHand(exercise.id) && effective.loadKg != null,
            lastFeedback = effective.lastFeedback,
            capped = capped,
        )
    }

    /**
     * P29.7 — the level after a logged session: what the owner logged decides where it starts
     * ([fromSets]: the best set at the heaviest load), then one [next] step for [feedback] — a bit
     * up for `EASY` / `TOO_EASY`, the same for `HARD`, a bit down for `TOO_HARD`. The stored level
     * only fills what the sets do not say ([fallback]). A load heavier than anything [ladder] can
     * make (typed by hand) steps on the fixed increments instead of being held as "capped".
     */
    fun afterSession(
        exercise: Exercise,
        sets: List<StrengthSetLog>,
        feedback: Feedback,
        fallback: ExerciseProgress,
        day: Long,
        ladder: LoadLadder? = null,
        repRangeOverride: IntRange? = null,
    ): ExerciseProgress {
        val start = fromSets(exercise, sets, fallback)
        val load = start.loadKg
        val usable = if (ladder != null && load != null && isCapped(load, ladder)) null else ladder
        return next(start, feedback, exercise, day, usable, repRangeOverride)
    }

    /**
     * P29.2's "capped" rule under P29.7: a [stored] level heavier than anything [ladder] can make
     * (a gym squat at 100 kg, home plates up to 62.5) stays as it is when the session stayed within
     * the ladder — a home session must not pull the gym level down. The workout still follows the
     * session; only the stored level holds.
     */
    fun holdsLevel(stored: ExerciseProgress, sets: List<StrengthSetLog>, ladder: LoadLadder?): Boolean {
        val load = stored.loadKg ?: return false
        if (ladder == null || !isCapped(load, ladder)) return false
        val heaviest = sets.mapNotNull { it.loadKg }.maxByOrNull { LoadLadder.grams(it) } ?: return true
        return !isCapped(heaviest, ladder)
    }

    /**
     * [afterSession]'s start: the heaviest logged load and the most reps (or seconds) done at it.
     * A loaded exercise logged without any load keeps [fallback]'s load; sets without reps or
     * seconds keep [fallback]'s count; a bodyweight exercise never carries a load.
     */
    fun fromSets(exercise: Exercise, sets: List<StrengthSetLog>, fallback: ExerciseProgress): ExerciseProgress {
        val carries = ProgressionDefaults.carriesLoad(exercise)
        val heaviest = if (carries) sets.mapNotNull { it.loadKg }.maxByOrNull { LoadLadder.grams(it) } else null
        val atLoad = if (heaviest == null) sets
        else sets.filter { set -> set.loadKg?.let { LoadLadder.grams(it) == LoadLadder.grams(heaviest) } == true }
        val timed = exercise.isTimed
        val count = if (timed) atLoad.mapNotNull { it.seconds }.maxOrNull() else atLoad.mapNotNull { it.reps }.maxOrNull()
        val base = fallback.copy(loadKg = if (carries) heaviest ?: fallback.loadKg else null)
        return if (count == null) base else base.withCount(timed, count)
    }

    /** True when [load] is heavier than anything [ladder] can make. */
    fun isCapped(load: Double, ladder: LoadLadder): Boolean {
        val top = ladder.max ?: return false
        return LoadLadder.grams(load) > LoadLadder.grams(top)
    }

    // ---- the two directions -------------------------------------------------------------------

    /** `TOO_EASY` / `EASY`: more reps, and a load step once the range is exceeded. */
    private fun ExerciseProgress.easier(
        exercise: Exercise,
        repStep: Int,
        secondStep: Int,
        loadFraction: Double,
        ladder: LoadLadder?,
        repRangeOverride: IntRange? = null,
    ): ExerciseProgress {
        val timed = exercise.isTimed
        val range = if (timed) ProgressionDefaults.secondsRange(exercise)
        else repRangeOverride ?: ProgressionDefaults.repRange(exercise)
        val current = (if (timed) seconds else reps) ?: range.first
        val raised = current + (if (timed) secondStep else repStep)
        if (raised <= range.last) return withCount(timed, raised)
        // Bodyweight: no weight to add — reps go on past the range (P29.8); a hold stays at the top.
        val load = loadKg
            ?: return withCount(timed, if (timed) max(current, range.last) else pastRange(current, raised, range))
        if (ladder == null) {
            return withCount(timed, range.first).copy(loadKg = stepLoad(exercise, load, loadFraction, up = true))
        }
        val heavier = ladderStep(ladder, load, loadFraction, up = true)
            ?: return withCount(timed, pastRange(current, raised, range)) // top of the ladder
        return withCount(timed, range.first).copy(loadKg = heavier)
    }

    /** `TOO_HARD`: less load where there is load, otherwise fewer reps — never below the floor. */
    private fun ExerciseProgress.harder(
        exercise: Exercise,
        ladder: LoadLadder?,
        repRangeOverride: IntRange? = null,
    ): ExerciseProgress {
        val timed = exercise.isTimed
        val load = loadKg
        if (load != null && ladder != null) {
            val range = if (timed) ProgressionDefaults.secondsRange(exercise)
            else repRangeOverride ?: ProgressionDefaults.repRange(exercise)
            val count = if (timed) seconds else reps
            if (count != null && count > range.last) {
                val step = if (timed) ProgressionDefaults.TOO_HARD_SECONDS else ProgressionDefaults.TOO_HARD_REPS
                return withCount(timed, max(count - step, range.last))
            }
            return copy(loadKg = ladderStep(ladder, load, ProgressionDefaults.TOO_HARD_LOAD_FRACTION, up = false) ?: load)
        }
        if (load != null) {
            return copy(
                loadKg = stepLoad(exercise, load, ProgressionDefaults.TOO_HARD_LOAD_FRACTION, up = false),
            )
        }
        val range = if (timed) ProgressionDefaults.secondsRange(exercise)
        else repRangeOverride ?: ProgressionDefaults.repRange(exercise)
        val current = (if (timed) seconds else reps) ?: range.first
        val step = if (timed) ProgressionDefaults.TOO_HARD_SECONDS else ProgressionDefaults.TOO_HARD_REPS
        return withCount(timed, max(current - step, range.first))
    }

    /**
     * Reps (or seconds) past the top of [range] where nothing heavier can be added: up to
     * [PAST_RANGE_FACTOR] × the top, but never fewer than [current], what was done.
     */
    private fun pastRange(current: Int, raised: Int, range: IntRange): Int =
        max(current, min(raised, range.last * PAST_RANGE_FACTOR))

    private fun ExerciseProgress.withCount(timed: Boolean, value: Int): ExerciseProgress =
        if (timed) copy(seconds = value, reps = null) else copy(reps = value, seconds = null)

    /**
     * [load] moved by [fraction], but by at least one increment and never below one increment,
     * rounded half-up to the increment.
     */
    private fun stepLoad(exercise: Exercise, load: Double, fraction: Double, up: Boolean): Double {
        val increment = ProgressionDefaults.incrementKg(exercise)
        val delta = max(load * fraction, increment)
        val raw = if (up) load + delta else load - delta
        return max(ProgressionDefaults.roundToIncrement(raw, increment), increment)
    }

    /**
     * P29: the ladder load nearest [load] moved by [fraction], at least one rung in that
     * direction; `null` when there is no rung left that way.
     */
    private fun ladderStep(ladder: LoadLadder, load: Double, fraction: Double, up: Boolean): Double? {
        val target = if (up) load + load * fraction else load - load * fraction
        val candidate = ladder.nearest(target)
        val moved = if (up) LoadLadder.grams(candidate) > LoadLadder.grams(load)
        else LoadLadder.grams(candidate) < LoadLadder.grams(load)
        return if (moved) candidate else if (up) ladder.above(load) else ladder.below(load)
    }

    /**
     * `null` for a bodyweight exercise **and for every P17 mobility drill**, else the floored
     * estimate, at least one increment — or, with a [ladder], floored onto it.
     */
    private fun initialLoad(exercise: Exercise, bodyWeightKg: Double, ladder: LoadLadder?): Double? {
        if (!ProgressionDefaults.carriesLoad(exercise)) return null
        val raw = ProgressionDefaults.ratioFor(exercise.id) * bodyWeightKg
        if (ladder != null) return ladder.floor(raw)
        val increment = ProgressionDefaults.incrementKg(exercise)
        return max(ProgressionDefaults.floorToIncrement(raw, increment), increment)
    }

    /** At the top of a ladder, and for bodyweight reps, the count grows up to this many times the range's top. */
    private const val PAST_RANGE_FACTOR: Int = 2
}
