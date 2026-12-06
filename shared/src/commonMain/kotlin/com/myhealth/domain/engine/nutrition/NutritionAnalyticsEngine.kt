package com.myhealth.domain.engine.nutrition

import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.NutritionTarget
import kotlin.math.abs
import kotlin.math.floor

/** Inputs to [NutritionAnalyticsEngine.analyze]. All maps are keyed by epoch day. */
data class NutritionAnalyticsInput(
    val fromDay: Long,
    val toDay: Long,
    val dailyIntake: Map<Long, MacroTotals>,
    val targets: Map<Long, NutritionTarget>,
    val weights: List<BodyMeasurement>,
    val waterMl: Map<Long, Int> = emptyMap(),
)

/**
 * Adaptive TDEE estimate derived by comparing average logged energy intake against smoothed
 * weight change over a 14–28 day window (Plan 03, Task 3.5).
 */
data class TdeeCalibration(
    val windowDays: Int,
    val loggedDays: Int,
    val weightSamples: Int,
    val avgIntakeKcal: Double,
    val weightChangeKgPerWeek: Double,
    val impliedDailyBalanceKcal: Double,
    val observedTdeeKcal: Int,
    val avgFormulaTdeeKcal: Int?,
    val deltaVsFormulaKcal: Int?,
)

/** Multi-day nutrition averages, adherence, and optional adaptive TDEE calibration. */
data class NutritionAnalyticsReport(
    val fromDay: Long,
    val toDay: Long,
    val totalDays: Int,
    val loggedDays: Int,
    val avgKcal: Double?,
    val avgProteinG: Double?,
    val avgCarbsG: Double?,
    val avgFatG: Double?,
    val avgFiberG: Double?,
    val avgWaterMl: Int?,
    val waterLoggedDays: Int,
    val daysWithTarget: Int,
    val avgTargetKcal: Int?,
    val avgTargetProteinG: Int?,
    val calorieAdherenceDays: Int,
    val calorieAdherencePct: Double?,
    val proteinAdherenceDays: Int,
    val proteinAdherencePct: Double?,
    val netBalanceVsTargetKcal: Double?,
    val calibration: TdeeCalibration?,
)

/**
 * Pure Kotlin nutrition analytics engine (Plan 03, Task 3.5):
 * - Excludes unlogged days (`kcal <= 0`) from averages so skipped tracking days never skew trends.
 * - Measures calorie adherence (±10% of daily target) and protein adherence (≥90% of target).
 * - Estimates real-world TDEE via linear weight-slope regression when sufficient data exists
 *   (≥10 logged days and ≥4 weight measurements spanning ≥10 days inside the calibration window).
 */
object NutritionAnalyticsEngine {

    /** Approximate energy density of body mass change in kcal/kg (Hall/Wishnofsky convention). */
    const val KCAL_PER_KG = 7_700.0

    /** Calorie adherence band: ±10% around the day's target. */
    const val CALORIE_TOLERANCE = 0.10

    /** Protein adherence threshold: ≥90% of the day's target. */
    const val PROTEIN_THRESHOLD = 0.90

    const val MIN_CALIBRATION_LOGGED_DAYS = 10
    const val MIN_CALIBRATION_WEIGHTS = 4
    const val MIN_CALIBRATION_SPAN_DAYS = 10L
    const val MAX_CALIBRATION_WINDOW_DAYS = 28L

    fun analyze(input: NutritionAnalyticsInput): NutritionAnalyticsReport {
        val totalDays = if (input.toDay >= input.fromDay) (input.toDay - input.fromDay + 1L).toInt() else 0
        val loggedEntries = input.dailyIntake
            .filterKeys { it in input.fromDay..input.toDay }
            .filterValues { it.kcal > 0.0 }
        val loggedDays = loggedEntries.size

        val avgKcal = if (loggedDays > 0) loggedEntries.values.sumOf { it.kcal } / loggedDays else null
        val avgProteinG = if (loggedDays > 0) loggedEntries.values.sumOf { it.proteinG } / loggedDays else null
        val avgCarbsG = if (loggedDays > 0) loggedEntries.values.sumOf { it.carbsG } / loggedDays else null
        val avgFatG = if (loggedDays > 0) loggedEntries.values.sumOf { it.fatG } / loggedDays else null
        val avgFiberG = if (loggedDays > 0) loggedEntries.values.sumOf { it.fiberG } / loggedDays else null

        val waterEntries = input.waterMl
            .filterKeys { it in input.fromDay..input.toDay }
            .filterValues { it > 0 }
        val waterLoggedDays = waterEntries.size
        val avgWaterMl = if (waterLoggedDays > 0) {
            roundHalfUp(waterEntries.values.sum().toDouble() / waterLoggedDays)
        } else {
            null
        }

        val paired = loggedEntries.mapNotNull { (day, intake) ->
            input.targets[day]?.let { target -> intake to target }
        }
        val daysWithTarget = paired.size
        val avgTargetKcal = if (daysWithTarget > 0) {
            roundHalfUp(paired.sumOf { it.second.kcal }.toDouble() / daysWithTarget)
        } else {
            null
        }
        val avgTargetProteinG = if (daysWithTarget > 0) {
            roundHalfUp(paired.sumOf { it.second.proteinG }.toDouble() / daysWithTarget)
        } else {
            null
        }

        var calHits = 0
        var protHits = 0
        var netBalance = 0.0
        paired.forEach { (intake, target) ->
            if (target.kcal > 0 && abs(intake.kcal - target.kcal) <= target.kcal * CALORIE_TOLERANCE) {
                calHits++
            }
            if (target.proteinG > 0 && intake.proteinG >= target.proteinG * PROTEIN_THRESHOLD) {
                protHits++
            }
            netBalance += (intake.kcal - target.kcal)
        }

        val calPct = if (daysWithTarget > 0) (calHits * 100.0) / daysWithTarget else null
        val protPct = if (daysWithTarget > 0) (protHits * 100.0) / daysWithTarget else null

        return NutritionAnalyticsReport(
            fromDay = input.fromDay,
            toDay = input.toDay,
            totalDays = totalDays,
            loggedDays = loggedDays,
            avgKcal = avgKcal,
            avgProteinG = avgProteinG,
            avgCarbsG = avgCarbsG,
            avgFatG = avgFatG,
            avgFiberG = avgFiberG,
            avgWaterMl = avgWaterMl,
            waterLoggedDays = waterLoggedDays,
            daysWithTarget = daysWithTarget,
            avgTargetKcal = avgTargetKcal,
            avgTargetProteinG = avgTargetProteinG,
            calorieAdherenceDays = calHits,
            calorieAdherencePct = calPct,
            proteinAdherenceDays = protHits,
            proteinAdherencePct = protPct,
            netBalanceVsTargetKcal = if (daysWithTarget > 0) netBalance else null,
            calibration = calibrateTdee(input),
        )
    }

