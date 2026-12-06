package com.myhealth.domain.engine.nutrition

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.MealTemplateItem
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.QuantityUnit
import org.junit.Test

/** Unit tests for Plan 03 pure domain engines: [NutritionAnalyticsEngine] and [ShoppingListEngine]. */
class NutritionAnalyticsEngineTest {

    private fun target(day: Long, kcal: Int = 2500, proteinG: Int = 150, tdee: Int = 2830) = NutritionTarget(
        day = day,
        kcal = kcal,
        proteinG = proteinG,
        carbsG = 300,
        fatG = 75,
        fiberG = 35,
        sugarCapG = 60,
        satFatCapG = 25,
        saltG = 6.0,
        waterMl = 2800,
        bmrKcal = 1800,
        tdeeKcal = tdee,
        dayType = DayType.TRAINING,
        explanation = "",
        warnings = emptyList(),
        inputsHash = "h",
        computedAtMillis = 0L,
    )

    private fun totals(kcal: Double, protein: Double = 140.0, carbs: Double = 280.0, fat: Double = 70.0, fiber: Double = 30.0) =
        MacroTotals(
            kcal = kcal,
            proteinG = protein,
            carbsG = carbs,
            fatG = fat,
            fiberG = fiber,
            sugarG = 20.0,
            satFatG = 12.0,
            saltG = 4.0,
        )

    private fun weight(day: Long, kg: Double) = BodyMeasurement(
        id = day,
        day = day,
        measuredAtMillis = day * 86_400_000L,
        weightKg = kg,
        bodyFatPercent = null,
        muscleMassKg = null,
        boneMassKg = null,
        bodyWaterPercent = null,
        source = ActivitySource.MANUAL,
        externalId = null,
        note = null,
    )

    @Test
    fun skippedDaysAreExcludedFromAveragesAndAdherence() {
        val from = 20_000L
        val to = 20_006L // 7 days
        // Only 3 logged days; 4 days skipped (including one explicit ZERO entry)
        val intake = mapOf(
            20_000L to totals(kcal = 2500.0, protein = 150.0), // exact hit (cal ok, prot ok)
            20_001L to totals(kcal = 2750.0, protein = 135.0), // +10% cal (ok), 90% prot (ok)
            20_002L to totals(kcal = 2800.0, protein = 120.0), // +12% cal (miss), 80% prot (miss)
            20_003L to MacroTotals.ZERO, // unlogged -> excluded
        )
        val targets = (from..to).associateWith { target(it, kcal = 2500, proteinG = 150) }
        val water = mapOf(20_000L to 2000, 20_002L to 3000)

        val report = NutritionAnalyticsEngine.analyze(
            NutritionAnalyticsInput(
                fromDay = from,
                toDay = to,
                dailyIntake = intake,
                targets = targets,
                weights = emptyList(),
                waterMl = water,
            ),
        )

        assertThat(report.totalDays).isEqualTo(7)
        assertThat(report.loggedDays).isEqualTo(3)
        assertThat(report.avgKcal).isWithin(0.01).of((2500.0 + 2750.0 + 2800.0) / 3.0)
        assertThat(report.avgWaterMl).isEqualTo(2500)
        assertThat(report.calorieAdherenceDays).isEqualTo(2)
        assertThat(report.calorieAdherencePct).isWithin(0.1).of(200.0 / 3.0)
        assertThat(report.proteinAdherenceDays).isEqualTo(2)
        assertThat(report.proteinAdherencePct).isWithin(0.1).of(200.0 / 3.0)
        assertThat(report.netBalanceVsTargetKcal).isWithin(0.01).of(550.0)
        assertThat(report.calibration).isNull()
    }

    @Test
    fun synthetic21DayWeightLossCalibratesRealTdeeWithinTolerance() {
        val from = 20_000L
        val to = 20_020L // 21 days
        // Average intake = 2680 kcal/day, weight drops cleanly at -0.3 kg/week (-0.3 / 7 kg/day).
        // Implied daily deficit = -0.3 * 7700 / 7 = -330 kcal/day -> observed TDEE = 2680 - (-330) = 3010 kcal.
        val intake = (from..to).associateWith { totals(kcal = 2680.0, protein = 160.0) }
        val targets = (from..to).associateWith { target(it, kcal = 2600, proteinG = 150, tdee = 2830) }
        val weights = (0..20 step 2).map { offset ->
            weight(from + offset, 80.0 - (0.3 / 7.0) * offset)
        }

        val report = NutritionAnalyticsEngine.analyze(
            NutritionAnalyticsInput(
                fromDay = from,
                toDay = to,
                dailyIntake = intake,
                targets = targets,
                weights = weights,
            ),
        )

        val cal = report.calibration
        assertThat(cal).isNotNull()
        assertThat(cal!!.loggedDays).isEqualTo(21)
        assertThat(cal.weightSamples).isEqualTo(11)
        assertThat(cal.weightChangeKgPerWeek).isWithin(0.01).of(-0.30)
        assertThat(cal.observedTdeeKcal).isIn(2995..3025)
        assertThat(cal.avgFormulaTdeeKcal).isEqualTo(2830)
        assertThat(cal.deltaVsFormulaKcal).isIn(165..195)
    }

