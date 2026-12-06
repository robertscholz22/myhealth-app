package com.myhealth.domain.model

import kotlinx.serialization.Serializable

/**
 * Athlete's daily subjective status (Plan 05, Task 5.1).
 * `HEALTHY` is the normal default; `SICK` caps recovery and triggers rest recommendations.
 */
@Serializable
enum class WellnessStatus {
    HEALTHY,
    SICK,
    INJURED,
    TRAVELLING,
}

/**
 * One day's subjective wellness check-in (Plan 05, Task 5.1; `daily_wellness`, DB v18).
 *
 * All 1–5 scales use 1 = low/poor and 5 = high/good for [mood] / [fatigue] (1 = exhausted, 5 = energetic)
 * and 1 = none, 5 = severe for [soreness] / [stress]. Specifically:
 * - [soreness]: 1 (none) .. 5 (very sore)
 * - [fatigue]: 1 (exhausted) .. 5 (fresh / energetic)
 * - [stress]: 1 (calm) .. 5 (very stressed)
 * - [mood]: 1 (low) .. 5 (great)
 */
data class DailyWellness(
    val day: Long,
    val soreness: Int? = null,
    val fatigue: Int? = null,
    val stress: Int? = null,
    val mood: Int? = null,
    val status: WellnessStatus = WellnessStatus.HEALTHY,
    val affectedMuscles: List<MuscleGroup> = emptyList(),
    val note: String? = null,
    val updatedAtMillis: Long = 0L,
)

/**
 * Real-life disruption window overriding training suggestions (Plan 05, Task 5.2; `training_override`, DB v18).
 */
@Serializable
enum class OverrideKind {
    SICK,
    INJURED,
    TRAVEL,
    MANUAL_DELOAD,
}

/**
 * A time-bounded training override `[startDay..endDay]` inclusive.
 *
 * - [OverrideKind.SICK]: suppresses training during `[startDay..endDay]` and caps intensity for 3 days after.
 * - [OverrideKind.INJURED]: blocks [blockedSports] and strength exercises targeting [blockedMuscles].
 * - [OverrideKind.TRAVEL]: swaps available equipment to [equipmentOverride] for suggestions.
 * - [OverrideKind.MANUAL_DELOAD]: forces `TrainingPhase.RECOVERY_WEEK` (`USER_REQUESTED`) for the week.
 */
data class TrainingOverride(
    val id: Long = 0L,
    val startDay: Long,
    val endDay: Long,
    val kind: OverrideKind,
    val blockedSports: List<SportGroup> = emptyList(),
    val blockedMuscles: List<MuscleGroup> = emptyList(),
    val equipmentOverride: Set<Equipment>? = null,
    val note: String? = null,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    fun covers(day: Long): Boolean = day in startDay..endDay

    fun overlaps(fromDay: Long, toDay: Long): Boolean = startDay <= toDay && endDay >= fromDay
}
