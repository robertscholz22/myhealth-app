package com.myhealth.domain.engine.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.TrainingPlace
import org.junit.Test

/** PLAN §P29 (`ew01`…): the stored blob, its limits and its clean-up. */
class EquipmentWeightsTest {

    private val home = PlaceWeights(
        barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(5.0, 2), WeightCount(5.0, 2), WeightCount(1.25, 2))),
        kettlebells = listOf(WeightCount(16.0, 1), WeightCount(8.0, 1)),
    )

    @Test
    fun ew01_round_trip_merges_and_sorts() {
        val raw = EquipmentWeightsCodec.encode(EquipmentWeights(home = home))
        val back = EquipmentWeightsCodec.decode(raw)
        assertThat(back.home.barbell!!.plates).containsExactly(WeightCount(1.25, 2), WeightCount(5.0, 4)).inOrder()
        assertThat(back.home.kettlebells).containsExactly(WeightCount(8.0, 1), WeightCount(16.0, 1)).inOrder()
        assertThat(back.gym.isEmpty).isTrue()
        assertThat(back.at(TrainingPlace.HOME)).isEqualTo(back.home)
        assertThat(raw).doesNotContain("gym")
    }

    @Test
    fun ew02_nothing_entered_is_null_and_broken_is_empty() {
        assertThat(EquipmentWeightsCodec.encode(EquipmentWeights())).isNull()
        assertThat(EquipmentWeightsCodec.decode(null).isEmpty).isTrue()
        assertThat(EquipmentWeightsCodec.decode("").isEmpty).isTrue()
        assertThat(EquipmentWeightsCodec.decode("[1,2]").isEmpty).isTrue()
        assertThat(EquipmentWeightsCodec.decode("{not json").isEmpty).isTrue()
        // An empty kettlebell list is still a section: "no kettlebells", kept as such.
        val none = EquipmentWeights(home = PlaceWeights(kettlebells = emptyList()))
        assertThat(EquipmentWeightsCodec.decode(EquipmentWeightsCodec.encode(none)).home.kettlebells).isEmpty()
    }

    @Test
    fun ew03_a_stored_blob_drops_bad_entries_one_by_one() {
        val raw = """{"home":{"kettlebells":[{"kg":16,"count":1},{"kg":-3,"count":1},{"kg":12,"count":0},{"kg":24,"count":99}],
            "machineStepKg":500,"future":"x"}}"""
        val back = EquipmentWeightsCodec.decode(raw).home
        assertThat(back.kettlebells).containsExactly(WeightCount(16.0, 1), WeightCount(24.0, 20)).inOrder()
        assertThat(back.machineStepKg).isNull()
    }

    @Test
    fun ew04_problems_are_named() {
        assertThat(EquipmentWeightsRules.problem(home)).isNull()
        assertThat(EquipmentWeightsRules.problem(PlaceWeights(kettlebells = listOf(WeightCount(16.0, 0)))))
            .isEqualTo("kettlebells: count must be 1–20 (got 0).")
        assertThat(EquipmentWeightsRules.problem(PlaceWeights(barbell = BarbellWeights(listOf(300.0)))))
            .isEqualTo("barbell.bars: 300.0 kg is outside 0.25–200.0 kg.")
        assertThat(EquipmentWeightsRules.problem(PlaceWeights(medicineBalls = List(21) { WeightCount(3.0 + it, 1) })))
            .isEqualTo("medicineBalls: at most 20 entries.")
        assertThat(EquipmentWeightsRules.problem(PlaceWeights(cableStepKg = 0.0)))
            .isEqualTo("cableStepKg must be 0.25–25.0 kg.")
    }

    @Test
    fun ew05_shared_plates_drop_the_own_plates() {
        val d = DumbbellWeights(handles = listOf(WeightCount(2.0, 2)), plates = listOf(WeightCount(1.0, 4)), useBarbellPlates = true)
        assertThat(EquipmentWeightsRules.normalise(PlaceWeights(dumbbells = d)).dumbbells!!.plates).isEmpty()
        val place = EquipmentWeightsCodec.decodePlace(EquipmentWeightsCodec.encodePlace(home))
        assertThat(place).isEqualTo(EquipmentWeightsRules.normalise(home))
    }
}
