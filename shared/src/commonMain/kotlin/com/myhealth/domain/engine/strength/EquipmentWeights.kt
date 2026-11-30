package com.myhealth.domain.engine.strength

import com.myhealth.domain.model.TrainingPlace
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/**
 * "My weights" (PLAN §P29, DB v15): the plates, bars, dumbbells and kettlebells the owner has,
 * per [TrainingPlace]. Stored as JSON in `profile.equipmentWeightsJson`.
 *
 * **A missing section means no limit**: that kind of equipment keeps the fixed step of
 * [ProgressionDefaults.incrementKg], exactly as before P29. A profile without the blob therefore
 * behaves byte-identically to 0.13.0.
 */
@Serializable
data class EquipmentWeights(
    val home: PlaceWeights = PlaceWeights(),
    val gym: PlaceWeights = PlaceWeights(),
) {
    fun at(place: TrainingPlace): PlaceWeights = when (place) {
        TrainingPlace.HOME -> home
        TrainingPlace.GYM -> gym
    }

    fun with(place: TrainingPlace, weights: PlaceWeights): EquipmentWeights = when (place) {
        TrainingPlace.HOME -> copy(home = weights)
        TrainingPlace.GYM -> copy(gym = weights)
    }

    val isEmpty: Boolean get() = home.isEmpty && gym.isEmpty
}

/** One place's weights; every section is optional (`null` = no limit for that kind). */
@Serializable
data class PlaceWeights(
    val barbell: BarbellWeights? = null,
    val dumbbells: DumbbellWeights? = null,
    val kettlebells: List<WeightCount>? = null,
    val medicineBalls: List<WeightCount>? = null,
    /** The weight-stack step of the machines, e.g. 5.0; `null` = the fixed 2.5 kg step. */
    val machineStepKg: Double? = null,
    val cableStepKg: Double? = null,
) {
    val isEmpty: Boolean
        get() = barbell == null && dumbbells == null && kettlebells == null && medicineBalls == null &&
            machineStepKg == null && cableStepKg == null
}

/** [count] pieces of [kg] each — plates, dumbbells, kettlebells, handles. */
@Serializable
data class WeightCount(val kg: Double, val count: Int)

/** Bars (an empty list means one 20 kg bar) and the plates that go on them, counted as pieces. */
@Serializable
data class BarbellWeights(
    val bars: List<Double> = emptyList(),
    val plates: List<WeightCount> = emptyList(),
)

/**
 * Fixed dumbbells ([fixed], counted as single dumbbells — a pair of 10s is `10 × 2`) and/or
 * adjustable handles with their plates. [useBarbellPlates] loads the handles with the barbell's
 * plates instead of [plates] (one set of 30 mm plates shared by both).
 */
@Serializable
data class DumbbellWeights(
    val fixed: List<WeightCount> = emptyList(),
    val handles: List<WeightCount> = emptyList(),
    val plates: List<WeightCount> = emptyList(),
    val useBarbellPlates: Boolean = false,
)

/**
 * The limits and the clean-up of [PlaceWeights]. [problem] is what the AI planner and the
 * settings screen refuse with; [normalise] is what is stored (rounded to grams, the same weight
 * merged into one entry, sorted light to heavy).
 */
object EquipmentWeightsRules {
    const val MIN_KG: Double = 0.25
    const val MAX_KG: Double = 200.0
    const val MAX_COUNT: Int = 20
    const val MAX_ENTRIES: Int = 20
    const val MIN_STEP_KG: Double = 0.25
    const val MAX_STEP_KG: Double = 25.0
    const val DEFAULT_BAR_KG: Double = 20.0

    /** The first thing wrong with [weights], in plain English, or `null` when it is fine. */
    fun problem(weights: PlaceWeights): String? {
        weights.barbell?.let { b ->
            if (b.bars.size > MAX_ENTRIES) return "barbell.bars: at most $MAX_ENTRIES bars."
            b.bars.firstOrNull { !kgOk(it) }?.let { return "barbell.bars: $it kg is outside $MIN_KG–$MAX_KG kg." }
            listProblem("barbell.plates", b.plates)?.let { return it }
        }
        weights.dumbbells?.let { d ->
            listProblem("dumbbells.fixed", d.fixed)?.let { return it }
            listProblem("dumbbells.handles", d.handles)?.let { return it }
            listProblem("dumbbells.plates", d.plates)?.let { return it }
        }
        weights.kettlebells?.let { k -> listProblem("kettlebells", k)?.let { return it } }
        weights.medicineBalls?.let { m -> listProblem("medicineBalls", m)?.let { return it } }
        weights.machineStepKg?.let { if (!stepOk(it)) return "machineStepKg must be $MIN_STEP_KG–$MAX_STEP_KG kg." }
        weights.cableStepKg?.let { if (!stepOk(it)) return "cableStepKg must be $MIN_STEP_KG–$MAX_STEP_KG kg." }
        return null
    }

