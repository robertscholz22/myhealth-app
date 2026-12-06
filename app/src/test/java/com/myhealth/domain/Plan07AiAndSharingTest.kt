package com.myhealth.domain

import com.myhealth.domain.ai.AiBodyDto
import com.myhealth.domain.ai.AiDataGroup
import com.myhealth.domain.ai.AiDecision
import com.myhealth.domain.ai.AiHrZoneDto
import com.myhealth.domain.ai.AiLocalState
import com.myhealth.domain.ai.AiMealTemplateItemSpec
import com.myhealth.domain.ai.AiMuscleLoadEntry
import com.myhealth.domain.ai.AiNutritionInput
import com.myhealth.domain.ai.AiOp
import com.myhealth.domain.ai.AiOpPlanner
import com.myhealth.domain.ai.AiPrDto
import com.myhealth.domain.ai.AiSessionFields
import com.myhealth.domain.ai.AiSnapshotBuilder
import com.myhealth.domain.ai.AiSnapshotInput
import com.myhealth.domain.ai.AiStep
import com.myhealth.domain.ai.AiWellnessDto
import com.myhealth.domain.ai.AiWorkoutRow
import com.myhealth.domain.engine.strength.ExerciseLibrary
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealLogSummary
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.MealTemplateItem
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.model.WaterLog
import com.myhealth.domain.model.WorkoutStep
import com.myhealth.domain.model.WorkoutStepKind
import com.myhealth.domain.model.WorkoutStructure
import com.myhealth.domain.model.WorkoutStructureCodec
import com.myhealth.domain.model.WorkoutTargetKind
import com.myhealth.domain.share.ShareKind
import com.myhealth.domain.share.ShareLink
import com.myhealth.domain.share.SharePayloads
import com.myhealth.domain.share.SharePlanner
import com.myhealth.domain.share.ShareRef
import com.myhealth.domain.share.SharedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Plan07AiAndSharingTest {

    private val oats = Ingredient(
        id = 10L, name = "Rolled oats", brand = "Quaker", barcode = "1234567890",
        basis = MeasureBasis.PER_100G, pieceGrams = null, servingGrams = 50.0, servingLabel = "bowl",
        kcal = 370.0, proteinG = 13.0, carbsG = 60.0, sugarG = 1.0, fatG = 7.0, satFatG = 1.2,
        fiberG = 10.0, saltG = 0.0, sodiumG = 0.0, isFavorite = true, source = "MANUAL",
        offProductJson = null, lastUsedAtMillis = 100L, useCount = 12, archived = false,
        createdAtMillis = 0L, updatedAtMillis = 0L,
    )

    private val template = MealTemplate(
        id = 5L, name = "Morning oats", defaultSlot = MealSlot.BREAKFAST, note = null,
        isFavorite = true, useCount = 4, lastUsedAtMillis = 100L, archived = false,
        items = listOf(MealTemplateItem(1L, 5L, 10L, 100.0, QuantityUnit.G, 0)),
        createdAtMillis = 0L, updatedAtMillis = 0L, servings = 1.0,
    )

    // ── Task 7.1 & 7.2: Snapshot nutrition opt-in & richer physiology ────────────────────────

    @Test
    fun snapshot_nutritionOffIsNull_andOnProducesBoundedPayload() {
        val today = 20_500L
        val nutritionInput = AiNutritionInput(
            targets = listOf(
                NutritionTarget(today, 2600, 150, 320, 80, 35, 70, 28, 6.0, 2800, 1800, 2400, DayType.TRAINING, "Train", emptyList(), "h", 0L),
            ),
            meals = listOf(MealLogSummary(1L, today, 480, MealSlot.BREAKFAST, "Oats", MacroTotals(370.0, 13.0, 60.0, 7.0, 10.0, 1.0, 1.2, 0.0))),
            water = listOf(WaterLog(1L, today, null, 500)),
            templates = listOf(template),
            ingredients = listOf(oats),
        )
        val baseInput = AiSnapshotInput(
            nowMillis = 1_750_000_000_000L,
            today = today,
            groups = AiDataGroup.DEFAULT, // NUTRITION is OFF by default
            exercises = emptyList(),
            ownExerciseIds = emptySet(),
            equipment = setOf(Equipment.BODYWEIGHT),
            sports = listOf("RUN_OUTDOOR"),
            workouts = emptyList(),
            goals = emptyList(),
            sessions = emptyList(),
            events = emptyList(),
            activities = emptyList(),
            activityLoad = emptyMap(),
            links = emptyList(),
            muscleLoad = mapOf("QUADS" to AiMuscleLoadEntry(42, "LOADED")),
            vdot = 52.4,
            runningPrs = listOf(AiPrDto("D5K", 1180.0, "2026-01-01")),
            body = AiBodyDto(
                age = 30, sex = "MALE", weightKg = 74.5, restingHr = 48, maxHr = 190,
                hrZones = listOf(AiHrZoneDto(2, 130, 145)), ftpWatts = 275,
                wellnessToday = AiWellnessDto(status = "HEALTHY", soreness = 2, fatigue = 4, mood = 5),
            ),
            nutrition = nutritionInput,
        )

        val snapOff = AiSnapshotBuilder.build(baseInput)
        assertNull(snapOff.nutrition)
        assertEquals(275, snapOff.body?.ftpWatts)
        assertEquals(52.4, snapOff.load?.vdot!!, 0.01)
        assertEquals(42, snapOff.load?.muscleLoad?.get("QUADS")?.au)

        val snapOn = AiSnapshotBuilder.build(baseInput.copy(groups = AiDataGroup.ALL))
        assertNotNull(snapOn.nutrition)
        assertEquals(1, snapOn.nutrition!!.targets.size)
        assertEquals(500, snapOn.nutrition!!.intake.first().waterMl)
        assertEquals("m5", snapOn.nutrition!!.templates.first().id)
        assertEquals(370, snapOn.nutrition!!.templates.first().kcalPerServing)
        assertTrue(snapOn.toJson().encodeToByteArray().size < 1_000_000)
    }

    // ── Task 7.1 & 7.2: AiOpPlanner nutrition, structure, superset & calendar event ──────────

    @Test
    fun opPlanner_handlesNutritionStructureSupersetAndCalendarEvent() {
        val today = 20_500L
        val state = AiLocalState(
            today = today,
            library = ExerciseLibrary(emptyList()),
            workouts = emptyMap(),
            sessions = emptyMap(),
            links = emptyList(),
            equipment = Equipment.entries.toSet(),
            mealTemplates = mapOf(template.id to template),
            ingredients = mapOf(oats.id to oats),
        )

        // 1. Create meal template
        val tplRes = AiOpPlanner.plan(
            AiOp.CreateMealTemplate(
                opId = "op1", aiId = "ai-tpl1", name = "Post-run oats", servings = 1.0,
                defaultSlot = "BREAKFAST", items = listOf(AiMealTemplateItemSpec(10L, 80.0, "G")),
            ),
            state, now = 1000L,
        )
        assertTrue(tplRes is AiDecision.Apply && tplRes.step is AiStep.InsertMealTemplate)

        // 2. Log meal from template
        val mealRes = AiOpPlanner.plan(
            AiOp.LogMeal(opId = "op2", aiId = "ai-m1", day = AiSnapshotBuilder.iso(today), slot = "BREAKFAST", templateRef = "m5", servings = 1.5),
            state, now = 1000L,
        )
        assertTrue(mealRes is AiDecision.Apply && mealRes.step is AiStep.InsertMealLog)
        val loggedMeal = ((mealRes as AiDecision.Apply).step as AiStep.InsertMealLog).meal
        assertEquals(555.0, loggedMeal.items.first().kcal, 0.1)

        // 3. Structured interval session + nesting guard
        val validStructure = WorkoutStructure(
            steps = listOf(
                WorkoutStep(kind = WorkoutStepKind.WARMUP, durationSec = 600, target = WorkoutTargetKind.ZONE, zone = 2),
                WorkoutStep(
                    kind = WorkoutStepKind.REPEAT, repeat = 4,
                    children = listOf(
                        WorkoutStep(kind = WorkoutStepKind.WORK, durationSec = 180, target = WorkoutTargetKind.ZONE, zone = 4),
                        WorkoutStep(kind = WorkoutStepKind.RECOVERY, durationSec = 120, target = WorkoutTargetKind.ZONE, zone = 1),
                    ),
                ),
            ),
        )
        val schedOk = AiOpPlanner.plan(
            AiOp.ScheduleSession(
                opId = "op3", aiId = "ai-s1",
                session = AiSessionFields(
                    day = AiSnapshotBuilder.iso(today + 1), sport = "RUN_OUTDOOR",
                    sessionType = "INTERVAL_RUN", durationMin = 40, structure = validStructure,
                ),
            ),
            state, now = 1000L,
        )
        assertTrue(schedOk is AiDecision.Apply)
        val savedSession = ((schedOk as AiDecision.Apply).step as AiStep.InsertSession).session
        assertEquals(2, WorkoutStructureCodec.decode(savedSession.structureJson)?.steps?.size)

        // Reject 2-level nested repeat
        val tooDeep = WorkoutStructure(
            steps = listOf(
                WorkoutStep(
                    kind = WorkoutStepKind.REPEAT, repeat = 2,
                    children = listOf(
                        WorkoutStep(
                            kind = WorkoutStepKind.REPEAT, repeat = 3,
                            children = listOf(WorkoutStep(kind = WorkoutStepKind.WORK, durationSec = 30)),
                        ),
                    ),
                ),
            ),
        )
        val schedBad = AiOpPlanner.plan(
            AiOp.ScheduleSession(
                opId = "op4", aiId = "ai-s2",
                session = AiSessionFields(day = AiSnapshotBuilder.iso(today + 1), sport = "RUN_OUTDOOR", structure = tooDeep),
            ),
            state, now = 1000L,
        )
        assertTrue(schedBad is AiDecision.Reject)

        // 4. Superset group on workout rows
        val workoutRes = AiOpPlanner.plan(
            AiOp.CreateWorkout(
                opId = "op5", aiId = "ai-w1", name = "Upper SS",
                rows = listOf(AiWorkoutRow("PUSH_UP", sets = 3, reps = 12, supersetGroup = "A")),
            ),
            state, now = 1000L,
        )
        assertTrue(workoutRes is AiDecision.Apply)
        val savedWorkout = ((workoutRes as AiDecision.Apply).step as AiStep.InsertWorkout).workout
        assertEquals("A", savedWorkout.exercises.first().supersetGroup)

        // 5. Calendar event creation
        val evRes = AiOpPlanner.plan(
            AiOp.CreateCalendarEvent(opId = "op6", aiId = "ai-e1", day = AiSnapshotBuilder.iso(today + 3), title = "City 10k", eventType = "RACE", isKeyEvent = true),
            state, now = 1000L,
        )
        assertTrue(evRes is AiDecision.Apply && evRes.step is AiStep.InsertCalendarEvent)
    }

    // ── Task 7.4: Family Sharing safety guards & MEAL_PLAN ───────────────────────────────────

    @Test
    fun sharePlanner_barcodeDivergence_versionConflict_forkUpdates_andMealPlanRoundTrip() {
        val matchingPayload = SharePayloads.IngredientPayload(
            name = "Oats", barcode = "1234567890", basis = "PER_100G",
            kcal = 375.0, proteinG = 13.5, carbsG = 61.0, fatG = 7.0,
        )
        val divergentPayload = matchingPayload.copy(kcal = 490.0) // > 10% kcal divergence
        assertFalse(SharePlanner.hasMacroDivergence(oats, matchingPayload))
        assertTrue(SharePlanner.hasMacroDivergence(oats, divergentPayload))

        val remoteIng = SharedItem(
            shareId = "sh-ing-1", kind = ShareKind.INGREDIENT, ownerUid = "anna", authorName = "Anna",
            name = "Oats", version = 2L, updatedAtMillis = 5000L, schema = 1,
            payload = SharePayloads.ingredient(oats.copy(kcal = 490.0)),
        )
        // Conflict reported when barcode diverges
        val conflictPlan = SharePlanner.planImport(
            shareIds = listOf("sh-ing-1"),
            remote = mapOf("sh-ing-1" to remoteIng),
            linksByShareId = emptyMap(),
            me = "bob",
            barcodeOwner = { oats.id.toString() },
            barcodeConflict = { _, item, inc ->
                if (SharePlanner.hasMacroDivergence(oats, inc)) {
                    SharePlanner.ImportProblem.BarcodeConflict(item.shareId, item.name, item.authorName, oats.id, oats.name, oats.kcal, inc.kcal)
                } else null
            },
        )
        assertTrue(conflictPlan.steps.isEmpty())
        assertEquals(1, conflictPlan.problems.filterIsInstance<SharePlanner.ImportProblem.BarcodeConflict>().size)

        // Choosing separate clears barcode on insert
        val separatePlan = SharePlanner.planImport(
            shareIds = listOf("sh-ing-1"),
            remote = mapOf("sh-ing-1" to remoteIng),
            linksByShareId = emptyMap(),
            me = "bob",
            barcodeConflict = { _, _, _ -> null },
            importSeparateShareIds = setOf("sh-ing-1"),
        )
        assertEquals(1, separatePlan.steps.size)
        val insertStep = separatePlan.steps.first() as SharePlanner.ImportStep.Insert
        assertNull(insertStep.reuseLocalKey)
        assertTrue(insertStep.clearBarcode)

        // Optimistic version conflict
        val staleLink = ShareLink(ShareKind.INGREDIENT, "10", shareId = "sh-ing-1", authorId = "anna", version = 1L)
        assertTrue(SharePlanner.hasVersionConflict(staleLink, remoteIng))
        assertFalse(SharePlanner.hasVersionConflict(staleLink.copy(version = 2L), remoteIng))

        // Upstream fork update detection
        val forkLink = ShareLink(
            kind = ShareKind.INGREDIENT, localKey = "99",
            sharedAtMillis = 1000L, basedOnShareId = "sh-ing-1", basedOnName = "Oats", basedOnAuthor = "Anna",
        )
        val updatedForks = SharePlanner.forksWithUpstreamUpdate(listOf(forkLink), mapOf("sh-ing-1" to remoteIng), me = "bob")
        assertTrue(ShareRef(ShareKind.INGREDIENT, "99") in updatedForks)

        // MEAL_PLAN round-trip + dependencies
        val planPayload = SharePayloads.MealPlanPayload(
            name = "Match Week Dinners",
            note = "High carb Thu-Fri",
            entries = listOf(
                SharePayloads.MealPlanEntryPayload(dayOffset = 0, slot = "DINNER", mealShareId = "sh-meal-1", mealName = "Pasta", servings = 2.0),
                SharePayloads.MealPlanEntryPayload(dayOffset = 1, slot = "DINNER", mealShareId = "sh-meal-2", mealName = "Rice bowl", servings = 1.5),
            ),
        )
        val encoded = SharePayloads.mealPlan(planPayload)
        val decoded = SharePayloads.decodeMealPlan(encoded)
        assertEquals(planPayload, decoded)
        val planItem = SharedItem("sh-plan-1", ShareKind.MEAL_PLAN, "anna", "Anna", planPayload.name, 1L, 1000L, 1, encoded)
        assertEquals(listOf("sh-meal-1", "sh-meal-2"), SharePayloads.dependencies(planItem))
    }
}
