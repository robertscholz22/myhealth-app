package com.myhealth.domain.repository

import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.util.AppError
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * The three strength tables (PLAN §2.2.7, P14) behind one interface: workouts with their ordered
 * exercises, and the optional per-set log.
 *
 * Since P16.1 it also owns `exercise_progress`: the per-exercise load/rep state the progression
 * engine advances, plus [prescriptionFor], which answers "what should I do today" from that state
 * or from a body-weight estimate when the exercise has never been logged.
 *
 * A workout is always read and written **whole** — [upsertWorkout] takes the header plus the
 * complete ordered exercise list and returns the workout's id — because a half-written workout is
 * never a thing the user asked for, and `uq_swe_order` would reject a partial reorder anyway.
 */
interface StrengthRepository {

    fun observeAll(): Flow<List<StrengthWorkout>>

    fun observe(id: Long): Flow<StrengthWorkout?>

    suspend fun getById(id: Long): StrengthWorkout?

    /** The materialised row of a built-in template, if it has been seeded yet (P14.4). */
    suspend fun getByTemplateId(templateId: String): StrengthWorkout?

    /**
     * Inserts or updates the header and rewrites its rows from [StrengthWorkout.exercises], in the
     * order given. Returns the workout's id — new when [StrengthWorkout.id] was `0`.
     */
    suspend fun upsertWorkout(workout: StrengthWorkout): Outcome<Long>

    /** Deletes the workout; its exercise rows go with it (`CASCADE`), its set logs do not. */
    suspend fun deleteWorkout(id: Long): Outcome<Unit>

    /**
     * P19: the Workouts list's "Use in suggestions" checkbox. The default rewrites the row through
     * [upsertWorkout]; the Room implementation updates the one column.
     */
    suspend fun setUseInSuggestions(id: Long, use: Boolean): Outcome<Unit> {
        val workout = getById(id) ?: return Outcome.Ok(Unit)
        return when (val written = upsertWorkout(workout.copy(useInSuggestions = use))) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> written
        }
    }

    /** P29: the Workouts list's Home / Gym chips; the Room implementation updates the one column. */
    suspend fun setWorkoutPlace(id: Long, place: TrainingPlace): Outcome<Unit> {
        val workout = getById(id) ?: return Outcome.Ok(Unit)
        return when (val written = upsertWorkout(workout.copy(place = place))) {
            is Outcome.Ok -> Outcome.Ok(Unit)
            is Outcome.Err -> written
        }
    }

    suspend fun insertSetLogs(logs: List<StrengthSetLog>): Outcome<Unit>

    /**
     * Inserts [logs] **and applies the progression** (P16.1): for every distinct exercise among
     * them that carries a [com.myhealth.domain.model.Feedback], `ProgressionEngine.next` runs
     * exactly once — a feedback is chosen per exercise, not per set — and the resulting state is
     * stored. Returns the new state per exercise id, which is what the "Next time: …" snackbar
     * prints. Rows without a feedback are logged and change nothing.
     */
    suspend fun saveSetLogs(logs: List<StrengthSetLog>): Outcome<Map<String, ExerciseProgress>>

    fun observeSetLogsByDay(day: Long): Flow<List<StrengthSetLog>>

    suspend fun getSetLogsOfPlannedSession(plannedSessionId: Long): List<StrengthSetLog>

    /**
     * The most recently logged rows of [exerciseId], most recent day first (P16.2's Progression
     * card, "up to the last 10 logged sessions"): [limit] bounds the **rows** returned, not the
     * number of distinct days, so a caller after "N sessions" should ask for enough rows to cover
     * them and group by [StrengthSetLog.day] itself.
     */
    suspend fun getRecentSetLogs(exerciseId: String, limit: Int): List<StrengthSetLog>

    suspend fun deleteSetLog(id: Long): Outcome<Unit>

    // ---- per-exercise load progression (`exercise_progress`, P16.1) ---------------------------

    fun observeProgress(exerciseId: String): Flow<ExerciseProgress?>

    suspend fun getProgress(exerciseId: String): ExerciseProgress?

    /** Every stored state, for the screens that prescribe a whole workout at once. */
    suspend fun getAllProgress(): List<ExerciseProgress>

    suspend fun upsertProgress(progress: ExerciseProgress): Outcome<Unit>

    /**
     * What to do for [exercise] today: the stored state, or `ProgressionEngine.initial`'s estimate
     * from [bodyWeightKg] when there is none. Reads only — an estimate is never written until a
     * feedback confirms it.
     */
    suspend fun prescriptionFor(exercise: Exercise, bodyWeightKg: Double): ExercisePrescription

    /**
     * P29: [prescriptionFor] on the owner's weights at [place] — the load is one the weights can
     * make, or the heaviest one, marked capped. `null` is the fixed step, exactly as above.
     */
    suspend fun prescriptionFor(exercise: Exercise, bodyWeightKg: Double, place: TrainingPlace?): ExercisePrescription =
        prescriptionFor(exercise, bodyWeightKg)

    /** P29: the loads [exercise] can use at [place]; `null` = no limit (the fixed step). */
    suspend fun ladderFor(exercise: Exercise, place: TrainingPlace?): LoadLadder? = null

    /** P29: [saveSetLogs], progressing each exercise along its ladder at [place]. */
    suspend fun saveSetLogs(logs: List<StrengthSetLog>, place: TrainingPlace?): Outcome<Map<String, ExerciseProgress>> =
        saveSetLogs(logs)

    /**
     * P29.7: a logged session of [workoutId]. Each exercise with a feedback gets its level from
     * what was logged (`ProgressionEngine.afterSession`), and the workout's rows follow the new
     * levels (`WorkoutFollow`) — not a video workout, not one a family member shared.
     */
    suspend fun saveSetLogs(
        logs: List<StrengthSetLog>,
        place: TrainingPlace?,
        workoutId: Long?,
    ): Outcome<Map<String, ExerciseProgress>> = saveSetLogs(logs, place)

    // ---- P30: the session screen ticks sets as they are done ---------------------------------

    /** P30: the sets logged in [plannedSessionId] so far, live, by `setIndex`. */
    fun observeSetLogsOfPlannedSession(plannedSessionId: Long): Flow<List<StrengthSetLog>> = flowOf(emptyList())

    /** P30: one ticked set — a new row when its id is 0, else an edit of that row. Returns its id. */
    suspend fun upsertSetLog(log: StrengthSetLog): Outcome<Long> = Outcome.Err(AppError.Validation("setLog", "not supported"))

    /** P30: how [exerciseId] felt in [plannedSessionId], written onto every one of its rows there. */
    suspend fun setSessionFeedback(plannedSessionId: Long, exerciseId: String, feedback: Feedback?): Outcome<Unit> =
        Outcome.Err(AppError.Validation("feedback", "not supported"))

    /**
     * P30: "Finish" on the session screen. Adds [extra] (sets logged as planned without a tick),
     * writes [feedback] onto each exercise's rows, then sets the levels from **all** the sets
     * logged in [plannedSessionId] and lets [workoutId] follow — what [saveSetLogs] does for a
     * whole log at once. Finishing again after a reopen recomputes from the same sets.
     */
    suspend fun finishSession(
        plannedSessionId: Long,
        extra: List<StrengthSetLog>,
        feedback: Map<String, Feedback>,
        place: TrainingPlace?,
        workoutId: Long?,
    ): Outcome<Map<String, ExerciseProgress>> = Outcome.Err(AppError.Validation("finish", "not supported"))
}