    /**
     * Uses the trailing window (up to 28 days inside `fromDay..toDay`) so long 90-day views still
     * reflect recent metabolic/training reality rather than stale months.
     */
    private fun calibrateTdee(input: NutritionAnalyticsInput): TdeeCalibration? {
        if (input.toDay < input.fromDay) return null
        val calFrom = maxOf(input.fromDay, input.toDay - (MAX_CALIBRATION_WINDOW_DAYS - 1L))
        val calTo = input.toDay
        val windowDays = (calTo - calFrom + 1L).toInt()
        if (windowDays < MIN_CALIBRATION_SPAN_DAYS.toInt()) return null

        val logged = input.dailyIntake
            .filterKeys { it in calFrom..calTo }
            .filterValues { it.kcal > 0.0 }
        if (logged.size < MIN_CALIBRATION_LOGGED_DAYS) return null

        // Deduplicate multiple weigh-ins on the same day by averaging them, then sort chronologically.
        val weightsByDay = input.weights
            .filter { it.day in calFrom..calTo && it.weightKg != null }
            .groupBy { it.day }
            .mapValues { (_, list) -> list.mapNotNull { it.weightKg }.average() }
            .toList()
            .sortedBy { it.first }
        if (weightsByDay.size < MIN_CALIBRATION_WEIGHTS) return null

        val spanDays = weightsByDay.last().first - weightsByDay.first().first
        if (spanDays < MIN_CALIBRATION_SPAN_DAYS) return null

        val slopeKgPerDay = olsSlope(weightsByDay) ?: return null
        val weightChangePerWeek = slopeKgPerDay * 7.0
        val impliedDailyBalance = weightChangePerWeek * KCAL_PER_KG / 7.0
        val avgIntake = logged.values.sumOf { it.kcal } / logged.size
        val observedTdee = roundHalfUp(avgIntake - impliedDailyBalance)
        if (observedTdee <= 0) return null

        val formulaTdees = logged.keys.mapNotNull { day -> input.targets[day]?.tdeeKcal?.takeIf { it > 0 } }
        val avgFormula = if (formulaTdees.isNotEmpty()) {
            roundHalfUp(formulaTdees.average())
        } else {
            null
        }
        val delta = avgFormula?.let { observedTdee - it }

        return TdeeCalibration(
            windowDays = windowDays,
            loggedDays = logged.size,
            weightSamples = weightsByDay.size,
            avgIntakeKcal = avgIntake,
            weightChangeKgPerWeek = weightChangePerWeek,
            impliedDailyBalanceKcal = impliedDailyBalance,
            observedTdeeKcal = observedTdee,
            avgFormulaTdeeKcal = avgFormula,
            deltaVsFormulaKcal = delta,
        )
    }

    /** Ordinary least-squares slope Δy/Δx with x shifted to the first day for numerical stability. */
    private fun olsSlope(points: List<Pair<Long, Double>>): Double? {
        if (points.size < 2) return null
        val x0 = points.first().first
        val n = points.size.toDouble()
        var sumX = 0.0
        var sumY = 0.0
        var sumXX = 0.0
        var sumXY = 0.0
        for ((day, y) in points) {
            val x = (day - x0).toDouble()
            sumX += x
            sumY += y
            sumXX += x * x
            sumXY += x * y
        }
        val denom = n * sumXX - sumX * sumX
        if (denom <= 1e-9) return null
        return (n * sumXY - sumX * sumY) / denom
    }

    private fun roundHalfUp(value: Double): Int = floor(value + 0.5).toInt()
}
