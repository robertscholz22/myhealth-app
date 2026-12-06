package com.myhealth.domain.engine.suggest

import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.OverrideKind
import com.myhealth.domain.model.RationaleEntry
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.model.WellnessStatus

/**
 * Pure disruption rules for [SuggestionEngine] (Plan 05, Task 5.2).
 *
 * Completely inert when [TrainingOverride] list is empty — preserving every pre-Plan-05 fixture
 * and `sug28` baseline byte-identically.
 */
object DisruptionRules {

    /** Number of days after a `SICK` window during which `HIGH`/`MAX` intensity is suppressed. */
    const val SICK_RAMP_BACK_DAYS: Long = 3L

    const val RULE_SICK_RAMP_BACK: String = "DISRUPTION_SICK_RAMP_BACK"
    const val RULE_INJURY_PROTECTED: String = "DISRUPTION_INJURY_PROTECTED"
    const val RULE_TRAVEL_EQUIPMENT: String = "DISRUPTION_TRAVEL_EQUIPMENT"

    private val CORE_MUSCLES: Set<MuscleGroup> = setOf(
        MuscleGroup.ABS,
        MuscleGroup.OBLIQUES,
        MuscleGroup.LOWER_BACK,
    )

    fun isSickDay(day: Long, overrides: List<TrainingOverride>): Boolean =
        overrides.any { it.kind == OverrideKind.SICK && it.covers(day) }

    fun isSickRampBackDay(day: Long, overrides: List<TrainingOverride>): Boolean =
        !isSickDay(day, overrides) && overrides.any {
            it.kind == OverrideKind.SICK && day > it.endDay && day <= it.endDay + SICK_RAMP_BACK_DAYS
        }

    fun hasManualDeload(fromDay: Long, toDayInclusive: Long, overrides: List<TrainingOverride>): Boolean =
        overrides.any { it.kind == OverrideKind.MANUAL_DELOAD && it.overlaps(fromDay, toDayInclusive) }

    fun blockedSportsOn(day: Long, overrides: List<TrainingOverride>): Set<SportGroup> =
        overrides
            .filter { it.kind == OverrideKind.INJURED && it.covers(day) }
            .flatMap { it.blockedSports }
            .toSet()

    fun blockedMusclesOn(day: Long, overrides: List<TrainingOverride>): Set<MuscleGroup> =
        overrides
            .filter { it.kind == OverrideKind.INJURED && it.covers(day) }
            .flatMap { it.blockedMuscles }
            .toSet()

    fun travelEquipmentOn(day: Long, overrides: List<TrainingOverride>): Set<Equipment>? =
        overrides
            .firstOrNull { it.kind == OverrideKind.TRAVEL && it.covers(day) }
            ?.equipmentOverride

    /** Hard constraint check for disruption overrides on [day]. */
    fun violations(
        candidate: Candidate,
        day: Long,
        overrides: List<TrainingOverride>,
    ): List<ConstraintId> {
        if (overrides.isEmpty()) return emptyList()
        val broken = mutableListOf<ConstraintId>()
        if (isSickDay(day, overrides)) {
            broken += ConstraintId.DISRUPTION_SICK
            return broken
        }
        if (isSickRampBackDay(day, overrides) && candidate.intensity.ordinal >= Intensity.HIGH.ordinal) {
            broken += ConstraintId.DISRUPTION_RAMP_BACK
        }
        val blockedSports = blockedSportsOn(day, overrides)
        if (candidate.sportGroup in blockedSports) {
            broken += ConstraintId.DISRUPTION_INJURY_SPORT
        }
        val blockedMuscles = blockedMusclesOn(day, overrides)
        if (blockedMuscles.isNotEmpty() && conflictsWithMuscles(candidate.sessionType, blockedMuscles)) {
            broken += ConstraintId.DISRUPTION_INJURY_MUSCLE
        }
        return broken
    }

    /** True when [sessionType] loads one of the injured [blockedMuscles]. */
    fun conflictsWithMuscles(sessionType: SessionType, blockedMuscles: Set<MuscleGroup>): Boolean {
        val lowerBlocked = blockedMuscles.any { it.isLowerBody }
        val coreBlocked = blockedMuscles.any { it in CORE_MUSCLES }
        val upperBlocked = blockedMuscles.any { !it.isLowerBody && it !in CORE_MUSCLES }
        return when (sessionType) {
            SessionType.STRENGTH_LOWER -> lowerBlocked
            SessionType.STRENGTH_UPPER -> upperBlocked
            SessionType.STRENGTH_FULL -> lowerBlocked || upperBlocked || coreBlocked
            else -> false
        }
    }