    /** [weights] as stored: grams precision, duplicates merged, light to heavy. */
    fun normalise(weights: PlaceWeights): PlaceWeights = PlaceWeights(
        barbell = weights.barbell?.let { b ->
            BarbellWeights(bars = b.bars.map(::grams).distinct().sorted(), plates = merge(b.plates))
        },
        dumbbells = weights.dumbbells?.let { d ->
            DumbbellWeights(
                fixed = merge(d.fixed),
                handles = merge(d.handles),
                plates = if (d.useBarbellPlates) emptyList() else merge(d.plates),
                useBarbellPlates = d.useBarbellPlates,
            )
        },
        kettlebells = weights.kettlebells?.let(::merge),
        medicineBalls = weights.medicineBalls?.let(::merge),
        machineStepKg = weights.machineStepKg?.let(::grams),
        cableStepKg = weights.cableStepKg?.let(::grams),
    )

    /**
     * What a stored blob is read as: entries outside the limits are dropped one by one (never the
     * whole blob), counts are clamped, then [normalise]. A downgrade or a hand-edited backup can
     * therefore never crash the progression.
     */
    fun lenient(weights: PlaceWeights): PlaceWeights = normalise(
        PlaceWeights(
            barbell = weights.barbell?.let { b ->
                BarbellWeights(bars = b.bars.filter(::kgOk).take(MAX_ENTRIES), plates = clean(b.plates))
            },
            dumbbells = weights.dumbbells?.let { d ->
                d.copy(fixed = clean(d.fixed), handles = clean(d.handles), plates = clean(d.plates))
            },
            kettlebells = weights.kettlebells?.let(::clean),
            medicineBalls = weights.medicineBalls?.let(::clean),
            machineStepKg = weights.machineStepKg?.takeIf(::stepOk),
            cableStepKg = weights.cableStepKg?.takeIf(::stepOk),
        ),
    )

    private fun listProblem(field: String, list: List<WeightCount>): String? {
        if (list.size > MAX_ENTRIES) return "$field: at most $MAX_ENTRIES entries."
        list.firstOrNull { !kgOk(it.kg) }?.let { return "$field: ${it.kg} kg is outside $MIN_KG–$MAX_KG kg." }
        list.firstOrNull { it.count !in 1..MAX_COUNT }?.let { return "$field: count must be 1–$MAX_COUNT (got ${it.count})." }
        return null
    }

    private fun clean(list: List<WeightCount>): List<WeightCount> =
        list.filter { kgOk(it.kg) && it.count >= 1 }.map { it.copy(count = it.count.coerceAtMost(MAX_COUNT)) }
            .take(MAX_ENTRIES)

    private fun merge(list: List<WeightCount>): List<WeightCount> =
        list.groupBy { grams(it.kg) }
            .map { (kg, same) -> WeightCount(kg, same.sumOf { it.count }.coerceAtMost(MAX_COUNT)) }
            .sortedBy { it.kg }

    private fun kgOk(kg: Double): Boolean = !kg.isNaN() && kg in MIN_KG..MAX_KG
    private fun stepOk(kg: Double): Boolean = !kg.isNaN() && kg in MIN_STEP_KG..MAX_STEP_KG

    /** [kg] rounded to whole grams — what every comparison and the solver work in. */
    fun grams(kg: Double): Double = (kg * 1000.0).roundToLong() / 1000.0
}

/**
 * `profile.equipmentWeightsJson` ⇄ [EquipmentWeights]. A missing or broken blob is "no weights
 * entered" ([EquipmentWeights] with both places empty), never an error — the same stance as
 * [EquipmentSetCodec]. Every place is read through [EquipmentWeightsRules.lenient].
 */
object EquipmentWeightsCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    fun decode(raw: String?): EquipmentWeights {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return EquipmentWeights()
        val parsed = runCatching { json.decodeFromString(EquipmentWeights.serializer(), text) }.getOrNull()
            ?: return EquipmentWeights()
        return EquipmentWeights(
            home = EquipmentWeightsRules.lenient(parsed.home),
            gym = EquipmentWeightsRules.lenient(parsed.gym),
        )
    }

    /** The blob to store; nothing entered at either place is `null`. */
    fun encode(weights: EquipmentWeights): String? {
        val clean = EquipmentWeights(
            home = EquipmentWeightsRules.normalise(weights.home),
            gym = EquipmentWeightsRules.normalise(weights.gym),
        )
        if (clean.isEmpty) return null
        return json.encodeToString(EquipmentWeights.serializer(), clean)
    }

    /** One place as JSON — the AI snapshot and the undo record use it. */
    fun encodePlace(weights: PlaceWeights): String =
        json.encodeToString(PlaceWeights.serializer(), EquipmentWeightsRules.normalise(weights))

    fun decodePlace(raw: String): PlaceWeights? =
        runCatching { json.decodeFromString(PlaceWeights.serializer(), raw) }.getOrNull()
            ?.let(EquipmentWeightsRules::lenient)
}
