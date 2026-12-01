package com.myhealth.domain.engine.strength

import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.TrainingPlace
import kotlin.math.max
import kotlin.math.roundToLong

/** What a load is built on: a bar or a handle carries plates, the others are the load itself. */
enum class LoadBase { BAR, HANDLE, DUMBBELL, KETTLEBELL, BALL, STACK }

/**
 * How one load is made: [baseKg] of [base] plus [perSide] on **each** side (heaviest first) — a
 * 62.5 kg squat is `BAR 20 + [15, 5, 1.25]`. For a pair of dumbbells it is one dumbbell.
 */
data class LoadParts(val base: LoadBase, val baseKg: Double, val perSide: List<Double> = emptyList())

/**
 * The loads a piece of equipment can actually make at one place (PLAN §P29), sorted light to
 * heavy. [ProgressionEngine] moves along it instead of the fixed increment when one exists.
 *
 * All comparisons are in whole grams, so `0.35 × 80 = 28.000000000000004` is 28 kg and no binary
 * noise ever moves a load to the next step.
 */
sealed interface LoadLadder {
    /** The lightest load. */
    val min: Double

    /** The heaviest load; `null` when the ladder has no top (a weight stack's step). */
    val max: Double?

    /** The heaviest load at or below [value], never below [min]. */
    fun floor(value: Double): Double

    /** The closest load to [value]; a tie goes to the heavier one (the half-up of §0 A4). */
    fun nearest(value: Double): Double

    /** The lightest load strictly above [value], `null` at the top. */
    fun above(value: Double): Double?

    /** The heaviest load strictly below [value], `null` at the bottom. */
    fun below(value: Double): Double?

    /** How [load] is made, `null` when it is not on the ladder. */
    fun parts(load: Double): LoadParts?

    /** Multiples of [step] from one step up, with no top — a machine's or cable's weight stack. */
    class Stepped(val step: Double, private val base: LoadBase = LoadBase.STACK) : LoadLadder {
        private val stepG = max(grams(step), 1L)
        override val min: Double get() = kg(stepG)
        override val max: Double? get() = null
        override fun floor(value: Double): Double = kg(max(stepG, grams(value) / stepG * stepG))
        override fun nearest(value: Double): Double =
            kg(max(stepG, (2 * grams(value) + stepG) / (2 * stepG) * stepG))
        override fun above(value: Double): Double = kg((grams(value) / stepG + 1) * stepG)
        override fun below(value: Double): Double? {
            val g = grams(value)
            val n = if (g % stepG == 0L) g / stepG - 1 else g / stepG
            return if (n >= 1) kg(n * stepG) else null
        }
        override fun parts(load: Double): LoadParts? {
            val g = grams(load)
            return if (g >= stepG && g % stepG == 0L) LoadParts(base, kg(g)) else null
        }
    }

    /** A finite set of loads, each with the way it is made. */
    class Discrete internal constructor(private val byGrams: Map<Long, LoadParts>) : LoadLadder {
        private val sorted: LongArray = byGrams.keys.sorted().toLongArray()

        init {
            require(sorted.isNotEmpty()) { "an empty ladder is no ladder" }
        }

        /** Every load, light to heavy. */
        val loads: List<Double> get() = sorted.map(::kg)
        override val min: Double get() = kg(sorted.first())
        override val max: Double get() = kg(sorted.last())

        override fun floor(value: Double): Double {
            val g = grams(value)
            return kg(sorted.lastOrNull { it <= g } ?: sorted.first())
        }

        override fun nearest(value: Double): Double {
            val g = grams(value)
            val upper = sorted.firstOrNull { it >= g } ?: return kg(sorted.last())
            val lower = sorted.lastOrNull { it <= g } ?: return kg(upper)
            return kg(if (g - lower < upper - g) lower else upper)
        }

        override fun above(value: Double): Double? {
            val g = grams(value)
            return sorted.firstOrNull { it > g }?.let(::kg)
        }

        override fun below(value: Double): Double? {
            val g = grams(value)
            return sorted.lastOrNull { it < g }?.let(::kg)
        }

        override fun parts(load: Double): LoadParts? = byGrams[grams(load)]
    }

    companion object {
        /** [kg] in whole grams — every ladder comparison is made in these. */
        fun grams(kg: Double): Long = (kg * 1000.0).roundToLong()
        fun kg(grams: Long): Double = grams / 1000.0
    }
}

/**
 * Builds the [LoadLadder] of one kind of equipment from [PlaceWeights] (PLAN §P29):
 *
 * - **Barbell**: any bar + 2 × a per-side set of plates, each plate weight used at most
 *   ⌊count / 2⌋ times per side.
 * - **Dumbbells**: fixed dumbbells (at least as many as the exercise needs at once), plus each
 *   handle + 2 × per side, where a pair shares the plates between two handles (⌊count / 4⌋ per
 *   side) and a single one does not (⌊count / 2⌋). [DumbbellWeights.useBarbellPlates] loads them
 *   with the barbell's plates.
 * - **Kettlebells, medicine balls**: their sizes, at least as many as needed at once.
 * - **Machine, cable**: a [LoadLadder.Stepped] of the stack step.
 *
 * `null` means "no limit" — no section for that kind, or nothing in it that can be used, even one
 * implement at a time — and [ProgressionEngine] then keeps the fixed increment. Of two ways to
 * make one load the one with fewer plates wins, a fixed dumbbell before a loaded handle and the
 * heavier bar first.
 */
object LoadLadders {
    /** No side is ever loaded past this, and the plate search stops growing at [MAX_SUMS]. */
    private const val MAX_SIDE_KG: Double = 250.0
    private const val MAX_SUMS: Int = 4000

