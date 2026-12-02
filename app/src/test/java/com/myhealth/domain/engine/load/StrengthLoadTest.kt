package com.myhealth.domain.engine.load

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MovementPattern
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import org.junit.Test

/** P31: a strength session's AU from its sets ([StrengthLoad]). */
class StrengthLoadTest {

    private fun exercise(id: String, pattern: MovementPattern) = Exercise(
        id = id, name = id, primary = setOf(MuscleGroup.QUADS), equipment = Equipment.BARBELL, pattern = pattern, cue = "",
    )

    private val exercises = listOf(
        exercise("SQUAT", MovementPattern.SQUAT),
        exercise("PRESS", MovementPattern.VERTICAL_PUSH),
        exercise("CURL", MovementPattern.ISOLATION),
        exercise("HOP", MovementPattern.PLYOMETRIC),
        exercise("PUSH", MovementPattern.HORIZONTAL_PUSH),
    ).associateBy { it.id }

    private val lookup: (String) -> Exercise? = { exercises[it] }

    private fun row(
        exerciseId: String,
        sets: Int,
        reps: Int? = null,
        seconds: Int? = null,
        loadKg: Double? = null,
        restSec: Int? = null,
        warmup: Boolean = false,
        order: Int = 0,
    ) = StrengthWorkoutExercise(
        id = 0L, workoutId = 1L, orderIndex = order, exerciseId = exerciseId, sets = sets, reps = reps, seconds = seconds,
        loadKg = loadKg, restSec = restSec, isWarmup = warmup,
    )

    private fun workout(vararg rows: StrengthWorkoutExercise, videoUrl: String? = null) = StrengthWorkout(
        id = 1L, name = "W", kind = StrengthWorkoutKind.FULL,
        exercises = rows.mapIndexed { i, r -> r.copy(orderIndex = i) }, createdAtMillis = 0L, updatedAtMillis = 0L, videoUrl = videoUrl,
    )

    private fun log(
        exerciseId: String,
        setIndex: Int,
        reps: Int? = null,
        seconds: Int? = null,
        loadKg: Double? = null,
        feedback: Feedback? = null,
        warmup: Boolean = false,
    ) = StrengthSetLog(
        id = 0L, day = 0L, plannedSessionId = 7L, exerciseId = exerciseId, setIndex = setIndex, reps = reps, seconds = seconds,
        loadKg = loadKg, completedAtMillis = 0L, feedback = feedback, isWarmup = warmup,
    )

    private fun session(type: SessionType, intensity: Intensity) = PlannedSession(
        id = 7L, planId = null, day = 0L, startMinuteOfDay = null, sportType = SportType.STRENGTH, sessionType = type,
        intensity = intensity, targetDurationMin = 50, targetDistanceMeters = null, targetPaceSecPerKm = null,
        estimatedTrimp = null, description = null, rationale = null, status = PlannedStatus.PLANNED, locked = false,
        linkedActivityId = null, sourceSuggestionId = null, createdAtMillis = 0L, updatedAtMillis = 0L, workoutId = 1L,
    )

    @Test
    fun sl01_a_set_is_session_rpe_over_its_work_and_rest() {
        // 8 reps × 3 s + 75 s rest = 99 s at effort 7: 0.30 × 7 × 1.65 = 3.465 AU.
        assertThat(StrengthLoad.setAu(workSec = 24, restSec = 75, effort = 7.0, factor = 1.0)).isWithin(1e-9).of(3.465)
        assertThat(StrengthLoad.setAu(workSec = 24, restSec = 75, effort = 7.0, factor = 1.2)).isWithin(1e-9).of(4.158)
    }

    @Test
    fun sl02_squats_hinges_lunges_cost_more_isolation_and_core_less() {
        assertThat(StrengthLoad.patternFactor(MovementPattern.SQUAT)).isEqualTo(1.2)
        assertThat(StrengthLoad.patternFactor(MovementPattern.HINGE)).isEqualTo(1.2)
        assertThat(StrengthLoad.patternFactor(MovementPattern.LUNGE)).isEqualTo(1.2)
        assertThat(StrengthLoad.patternFactor(MovementPattern.VERTICAL_PULL)).isEqualTo(1.0)
        assertThat(StrengthLoad.patternFactor(MovementPattern.ISOLATION)).isEqualTo(0.8)
        assertThat(StrengthLoad.patternFactor(MovementPattern.CORE)).isEqualTo(0.8)
        assertThat(StrengthLoad.patternFactor(MovementPattern.MOBILITY)).isEqualTo(0.5)
        assertThat(StrengthLoad.patternFactor(null)).isEqualTo(1.0)
    }

