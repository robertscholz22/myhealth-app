package com.myhealth.ui.training

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadLadders
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.ui.strength.nextTimeDetails
import org.junit.Test

/** PLAN §P30 "Session screen" (`ss01`…): slots, ticks back on their sets, carry-over, Finish. */
class SessionSetsTest {

    /** Shaped like the owner's AI workout: warm-ups with no rest, push-ups twice, a superset pair. */
    private val workout = StrengthWorkout(
        id = 10L, name = "Upper Body", kind = StrengthWorkoutKind.UPPER, createdAtMillis = 0L, updatedAtMillis = 0L,
        place = TrainingPlace.HOME,
        exercises = listOf(
            row(0, "JUMPING_JACK", sets = 1, seconds = 120, rest = 0),
            row(1, "PUSH_UP", sets = 1, reps = 8, rest = 60, note = "Warm-up"),
            row(2, "OVERHEAD_PRESS", sets = 4, reps = 8, kg = 19.3, rest = 75, note = "A2"),
            row(3, "PUSH_UP", sets = 3, reps = 12, rest = 60, note = "C1"),
            row(4, "REAR_DELT_FLY", sets = 3, reps = 12, rest = null),
        ),
    )

    @Test
    fun ss01_an_exercise_twice_counts_its_slots_down_the_whole_workout() {
        val cards = sessionCards(workout, logs = emptyList())

        assertThat(cards.map { c -> c.sets.map { it.slot } }).containsExactly(
            listOf(0), listOf(0), listOf(0, 1, 2, 3), listOf(1, 2, 3), listOf(0, 1, 2),
        ).inOrder()
        assertThat(cards.map { it.isLastOfExercise }).containsExactly(true, false, true, true, true).inOrder()
        assertThat(cards[3].sets.map { it.number }).containsExactly(0, 1, 2).inOrder()
        assertThat(sessionProgress(cards)).isEqualTo(0 to 12)
    }

    @Test
    fun ss02_ticks_go_back_to_their_slots() {
        val logs = listOf(log("PUSH_UP", 2, reps = 11, id = 5), log("OVERHEAD_PRESS", 0, reps = 8, kg = 19.3, id = 6), log("PUSH_UP", 0, reps = 8, id = 7))

        val cards = sessionCards(workout, logs)

        assertThat(cards[1].sets.single().ticked).isTrue()
        assertThat(cards[3].sets.map { it.ticked }).containsExactly(false, true, false).inOrder()
        assertThat(cards[3].sets[1].shown).isEqualTo(SetNumbers(reps = 11))
        assertThat(cards[2].sets.map { it.ticked }).containsExactly(true, false, false, false).inOrder()
        assertThat(sessionProgress(cards)).isEqualTo(3 to 12)
    }

    @Test
    fun ss03_logs_from_the_old_sheet_with_shared_indexes_fill_the_free_slots_in_order() {
        // Before P30 each row counted from 0: the warm-up push-up and C1's first set were both 0.
        val logs = listOf(
            log("PUSH_UP", 0, reps = 8, id = 1), log("PUSH_UP", 0, reps = 12, id = 2),
            log("PUSH_UP", 1, reps = 12, id = 3), log("PUSH_UP", 2, reps = 12, id = 4),
            log("PUSH_UP", 7, reps = 9, id = 9),
        )

        val cards = sessionCards(workout, logs)

        assertThat(cards[1].sets.single().logged?.id).isEqualTo(1L)
        assertThat(cards[3].sets.map { it.logged?.id }).containsExactly(3L, 4L, 2L).inOrder()
        // No slot left for the ninth: it shows under the exercise's last card.
        assertThat(cards[3].extraLogs.map { it.id }).containsExactly(9L)
        assertThat(cards[1].extraLogs).isEmpty()
        assertThat(sessionProgress(cards)).isEqualTo(5 to 13)
    }

