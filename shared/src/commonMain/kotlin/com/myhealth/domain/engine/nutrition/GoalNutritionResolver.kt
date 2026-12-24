package com.myhealth.domain.engine.nutrition

import com.myhealth.domain.engine.nutrition.NutritionDefaults as D
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.Profile
import com.myhealth.domain.util.NumberFormat

/** P33: what the resolver needs to know about a day besides the goals themselves. */
data class GoalNutritionInput(
    val day: Long,
    /** Goals that count on [day], from [GoalNutritionResolver.goalsOn]. */
    val goals: List<Goal>,
    /** Mean weight of the last seven days; `null` falls back to the engine's weight ladder. */
    val averageWeightKg: Double?,
    /** At least [D.MUSCLE_MIN_SESSIONS] strength sessions done or planned around [day]. */
    val trainsStrength: Boolean,
    /** The day has a long endurance session (planned or done). */
    val hasLongSession: Boolean,
)

/** P33: what the active goals change about one day's target. */
data class GoalNutrition(
    val deltaKcal: Double,
    val paceKgPerWeek: Double,
    val label: String,
    /** Target weight for the protein reference weight; `null` without a weight goal. */
    val targetWeightKg: Double?,
    val proteinMinGPerKg: Double?,
    val carbFloorGPerKg: Double?,
    /** One sentence per effect, for "Why this target?". */
    val details: List<String>,
    /** The short line on the nutrition card; `null` when no goal changes anything. */
    val note: String?,
)

/**
 * P33: goals → nutrition. One goal decides each part: the weight goal the calories, the muscle or
 * lifting goal the protein minimum, the race goal the carbohydrate floor and when a deficit
 * pauses. The numbers live in [NutritionDefaults].
 */
object GoalNutritionResolver {

    private val RACE_TYPES = setOf(GoalType.RACE_TIME, GoalType.BIKE_EVENT)

    /** The goals that count on [day]: from the day they were created until the day they ended. */
    fun goalsOn(goals: List<Goal>, day: Long, epochDayOf: (Long) -> Long): List<Goal> = goals.filter { goal ->
        if (epochDayOf(goal.createdAtMillis) > day) return@filter false
        when {
            goal.status == GoalStatus.ACTIVE -> true
            // A race marked as achieved on race day still was a race that day.
            goal.type in RACE_TYPES && goal.isRace && goal.status != GoalStatus.ABANDONED &&
                goal.targetDay != null -> day <= goal.targetDay
            else -> day < epochDayOf(goal.updatedAtMillis)
        }
    }

    /** The weight goal that sets the calories: primary first, then the newest. */
    fun weightGoal(goals: List<Goal>): Goal? = goals
        .filter { it.type == GoalType.BODY_WEIGHT && it.adjustsNutrition && (it.targetWeightKg ?: 0.0) > 0.0 }
        .minWithOrNull(compareBy({ it.priority }, { -it.createdAtMillis }))

    /**
     * The goal weight the Today and Body screens show: the weight goal that sets the calories, else
     * any active one, else the profile's until it has moved into a goal.
     */
    fun shownGoalWeightKg(goals: List<Goal>, profile: Profile?): Double? {
        val active = goals.filter { it.status == GoalStatus.ACTIVE && it.type == GoalType.BODY_WEIGHT }
        return (weightGoal(active) ?: active.minByOrNull { it.priority })?.targetWeightKg
            ?: profile?.takeIf { it.weightGoalMovedDay == null }?.goalWeightKg
    }

    /** The days of dated race goals that count on the day, for the day type. */
    fun raceDays(goals: List<Goal>): Map<Long, Goal> = goals
        .filter { it.type in RACE_TYPES && it.isRace && it.targetDay != null }
        .associateBy { it.targetDay!! }

