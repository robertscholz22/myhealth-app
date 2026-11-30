package com.myhealth.domain.engine.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Feedback
import org.junit.Test

/**
 * PLAN §P29 (`pl01`…): [ProgressionEngine] on the owner's own weights. Without a ladder every
 * result is [ProgressionEngineTest]'s, which runs unchanged.
 */
class ProgressionLadderTest {

    private val swing = exercise("KETTLEBELL_SWING")
    private val squat = exercise("BARBELL_BACK_SQUAT")
    private val curl = exercise("BICEPS_CURL")
    private val bells = LoadLadders.of(
        PlaceWeights(kettlebells = listOf(12.0, 16.0, 20.0, 24.0).map { WeightCount(it, 1) }),
        Equipment.KETTLEBELL,
        1,
    )!!
    private val fineBar = LoadLadders.of(
        PlaceWeights(barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)))),
        Equipment.BARBELL,
        1,
    )!!
    private val smallBar = LoadLadders.of(
        PlaceWeights(barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(10.0, 2), WeightCount(5.0, 2)))),
        Equipment.BARBELL,
        1,
    )!!

    @Test
    fun pl01_initial_is_floored_onto_the_ladder() {
        // 0.20 × 80 = 16 → the 16 kg bell; 0.20 × 79 = 15.8 → 12.
        assertThat(ProgressionEngine.initial(swing, 80.0, ladder = bells).loadKg).isEqualTo(16.0)
        assertThat(ProgressionEngine.initial(swing, 79.0, ladder = bells).loadKg).isEqualTo(12.0)
        // Lighter than the lightest bell: the lightest bell.
        assertThat(ProgressionEngine.initial(swing, 30.0, ladder = bells).loadKg).isEqualTo(12.0)
        // A pair of adjustable dumbbells: 0.10 × 80 = 8 → 7 (2 kg handle + 2.5 each side).
        val pair = LoadLadders.of(
            PlaceWeights(dumbbells = DumbbellWeights(handles = listOf(WeightCount(2.0, 2)), plates = listOf(WeightCount(2.5, 4), WeightCount(1.25, 4)))),
            Equipment.DUMBBELL,
            ProgressionDefaults.implementsFor(curl),
        )
        assertThat(ProgressionEngine.initial(curl, 80.0, ladder = pair).loadKg).isEqualTo(7.0)
    }

    @Test
    fun pl02_a_kettlebell_jumps_to_the_next_bell_and_reps_reset() {
        val top = state(swing.id, 16.0, reps = 12)
        val next = ProgressionEngine.next(top, Feedback.TOO_EASY, swing, ladder = bells)
        // +5 % = 16.8 is still the 16 → at least one rung: 20, reps back to 8.
        assertThat(next.loadKg).isEqualTo(20.0)
        assertThat(next.reps).isEqualTo(8)
        assertThat(next.isEstimated).isFalse()
        // Mid-range a feedback only adds reps, as without a ladder.
        assertThat(ProgressionEngine.next(state(swing.id, 16.0, 9), Feedback.EASY, swing, ladder = bells).reps).isEqualTo(10)
    }

    @Test
    fun pl03_at_the_heaviest_bell_reps_go_past_the_range() {
        var s = state(swing.id, 24.0, reps = 12)
        s = ProgressionEngine.next(s, Feedback.TOO_EASY, swing, ladder = bells)
        assertThat(s.loadKg).isEqualTo(24.0)
        assertThat(s.reps).isEqualTo(14)
        repeat(10) { s = ProgressionEngine.next(s, Feedback.TOO_EASY, swing, ladder = bells) }
        assertThat(s.reps).isEqualTo(24) // twice the top of 8–12
        // TOO_HARD first takes the extra reps back, then the load.
        s = ProgressionEngine.next(s, Feedback.TOO_HARD, swing, ladder = bells)
        assertThat(s.reps).isEqualTo(22)
        assertThat(s.loadKg).isEqualTo(24.0)
        val atTop = ProgressionEngine.next(state(swing.id, 24.0, 13), Feedback.TOO_HARD, swing, ladder = bells)
        assertThat(atTop.reps).isEqualTo(12)
        val down = ProgressionEngine.next(state(swing.id, 24.0, 12), Feedback.TOO_HARD, swing, ladder = bells)
        assertThat(down.loadKg).isEqualTo(20.0)
        // The lightest bell has nothing below it.
        assertThat(ProgressionEngine.next(state(swing.id, 12.0, 8), Feedback.TOO_HARD, swing, ladder = bells).loadKg).isEqualTo(12.0)
    }

    @Test
    fun pl04_a_fine_bar_moves_like_the_fixed_increment() {
        val s = state(squat.id, 40.0, reps = 8)
        val withLadder = ProgressionEngine.next(s, Feedback.TOO_EASY, squat, ladder = fineBar)
        val without = ProgressionEngine.next(s, Feedback.TOO_EASY, squat)
        assertThat(withLadder.loadKg).isEqualTo(without.loadKg) // 42.5 both
        assertThat(withLadder.reps).isEqualTo(without.reps)
        assertThat(ProgressionEngine.next(state(squat.id, 40.0, 5), Feedback.TOO_HARD, squat, ladder = fineBar).loadKg)
            .isEqualTo(37.5)
    }

    @Test
    fun pl05_prescription_snaps_down_and_caps() {
        val off = ProgressionEngine.prescription(squat, state(squat.id, 61.0, 5), 80.0, ladder = fineBar)
        assertThat(off.loadKg).isEqualTo(60.0)
        assertThat(off.capped).isFalse()
        // 100 kg from the gym; the small home bar tops out at 50.
        val gymLevel = state(squat.id, 100.0, 6)
        val home = ProgressionEngine.prescription(squat, gymLevel, 80.0, ladder = smallBar)
        assertThat(home.loadKg).isEqualTo(50.0)
        assertThat(home.capped).isTrue()
        assertThat(home.reps).isEqualTo(6)
        // A feedback on a capped exercise leaves the gym level alone.
        assertThat(ProgressionEngine.next(gymLevel, Feedback.TOO_EASY, squat, ladder = smallBar)).isEqualTo(gymLevel)
        // Without a ladder nothing is capped.
        assertThat(ProgressionEngine.prescription(squat, gymLevel, 80.0).capped).isFalse()
        assertThat(ProgressionEngine.prescription(squat, gymLevel, 80.0).loadKg).isEqualTo(100.0)
    }

    @Test
    fun pl06_an_off_ladder_level_steps_from_its_snapped_load() {
        // 61 is lifted as 60, so TOO_EASY at the top goes 60 → 62.5, not 61 → 64.
        val next = ProgressionEngine.next(state(squat.id, 61.0, 8), Feedback.TOO_EASY, squat, ladder = fineBar)
        assertThat(next.loadKg).isEqualTo(62.5)
        assertThat(next.reps).isEqualTo(5)
    }

    @Test
    fun pl07_a_weight_stack_step() {
        val press = exercise("LEG_PRESS")
        val stack = LoadLadders.of(PlaceWeights(machineStepKg = 5.0), Equipment.MACHINE, 1)!!
        // LEG_PRESS 1.00 × 78 = 78 → 75.
        assertThat(ProgressionEngine.initial(press, 78.0, ladder = stack).loadKg).isEqualTo(75.0)
        // +5 % of 75 = 78.75 → nearest 80.
        assertThat(ProgressionEngine.next(state(press.id, 75.0, 12), Feedback.TOO_EASY, press, ladder = stack).loadKg).isEqualTo(80.0)
        // +2.5 % = 76.9 → nearest is 75 → at least one rung: 80.
        assertThat(ProgressionEngine.next(state(press.id, 75.0, 12), Feedback.EASY, press, ladder = stack).loadKg).isEqualTo(80.0)
    }

    private fun exercise(id: String) = checkNotNull(ExerciseCatalog.byId(id)) { "no $id in the catalog" }

    private fun state(exerciseId: String, loadKg: Double, reps: Int) = ExerciseProgress(
        exerciseId = exerciseId,
        loadKg = loadKg,
        reps = reps,
        seconds = null,
        lastFeedback = null,
        isEstimated = false,
        updatedDay = 0L,
    )
}
