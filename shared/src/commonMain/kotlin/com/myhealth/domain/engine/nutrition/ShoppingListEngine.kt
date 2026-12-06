package com.myhealth.domain.engine.nutrition

import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.domain.model.QuantityUnit

/** One aggregated grocery line produced by [ShoppingListEngine]. */
data class ShoppingListItem(
    val ingredientId: Long,
    val name: String,
    val quantity: Double,
    val unit: QuantityUnit,
)

/**
 * Pure aggregator that turns planned meal templates (with serving counts) into a combined
 * shopping list (Plan 03, Task 3.6).
 *
 * When the same ingredient appears in multiple compatible units (e.g. `G` and `SERVING` on an
 * ingredient with a known `servingGrams`), quantities are normalized into the ingredient's base
 * mass/volume unit (`G` or `ML`) so they merge cleanly into one line.
 */
object ShoppingListEngine {

    /**
     * @param selections pairs of `(template, servingsToMake)`. Entries with `servings <= 0` are ignored.
     * @param ingredients lookup map of referenced ingredients.
     */
    fun aggregateTemplates(
        selections: List<Pair<MealTemplate, Double>>,
        ingredients: Map<Long, Ingredient>,
    ): List<ShoppingListItem> {
        // First collect scaled raw (ingredientId, quantity, unit) entries.
        val raw = mutableListOf<Triple<Long, Double, QuantityUnit>>()
        for ((template, servings) in selections) {
            if (servings <= 0.0) continue
            val factor = MealMath.servingFactor(eaten = servings, made = template.servings)
            for (item in template.items) {
                val qty = item.quantity * factor
                if (qty > 0.0) raw += Triple(item.ingredientId, qty, item.unit)
            }
        }
        if (raw.isEmpty()) return emptyList()

        // Group by ingredientId; if all entries for an ingredient share one unit, sum directly.
        // If mixed units occur, try converting each to the ingredient's mass/volume unit.
        val grouped = raw.groupBy { it.first }
        val result = mutableListOf<ShoppingListItem>()
        for ((ingredientId, entries) in grouped) {
            val ingredient = ingredients[ingredientId]
            val name = ingredient?.name ?: "#$ingredientId"
            val distinctUnits = entries.map { it.third }.distinct()
            if (distinctUnits.size == 1) {
                result += ShoppingListItem(
                    ingredientId = ingredientId,
                    name = name,
                    quantity = entries.sumOf { it.second },
                    unit = distinctUnits.single(),
                )
            } else {
                val baseUnit = when (ingredient?.basis) {
                    MeasureBasis.PER_100ML -> QuantityUnit.ML
                    else -> QuantityUnit.G
                }
                val buckets = LinkedHashMap<QuantityUnit, Double>()
                for ((_, qty, unit) in entries) {
                    val converted = convertToBase(qty, unit, baseUnit, ingredient)
                    if (converted != null) {
                        buckets[baseUnit] = (buckets[baseUnit] ?: 0.0) + converted
                    } else {
                        buckets[unit] = (buckets[unit] ?: 0.0) + qty
                    }
                }
                buckets.forEach { (unit, total) ->
                    result += ShoppingListItem(
                        ingredientId = ingredientId,
                        name = name,
                        quantity = total,
                        unit = unit,
                    )
                }
            }
        }
        return result.sortedWith(compareBy({ it.name.lowercase() }, { it.unit.ordinal }))
    }

    private fun convertToBase(
        quantity: Double,
        unit: QuantityUnit,
        baseUnit: QuantityUnit,
        ingredient: Ingredient?,
    ): Double? {
        if (unit == baseUnit) return quantity
        if (ingredient == null) return null
        return when (unit) {
            QuantityUnit.G -> if (baseUnit == QuantityUnit.G) quantity else null
            QuantityUnit.ML -> if (baseUnit == QuantityUnit.ML) quantity else null
            QuantityUnit.SERVING -> ingredient.servingGrams?.let { quantity * it }
            QuantityUnit.PIECE -> ingredient.pieceGrams?.let { quantity * it }
        }
    }
}
