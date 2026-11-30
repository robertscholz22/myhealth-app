package com.myhealth.ui.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.engine.strength.BarbellWeights
import com.myhealth.domain.engine.strength.DumbbellWeights
import com.myhealth.domain.engine.strength.LoadBase
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadLadders
import com.myhealth.domain.engine.strength.LoadParts
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.Equipment
import com.myhealth.ui.settings.LadderSummary
import com.myhealth.ui.settings.ladderSummary
import org.junit.Test

/** PLAN §P29 (`lh01`…): the set log's loading hint and the My-weights preview line. */
class LoadHintTest {

    private val place = PlaceWeights(
        barbell = BarbellWeights(
            bars = listOf(20.0),
            plates = listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)),
        ),
        dumbbells = DumbbellWeights(fixed = listOf(WeightCount(10.0, 2)), handles = listOf(WeightCount(2.0, 2)), plates = listOf(WeightCount(2.5, 4))),
        kettlebells = listOf(WeightCount(8.0, 1), WeightCount(12.0, 1), WeightCount(16.0, 1), WeightCount(20.0, 1), WeightCount(24.0, 1)),
        machineStepKg = 5.0,
    )
    private val bar = checkNotNull(LoadLadders.of(place, Equipment.BARBELL, 1))
    private val bells = checkNotNull(LoadLadders.of(place, Equipment.KETTLEBELL, 1))

    @Test
    fun lh01_no_ladder_or_no_load_means_no_hint() {
        assertThat(loadHintFor(null, 50.0)).isNull()
        assertThat(loadHintFor(bar, null)).isNull()
    }

    @Test
    fun lh02_a_bar_load_says_how_to_load_it() {
        val hint = checkNotNull(loadHintFor(bar, 62.5))
        assertThat(hint.parts).isEqualTo(LoadParts(LoadBase.BAR, 20.0, listOf(15.0, 5.0, 1.25)))
        assertThat(hint.next).isNull()
        assertThat(hint.atTop).isFalse()
        assertThat(hint.off).isFalse()
        assertThat(checkNotNull(loadHintFor(bar, 20.0)).parts).isEqualTo(LoadParts(LoadBase.BAR, 20.0))
    }

    @Test
    fun lh03_a_kettlebell_names_the_next_one_and_the_top() {
        val hint = checkNotNull(loadHintFor(bells, 16.0))
        assertThat(hint.parts).isNull()
        assertThat(hint.next).isEqualTo(20.0)
        val top = checkNotNull(loadHintFor(bells, 24.0))
        assertThat(top.next).isNull()
        assertThat(top.atTop).isTrue()
    }

    @Test
    fun lh04_a_load_the_weights_cannot_make_names_the_closest_either_side() {
        val hint = checkNotNull(loadHintFor(bells, 17.0))
        assertThat(hint.off).isTrue()
        assertThat(hint.offBelow).isEqualTo(16.0)
        assertThat(hint.offAbove).isEqualTo(20.0)
        val over = checkNotNull(loadHintFor(bar, 120.0))
        assertThat(over.offBelow).isEqualTo(97.5)
        assertThat(over.offAbove).isNull()
    }

    @Test
    fun lh05_capped_names_the_heaviest_load_here() {
        val hint = checkNotNull(loadHintFor(bar, 97.5, capped = true))
        assertThat(hint.capped).isTrue()
        assertThat(hint.cappedAt).isEqualTo(97.5)
        assertThat(checkNotNull(loadHintFor(bar, 97.5)).cappedAt).isNull()
    }

    @Test
    fun lh06_a_handle_shows_its_plates_and_a_fixed_dumbbell_the_next_load() {
        val pair = checkNotNull(LoadLadders.of(place, Equipment.DUMBBELL, 2))
        // A pair shares 4 × 2.5 between two handles: one per side.
        assertThat(checkNotNull(loadHintFor(pair, 7.0)).parts).isEqualTo(LoadParts(LoadBase.HANDLE, 2.0, listOf(2.5)))
        val fixed = checkNotNull(loadHintFor(pair, 10.0))
        assertThat(fixed.parts).isNull()
        assertThat(fixed.atTop).isTrue()
    }

    @Test
    fun lh08_loads_keep_plate_precision_and_whole_numbers_stay_whole() {
        assertThat(formatLoadKg(1.25)).isEqualTo("1.25")
        assertThat(formatLoadKg(2.5)).isEqualTo("2.5")
        assertThat(formatLoadKg(60.0)).isEqualTo("60")
        assertThat(formatLoadKg(2.268)).isEqualTo("2.268")
        assertThat(formatLoadKg(0.35 * 80)).isEqualTo("28")
        assertThat(formatLoadKg(-2.5)).isEqualTo("-2.5")
        assertThat(com.myhealth.ui.settings.decimalsFor(2.5)).isEqualTo(1)
        assertThat(com.myhealth.ui.settings.decimalsFor(1.25)).isEqualTo(2)
    }

    @Test
    fun lh07_the_preview_line_reads_a_range_a_list_or_a_spread() {
        assertThat(ladderSummary(null)).isNull()
        assertThat(ladderSummary(bar)).isEqualTo(LadderSummary.Range(20.0, 97.5, 2.5))
        assertThat(ladderSummary(bells)).isEqualTo(LadderSummary.Range(8.0, 24.0, 4.0))
        assertThat(ladderSummary(LoadLadders.of(place, Equipment.MACHINE, 1))).isEqualTo(LadderSummary.Every(5.0))
        val few = LoadLadders.of(PlaceWeights(kettlebells = listOf(WeightCount(8.0, 1), WeightCount(16.0, 1), WeightCount(20.0, 1))), Equipment.KETTLEBELL, 1)
        assertThat(ladderSummary(few)).isEqualTo(LadderSummary.Values(listOf(8.0, 16.0, 20.0)))
        val odd = LoadLadders.of(
            PlaceWeights(barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(1.25, 2), WeightCount(3.0, 2), WeightCount(7.0, 2), WeightCount(11.0, 2)))),
            Equipment.BARBELL,
            1,
        ) as LoadLadder.Discrete
        val spread = ladderSummary(odd) as LadderSummary.Spread
        assertThat(spread.min).isEqualTo(20.0)
        assertThat(spread.count).isEqualTo(odd.loads.size)
    }
}
