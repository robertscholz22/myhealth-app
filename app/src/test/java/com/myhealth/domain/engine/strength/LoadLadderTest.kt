package com.myhealth.domain.engine.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.ai.AiSnapshotBuilder
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.TrainingPlace
import org.junit.Test

/** PLAN §P29 (`ll01`…): the loads the owner's weights can make, and how each one is made. */
class LoadLadderTest {

    /** 20 kg bar; plates counted as pieces: 2×1.25, 2×2.5, 4×5, 2×10, 2×15. */
    private val homeBar = BarbellWeights(
        bars = listOf(20.0),
        plates = listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)),
    )

    @Test
    fun ll01_barbell_makes_every_2_5_step_from_the_bar_to_all_plates() {
        val ladder = LoadLadders.of(PlaceWeights(barbell = homeBar), Equipment.BARBELL, 1) as LoadLadder.Discrete
        assertThat(ladder.loads).isEqualTo((0..31).map { 20.0 + it * 2.5 })
        assertThat(ladder.min).isEqualTo(20.0)
        assertThat(ladder.max).isEqualTo(97.5)
        // Fewest plates: 15 + 5 + 1.25, not 10 + 5 + 5 + 1.25.
        assertThat(ladder.parts(62.5)).isEqualTo(LoadParts(LoadBase.BAR, 20.0, listOf(15.0, 5.0, 1.25)))
        assertThat(ladder.parts(20.0)).isEqualTo(LoadParts(LoadBase.BAR, 20.0))
        assertThat(ladder.parts(61.0)).isNull()
    }

    @Test
    fun ll02_every_breakdown_sums_back_to_its_load() {
        val odd = PlaceWeights(
            barbell = BarbellWeights(listOf(20.0, 10.0), listOf(WeightCount(0.5, 2), WeightCount(2.27, 2), WeightCount(5.0, 6))),
            dumbbells = DumbbellWeights(handles = listOf(WeightCount(2.0, 2)), useBarbellPlates = true),
        )
        for ((equipment, implements) in listOf(Equipment.BARBELL to 1, Equipment.DUMBBELL to 2, Equipment.DUMBBELL to 1)) {
            val ladder = LoadLadders.of(odd, equipment, implements) as LoadLadder.Discrete
            for (load in ladder.loads) {
                val parts = checkNotNull(ladder.parts(load))
                val grams = LoadLadder.grams(parts.baseKg) + 2 * parts.perSide.sumOf { LoadLadder.grams(it) }
                assertThat(grams).isEqualTo(LoadLadder.grams(load))
            }
        }
        // 5 lb plates stay exact in grams: 20 + 2 × 2.27 = 24.54.
        assertThat((LoadLadders.of(odd, Equipment.BARBELL, 1) as LoadLadder.Discrete).loads).contains(24.54)
    }

    @Test
    fun ll03_a_dumbbell_pair_shares_the_plates_between_two_handles() {
        val weights = PlaceWeights(
            dumbbells = DumbbellWeights(
                handles = listOf(WeightCount(2.0, 2)),
                plates = listOf(WeightCount(2.5, 4), WeightCount(1.25, 4), WeightCount(5.0, 2)),
            ),
        )
        val pair = LoadLadders.of(weights, Equipment.DUMBBELL, 2) as LoadLadder.Discrete
        // Per dumbbell and side: one 2.5 and one 1.25; the two 5s can't load both dumbbells.
        assertThat(pair.loads).containsExactly(2.0, 4.5, 7.0, 9.5).inOrder()
        assertThat(pair.parts(9.5)).isEqualTo(LoadParts(LoadBase.HANDLE, 2.0, listOf(2.5, 1.25)))
        val single = LoadLadders.of(weights, Equipment.DUMBBELL, 1) as LoadLadder.Discrete
        assertThat(single.max).isEqualTo(27.0)
        assertThat(single.loads).isEqualTo((0..10).map { 2.0 + it * 2.5 })
    }

    @Test
    fun ll04_fixed_dumbbells_count_pieces_and_win_over_a_loaded_handle() {
        val weights = PlaceWeights(
            dumbbells = DumbbellWeights(
                fixed = listOf(WeightCount(7.0, 2), WeightCount(12.0, 1)),
                handles = listOf(WeightCount(2.0, 2)),
                plates = listOf(WeightCount(2.5, 4)),
            ),
        )
        val pair = LoadLadders.of(weights, Equipment.DUMBBELL, 2) as LoadLadder.Discrete
        assertThat(pair.loads).containsExactly(2.0, 7.0).inOrder()
        assertThat(pair.parts(7.0)).isEqualTo(LoadParts(LoadBase.DUMBBELL, 7.0))
        val single = LoadLadders.of(weights, Equipment.DUMBBELL, 1) as LoadLadder.Discrete
        assertThat(single.loads).containsExactly(2.0, 7.0, 12.0).inOrder()
        assertThat(single.parts(12.0)).isEqualTo(LoadParts(LoadBase.DUMBBELL, 12.0))
    }

    @Test
    fun ll05_kettlebells_need_enough_pieces_and_fall_back_to_one() {
        val bells = listOf(WeightCount(8.0, 1), WeightCount(16.0, 2), WeightCount(24.0, 1))
        val weights = PlaceWeights(kettlebells = bells)
        assertThat((LoadLadders.of(weights, Equipment.KETTLEBELL, 2) as LoadLadder.Discrete).loads).containsExactly(16.0)
        assertThat((LoadLadders.of(weights, Equipment.KETTLEBELL, 1) as LoadLadder.Discrete).loads)
            .containsExactly(8.0, 16.0, 24.0).inOrder()
        // No pair at all: a pair exercise is done one bell at a time rather than not at all.
        val singles = PlaceWeights(kettlebells = listOf(WeightCount(12.0, 1), WeightCount(16.0, 1)))
        assertThat((LoadLadders.of(singles, Equipment.KETTLEBELL, 2) as LoadLadder.Discrete).loads).containsExactly(12.0, 16.0)
    }

    @Test
    fun ll06_no_section_means_no_limit() {
        val empty = PlaceWeights()
        for (equipment in Equipment.entries) assertThat(LoadLadders.of(empty, equipment, 1)).isNull()
        assertThat(LoadLadders.of(PlaceWeights(kettlebells = emptyList()), Equipment.KETTLEBELL, 1)).isNull()
        // The gym is empty by default, so a gym workout keeps the fixed steps.
        val weights = EquipmentWeights(home = PlaceWeights(barbell = homeBar))
        val squat = checkNotNull(ExerciseCatalog.byId("BARBELL_BACK_SQUAT"))
        assertThat(LoadLadders.forExercise(weights, TrainingPlace.GYM, squat)).isNull()
        assertThat(LoadLadders.forExercise(weights, null, squat)).isNull()
        assertThat(LoadLadders.forExercise(weights, TrainingPlace.HOME, squat)).isNotNull()
        // A bodyweight exercise never gets a ladder.
        assertThat(LoadLadders.forExercise(weights, TrainingPlace.HOME, checkNotNull(ExerciseCatalog.byId("PUSH_UP")))).isNull()
    }

    @Test
    fun ll07_a_stack_step_has_no_top() {
        val ladder = checkNotNull(LoadLadders.of(PlaceWeights(machineStepKg = 5.0), Equipment.MACHINE, 1))
        assertThat(ladder.max).isNull()
        assertThat(ladder.min).isEqualTo(5.0)
        assertThat(ladder.floor(42.0)).isEqualTo(40.0)
        assertThat(ladder.floor(3.0)).isEqualTo(5.0)
        assertThat(ladder.nearest(42.5)).isEqualTo(45.0)
        assertThat(ladder.nearest(42.4)).isEqualTo(40.0)
        assertThat(ladder.above(40.0)).isEqualTo(45.0)
        assertThat(ladder.above(41.0)).isEqualTo(45.0)
        assertThat(ladder.below(40.0)).isEqualTo(35.0)
        assertThat(ladder.below(41.0)).isEqualTo(40.0)
        assertThat(ladder.below(5.0)).isNull()
        assertThat(ladder.parts(45.0)).isEqualTo(LoadParts(LoadBase.STACK, 45.0))
        assertThat(ladder.parts(44.0)).isNull()
    }

    @Test
    fun ll08_discrete_lookups() {
        val ladder = LoadLadders.of(PlaceWeights(kettlebells = listOf(WeightCount(12.0, 1), WeightCount(16.0, 1), WeightCount(24.0, 1))), Equipment.KETTLEBELL, 1)!!
        assertThat(ladder.floor(15.9)).isEqualTo(12.0)
        assertThat(ladder.floor(5.0)).isEqualTo(12.0)
        assertThat(ladder.nearest(20.0)).isEqualTo(24.0) // a tie goes to the heavier bell
        assertThat(ladder.nearest(19.9)).isEqualTo(16.0)
        assertThat(ladder.nearest(99.0)).isEqualTo(24.0)
        assertThat(ladder.above(24.0)).isNull()
        assertThat(ladder.below(12.0)).isNull()
        assertThat(ladder.above(13.0)).isEqualTo(16.0)
        // 0.35 × 80 = 28.000000000000004 is 28 kg, not "just above".
        assertThat(ladder.floor(0.35 * 80.0 - 12.0)).isEqualTo(16.0)
    }

    @Test
    fun ll09_shared_plates_follow_the_barbell() {
        val weights = PlaceWeights(
            barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(2.5, 4))),
            dumbbells = DumbbellWeights(handles = listOf(WeightCount(2.0, 2)), plates = listOf(WeightCount(10.0, 8)), useBarbellPlates = true),
        )
        assertThat((LoadLadders.of(weights, Equipment.DUMBBELL, 2) as LoadLadder.Discrete).loads).containsExactly(2.0, 7.0)
        // Without a barbell section there are no plates to share: just the handles.
        val noBar = weights.copy(barbell = null)
        assertThat((LoadLadders.of(noBar, Equipment.DUMBBELL, 2) as LoadLadder.Discrete).loads).containsExactly(2.0)
    }

    @Test
    fun ll10_per_hand_and_implements() {
        fun ex(id: String) = checkNotNull(ExerciseCatalog.byId(id)) { id }
        for (id in listOf("LATERAL_RAISE", "REAR_DELT_FLY", "WALKING_LUNGE", "BULGARIAN_SPLIT_SQUAT", "STEP_UP", "BICEPS_CURL")) {
            assertThat(ProgressionDefaults.isPerHand(id)).isTrue()
            assertThat(ProgressionDefaults.implementsFor(ex(id))).isEqualTo(2)
        }
        for (id in listOf("GOBLET_SQUAT", "DUMBBELL_ROW", "SINGLE_LEG_RDL", "KETTLEBELL_SWING", "RUSSIAN_TWIST", "BARBELL_BACK_SQUAT", "LEG_PRESS")) {
            assertThat(ProgressionDefaults.implementsFor(ex(id))).isEqualTo(1)
        }
        // Every catalog dumbbell / kettlebell exercise is either per hand or one implement.
        ExerciseCatalog.ALL.filter { it.equipment == Equipment.DUMBBELL }.forEach {
            assertThat(ProgressionDefaults.isPerHand(it.id) || ProgressionDefaults.implementsFor(it) == 1).isTrue()
        }
    }

    /** P29.9 (owner, 2026-12-01): "it should not automatically assume they exist pairwise". */
    @Test
    fun ll11_kettlebells_are_one_at_a_time_and_a_pair_is_never_assumed() {
        fun ex(id: String) = checkNotNull(ExerciseCatalog.byId(id)) { id }
        // An own or AI-made kettlebell exercise uses one kettlebell; an own dumbbell exercise still a pair.
        assertThat(ProgressionDefaults.implementsFor(ex("KETTLEBELL_SWING").copy(id = "ai-suitcase-carry"))).isEqualTo(1)
        assertThat(ProgressionDefaults.implementsFor(ex("BICEPS_CURL").copy(id = "ai-curl"))).isEqualTo(2)

        // One bell of each size and one dumbbell handle: no pair list at all, the single lists in full.
        val singles = PlaceWeights(
            kettlebells = listOf(WeightCount(12.0, 1), WeightCount(16.0, 1), WeightCount(24.0, 1)),
            dumbbells = DumbbellWeights(handles = listOf(WeightCount(2.0, 1)), plates = listOf(WeightCount(2.5, 2))),
        )
        val loads = AiSnapshotBuilder.possibleLoads(singles)
        assertThat(loads.keys).containsExactly("dumbbellSingle", "kettlebellSingle")
        assertThat(loads.getValue("kettlebellSingle")).containsExactly(12.0, 16.0, 24.0).inOrder()
        assertThat(LoadLadders.of(singles, Equipment.KETTLEBELL, 2, fallBackToOne = false)).isNull()
        assertThat(LoadLadders.of(singles, Equipment.DUMBBELL, 2, fallBackToOne = false)).isNull()
        // The engine still falls back for a pair exercise, rather than the fixed steps.
        assertThat((LoadLadders.of(singles, Equipment.DUMBBELL, 2) as LoadLadder.Discrete).loads).containsExactly(2.0, 7.0)

        // Two of one size: the pair list names only that one.
        val onePair = singles.copy(kettlebells = listOf(WeightCount(12.0, 1), WeightCount(16.0, 2), WeightCount(24.0, 1)))
        assertThat(AiSnapshotBuilder.possibleLoads(onePair).getValue("kettlebellPair")).containsExactly(16.0)
    }
}
