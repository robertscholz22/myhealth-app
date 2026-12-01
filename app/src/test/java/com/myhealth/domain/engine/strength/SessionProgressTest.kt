package com.myhealth.domain.engine.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import org.junit.Test

/**
 * PLAN §P29.7 (`sp01`…, `wf01`…): what the owner logs sets the level, one step up or down by the
 * feedback, and the workout follows the new levels.
 */
class SessionProgressTest {

    private val swing = exercise("KETTLEBELL_SWING")
    private val squat = exercise("BARBELL_BACK_SQUAT")
    private val goblet = exercise("GOBLET_SQUAT")
    private val pushUp = exercise("PUSH_UP")
    private val plank = exercise("PLANK")
    private val bells = LoadLadders.of(
        PlaceWeights(kettlebells = listOf(12.0, 16.0, 20.0, 24.0).map { WeightCount(it, 1) }),
        Equipment.KETTLEBELL,
        1,
    )!!
    private val fineBar = LoadLadders.of(
        PlaceWeights(barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)))),
        Equipment.BARBELL,
        1,
    )!!

    @Test
    fun sp01_the_logged_load_counts_not_the_stored_level() {
        // The emulator run: the level said 12 kg × 10, the owner swung 24 kg × 8 and found it too easy.
        val stored = level("KETTLEBELL_SWING", 12.0, reps = 10)
        val next = ProgressionEngine.afterSession(swing, sets("KETTLEBELL_SWING", 24.0 to 8, 24.0 to 8, 24.0 to 8), Feedback.TOO_EASY, stored, DAY, bells)
        assertThat(next.loadKg).isEqualTo(24.0)
        assertThat(next.reps).isEqualTo(10)
        assertThat(next.lastFeedback).isEqualTo(Feedback.TOO_EASY)
        assertThat(next.isEstimated).isFalse()
        assertThat(next.updatedDay).isEqualTo(DAY)
    }

    @Test
    fun sp02_hard_keeps_the_best_set_at_the_heaviest_load() {
        val stored = level("BARBELL_BACK_SQUAT", 40.0, reps = 8)
        val logged = sets("BARBELL_BACK_SQUAT", 57.5 to 7, 60.0 to 5, 60.0 to 4)
        val next = ProgressionEngine.afterSession(squat, logged, Feedback.HARD, stored, DAY, fineBar)
        assertThat(next.loadKg).isEqualTo(60.0)
        assertThat(next.reps).isEqualTo(5)
    }

    @Test
    fun sp03_too_hard_goes_a_bit_lower() {
        val stored = level("BARBELL_BACK_SQUAT", 40.0, reps = 8)
        // 60 − 5 % = 57 → 57.5, the next load down, with the reps kept.
        val next = ProgressionEngine.afterSession(squat, sets("BARBELL_BACK_SQUAT", 60.0 to 5), Feedback.TOO_HARD, stored, DAY)
        assertThat(next.loadKg).isEqualTo(57.5)
        assertThat(next.reps).isEqualTo(5)
        val onPlates = ProgressionEngine.afterSession(squat, sets("BARBELL_BACK_SQUAT", 60.0 to 5), Feedback.TOO_HARD, stored, DAY, fineBar)
        assertThat(onPlates.loadKg).isEqualTo(57.5)
    }

    @Test
    fun sp04_too_easy_adds_reps_then_weight_at_the_top_of_the_range() {
        val stored = level("BARBELL_BACK_SQUAT", 40.0, reps = 5)
        val more = ProgressionEngine.afterSession(squat, sets("BARBELL_BACK_SQUAT", 60.0 to 5), Feedback.TOO_EASY, stored, DAY, fineBar)
        assertThat(more.loadKg).isEqualTo(60.0)
        assertThat(more.reps).isEqualTo(7)
        // 8 is the top of 5–8: the next weight up (60 + 5 % = 63 → 62.5) and back to 5 reps.
        val heavier = ProgressionEngine.afterSession(squat, sets("BARBELL_BACK_SQUAT", 60.0 to 8), Feedback.TOO_EASY, stored, DAY, fineBar)
        assertThat(heavier.loadKg).isEqualTo(62.5)
        assertThat(heavier.reps).isEqualTo(5)
    }

    @Test
    fun sp05_what_the_sets_do_not_say_comes_from_the_stored_level() {
        val stored = level("GOBLET_SQUAT", 14.5, reps = 8)
        val noLoad = ProgressionEngine.afterSession(goblet, sets("GOBLET_SQUAT", null to 10, null to 10), Feedback.HARD, stored, DAY)
        assertThat(noLoad.loadKg).isEqualTo(14.5)
        assertThat(noLoad.reps).isEqualTo(10)
        val noReps = ProgressionEngine.afterSession(goblet, sets("GOBLET_SQUAT", 16.0 to null), Feedback.HARD, stored, DAY)
        assertThat(noReps.loadKg).isEqualTo(16.0)
        assertThat(noReps.reps).isEqualTo(8)
    }

    @Test
    fun sp06_bodyweight_and_timed_exercises_progress_reps_and_seconds() {
        val push = ProgressionEngine.afterSession(pushUp, sets("PUSH_UP", 5.0 to 9, null to 10, null to 8), Feedback.TOO_EASY, level("PUSH_UP", null, reps = 8), DAY)
        assertThat(push.loadKg).isNull()
        assertThat(push.reps).isEqualTo(12)
        val hold = listOf(log("PLANK", null, seconds = 40), log("PLANK", null, seconds = 45))
        val stored = ExerciseProgress("PLANK", seconds = 30, updatedDay = 1L)
        val next = ProgressionEngine.afterSession(plank, hold, Feedback.EASY, stored, DAY)
        assertThat(next.seconds).isEqualTo(50)
        assertThat(next.reps).isNull()
    }

    @Test
    fun sp07_a_load_typed_above_the_weights_steps_on_the_fixed_increment() {
        // 28 kg is more than the home bells make: no "capped" hold, a plain 5 % step on 1 kg steps.
        val next = ProgressionEngine.afterSession(swing, sets("KETTLEBELL_SWING", 28.0 to 10), Feedback.TOO_HARD, level("KETTLEBELL_SWING", 12.0, 10), DAY, bells)
        assertThat(next.loadKg).isEqualTo(27.0)
    }

    @Test
    fun sp08_an_odd_typed_load_is_floored_onto_the_weights() {
        val next = ProgressionEngine.afterSession(squat, sets("BARBELL_BACK_SQUAT", 61.0 to 5), Feedback.HARD, level("BARBELL_BACK_SQUAT", 40.0, 5), DAY, fineBar)
        assertThat(next.loadKg).isEqualTo(60.0)
    }

    @Test
    fun sp09_a_gym_level_above_the_home_weights_holds_through_a_home_session() {
        val homeBar = LoadLadders.of(
            PlaceWeights(barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(1.25, 2), WeightCount(5.0, 4), WeightCount(10.0, 2)))),
            Equipment.BARBELL,
            1,
        )!! // tops out at 62.5
        val gymLevel = level("BARBELL_BACK_SQUAT", 100.0, 5)
        val atHome = sets("BARBELL_BACK_SQUAT", 62.5 to 8)
        assertThat(ProgressionEngine.holdsLevel(gymLevel, atHome, homeBar)).isTrue()
        // The home workout still follows the session: the top load, reps past the range.
        val session = ProgressionEngine.afterSession(squat, atHome, Feedback.TOO_EASY, gymLevel, DAY, homeBar)
        assertThat(session.loadKg).isEqualTo(62.5)
        assertThat(session.reps).isEqualTo(10)
        // A level within the weights, no weights, or a load typed above them: the level moves.
        assertThat(ProgressionEngine.holdsLevel(level("BARBELL_BACK_SQUAT", 60.0, 5), atHome, homeBar)).isFalse()
        assertThat(ProgressionEngine.holdsLevel(gymLevel, atHome, null)).isFalse()
        assertThat(ProgressionEngine.holdsLevel(gymLevel, sets("BARBELL_BACK_SQUAT", 80.0 to 5), homeBar)).isFalse()
        assertThat(ProgressionEngine.holdsLevel(level("PUSH_UP", null, 10), sets("PUSH_UP", null to 12), homeBar)).isFalse()
    }

    @Test
    fun sp10_bodyweight_reps_go_past_the_range_and_logged_reps_are_never_cut() {
        // P29.8: 12 push-ups is the top of 8–12; Too easy → 14, up to 24.
        val push = ProgressionEngine.afterSession(pushUp, sets("PUSH_UP", null to 12, null to 12), Feedback.TOO_EASY, level("PUSH_UP", null, 12), DAY)
        assertThat(push.reps).isEqualTo(14)
        assertThat(push.loadKg).isNull()
        // 30 swings with the heaviest bell (past 2 × 12): Easy keeps 30 rather than cutting to 24.
        val swings = ProgressionEngine.afterSession(swing, sets("KETTLEBELL_SWING", 24.0 to 30), Feedback.EASY, level("KETTLEBELL_SWING", 24.0, 12), DAY, bells)
        assertThat(swings.loadKg).isEqualTo(24.0)
        assertThat(swings.reps).isEqualTo(30)
    }

    // ---- the workout follows ----------------------------------------------------------------

    private val workout = StrengthWorkout(
        id = 7, name = "AI home strength", kind = StrengthWorkoutKind.FULL, createdAtMillis = 1L, updatedAtMillis = 1L,
        exercises = listOf(
            row(1, "BARBELL_BACK_SQUAT", sets = 3, reps = 5, loadKg = 60.0),
            row(2, "KETTLEBELL_SWING", sets = 3, reps = 8, loadKg = 24.0),
            row(3, "PUSH_UP", sets = 3, reps = 10),
            row(4, "PLANK", sets = 2, seconds = 30),
        ),
    )
    private val ladders = mapOf("BARBELL_BACK_SQUAT" to fineBar, "KETTLEBELL_SWING" to bells)

    @Test
    fun wf01_rows_take_the_new_levels_and_keep_their_sets() {
        val levels = mapOf(
            "BARBELL_BACK_SQUAT" to level("BARBELL_BACK_SQUAT", 62.5, 5),
            "KETTLEBELL_SWING" to level("KETTLEBELL_SWING", 24.0, 10),
            "PUSH_UP" to level("PUSH_UP", null, 12),
            "PLANK" to ExerciseProgress("PLANK", seconds = 45),
        )
        val followed = checkNotNull(WorkoutFollow.follow(workout, levels, ladders::get, NOW))
        assertThat(followed.exercises.map { Triple(it.sets, it.reps ?: it.seconds, it.loadKg) }).containsExactly(
            Triple(3, 5, 62.5), Triple(3, 10, 24.0), Triple(3, 12, null), Triple(2, 45, null),
        ).inOrder()
        assertThat(followed.exercises[3].reps).isNull()
        assertThat(followed.updatedAtMillis).isEqualTo(NOW)
        assertThat(followed.copy(exercises = workout.exercises, updatedAtMillis = 1L)).isEqualTo(workout)
    }

    @Test
    fun wf02_a_load_is_rounded_to_the_weights_at_the_place() {
        val followed = checkNotNull(WorkoutFollow.follow(workout, mapOf("KETTLEBELL_SWING" to level("KETTLEBELL_SWING", 27.0, 10)), ladders::get, NOW))
        assertThat(followed.exercises[1].loadKg).isEqualTo(24.0)
        // No weights at the place: the level's load as it is.
        val gym = checkNotNull(WorkoutFollow.follow(workout, mapOf("KETTLEBELL_SWING" to level("KETTLEBELL_SWING", 27.0, 10)), { null }, NOW))
        assertThat(gym.exercises[1].loadKg).isEqualTo(27.0)
    }

    @Test
    fun wf03_nothing_new_writes_nothing() {
        assertThat(WorkoutFollow.follow(workout, emptyMap(), ladders::get, NOW)).isNull()
        assertThat(WorkoutFollow.follow(workout, mapOf("BARBELL_BACK_SQUAT" to level("BARBELL_BACK_SQUAT", 60.0, 5)), ladders::get, NOW)).isNull()
    }

    @Test
    fun wf04_an_exercise_twice_and_a_bodyweight_row_keep_what_they_mean() {
        val twice = workout.copy(
            exercises = listOf(
                row(1, "BARBELL_BACK_SQUAT", sets = 3, reps = 5, loadKg = 80.0),
                row(2, "BARBELL_BACK_SQUAT", sets = 2, reps = 10, loadKg = 50.0),
                row(3, "BULGARIAN_SPLIT_SQUAT", sets = 3, reps = 8).copy(isBodyweight = true),
            ),
        )
        val levels = mapOf(
            "BARBELL_BACK_SQUAT" to level("BARBELL_BACK_SQUAT", 82.5, 5),
            "BULGARIAN_SPLIT_SQUAT" to level("BULGARIAN_SPLIT_SQUAT", 12.0, 10),
        )
        val followed = checkNotNull(WorkoutFollow.follow(twice, levels, ladders::get, NOW))
        assertThat(followed.exercises.take(2)).isEqualTo(twice.exercises.take(2))
        assertThat(followed.exercises[2].reps).isEqualTo(10)
        assertThat(followed.exercises[2].loadKg).isNull()
    }

    @Test
    fun wf05_a_warm_up_row_keeps_its_numbers_and_does_not_count_as_a_second_row() {
        val withWarmUp = workout.copy(
            exercises = listOf(
                row(1, "PUSH_UP", sets = 1, reps = 8).copy(isWarmup = true),
                row(2, "KETTLEBELL_SWING", sets = 1, reps = 10, loadKg = 16.0).copy(isWarmup = true),
                row(3, "PUSH_UP", sets = 3, reps = 10),
            ),
        )
        val levels = mapOf("PUSH_UP" to level("PUSH_UP", null, 14), "KETTLEBELL_SWING" to level("KETTLEBELL_SWING", 24.0, 12))

        val followed = checkNotNull(WorkoutFollow.follow(withWarmUp, levels, ladders::get, NOW))

        assertThat(followed.exercises.take(2)).isEqualTo(withWarmUp.exercises.take(2))
        assertThat(followed.exercises[2].reps).isEqualTo(14)
    }

    private fun exercise(id: String) = checkNotNull(ExerciseCatalog.byId(id)) { "no $id in the catalog" }

    private fun level(id: String, loadKg: Double?, reps: Int) =
        ExerciseProgress(exerciseId = id, loadKg = loadKg, reps = reps, isEstimated = false, updatedDay = 1L)

    private fun sets(id: String, vararg loadAndReps: Pair<Double?, Int?>) = loadAndReps.map { (kg, reps) -> log(id, kg, reps = reps) }

    private fun log(id: String, kg: Double?, reps: Int? = null, seconds: Int? = null) = StrengthSetLog(
        id = 0L, day = DAY, exerciseId = id, setIndex = 0, reps = reps, seconds = seconds, loadKg = kg, completedAtMillis = NOW,
    )

    private fun row(id: Long, exerciseId: String, sets: Int, reps: Int? = null, seconds: Int? = null, loadKg: Double? = null) =
        StrengthWorkoutExercise(id = id, workoutId = 7, orderIndex = id.toInt() - 1, exerciseId = exerciseId, sets = sets, reps = reps, seconds = seconds, loadKg = loadKg)

    private companion object {
        const val DAY = 20_000L
        const val NOW = 1_800_000_000_000L
    }
}