    @Test
    fun sl03_hard_is_the_planned_effort_the_other_ratings_move_it() {
        assertThat(StrengthLoad.effortFor(Feedback.HARD, 6.0)).isEqualTo(6.0)
        assertThat(StrengthLoad.effortFor(Feedback.EASY, 6.0)).isEqualTo(5.0)
        assertThat(StrengthLoad.effortFor(Feedback.TOO_EASY, 6.0)).isEqualTo(4.0)
        assertThat(StrengthLoad.effortFor(Feedback.TOO_HARD, 6.0)).isEqualTo(8.0)
        assertThat(StrengthLoad.effortFor(Feedback.TOO_HARD, 9.5)).isEqualTo(10.0)
    }

    @Test
    fun sl04_the_plan_s_effort_comes_from_the_session_type_and_intensity() {
        assertThat(StrengthLoad.baseEffort(session(SessionType.STRENGTH_UPPER, Intensity.MODERATE))).isEqualTo(6.0)
        assertThat(StrengthLoad.baseEffort(session(SessionType.STRENGTH_LOWER, Intensity.HIGH))).isEqualTo(7.0)
        assertThat(StrengthLoad.baseEffort(session(SessionType.STRENGTH_UPPER, Intensity.HIGH))).isEqualTo(8.0)
        assertThat(StrengthLoad.baseEffort(session(SessionType.STRENGTH_UPPER, Intensity.LOW))).isEqualTo(4.0)
        assertThat(StrengthLoad.baseEffort(null)).isEqualTo(6.0)
    }

    @Test
    fun sl05_planned_counts_every_set_warm_ups_at_three() {
        val w = workout(
            row("HOP", sets = 1, seconds = 60, restSec = 0, warmup = true),
            row("SQUAT", sets = 3, reps = 5, loadKg = 60.0, restSec = 120),
            row("CURL", sets = 2, reps = 12, restSec = null),
        )
        val expected =
            0.30 * 3.0 * (60 + 0) / 60.0 * 1.0 + // warm-up
                3 * 0.30 * 6.0 * (15 + 120) / 60.0 * 1.2 + // squats
                2 * 0.30 * 6.0 * (36 + 90) / 60.0 * 0.8 // curls, default rest 90 s
        assertThat(StrengthLoad.planned(w, lookup, baseEffort = 6.0)).isWithin(1e-9).of(expected)
    }

    @Test
    fun sl06_done_as_planned_and_rated_hard_is_the_planned_au() {
        val w = workout(
            row("HOP", sets = 1, seconds = 60, restSec = 0, warmup = true),
            row("PRESS", sets = 3, reps = 8, loadKg = 30.0, restSec = 75),
            row("CURL", sets = 2, reps = 12, loadKg = 8.0, restSec = 45),
        )
        val logs = listOf(log("HOP", 0, seconds = 60, warmup = true)) +
            (0..2).map { log("PRESS", it, reps = 8, loadKg = 30.0, feedback = Feedback.HARD) } +
            (0..1).map { log("CURL", it, reps = 12, loadKg = 8.0, feedback = Feedback.HARD) }
        val planned = StrengthLoad.planned(w, lookup, 6.0)
        assertThat(StrengthLoad.logged(logs, w, lookup, 6.0)).isWithin(1e-9).of(planned)
        // Easier than meant counts less, harder more; skipped sets drop out.
        val easy = logs.map { if (it.isWarmup) it else it.copy(feedback = Feedback.EASY) }
        assertThat(StrengthLoad.logged(easy, w, lookup, 6.0)!!).isLessThan(planned)
        assertThat(StrengthLoad.logged(logs.dropLast(1), w, lookup, 6.0)!!).isLessThan(planned)
    }

    @Test
    fun sl07_an_unrated_set_is_compared_with_its_planned_row() {
        val w = workout(row("PRESS", sets = 1, reps = 8, loadKg = 30.0, restSec = 60))
        val asPlanned = StrengthLoad.logged(listOf(log("PRESS", 0, reps = 8, loadKg = 30.0)), w, lookup, 6.0)!!
        val heavier = StrengthLoad.logged(listOf(log("PRESS", 0, reps = 8, loadKg = 33.0)), w, lookup, 6.0)!!
        val fewer = StrengthLoad.logged(listOf(log("PRESS", 0, reps = 6, loadKg = 30.0)), w, lookup, 6.0)!!
        val muchHeavier = StrengthLoad.logged(listOf(log("PRESS", 0, reps = 8, loadKg = 60.0)), w, lookup, 6.0)!!
        val perEffortPoint = 0.30 * (24 + 60) / 60.0
        assertThat(asPlanned).isWithin(1e-9).of(6.0 * perEffortPoint)
        // 10 % more estimated 1RM = +1 effort.
        assertThat(heavier).isWithin(1e-9).of(7.0 * perEffortPoint)
        assertThat(fewer).isLessThan(asPlanned)
        // Capped at +2.
        assertThat(muchHeavier).isWithin(1e-9).of(8.0 * perEffortPoint)
    }