    @Test
    fun ss04_planned_numbers_come_from_the_workout_and_the_level_only_fills_a_missing_load() {
        // P29.7 (the old `slui04`): the AI wrote 60 kg × 5; the level says 37.5 kg × 8.
        val w = workout.copy(
            exercises = listOf(
                row(0, "BARBELL_BACK_SQUAT", sets = 2, reps = 5, kg = 60.0),
                row(1, "GOBLET_SQUAT", sets = 2, reps = 10),
                row(2, "PLANK", sets = 2, seconds = 40),
                row(3, "BULGARIAN_SPLIT_SQUAT", sets = 2, reps = 8, bodyweight = true),
            ),
        )
        val levels = mapOf(
            "BARBELL_BACK_SQUAT" to ExercisePrescription("BARBELL_BACK_SQUAT", loadKg = 37.5, reps = 8),
            "GOBLET_SQUAT" to ExercisePrescription("GOBLET_SQUAT", loadKg = 14.0, reps = 12),
            "PLANK" to ExercisePrescription("PLANK", seconds = 30),
            "BULGARIAN_SPLIT_SQUAT" to ExercisePrescription("BULGARIAN_SPLIT_SQUAT", loadKg = 10.0, reps = 10),
        )

        val planned = sessionCards(w, emptyList(), levels).map { it.sets.first().planned }

        assertThat(planned).containsExactly(
            SetNumbers(reps = 5, loadKg = 60.0),
            SetNumbers(reps = 10, loadKg = 14.0),
            SetNumbers(seconds = 40),
            SetNumbers(reps = 8),
        ).inOrder()
    }

    @Test
    fun ss05_a_changed_set_carries_over_to_the_later_unticked_sets_of_its_card() {
        val logs = listOf(log("OVERHEAD_PRESS", 3, reps = 8, kg = 19.3, id = 1))
        val card = sessionCards(workout, logs)[2]
        val changed = SetNumbers(reps = 7, loadKg = 20.0)

        val overrides = carryOver(card, card.sets[1], changed, emptyMap())

        // Set 3 takes it; set 1 is before it and set 4 is already ticked.
        assertThat(overrides).containsExactly(slotKey("OVERHEAD_PRESS", 2), changed)
        val again = sessionCards(workout, logs, overrides = overrides)[2]
        assertThat(again.sets.map { it.shown.loadKg }).containsExactly(19.3, 19.3, 20.0, 19.3).inOrder()
    }

    @Test
    fun ss06_rest_is_the_rows_own_else_90_s_and_none_after_a_warm_up_without_rest() {
        assertThat(restSecondsAfter(workout.exercises[0])).isNull()
        assertThat(restSecondsAfter(workout.exercises[2])).isEqualTo(75)
        assertThat(restSecondsAfter(workout.exercises[4])).isEqualTo(StrengthWorkout.DEFAULT_REST_SEC)
    }

    @Test
    fun ss07_finish_with_nothing_ticked_logs_every_set_as_planned_rated_hard() {
        val cards = sessionCards(workout, emptyList())
        assertThat(unratedExercises(cards, logUnticked = true).map { it.exerciseId })
            .containsExactly("JUMPING_JACK", "OVERHEAD_PRESS", "PUSH_UP", "REAR_DELT_FLY").inOrder()

        val plan = finishPlan(cards, mapOf("OVERHEAD_PRESS" to Feedback.TOO_EASY), logUnticked = true, day = DAY, plannedSessionId = 3L, nowMillis = 9L)

        assertThat(plan.extra).hasSize(12)
        assertThat(plan.extra.filter { it.exerciseId == "PUSH_UP" }.map { it.setIndex to it.reps })
            .containsExactly(0 to 8, 1 to 12, 2 to 12, 3 to 12).inOrder()
        assertThat(plan.extra.all { it.plannedSessionId == 3L && it.day == DAY }).isTrue()
        assertThat(plan.feedback).containsExactly(
            "JUMPING_JACK", Feedback.HARD, "PUSH_UP", Feedback.HARD, "OVERHEAD_PRESS", Feedback.TOO_EASY, "REAR_DELT_FLY", Feedback.HARD,
        )
    }

    @Test
    fun ss08_finish_after_ticking_logs_only_the_ticks_and_keeps_the_ratings_given() {
        val logs = listOf(
            log("OVERHEAD_PRESS", 0, reps = 8, kg = 19.3, id = 1, feedback = Feedback.EASY),
            log("OVERHEAD_PRESS", 1, reps = 8, kg = 19.3, id = 2, feedback = Feedback.EASY),
            log("PUSH_UP", 1, reps = 12, id = 3),
        )
        val cards = sessionCards(workout, logs)
        assertThat(unratedExercises(cards, logUnticked = false).map { it.exerciseId }).containsExactly("PUSH_UP")
        assertThat(sessionRatings(cards)).containsExactly("OVERHEAD_PRESS", Feedback.EASY)

        val plan = finishPlan(cards, emptyMap(), logUnticked = false, day = DAY, plannedSessionId = 3L, nowMillis = 9L)

        assertThat(plan.extra).isEmpty()
        assertThat(plan.feedback).containsExactly("OVERHEAD_PRESS", Feedback.EASY, "PUSH_UP", Feedback.HARD)
    }

