package com.myhealth.domain.ai

import com.myhealth.domain.engine.strength.BarbellWeights
import com.myhealth.domain.engine.strength.DumbbellWeights
import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.ExerciseLibrary
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.TrainingPlace
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** PLAN §P29 (`aw01`…): set_weights, the workout's place, and AI loads rounded to the weights. */
class AiWeightsOpTest {

    private val today = LocalDate(2026, 12, 1).toEpochDays()
    private val now = 1_800_000_000_000L

    private val homeBar = BarbellWeights(
        bars = listOf(20.0),
        plates = listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)),
    )
    private val bells = listOf(WeightCount(8.0, 1), WeightCount(12.0, 2), WeightCount(16.0, 1), WeightCount(24.0, 1))
    /** Fixed dumbbells: a pair of 10s, one 12, one 16. */
    private val dumbbells = DumbbellWeights(fixed = listOf(WeightCount(10.0, 2), WeightCount(12.0, 1), WeightCount(16.0, 1)))
    private val home = PlaceWeights(barbell = homeBar, dumbbells = dumbbells, kettlebells = bells)

    private val aiWorkout = StrengthWorkout(
        id = 2, name = "AI legs", kind = StrengthWorkoutKind.LOWER, createdAtMillis = 1L, updatedAtMillis = 1L,
        exercises = listOf(StrengthWorkoutExercise(20, 2, 0, "BARBELL_BACK_SQUAT", 3, reps = 5, loadKg = 61.0)),
    )

    private fun state(weights: EquipmentWeights = EquipmentWeights(home = home)) = AiLocalState(
        today = today,
        library = ExerciseLibrary(emptyList()),
        workouts = mapOf(2L to aiWorkout),
        sessions = emptyMap(),
        links = listOf(AiLink("ai-w2", AiKind.WORKOUT, "2", 1L)),
        equipment = Equipment.entries.toSet(),
        weights = weights,
    )

    private fun plan(op: AiOp, s: AiLocalState = state()) = AiOpPlanner.plan(op, s, now, Random(1))

    private fun step(op: AiOp, s: AiLocalState = state()): AiStep {
        val d = plan(op, s)
        assertTrue("expected Apply, got $d", d is AiDecision.Apply)
        return (d as AiDecision.Apply).step
    }

    private fun reason(op: AiOp, s: AiLocalState = state()): String {
        val d = plan(op, s)
        assertTrue("expected Reject, got $d", d is AiDecision.Reject)
        return (d as AiDecision.Reject).reason
    }

    @Test
    fun aw01_set_weights_replaces_the_given_sections_at_one_place() {
        val s = step(
            AiOp.SetWeights("o", "home", kettlebells = listOf(WeightCount(20.0, 1), WeightCount(8.0, 1), WeightCount(8.0, 1)), machineStepKg = 5.0),
        ) as AiStep.PutWeights
        assertEquals(TrainingPlace.HOME, s.place)
        // Kettlebells replaced (merged, sorted), the barbell kept, the gym untouched.
        assertEquals(listOf(WeightCount(8.0, 2), WeightCount(20.0, 1)), s.after.home.kettlebells)
        assertEquals(homeBar.plates, s.after.home.barbell!!.plates)
        assertEquals(5.0, s.after.home.machineStepKg)
        assertEquals(PlaceWeights(), s.after.gym)
        assertEquals(state().weights, s.before)
    }

    @Test
    fun aw02_remove_takes_sections_back_to_the_fixed_steps() {
        val s = step(AiOp.SetWeights("o", "HOME", remove = listOf("barbell"))) as AiStep.PutWeights
        assertNull(s.after.home.barbell)
        assertEquals(bells, s.after.home.kettlebells)
        val gym = step(AiOp.SetWeights("o", "gym", dumbbells = DumbbellWeights(handles = listOf(WeightCount(2.0, 2)), useBarbellPlates = true))) as AiStep.PutWeights
        assertEquals(home, gym.after.home)
        assertTrue(gym.after.gym.dumbbells!!.useBarbellPlates)
    }

    @Test
    fun aw03_set_weights_refuses_what_the_settings_screen_refuses() {
        assertTrue(reason(AiOp.SetWeights("o", "garage", machineStepKg = 5.0)).contains("Unknown place"))
        assertTrue(reason(AiOp.SetWeights("o", "home")).contains("at least one section"))
        assertTrue(reason(AiOp.SetWeights("o", "home", remove = listOf("plates"))).contains("Unknown section"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = bells, remove = listOf("kettlebells"))).contains("both given and removed"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = listOf(WeightCount(16.0, 0)))).contains("count must be 1–20"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = listOf(WeightCount(300.0, 1)))).contains("outside"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = List(21) { WeightCount(4.0 + it, 1) })).contains("at most 20"))
        assertTrue(reason(AiOp.SetWeights("o", "home", machineStepKg = 40.0)).contains("machineStepKg"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = emptyList())).contains("at least one"))
        assertTrue(reason(AiOp.SetWeights("o", "home", dumbbells = DumbbellWeights())).contains("fixed dumbbells or handles"))
        assertTrue(reason(AiOp.SetWeights("o", "home", kettlebells = bells.reversed())).contains("already the weights at home"))
    }

    @Test
    fun aw04_a_new_workout_is_a_home_workout_once_home_weights_exist_and_its_loads_are_rounded() {
        val op = AiOp.CreateWorkout(
            "o", "ai-w9", "Home strength", rows = listOf(
                AiWorkoutRow("BARBELL_BACK_SQUAT", 3, reps = 5, loadKg = 61.0),
                AiWorkoutRow("GOBLET_SQUAT", 3, reps = 10, loadKg = 13.0),
                AiWorkoutRow("KETTLEBELL_SWING", 3, reps = 15, loadKg = 16.0),
                AiWorkoutRow("PUSH_UP", 3, reps = 10),
            ),
        )
        val s = step(op) as AiStep.InsertWorkout
        assertEquals(TrainingPlace.HOME, s.workout.place)
        // 61 is between 60 and 62.5: the nearer is 60. A goblet squat uses one dumbbell: 13 → 12.
        assertEquals(listOf(60.0, 12.0, 16.0, null), s.workout.exercises.map { it.loadKg })
        assertEquals(listOf("Barbell back squat 61 → 60 kg", "Goblet squat 13 → 12 kg"), s.rounded)

        // Without home weights it is a gym workout, and the gym has no limits.
        val gym = step(op, state(EquipmentWeights())) as AiStep.InsertWorkout
        assertEquals(TrainingPlace.GYM, gym.workout.place)
        assertEquals(61.0, gym.workout.exercises[0].loadKg)
        assertTrue(gym.rounded.isEmpty())
        assertTrue(reason(op.copy(place = "attic")).contains("Unknown place"))
    }

    @Test
    fun aw05_a_dumbbell_pair_needs_two_of_a_size_and_the_top_is_a_cap() {
        val op = AiOp.CreateWorkout(
            "o", "ai-w9", "Pairs", place = "HOME",
            rows = listOf(AiWorkoutRow("WALKING_LUNGE", 3, reps = 8, loadKg = 16.0), AiWorkoutRow("BARBELL_BACK_SQUAT", 3, reps = 5, loadKg = 140.0)),
        )
        val s = step(op) as AiStep.InsertWorkout
        // Only the 10s are a pair; the squat stops at all plates on the bar.
        assertEquals(listOf(10.0, 97.5), s.workout.exercises.map { it.loadKg })
    }

    @Test
    fun aw06_update_workout_rounds_when_rows_or_place_change_not_on_a_rename() {
        val renamed = step(AiOp.UpdateWorkout("o", "ai-w2", name = "AI legs 2")) as AiStep.ReplaceWorkout
        assertEquals(61.0, renamed.after.exercises[0].loadKg)
        assertEquals(TrainingPlace.GYM, renamed.after.place)
        val moved = step(AiOp.UpdateWorkout("o", "ai-w2", place = "home")) as AiStep.ReplaceWorkout
        assertEquals(TrainingPlace.HOME, moved.after.place)
        assertEquals(60.0, moved.after.exercises[0].loadKg)
        assertEquals(listOf("Barbell back squat 61 → 60 kg"), moved.rounded)
    }

    @Test
    fun aw07_set_weights_decodes_from_relay_json_and_round_trips() {
        val raw = """{"type":"set_weights","opId":"o1","place":"HOME","barbell":{"bars":[20,10],"plates":[{"kg":5,"count":4}]},""" +
            """"dumbbells":{"handles":[{"kg":2,"count":2}],"useBarbellPlates":true},"remove":["kettlebells"],"future":1}"""
        val op = AiOp.decode(Json.parseToJsonElement(raw) as JsonObject) as AiOp.SetWeights
        assertEquals(listOf(20.0, 10.0), op.barbell!!.bars)
        assertEquals(listOf(WeightCount(5.0, 4)), op.barbell!!.plates)
        assertTrue(op.dumbbells!!.useBarbellPlates)
        assertEquals(listOf("kettlebells"), op.remove)
        assertEquals(op, AiOp.decode(AiOp.JSON.encodeToJsonElement(AiOp.serializer(), op)))
        val create = AiOp.decode(Json.parseToJsonElement("""{"type":"create_workout","opId":"o","aiId":"ai-1","name":"x","rows":[],"place":"GYM"}"""))
        assertEquals("GYM", (create as AiOp.CreateWorkout).place)
    }

    @Test
    fun aw08_kg_text_drops_trailing_zeros() {
        assertEquals("12", AiOpPlanner.kgText(12.0))
        assertEquals("2.5", AiOpPlanner.kgText(2.5))
        assertEquals("1.25", AiOpPlanner.kgText(1.25))
        assertEquals("0.5", AiOpPlanner.kgText(0.5))
        assertEquals("2.268", AiOpPlanner.kgText(2.268))
        assertEquals("28", AiOpPlanner.kgText(0.35 * 80))
    }
}