    fun resolve(input: GoalNutritionInput, weightKg: Double, heightCm: Double): GoalNutrition {
        val day = input.day
        val open = input.goals.filter { it.targetDay == null || it.targetDay >= day }
        val weightGoal = weightGoal(input.goals)
        val muscle = open.any { it.type == GoalType.BUILD_MUSCLE }
        val lift = open.any { it.type == GoalType.STRENGTH_LIFT }
        val race = open.filter { it.type in RACE_TYPES }
        val nextRaceDay = race.filter { it.isRace }.mapNotNull { it.targetDay }.minOrNull()
        val raceSoon = nextRaceDay != null && nextRaceDay - day <= D.RACE_NO_DEFICIT_DAYS

        val details = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var delta = 0.0
        var pace = 0.0
        var label = "No goal weight"

        if (weightGoal != null) {
            val plan = WeightGoalPace.plan(
                currentKg = input.averageWeightKg ?: weightKg,
                targetKg = weightGoal.targetWeightKg!!,
                heightCm = heightCm,
                day = day,
                targetDay = weightGoal.targetDay,
                weeklyPaceKg = weightGoal.weeklyPaceKg,
            )
            delta = plan.kcalPerDay
            label = when (plan.status) {
                WeightGoalPace.Status.ACTIVE -> if (delta < 0.0) "Lose weight" else "Gain weight"
                else -> "Maintain"
            }
            when (plan.status) {
                WeightGoalPace.Status.DATE_PASSED -> {
                    details += "The date of your weight goal is over: calories hold your weight until you set a new date."
                    notes += "Weight goal date is over"
                }
                WeightGoalPace.Status.UNDERWEIGHT_TARGET -> {
                    details += "Your target weight is in the underweight range, so no calories are cut."
                    notes += "No deficit: target weight is underweight"
                }
                WeightGoalPace.Status.ACTIVE -> if (plan.limited) {
                    details += "The pace is limited to a safe one."
                }
                else -> Unit
            }
            if (delta < 0.0 && muscle && delta < -D.MUSCLE_MAX_DEFICIT_KCAL) {
                delta = -D.MUSCLE_MAX_DEFICIT_KCAL
                details += "Build muscle limits the deficit to ${fmt0(D.MUSCLE_MAX_DEFICIT_KCAL)} kcal; " +
                    "muscle grows slower while you lose weight."
            }
            if (delta < 0.0 && raceSoon) {
                delta = 0.0
                details += "No deficit in the last ${D.RACE_NO_DEFICIT_DAYS / 7} weeks before your race."
                notes += "Race soon: no deficit"
            }
            if (delta != 0.0) {
                notes += deltaNote(label, delta)
            }
            pace = kotlin.math.abs(delta) * D.DAYS_PER_WEEK / D.KCAL_PER_KG
        } else if (muscle) {
            label = "Build muscle"
            if (input.trainsStrength) {
                delta = D.MUSCLE_SURPLUS_KCAL
                pace = delta * D.DAYS_PER_WEEK / D.KCAL_PER_KG
                notes += deltaNote(label, delta)
            } else {
                details += "The extra ${fmt0(D.MUSCLE_SURPLUS_KCAL)} kcal start once ${D.MUSCLE_MIN_SESSIONS} " +
                    "strength sessions are done or planned within two weeks."
                notes += "Build muscle: plan ${D.MUSCLE_MIN_SESSIONS} strength sessions for the extra calories"
            }
        }

        // The weight goal, not today's delta: a race week must not lower the protein.
        val losing = weightGoal != null && (weightGoal.targetWeightKg ?: 0.0) <
            (input.averageWeightKg ?: weightKg) - D.GOAL_MAINTAIN_BAND_KG
        val proteinMin = when {
            muscle && losing -> D.PROTEIN_MIN_MUSCLE_DEFICIT
            muscle || lift -> D.PROTEIN_MIN_MUSCLE
            else -> null
        }
        if (proteinMin != null) {
            details += "${if (muscle) "Build muscle" else "Strength goal"}: protein at least ${fmt1(proteinMin)} g/kg every day."
            notes += "Protein at least ${fmt1(proteinMin)} g/kg"
        }
        val carbFloor = if (race.isNotEmpty()) D.CARB_FLOOR_RACE_GOAL else null

        return GoalNutrition(
            deltaKcal = delta,
            paceKgPerWeek = pace,
            label = label,
            targetWeightKg = weightGoal?.targetWeightKg,
            proteinMinGPerKg = proteinMin,
            carbFloorGPerKg = carbFloor,
            details = details,
            note = notes.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        )
    }

    /** "Lose weight: -440 kcal", as it appears in [GoalNutrition.note]. */
    fun deltaNote(label: String, deltaKcal: Double): String = "$label: ${signed(deltaKcal)} kcal"

    private fun fmt0(value: Double) = NumberFormat.fixed(value, 0)
    private fun fmt1(value: Double) = NumberFormat.fixed(value, 1)
    private fun signed(value: Double) = NumberFormat.signed(D.roundTo(value, D.TARGET_STEP_KCAL).toInt())
}
