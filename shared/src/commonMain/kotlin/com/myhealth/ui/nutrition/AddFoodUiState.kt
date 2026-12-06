package com.myhealth.ui.nutrition

import androidx.compose.runtime.Composable
import com.myhealth.domain.engine.nutrition.MealMath
import com.myhealth.domain.engine.nutrition.MealQuantity
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.resources.*
import com.myhealth.ui.camera.ScanDraft
import com.myhealth.ui.common.UiMessage
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.meals.TemplateRow
import com.myhealth.ui.meals.servingsPreview

/** The Add-food tabs of §4.2 + Plan 03 Quick Add; `SCAN` navigates out to `ScanRoute` (P4.8). */
enum class AddFoodTab { RECENTS, FAVORITES, SEARCH, TEMPLATES, QUICK_ADD, SCAN }

@Composable
fun AddFoodTab.label(): String = when (this) {
    AddFoodTab.RECENTS -> stringResource(Res.string.addfood_tab_recents)
    AddFoodTab.FAVORITES -> stringResource(Res.string.addfood_tab_favorites)
    AddFoodTab.SEARCH -> stringResource(Res.string.addfood_tab_search)
    AddFoodTab.TEMPLATES -> stringResource(Res.string.addfood_tab_templates)
    AddFoodTab.QUICK_ADD -> stringResource(Res.string.addfood_tab_quick_add)
    AddFoodTab.SCAN -> stringResource(Res.string.addfood_tab_scan)
}

/** Display label for a logged quantity's unit (§2.1 `QuantityUnit`). */
fun QuantityUnit.label(): String = when (this) {
    QuantityUnit.G -> "g"
    QuantityUnit.ML -> "ml"
    QuantityUnit.PIECE -> "piece"
    QuantityUnit.SERVING -> "serving"
}

/** A one-tap quantity preset in [QuantityEditor] (§4.2 Add food: "quick-add chips"). */
data class QuickChip(val label: String, val quantity: Double, val unit: QuantityUnit)

/** One staged item in the multi-item basket on [AddFoodScreen] (Plan 03, Task 3.2). */
data class BasketEntry(
    val id: Long,
    val ingredient: Ingredient,
    val quantity: Double,
    val unit: QuantityUnit,
    val totals: MacroTotals,
)

/** Form state for the Quick-Add tab (Plan 03, Task 3.1). */
data class QuickAddDraft(
    val name: String = "",
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val note: String = "",
)

/** ViewModel state for [AddFoodScreen] (PLAN §4.2 Add food, P4.6, Plan 03). */
data class AddFoodUiState(
    val day: Long,
    val slot: MealSlot,
    val tab: AddFoodTab = AddFoodTab.RECENTS,
    val query: String = "",
    val templateQuery: String = "",
    val ingredients: List<Ingredient> = emptyList(),
    val templates: List<TemplateRow> = emptyList(),
    /** Online Open Food Facts results for the current [query] (Plan 03 Task 3.4). */
    val offResults: List<ScanDraft> = emptyList(),
    val offSearching: Boolean = false,
    val offSearchedQuery: String? = null,
    val offError: String? = null,
    /** Multi-item staging basket (Plan 03 Task 3.2). */
    val basket: List<BasketEntry> = emptyList(),
    /** Ad-hoc quick-add form (Plan 03 Task 3.1). */
    val quickAdd: QuickAddDraft = QuickAddDraft(),
    /** Non-null while the [QuantityEditor] for this ingredient is open. */
    val selected: Ingredient? = null,
    val quantity: Double? = null,
    val unit: QuantityUnit = QuantityUnit.G,
    val isSaving: Boolean = false,
    val message: UiMessage? = null,
    /** One-shot: the screen pops back once this flips to `true`. */
    val added: Boolean = false,
    /** P24: non-null while the "how many servings" dialog for this template is open. */
    val pendingTemplate: MealTemplate? = null,
    val templateServings: Double? = 1.0,
    /** The pending template's whole-recipe totals, once its ingredients are resolved. */
    val templateTotals: MacroTotals? = null,
) {
    /** Live totals of the servings about to be logged from [pendingTemplate]. */
    val templatePreview: MacroTotals?
        get() {
            val template = pendingTemplate ?: return null
            val whole = templateTotals ?: return null
            return servingsPreview(whole, made = template.servings, eaten = templateServings)
        }

    val validUnits: List<QuantityUnit>
        get() = selected?.let { validUnitsFor(it.basis, it) } ?: listOf(QuantityUnit.G)

    val quickChips: List<QuickChip>
        get() = selected?.let { quickChipsFor(it, unit) } ?: emptyList()

    /** Live macro preview of the pending item (§4.2), or `null` until a quantity is typed. */
    val preview: MacroTotals?
        get() {
            val ingredient = selected ?: return null
            val amount = quantity ?: return null
            return MealMath.nutrientsFor(MealQuantity(amount, unit), ingredient).totals
        }

    val basketTotals: MacroTotals
        get() = basket.fold(MacroTotals.ZERO) { acc, item -> acc + item.totals }

    val canAdd: Boolean get() = selected != null && (quantity ?: 0.0) > 0.0 && !isSaving

    val canLogQuickAdd: Boolean
        get() = quickAdd.name.isNotBlank() && (quickAdd.kcal ?: -1.0) >= 0.0 && !isSaving
}

