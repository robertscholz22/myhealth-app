package com.myhealth.domain.engine.strength

import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.StrengthWorkout

/**
 * P29.7 "the workout follows you" (owner's decision, 2026-11-30): after a logged session the
 * workout's rows take the new levels, so the card and the next set log show what to do next time.
 *
 * - reps or seconds become the level's; the load becomes the level's, rounded to the loads
 *   [ladderFor] can make at the workout's place (a bodyweight row keeps no load); the number of
 *   sets stays;
 * - an exercise that is in the workout twice keeps both rows (they mean different things, e.g. a
 *   heavy and a light squat), and a row without a new level is untouched;
 * - P30: a warm-up row never follows and does not count as a second row, so push-ups as a warm-up
 *   and again as working sets still let the working row follow;
 * - `null` when nothing changes, so the caller writes nothing.
 *
 * Which workouts may follow (not a video workout, not a family member's) is the caller's rule.
 */
object WorkoutFollow {

    fun follow(
        workout: StrengthWorkout,
        levels: Map<String, ExerciseProgress>,
        ladderFor: (String) -> LoadLadder?,
        nowMillis: Long,
    ): StrengthWorkout? {
        val twice = workout.exercises.filterNot { it.isWarmup }
            .groupingBy { it.exerciseId }.eachCount().filterValues { it > 1 }.keys
        var changed = false
        val rows = workout.exercises.map { row ->
            val level = levels[row.exerciseId]
            if (level == null || row.isWarmup || row.exerciseId in twice) return@map row
            val reps = if (row.reps != null) level.reps ?: row.reps else null
            val seconds = if (row.seconds != null) level.seconds ?: row.seconds else null
            // A row the owner marked bodyweight stays without a load.
            val load = if (row.isBodyweight) row.loadKg
            else level.loadKg?.let { kg -> ladderFor(row.exerciseId)?.nearest(kg) ?: kg } ?: row.loadKg
            val updated = row.copy(reps = reps, seconds = seconds, loadKg = load)
            if (updated != row) changed = true
            updated
        }
        return if (changed) workout.copy(exercises = rows, updatedAtMillis = nowMillis) else null
    }
}