    @Test
    fun calibrationGuardsAgainstInsufficientDaysOrWeights() {
        val from = 20_000L
        val to = 20_020L
        // Only 9 logged days -> insufficient
        val intake = (from until from + 9).associateWith { totals(2500.0) }
        val weights = listOf(weight(from, 80.0), weight(from + 5, 79.8), weight(from + 12, 79.5), weight(from + 18, 79.2))
        val report1 = NutritionAnalyticsEngine.analyze(
            NutritionAnalyticsInput(from, to, intake, emptyMap(), weights),
        )
        assertThat(report1.calibration).isNull()

        // 15 logged days, 4 weights but only spanning 6 days -> insufficient span
        val intake2 = (from until from + 15).associateWith { totals(2500.0) }
        val shortWeights = listOf(weight(from, 80.0), weight(from + 2, 79.9), weight(from + 4, 79.8), weight(from + 6, 79.7))
        val report2 = NutritionAnalyticsEngine.analyze(
            NutritionAnalyticsInput(from, to, intake2, emptyMap(), shortWeights),
        )
        assertThat(report2.calibration).isNull()
    }

    @Test
    fun shoppingListAggregatesTemplatesAndMergesCompatibleUnits() {
        val oats = Ingredient(
            id = 1L,
            name = "Rolled oats",
            brand = null,
            barcode = null,
            basis = MeasureBasis.PER_100G,
            pieceGrams = null,
            servingGrams = 40.0,
            servingLabel = "1 scoop",
            kcal = 370.0,
            proteinG = 13.0,
            carbsG = 60.0,
            sugarG = 1.0,
            fatG = 7.0,
            satFatG = 1.2,
            fiberG = 10.0,
            saltG = 0.02,
            sodiumG = 0.008,
            isFavorite = false,
            source = "MANUAL",
            offProductJson = null,
            lastUsedAtMillis = null,
            useCount = 0,
            archived = false,
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
        )
        val banana = oats.copy(id = 2L, name = "Banana", basis = MeasureBasis.PER_PIECE, pieceGrams = 120.0, servingGrams = null)

        val t1 = MealTemplate(
            id = 10L,
            name = "Porridge",
            defaultSlot = MealSlot.BREAKFAST,
            note = null,
            isFavorite = false,
            useCount = 0,
            lastUsedAtMillis = null,
            archived = false,
            items = listOf(
                MealTemplateItem(1L, 10L, 1L, 80.0, QuantityUnit.G, 0),
                MealTemplateItem(2L, 10L, 2L, 1.0, QuantityUnit.PIECE, 1),
            ),
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
            servings = 1.0,
        )
        // Makes 2 servings; uses 2 servings of oats (80 g total -> 40 g per serving)
        val t2 = t1.copy(
            id = 11L,
            name = "Overnight oats",
            servings = 2.0,
            items = listOf(
                MealTemplateItem(3L, 11L, 1L, 2.0, QuantityUnit.SERVING, 0),
            ),
        )

        val list = ShoppingListEngine.aggregateTemplates(
            selections = listOf(t1 to 2.0, t2 to 1.0),
            ingredients = mapOf(1L to oats, 2L to banana),
        )

        assertThat(list).hasSize(2)
        // Sorted alphabetically: Banana, Rolled oats
        assertThat(list[0].name).isEqualTo("Banana")
        assertThat(list[0].quantity).isWithin(0.001).of(2.0)
        assertThat(list[0].unit).isEqualTo(QuantityUnit.PIECE)
        // Rolled oats: 2 * 80 g = 160 g + (1 / 2) * (2 servings * 40 g) = 40 g -> 200 g total!
        assertThat(list[1].name).isEqualTo("Rolled oats")
        assertThat(list[1].quantity).isWithin(0.001).of(200.0)
        assertThat(list[1].unit).isEqualTo(QuantityUnit.G)
    }
}