/**
 * The units that make sense for an ingredient priced on [basis] (§3.7 / §4.2 Add food).
 */
fun validUnitsFor(basis: MeasureBasis, ingredient: Ingredient): List<QuantityUnit> {
    val units = mutableListOf<QuantityUnit>()
    when (basis) {
        MeasureBasis.PER_100G -> units += QuantityUnit.G
        MeasureBasis.PER_100ML -> units += QuantityUnit.ML
        MeasureBasis.PER_PIECE -> {
            units += QuantityUnit.PIECE
            if (ingredient.pieceGrams != null) units += QuantityUnit.G
        }
    }
    if (basis != MeasureBasis.PER_PIECE && ingredient.pieceGrams != null) units += QuantityUnit.PIECE
    if (ingredient.servingGrams != null) units += QuantityUnit.SERVING
    return units
}

/**
 * Quick-add chips for [ingredient] (§4.2 Add food + Plan 03 fraction chips):
 * 100 g / 100 ml of the basis' mass unit, one serving when `servingGrams` is known, one piece
 * when `pieceGrams` is known, plus `0.5× / 1× / 1.5× / 2×` presets when [activeUnit] is `PIECE`
 * or `SERVING`.
 */
fun quickChipsFor(ingredient: Ingredient, activeUnit: QuantityUnit? = null): List<QuickChip> {
    val units = validUnitsFor(ingredient.basis, ingredient)
    val chips = mutableListOf<QuickChip>()
    when {
        QuantityUnit.ML in units -> chips += QuickChip("100 ml", 100.0, QuantityUnit.ML)
        QuantityUnit.G in units -> chips += QuickChip("100 g", 100.0, QuantityUnit.G)
    }
    ingredient.servingGrams?.let { grams ->
        val label = ingredient.servingLabel?.takeIf { it.isNotBlank() }
            ?: "1 serving (${formatGrams(grams)} g)"
        chips += QuickChip(label, 1.0, QuantityUnit.SERVING)
    }
    if (ingredient.pieceGrams != null) chips += QuickChip("1 piece", 1.0, QuantityUnit.PIECE)
    if (activeUnit == QuantityUnit.PIECE || activeUnit == QuantityUnit.SERVING) {
        chips += QuickChip("0.5×", 0.5, activeUnit)
        chips += QuickChip("1.5×", 1.5, activeUnit)
        chips += QuickChip("2×", 2.0, activeUnit)
    }
    return chips
}

/** The unit an ingredient is most likely logged in — the first valid one for its basis. */
fun defaultUnitFor(ingredient: Ingredient): QuantityUnit =
    validUnitsFor(ingredient.basis, ingredient).first()

private fun formatGrams(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else fmtDecimal(value, 1)