    @Test
    fun ss09_nothing_ticked_and_nothing_to_log_just_marks_the_session_done() {
        val cards = sessionCards(workout, emptyList())
        assertThat(unratedExercises(cards, logUnticked = false)).isEmpty()

        val plan = finishPlan(cards, emptyMap(), logUnticked = false, day = DAY, plannedSessionId = 3L, nowMillis = 9L)

        assertThat(plan).isEqualTo(FinishPlan(emptyList(), emptyMap()))
    }

    @Test
    fun ss10_load_steps_follow_the_weights_at_the_place() {
        val bells = checkNotNull(LoadLadders.of(PlaceWeights(kettlebells = listOf(WeightCount(8.0, 1), WeightCount(12.0, 1), WeightCount(16.0, 1))), Equipment.KETTLEBELL, 1))
        assertThat(loadStepUp(12.0, bells, 1.0)).isEqualTo(16.0)
        assertThat(loadStepUp(16.0, bells, 1.0)).isEqualTo(16.0) // the heaviest bell stays
        assertThat(loadStepDown(12.0, bells, 1.0)).isEqualTo(8.0)
        assertThat(loadStepDown(8.0, bells, 1.0)).isEqualTo(8.0)
        assertThat(loadStepUp(null, bells, 1.0)).isEqualTo(8.0)
        // No weights entered: the fixed step; down to nothing is bodyweight.
        assertThat(loadStepUp(20.0, null, 2.5)).isEqualTo(22.5)
        assertThat(loadStepDown(2.5, null, 2.5)).isNull()
        assertThat(loadStepUp(50.0, LoadLadder.Stepped(5.0), 2.5)).isEqualTo(55.0)
    }

    @Test
    fun ss11_next_time_names_the_rows_set_count_and_leaves_out_an_exercise_that_is_in_twice() {
        // Two of four overhead-press sets ticked: the workout still has four next time.
        val logs = listOf(log("OVERHEAD_PRESS", 0, reps = 8, kg = 19.3, id = 1), log("OVERHEAD_PRESS", 1, reps = 7, kg = 20.0, id = 2))

        val rows = nextTimeRows(sessionCards(workout, logs))

        assertThat(rows.groupingBy { it.exerciseId }.eachCount())
            .containsExactly("JUMPING_JACK", 1, "OVERHEAD_PRESS", 4, "REAR_DELT_FLY", 3)
        val states = mapOf(
            "OVERHEAD_PRESS" to ExerciseProgress("OVERHEAD_PRESS", loadKg = 20.0, reps = 7, isEstimated = false, updatedDay = DAY),
            "PUSH_UP" to ExerciseProgress("PUSH_UP", reps = 14, isEstimated = false, updatedDay = DAY),
        )
        assertThat(nextTimeDetails(rows, states)).isEqualTo("Overhead press 4 × 7 @ 20 kg")
    }

    /** The same workout with its first two rows marked as warm-ups (P30, DB v16). */
    private val warm = workout.copy(exercises = workout.exercises.mapIndexed { i, r -> r.copy(isWarmup = i < 2) })