    @Test
    fun sl08_an_effort_typed_on_the_activity_replaces_the_working_sets() {
        val w = workout(
            row("HOP", sets = 1, seconds = 60, restSec = 0, warmup = true),
            row("PRESS", sets = 2, reps = 8, restSec = 60),
        )
        val logs = listOf(
            log("HOP", 0, seconds = 60, warmup = true),
            log("PRESS", 0, reps = 8, feedback = Feedback.TOO_EASY),
            log("PRESS", 1, reps = 8, feedback = Feedback.TOO_EASY),
        )
        val expected = 0.30 * 3.0 * 1.0 + 2 * 0.30 * 9.0 * (24 + 60) / 60.0
        assertThat(StrengthLoad.logged(logs, w, lookup, 6.0, sessionRpe = 9)).isWithin(1e-9).of(expected)
    }

    @Test
    fun sl09_slots_count_an_exercise_across_its_rows() {
        val warm = row("PUSH", sets = 1, reps = 8, restSec = 0, warmup = true)
        val main = row("PUSH", sets = 3, reps = 12, restSec = 60)
        val rows = listOf(warm, row("PRESS", sets = 2, reps = 8), main)
        assertThat(StrengthLoad.rowForSlot(rows, "PUSH", 0)).isEqualTo(warm)
        assertThat(StrengthLoad.rowForSlot(rows, "PUSH", 1)).isEqualTo(main)
        assertThat(StrengthLoad.rowForSlot(rows, "PUSH", 3)).isEqualTo(main)
        // Past the last slot: the exercise's last row. Not in the workout: none.
        assertThat(StrengthLoad.rowForSlot(rows, "PUSH", 9)).isEqualTo(main)
        assertThat(StrengthLoad.rowForSlot(rows, "SQUAT", 0)).isNull()
    }

    @Test
    fun sl10_a_set_the_workout_no_longer_has_rests_ninety_seconds() {
        val w = workout(row("PRESS", sets = 1, reps = 8, restSec = 60))
        val au = StrengthLoad.logged(listOf(log("SQUAT", 0, reps = 5, feedback = Feedback.HARD)), w, lookup, 6.0)!!
        assertThat(au).isWithin(1e-9).of(0.30 * 6.0 * (15 + 90) / 60.0 * 1.2)
        assertThat(StrengthLoad.logged(emptyList(), w, lookup, 6.0)).isNull()
    }

    @Test
    fun sl11_only_a_strength_session_with_rows_is_estimated_from_its_sets() {
        val w = workout(row("PRESS", sets = 3, reps = 8, restSec = 60))
        assertThat(StrengthLoad.plannedFor(SportType.STRENGTH, SessionType.STRENGTH_UPPER, Intensity.MODERATE, w, lookup))
            .isWithin(1e-9).of(StrengthLoad.planned(w, lookup, 6.0))
        assertThat(StrengthLoad.plannedFor(SportType.MOBILITY, SessionType.MOBILITY, Intensity.LOW, w, lookup)).isNull()
        assertThat(StrengthLoad.plannedFor(SportType.STRENGTH, SessionType.STRENGTH_UPPER, Intensity.MODERATE, null, lookup)).isNull()
        assertThat(StrengthLoad.plannedFor(SportType.STRENGTH, SessionType.STRENGTH_UPPER, Intensity.MODERATE, workout(), lookup)).isNull()
        val video = workout(row("PRESS", sets = 3, reps = 8), videoUrl = "https://example.com/v")
        assertThat(StrengthLoad.plannedFor(SportType.STRENGTH, SessionType.STRENGTH_UPPER, Intensity.MODERATE, video, lookup)).isNull()
    }

    @Test
    fun sl12_a_typical_upper_body_workout_lands_on_the_running_scale() {
        // Five warm-up sets, 19 compound and 7 isolation working sets with 45–75 s rests.
        val w = workout(
            row("HOP", sets = 1, seconds = 120, restSec = 0, warmup = true),
            row("PUSH", sets = 4, reps = 8, restSec = 60, warmup = true),
            row("PRESS", sets = 4, reps = 8, restSec = 75),
            row("PRESS", sets = 4, reps = 8, restSec = 75),
            row("PRESS", sets = 4, reps = 8, restSec = 75),
            row("PRESS", sets = 4, reps = 10, restSec = 75),
            row("PUSH", sets = 3, reps = 12, restSec = 60),
            row("CURL", sets = 3, reps = 12, restSec = 60),
            row("CURL", sets = 2, reps = 12, restSec = 45),
            row("CURL", sets = 2, reps = 12, restSec = 60),
        )
        val au = StrengthLoad.planned(w, lookup, 6.0)
        // About 0.30 × 6 × 45 min of sets: a moderate hour of training, far above the ~30 AU a
        // watch's heart rate gives for the same session.
        assertThat(au).isIn(com.google.common.collect.Range.closed(65.0, 90.0))
    }
}
