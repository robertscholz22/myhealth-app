package com.myhealth.ui.strength

import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.ExerciseProgress

/** One logged set as the "Next time: …" snackbar counts and names it (P30: the session screen's
 * logs; before that the set-log sheet's rows). */
data class SetLogRow(
    val exerciseId: String,
    val exerciseName: String,
    val setIndex: Int,
    val reps: Int?,
    val seconds: Int?,
    val loadKg: Double?,
    val skipped: Boolean = false,
)

/**
 * "Bench press 3 × 9 @ 50 kg; Squat 3 × 6 @ 42.5 kg" (`slui03`) — the detail half of the "Next
 * time: …" snackbar PLAN §P16 "Where it shows" describes, one line per exercise [newStates] that
 * changed, joined by "; " when there is more than one. [rows] supplies the exercise's display name
 * and how many sets were actually logged — `saveSetLogs` only returns the new [ExerciseProgress],
 * which knows neither. An exercise with no new state (no feedback was given for it, or the
 * repository dropped a catalog id it no longer recognises) contributes nothing; an empty result
 * means the caller falls back to a plain "marked done" message instead.
 */
fun nextTimeDetails(rows: List<SetLogRow>, newStates: Map<String, ExerciseProgress>): String {
    val setsByExercise = rows.groupingBy { it.exerciseId }.eachCount()
    val nameByExercise = rows.associate { it.exerciseId to it.exerciseName }
    return newStates.mapNotNull { (exerciseId, progress) ->
        val sets = setsByExercise[exerciseId] ?: return@mapNotNull null
        val name = nameByExercise[exerciseId] ?: exerciseId
        "$name ${prescriptionLabel(sets, progress.asPrescription(exerciseId))}"
    }.joinToString("; ")
}

/** An [ExerciseProgress] as [prescriptionLabel]'s input — the same construction `ProgressionEngine.prescription`
 * would produce for a state that already exists (no body weight needed: the state carries its own load). */
private fun ExerciseProgress.asPrescription(exerciseId: String): ExercisePrescription = ExercisePrescription(
    exerciseId = exerciseId,
    loadKg = loadKg,
    reps = reps,
    seconds = seconds,
    isEstimated = isEstimated,
    perHand = ProgressionDefaults.isPerHand(exerciseId) && loadKg != null,
    lastFeedback = lastFeedback,
)