    @Test
    fun ss12_warm_ups_are_ticked_but_never_rated() {
        val cards = sessionCards(warm, emptyList())
        assertThat(cards.map { it.ratesExercise }).containsExactly(false, false, true, true, true).inOrder()
        assertThat(cards.map { it.isLastOfExercise }).containsExactly(true, false, true, true, true).inOrder()
        assertThat(sessionProgress(cards)).isEqualTo(0 to 12)
        assertThat(unratedExercises(cards, logUnticked = true).map { it.exerciseId })
            .containsExactly("OVERHEAD_PRESS", "PUSH_UP", "REAR_DELT_FLY").inOrder()

        val plan = finishPlan(cards, mapOf("OVERHEAD_PRESS" to Feedback.TOO_EASY), logUnticked = true, day = DAY, plannedSessionId = 3L, nowMillis = 9L)

        assertThat(plan.extra).hasSize(12)
        assertThat(plan.extra.filter { it.isWarmup }.map { it.exerciseId to it.setIndex })
            .containsExactly("JUMPING_JACK" to 0, "PUSH_UP" to 0).inOrder()
        assertThat(plan.feedback).containsExactly(
            "OVERHEAD_PRESS", Feedback.TOO_EASY, "PUSH_UP", Feedback.HARD, "REAR_DELT_FLY", Feedback.HARD,
        )

        // Only the warm-ups ticked: nothing to rate, nothing rated; a rating on a warm-up set does not count.
        val warmUps = listOf(
            log("JUMPING_JACK", 0, id = 1, feedback = Feedback.EASY, warmup = true),
            log("PUSH_UP", 0, reps = 8, id = 2, warmup = true),
        )
        val ticked = sessionCards(warm, warmUps)
        assertThat(ticked[0].allTicked && ticked[1].allTicked).isTrue()
        assertThat(sessionRatings(ticked)).isEmpty()
        assertThat(unratedExercises(ticked, logUnticked = false)).isEmpty()
        assertThat(finishPlan(ticked, emptyMap(), logUnticked = false, day = DAY, plannedSessionId = 3L, nowMillis = 9L))
            .isEqualTo(FinishPlan(emptyList(), emptyMap()))
    }

    @Test
    fun ss13_next_time_leaves_out_warm_ups_and_names_the_working_push_ups() {
        val rows = nextTimeRows(sessionCards(warm, emptyList()))

        assertThat(rows.groupingBy { it.exerciseId }.eachCount())
            .containsExactly("OVERHEAD_PRESS", 4, "PUSH_UP", 3, "REAR_DELT_FLY", 3)
        val states = mapOf("PUSH_UP" to ExerciseProgress("PUSH_UP", reps = 14, isEstimated = false, updatedDay = DAY))
        assertThat(nextTimeDetails(rows, states)).isEqualTo("Push-up 3 × 14")
    }

    @Test
    fun p31_session_minutes_span_the_ticks_unless_logged_at_once() {
        val w = workout.copy(exercises = listOf(row(0, "PUSH_UP", 3, reps = 10), row(1, "PULL_UP", 2, reps = 6)))
        fun at(minute: Long, exerciseId: String, slot: Int, id: Long) =
            log(exerciseId, slot, reps = 8, id = id).copy(completedAtMillis = START + minute * 60_000L)
        val ticked = listOf(at(0, "PUSH_UP", 0, 1), at(3, "PUSH_UP", 1, 2), at(6, "PUSH_UP", 2, 3), at(31, "PULL_UP", 0, 4))
        // 31 minutes from first to last tick, plus the first set's own minute.
        assertThat(sessionMinutes(sessionCards(w, ticked), plannedMin = 45)).isEqualTo(32)
        // Ticked within a few minutes = logged afterwards: the planned length.
        val atOnce = listOf(at(0, "PUSH_UP", 0, 1), at(1, "PUSH_UP", 1, 2), at(2, "PUSH_UP", 2, 3))
        assertThat(sessionMinutes(sessionCards(w, atOnce), plannedMin = 45)).isEqualTo(45)
        assertThat(sessionMinutes(sessionCards(w, emptyList()), plannedMin = 45)).isEqualTo(45)
    }

    private fun row(
        order: Int,
        id: String,
        sets: Int,
        reps: Int? = null,
        seconds: Int? = null,
        kg: Double? = null,
        rest: Int? = 90,
        note: String? = null,
        bodyweight: Boolean = false,
    ) = StrengthWorkoutExercise(
        id = order.toLong(), workoutId = 10L, orderIndex = order, exerciseId = id, sets = sets, reps = reps, seconds = seconds,
        loadKg = kg, isBodyweight = bodyweight, restSec = rest, note = note,
    )

    private fun log(
        exerciseId: String,
        setIndex: Int,
        reps: Int? = null,
        kg: Double? = null,
        id: Long,
        feedback: Feedback? = null,
        warmup: Boolean = false,
    ) = StrengthSetLog(
        id = id, day = DAY, plannedSessionId = 3L, exerciseId = exerciseId, setIndex = setIndex, reps = reps, loadKg = kg,
        completedAtMillis = 1L, feedback = feedback, isWarmup = warmup,
    )

    private companion object {
        const val DAY = 20_788L
        const val START = 1_796_000_000_000L
    }
}