    /** The ladder for [exercise] at [place]; `null` without a place or for a load-free exercise. */
    fun forExercise(weights: EquipmentWeights, place: TrainingPlace?, exercise: Exercise): LoadLadder? {
        if (place == null || !ProgressionDefaults.carriesLoad(exercise)) return null
        return of(weights.at(place), exercise.equipment, ProgressionDefaults.implementsFor(exercise))
    }

    /**
     * With [fallBackToOne] an exercise that needs more implements than any size has falls back to
     * one at a time (better than the fixed steps); without it — the AI's pair lists (P29.9) — such
     * a ladder is `null`, so no pair is claimed that the owner cannot make.
     */
    fun of(weights: PlaceWeights, equipment: Equipment, implements: Int, fallBackToOne: Boolean = true): LoadLadder? {
        val one = fallBackToOne && implements > 1
        return when (equipment) {
            Equipment.BARBELL -> weights.barbell?.let(::barbell)
            Equipment.DUMBBELL -> weights.dumbbells?.let { d ->
                val plates = if (d.useBarbellPlates) weights.barbell?.plates.orEmpty() else d.plates
                dumbbells(d, plates, implements) ?: if (one) dumbbells(d, plates, 1) else null
            }
            Equipment.KETTLEBELL -> weights.kettlebells?.let { sized(it, implements, LoadBase.KETTLEBELL) ?: if (one) sized(it, 1, LoadBase.KETTLEBELL) else null }
            Equipment.MEDICINE_BALL -> weights.medicineBalls?.let { sized(it, implements, LoadBase.BALL) ?: if (one) sized(it, 1, LoadBase.BALL) else null }
            Equipment.MACHINE -> weights.machineStepKg?.let { LoadLadder.Stepped(it) }
            Equipment.CABLE -> weights.cableStepKg?.let { LoadLadder.Stepped(it) }
            else -> null
        }
    }

    private fun barbell(b: BarbellWeights): LoadLadder? {
        val sides = perSide(b.plates, perSideDivisor = 2)
        val found = LinkedHashMap<Long, LoadParts>()
        for (bar in b.bars.ifEmpty { listOf(EquipmentWeightsRules.DEFAULT_BAR_KG) }.sortedDescending()) {
            val barG = LoadLadder.grams(bar)
            for ((side, plates) in sides) offer(found, barG + 2 * side, LoadParts(LoadBase.BAR, bar, plates))
        }
        return found.takeIf { it.isNotEmpty() }?.let { LoadLadder.Discrete(it) }
    }

    private fun dumbbells(d: DumbbellWeights, plates: List<WeightCount>, implements: Int): LoadLadder? {
        val found = LinkedHashMap<Long, LoadParts>()
        d.fixed.filter { it.count >= implements }.forEach {
            offer(found, LoadLadder.grams(it.kg), LoadParts(LoadBase.DUMBBELL, it.kg))
        }
        val usable = d.handles.filter { it.count >= implements }
        if (usable.isNotEmpty()) {
            val sides = perSide(plates, perSideDivisor = 2 * implements)
            for (handle in usable.sortedByDescending { it.kg }) {
                val handleG = LoadLadder.grams(handle.kg)
                for ((side, list) in sides) offer(found, handleG + 2 * side, LoadParts(LoadBase.HANDLE, handle.kg, list))
            }
        }
        return found.takeIf { it.isNotEmpty() }?.let { LoadLadder.Discrete(it) }
    }

    private fun sized(list: List<WeightCount>, implements: Int, base: LoadBase): LoadLadder? {
        val found = LinkedHashMap<Long, LoadParts>()
        list.filter { it.count >= implements }.forEach { offer(found, LoadLadder.grams(it.kg), LoadParts(base, it.kg)) }
        return found.takeIf { it.isNotEmpty() }?.let { LoadLadder.Discrete(it) }
    }

    /** Keeps [parts] for [grams] unless a way with no more plates is already known. */
    private fun offer(found: MutableMap<Long, LoadParts>, grams: Long, parts: LoadParts) {
        val known = found[grams]
        if (known == null || parts.perSide.size < known.perSide.size) found[grams] = parts
    }

    /**
     * Every per-side total the plates allow (grams → plates, heaviest first, fewest plates),
     * each weight at most `count / perSideDivisor` times. Starts with the empty side (0 g).
     */
    private fun perSide(plates: List<WeightCount>, perSideDivisor: Int): Map<Long, List<Double>> {
        val maxSide = LoadLadder.grams(MAX_SIDE_KG)
        var sums: Map<Long, List<Double>> = linkedMapOf(0L to emptyList())
        val byWeight = plates.groupBy { LoadLadder.grams(it.kg) }
            .mapValues { (_, same) -> same.sumOf { it.count } / perSideDivisor }
            .filter { (g, n) -> g > 0 && n > 0 }
            .toList()
            .sortedByDescending { it.first }
        for ((plateG, most) in byWeight) {
            val next = LinkedHashMap(sums)
            val plateKg = LoadLadder.kg(plateG)
            for ((sum, list) in sums) {
                for (k in 1..most) {
                    val total = sum + k * plateG
                    if (total > maxSide) break
                    val candidate = list + List(k) { plateKg }
                    val known = next[total]
                    if (known == null) {
                        if (next.size < MAX_SUMS) next[total] = candidate
                    } else if (candidate.size < known.size) {
                        next[total] = candidate
                    }
                }
            }
            sums = next
        }
        return sums
    }
}
