package com.myhealth.ui.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import org.junit.Test

/** PLAN §P16 "load progression" / "Where it shows", P16.2's `slui01`…`slui03`. */
class SetLogUiStateTest {

    @Test
    fun slui01_feedback_per_exercise_defaults_hard() {
        val rows = listOf(
            SetLogRow("BARBELL_BENCH_PRESS", "Barbell bench press", 0, reps = 8, seconds = null, loadKg = 50.0),
            SetLogRow("BARBELL_BENCH_PRESS", "Barbell bench press", 1, reps = 8, seconds = null, loadKg = 50.0),
            SetLogRow("BARBELL_BACK_SQUAT", "Barbell back squat", 0, reps = 5, seconds = null, loadKg = 40.0),
        )

        val defaults = defaultFeedbackByExercise(rows)

        assertThat(defaults).containsExactly(
            "BARBELL_BENCH_PRESS", Feedback.HARD,
            "BARBELL_BACK_SQUAT", Feedback.HARD,
        )
    }

    @Test
    fun slui02_prescription_label_formats() {
        val counted = ExercisePrescription(
            exerciseId = "BARBELL_BENCH_PRESS",
            loadKg = 50.0,
            reps = 8,
            isEstimated = false,
        )
        assertThat(prescriptionLabel(3, counted)).isEqualTo("3 × 8 @ 50 kg")

        val timed = ExercisePrescription(exerciseId = "PLANK", seconds = 40, isEstimated = false)
        assertThat(prescriptionLabel(3, timed)).isEqualTo("3 × 40 s")

        val estimated = ExercisePrescription(
            exerciseId = "BARBELL_BACK_SQUAT",
            loadKg = 40.0,
            reps = 5,
            isEstimated = true,
        )
        assertThat(prescriptionLabel(3, estimated)).isEqualTo("~3 × 5 @ 40 kg")

        val perHand = ExercisePrescription(
            exerciseId = "DUMBBELL_ROW",
            loadKg = 12.5,
            reps = 8,
            isEstimated = false,
            perHand = true,
        )
        assertThat(prescriptionLabel(3, perHand)).isEqualTo("3 × 8 @ 2 × 12.5 kg")

        val bodyweight = ExercisePrescription(exerciseId = "PUSH_UP", reps = 12, isEstimated = false)
        assertThat(prescriptionLabel(3, bodyweight)).isEqualTo("3 × 12")
    }

    @Test
    fun slui03_next_time_snackbar_text() {
        val rows = listOf(
            SetLogRow("BARBELL_BENCH_PRESS", "Bench press", 0, reps = 9, seconds = null, loadKg = 50.0),
            SetLogRow("BARBELL_BENCH_PRESS", "Bench press", 1, reps = 9, seconds = null, loadKg = 50.0),
            SetLogRow("BARBELL_BENCH_PRESS", "Bench press", 2, reps = 9, seconds = null, loadKg = 50.0),
        )
        val newStates = mapOf(
            "BARBELL_BENCH_PRESS" to ExerciseProgress(
                exerciseId = "BARBELL_BENCH_PRESS",
                loadKg = 50.0,
                reps = 9,
                isEstimated = false,
                lastFeedback = Feedback.TOO_EASY,
            ),
        )

        assertThat(nextTimeDetails(rows, newStates)).isEqualTo("Bench press 3 × 9 @ 50 kg")
    }

    @Test
    fun slui03b_next_time_snackbar_text_joins_multiple_exercises() {
        val rows = listOf(
            SetLogRow("BARBELL_BENCH_PRESS", "Bench press", 0, reps = 9, seconds = null, loadKg = 50.0),
            SetLogRow("BARBELL_BACK_SQUAT", "Squat", 0, reps = 6, seconds = null, loadKg = 42.5),
        )
        val newStates = linkedMapOf(
            "BARBELL_BENCH_PRESS" to ExerciseProgress(exerciseId = "BARBELL_BENCH_PRESS", loadKg = 50.0, reps = 9, isEstimated = false),
            "BARBELL_BACK_SQUAT" to ExerciseProgress(exerciseId = "BARBELL_BACK_SQUAT", loadKg = 42.5, reps = 6, isEstimated = false),
        )

        val text = nextTimeDetails(rows, newStates)
        assertThat(text).contains("Bench press 1 × 9 @ 50 kg")
        assertThat(text).contains("Squat 1 × 6 @ 42.5 kg")
        assertThat(text).contains(";")
    }

    @Test
    fun slui04_the_set_log_starts_from_the_workout_not_the_level() {
        // P29.7: the AI wrote 60 kg × 5; the level says 37.5 kg × 8 — the set log shows the workout.
        fun row(order: Int, id: String, reps: Int? = null, seconds: Int? = null, kg: Double? = null, bodyweight: Boolean = false) =
            StrengthWorkoutExercise(order.toLong(), 1L, order, id, sets = 2, reps = reps, seconds = seconds, loadKg = kg, isBodyweight = bodyweight)
        val workout = StrengthWorkout(
            id = 1L, name = "AI strength", kind = StrengthWorkoutKind.FULL, createdAtMillis = 0L, updatedAtMillis = 0L,
            exercises = listOf(
                row(0, "BARBELL_BACK_SQUAT", reps = 5, kg = 60.0),
                row(1, "GOBLET_SQUAT", reps = 10),
                row(2, "PLANK", seconds = 40),
                row(3, "BULGARIAN_SPLIT_SQUAT", reps = 8, bodyweight = true),
            ),
        )
        val levels = mapOf(
            "BARBELL_BACK_SQUAT" to ExercisePrescription("BARBELL_BACK_SQUAT", loadKg = 37.5, reps = 8),
            "GOBLET_SQUAT" to ExercisePrescription("GOBLET_SQUAT", loadKg = 14.0, reps = 12),
            "PLANK" to ExercisePrescription("PLANK", seconds = 30),
            "BULGARIAN_SPLIT_SQUAT" to ExercisePrescription("BULGARIAN_SPLIT_SQUAT", loadKg = 10.0, reps = 10),
        )
        val rows = setLogRowsFor(workout, levels)
        assertThat(rows).hasSize(8)
        assertThat(rows.map { Triple(it.reps ?: it.seconds, it.loadKg, it.setIndex) }.filter { it.third == 0 }).containsExactly(
            Triple(5, 60.0, 0), // the workout's own numbers
            Triple(10, 14.0, 0), // no load on the row: the level fills it
            Triple(40, null, 0),
            Triple(8, null, 0), // marked bodyweight: no load
        ).inOrder()
        assertThat(rows.first { it.exerciseId == "PLANK" }.reps).isNull()
    }
}