    /**
     * When an injury blocks the phase's preferred strength split (e.g., `STRENGTH_FULL` or
     * `STRENGTH_LOWER` with a hamstring injury), steer preference toward the uninjured split
     * (`STRENGTH_UPPER`) so the athlete still gets productive strength work. Inert when empty.
     */
    fun injuryPreferred(
        preferred: Set<SessionType>,
        overrides: List<TrainingOverride>,
    ): Set<SessionType> {
        if (overrides.isEmpty()) return preferred
        val blockedMuscles = overrides
            .filter { it.kind == OverrideKind.INJURED }
            .flatMap { it.blockedMuscles }
            .toSet()
        if (blockedMuscles.isEmpty()) return preferred
        val blockedStrength = StrengthRules.POOL_GATED_TYPES.filter { conflictsWithMuscles(it, blockedMuscles) }.toSet()
        if (blockedStrength.none { it in preferred }) return preferred
        val safeStrength = StrengthRules.POOL_GATED_TYPES - blockedStrength
        return preferred - blockedStrength + safeStrength
    }

    /** True when every exercise in [workout] avoids [blockedMuscles]. */
    fun workoutSafeForInjury(workout: StrengthWorkout, blockedMuscles: Set<MuscleGroup>): Boolean {
        if (blockedMuscles.isEmpty()) return true
        return workout.exercises.none { row ->
            val ex = ExerciseRegistry.byId(row.exerciseId) ?: return@none false
            ex.primary.any { it in blockedMuscles }
        }
    }

    /** True when every exercise in [workout] can be performed with [available] equipment. */
    fun workoutFitsEquipment(workout: StrengthWorkout, available: Set<Equipment>): Boolean {
        if (workout.exercises.isEmpty()) return true
        return workout.exercises.all { row ->
            val ex = ExerciseRegistry.byId(row.exerciseId) ?: return@all true
            ex.equipment == Equipment.BODYWEIGHT || ex.equipment in available
        }
    }

    /**
     * Converts a `SICK`/`INJURED`/`TRAVELLING` daily check-in into an effective [TrainingOverride]
     * so daily wellness check-ins automatically protect training suggestions even when no multi-day
     * override was separately entered.
     */
    fun fromWellness(wellness: DailyWellness): TrainingOverride? = when (wellness.status) {
        WellnessStatus.HEALTHY -> null
        WellnessStatus.SICK -> TrainingOverride(
            startDay = wellness.day,
            endDay = wellness.day,
            kind = OverrideKind.SICK,
            note = wellness.note,
        )
        WellnessStatus.INJURED -> {
            val lowerHit = wellness.affectedMuscles.any { it.isLowerBody }
            val blockedSports = if (lowerHit) listOf(SportGroup.RUN, SportGroup.SOCCER) else emptyList()
            TrainingOverride(
                startDay = wellness.day,
                endDay = wellness.day,
                kind = OverrideKind.INJURED,
                blockedSports = blockedSports,
                blockedMuscles = wellness.affectedMuscles,
                note = wellness.note,
            )
        }
        WellnessStatus.TRAVELLING -> TrainingOverride(
            startDay = wellness.day,
            endDay = wellness.day,
            kind = OverrideKind.TRAVEL,
            equipmentOverride = setOf(Equipment.BODYWEIGHT, Equipment.BAND),
            note = wellness.note,
        )
    }

    /** Rationale entries explaining active disruption adjustments on [day]. */
    fun rationaleEntries(
        candidate: Candidate,
        day: Long,
        overrides: List<TrainingOverride>,
    ): List<RationaleEntry> {
        if (overrides.isEmpty()) return emptyList()
        val entries = mutableListOf<RationaleEntry>()
        if (isSickRampBackDay(day, overrides)) {
            entries += RationaleEntry(
                ruleId = RULE_SICK_RAMP_BACK,
                text = "Return from illness: keeping intensity easy/moderate during ramp-back.",
            )
        }
        val blockedMuscles = blockedMusclesOn(day, overrides)
        val blockedSports = blockedSportsOn(day, overrides)
        if ((blockedMuscles.isNotEmpty() || blockedSports.isNotEmpty()) && candidate.sessionType != SessionType.MOBILITY) {
            entries += RationaleEntry(
                ruleId = RULE_INJURY_PROTECTED,
                text = "Injury override active: scheduled around your affected area.",
            )
        }
        if (travelEquipmentOn(day, overrides) != null && candidate.sportGroup == SportGroup.STRENGTH) {
            entries += RationaleEntry(
                ruleId = RULE_TRAVEL_EQUIPMENT,
                text = "Travel mode: adapted to your travel equipment.",
            )
        }
        return entries
    }
}
