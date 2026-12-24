package com.myhealth.domain.engine.nutrition

import com.myhealth.domain.engine.nutrition.NutritionDefaults as D
import kotlin.math.abs
import kotlin.math.ceil

/**
 * P33: turns a weight goal (target + date, or target + weekly pace) into a safe weekly pace. The
 * goal form's preview and the nutrition engine share it, so the form never promises something
 * else than the targets deliver.
 */
object WeightGoalPace {

    enum class Status {
        /** A pace applies; [Plan.signedPaceKg] is its size and direction. */
        ACTIVE,
        /** Within [D.GOAL_MAINTAIN_BAND_KG] of the target: hold the weight. */
        AT_GOAL,
        /** The target date is over and the target isn't reached: hold until a new date is set. */
        DATE_PASSED,
        /** Losing towards a target below BMI [D.MIN_TARGET_BMI]: no deficit. */
        UNDERWEIGHT_TARGET,
        /** Neither a date nor a pace: nothing to work with. */
        NO_PACE,
    }

    data class Plan(
        val status: Status,
        /** kg per week, negative when losing; `0.0` unless [status] is [Status.ACTIVE]. */
        val signedPaceKg: Double,
        /** The date or pace asked for more than is sensible, so the pace was limited. */
        val limited: Boolean,
        /** When the target is reached at this pace (epoch day), or `null`. */
        val reachedDay: Long?,
    ) {
        val kcalPerDay: Double get() = signedPaceKg * D.KCAL_PER_KG / D.DAYS_PER_WEEK
    }

    /** The most a person of [weightKg] should lose per week. */
    fun maxLossKg(weightKg: Double): Double =
        minOf(D.MAX_LOSS_SHARE_PER_WEEK * weightKg, D.MAX_LOSS_PACE_KG_PER_WEEK)

    fun plan(
        currentKg: Double,
        targetKg: Double,
        heightCm: Double?,
        day: Long,
        targetDay: Long?,
        weeklyPaceKg: Double?,
    ): Plan {
        val gap = targetKg - currentKg
        val losing = gap < 0.0
        if (abs(gap) <= D.GOAL_MAINTAIN_BAND_KG) return hold(Status.AT_GOAL)
        if (losing && heightCm != null && heightCm > 0.0) {
            val meters = heightCm / 100.0
            if (targetKg / (meters * meters) < D.MIN_TARGET_BMI) return hold(Status.UNDERWEIGHT_TARGET)
        }
        val wanted = when {
            weeklyPaceKg != null -> abs(weeklyPaceKg)
            targetDay == null -> return hold(Status.NO_PACE)
            targetDay <= day -> return hold(Status.DATE_PASSED)
            else -> abs(gap) / ((targetDay - day) / D.DAYS_PER_WEEK)
        }
        if (wanted <= 0.0) return hold(Status.NO_PACE)
        val cap = if (losing) maxLossKg(currentKg) else D.MAX_GAIN_PACE_KG_PER_WEEK
        val pace = minOf(wanted, cap)
        return Plan(
            status = Status.ACTIVE,
            signedPaceKg = if (losing) -pace else pace,
            limited = wanted > cap + PACE_EPSILON,
            reachedDay = day + ceil(abs(gap) / pace * D.DAYS_PER_WEEK - PACE_EPSILON).toLong(),
        )
    }

    private fun hold(status: Status) = Plan(status, 0.0, limited = false, reachedDay = null)

    private const val PACE_EPSILON = 1e-6
}
