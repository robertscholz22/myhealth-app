package com.myhealth.ui.nutrition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.di.OffLookup
import com.myhealth.di.ScanMessages
import com.myhealth.domain.engine.nutrition.MealMath
import com.myhealth.domain.engine.nutrition.MealQuantity
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.MealItemInput
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.QuickAddInput
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.ui.camera.DraftStore
import com.myhealth.ui.camera.ScanDraft
import com.myhealth.ui.common.UiMessage
import com.myhealth.ui.meals.TemplateRow
import com.myhealth.ui.meals.templateRow
import com.myhealth.ui.meals.templateTotals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val LIST_LIMIT = 100
private const val SEARCH_DEBOUNCE_MS = 250L

/**
 * Backs [AddFoodScreen] (PLAN §4.2 Add food, P4.6, Plan 03): Recents/Favorites/Search/Templates/
 * Quick-add, multi-item basket logging, last-used quantity prefill, and Open Food Facts search.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class AddFoodViewModel(
    private val day: Long,
    private val slot: MealSlot,
    private val mealRepo: MealRepository,
    private val ingredientRepo: IngredientRepository,
    private val offLookup: OffLookup? = null,
    private val draftStore: DraftStore? = null,
) : ViewModel() {

    private val tab = MutableStateFlow(AddFoodTab.RECENTS)
    private val query = MutableStateFlow("")
    private val templateQuery = MutableStateFlow("")
    private val editor = MutableStateFlow(Editor())
    private val basket = MutableStateFlow<List<BasketEntry>>(emptyList())
    private val quickAdd = MutableStateFlow(QuickAddDraft())
    private val offState = MutableStateFlow(OffSearchState())
    private var nextBasketId = 1L

    private val ingredients: Flow<List<Ingredient>> = combine(
        tab,
        query.debounce(SEARCH_DEBOUNCE_MS).distinctUntilChanged(),
    ) { current, q -> current to q }
        .flatMapLatest { (current, q) ->
            when (current) {
                AddFoodTab.RECENTS -> ingredientRepo.observeRecent(LIST_LIMIT)
                AddFoodTab.FAVORITES -> ingredientRepo.observeFavorites()
                AddFoodTab.SEARCH -> ingredientRepo.search(q, LIST_LIMIT)
                AddFoodTab.TEMPLATES, AddFoodTab.QUICK_ADD, AddFoodTab.SCAN -> flowOf(emptyList())
            }
        }

    private val templates: Flow<List<TemplateRow>> = combine(
        tab,
        templateQuery,
    ) { current, tq -> current to tq }.flatMapLatest { (current, tq) ->
        if (current != AddFoodTab.TEMPLATES) {
            flowOf(emptyList())
        } else {
            mealRepo.observeTemplates().map { all ->
                val filtered = if (tq.isBlank()) {
                    all
                } else {
                    all.filter { it.name.contains(tq.trim(), ignoreCase = true) }
                }
                val ids = filtered.flatMap { tpl -> tpl.items.map { it.ingredientId } }.distinct()
                val resolved = if (ids.isEmpty()) emptyMap() else ingredientRepo.getByIds(ids).associateBy { it.id }
                filtered.map { templateRow(it, resolved) }
            }
        }
    }

    private val extras = combine(basket, quickAdd, offState, templateQuery) { b, qa, off, tq ->
        Extras(b, qa, off, tq)
    }

    val state: StateFlow<AddFoodUiState> =
        combine(tab, query, ingredients, templates, editor, extras) { values ->
            @Suppress("UNCHECKED_CAST")
            val current = values[0] as AddFoodTab
            val q = values[1] as String
            @Suppress("UNCHECKED_CAST")
            val list = values[2] as List<Ingredient>
            @Suppress("UNCHECKED_CAST")
            val tpl = values[3] as List<TemplateRow>
            val edit = values[4] as Editor
            val extra = values[5] as Extras
            AddFoodUiState(
                day = day,
                slot = slot,
                tab = current,
                query = q,
                templateQuery = extra.templateQuery,
                ingredients = list,
                templates = tpl,
                offResults = extra.off.results,
                offSearching = extra.off.searching,
                offSearchedQuery = extra.off.searchedQuery,
                offError = extra.off.error,
                basket = extra.basket,
                quickAdd = extra.quickAdd,
                selected = edit.selected,
                quantity = edit.quantity,
                unit = edit.unit,
                isSaving = edit.isSaving,
                message = edit.message,
                added = edit.added,
                pendingTemplate = edit.template,
                templateServings = edit.templateServings,
                templateTotals = edit.templateTotals,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            AddFoodUiState(day = day, slot = slot),
        )

    fun setTab(value: AddFoodTab) {
        tab.value = value
    }

    fun setQuery(value: String) {
        query.value = value
        if (offState.value.searchedQuery != null && value.trim() != offState.value.searchedQuery) {
            offState.value = OffSearchState()
        }
    }

    fun setTemplateQuery(value: String) {
        templateQuery.value = value
    }

    fun stageOffDraft(draft: ScanDraft) {
        draftStore?.put(draft)
    }

    /** Plan 03 Task 3.4: searches Open Food Facts by text for the current [query]. */
    fun searchOpenFoodFacts() {
        val lookup = offLookup ?: return
        val q = query.value.trim()
        if (q.length < 2) return
        viewModelScope.launch {
            offState.value = OffSearchState(searching = true, searchedQuery = q)
            when (val res = lookup.search(q)) {
                is Outcome.Ok -> offState.value = OffSearchState(
                    results = res.value,
                    searching = false,
                    searchedQuery = q,
                )
                is Outcome.Err -> offState.value = OffSearchState(
                    results = emptyList(),
                    searching = false,
                    searchedQuery = q,
                    error = ScanMessages.of(res.error),
                )
            }
        }
    }

    /**
     * Opens the quantity editor pre-filled with the ingredient's last-used quantity/unit
     * (Plan 03 Task 3.2), falling back to its natural default unit and amount.
     */
    fun select(ingredient: Ingredient) {
        val unit = defaultUnitFor(ingredient)
        val defaultQty = when (unit) {
            QuantityUnit.G, QuantityUnit.ML -> 100.0
            QuantityUnit.PIECE, QuantityUnit.SERVING -> 1.0
        }
        editor.value = Editor(selected = ingredient, quantity = defaultQty, unit = unit)
        viewModelScope.launch {
            val last = mealRepo.lastLoggedQuantity(ingredient.id) ?: return@launch
            val valid = validUnitsFor(ingredient.basis, ingredient)
            if (last.second in valid && last.first > 0.0) {
                editor.update { current ->
                    // Only apply if the user hasn't switched away or already edited the amount.
                    if (current.selected?.id == ingredient.id && current.quantity == defaultQty && current.unit == unit) {
                        current.copy(quantity = last.first, unit = last.second)
                    } else {
                        current
                    }
                }
            }
        }
    }

    /** Plan 01: opens [QuantityEditor] directly after scanning or creating an ingredient. */
    fun selectById(ingredientId: Long) {
        viewModelScope.launch {
            ingredientRepo.getById(ingredientId)?.let(::select)
        }
    }

    /** Menu Redesign: opens log-servings dialog for a meal template created inline. */
    fun openTemplateById(templateId: Long) {
        viewModelScope.launch {
            mealRepo.getTemplate(templateId)?.let { tpl ->
                tab.value = AddFoodTab.TEMPLATES
                openTemplate(tpl)
            }
        }
    }

    fun setQuantity(value: Double?) {
        editor.update { it.copy(quantity = value) }
    }

    fun setUnit(value: QuantityUnit) {
        editor.update { it.copy(unit = value) }
    }

    fun applyChip(chip: QuickChip) {
        editor.update { it.copy(quantity = chip.quantity, unit = chip.unit) }
    }

    fun cancelSelection() {
        editor.value = Editor()
    }

    /** Plan 03 Task 3.2: appends the current item to the basket and stays on [AddFoodScreen]. */
    fun addToBasket() {
        val current = editor.value
        val ingredient = current.selected ?: return
        val quantity = current.quantity
        if (quantity == null || quantity <= 0.0) {
            editor.update { it.copy(message = UiMessage.of(Res.string.quantity_error_zero)) }
            return
        }
        val totals = MealMath.nutrientsFor(MealQuantity(quantity, current.unit), ingredient).totals
        val entry = BasketEntry(
            id = nextBasketId++,
            ingredient = ingredient,
            quantity = quantity,
            unit = current.unit,
            totals = totals,
        )
        basket.update { it + entry }
        editor.value = Editor()
    }

    fun removeFromBasket(entryId: Long) {
        basket.update { list -> list.filterNot { it.id == entryId } }
    }

    /** Logs all staged basket items in a single [MealRepository.logMeal] call. */
    fun logBasket() {
        val items = basket.value
        if (items.isEmpty()) return
        viewModelScope.launch {
            editor.update { it.copy(isSaving = true, message = null) }
            val result = mealRepo.logMeal(
                day = day,
                slot = slot,
                items = items.map { MealItemInput(it.ingredient.id, it.quantity, it.unit) },
                name = if (items.size == 1) items.single().ingredient.name else null,
            )
            editor.update {
                when (result) {
                    is Outcome.Ok -> {
                        basket.value = emptyList()
                        it.copy(isSaving = false, added = true)
                    }
                    is Outcome.Err -> it.copy(isSaving = false, message = UiMessage.of(Res.string.addfood_error_add_failed))
                }
            }
        }
    }

    /**
     * Fast path from [QuantityEditor]: logs the current item (plus any already-staged basket items)
     * in a single [MealLog] and closes the screen.
     */
    fun add() {
        val current = editor.value
        val ingredient = current.selected ?: return
        val quantity = current.quantity
        if (quantity == null || quantity <= 0.0) {
            editor.update { it.copy(message = UiMessage.of(Res.string.quantity_error_zero)) }
            return
        }
        val staged = basket.value
        val inputs = staged.map { MealItemInput(it.ingredient.id, it.quantity, it.unit) } +
            MealItemInput(ingredient.id, quantity, current.unit)
        val mealName = if (inputs.size == 1) ingredient.name else null
        viewModelScope.launch {
            editor.update { it.copy(isSaving = true, message = null) }
            val result = mealRepo.logMeal(
                day = day,
                slot = slot,
                items = inputs,
                name = mealName,
            )
            editor.update {
                when (result) {
                    is Outcome.Ok -> {
                        basket.value = emptyList()
                        it.copy(isSaving = false, added = true)
                    }
                    is Outcome.Err -> it.copy(isSaving = false, message = UiMessage.of(Res.string.addfood_error_add_failed))
                }
            }
        }
    }

    // ---- Quick add (Plan 03 Task 3.1) -----------------------------------------------------------

    fun updateQuickAdd(transform: (QuickAddDraft) -> QuickAddDraft) {
        quickAdd.update(transform)
    }

    fun logQuickAdd() {
        val draft = quickAdd.value
        if (draft.name.isBlank()) {
            editor.update { it.copy(message = UiMessage.of(Res.string.addfood_quick_error_name)) }
            return
        }
        val kcal = draft.kcal
        if (kcal == null || kcal < 0.0) {
            editor.update { it.copy(message = UiMessage.of(Res.string.addfood_quick_error_kcal)) }
            return
        }
        viewModelScope.launch {
            editor.update { it.copy(isSaving = true, message = null) }
            val result = mealRepo.logQuickAdd(
                day = day,
                slot = slot,
                input = QuickAddInput(
                    name = draft.name.trim(),
                    kcal = kcal,
                    proteinG = (draft.proteinG ?: 0.0).coerceAtLeast(0.0),
                    carbsG = (draft.carbsG ?: 0.0).coerceAtLeast(0.0),
                    fatG = (draft.fatG ?: 0.0).coerceAtLeast(0.0),
                    note = draft.note.trim().ifBlank { null },
                ),
            )
            editor.update {
                when (result) {
                    is Outcome.Ok -> it.copy(isSaving = false, added = true)
                    is Outcome.Err -> it.copy(isSaving = false, message = UiMessage.of(Res.string.addfood_error_add_failed))
                }
            }
        }
    }

    // ---- Templates ------------------------------------------------------------------------------

    fun openTemplate(template: MealTemplate) {
        editor.value = Editor(template = template)
        viewModelScope.launch {
            val ingredients = ingredientRepo.getByIds(template.items.map { it.ingredientId }.distinct())
            val totals = templateTotals(template.items, ingredients.associateBy { it.id })
            editor.update { if (it.template?.id == template.id) it.copy(templateTotals = totals) else it }
        }
    }

    fun setTemplateServings(value: Double?) {
        editor.update { it.copy(templateServings = value) }
    }

    fun cancelTemplate() {
        editor.value = Editor()
    }

    fun logTemplate() {
        val current = editor.value
        val template = current.template ?: return
        val servings = current.templateServings?.takeIf { it > 0.0 } ?: return
        viewModelScope.launch {
            editor.update { it.copy(isSaving = true, message = null) }
            val result = mealRepo.logTemplate(template.id, day, slot, servings)
            editor.update {
                when (result) {
                    is Outcome.Ok -> it.copy(isSaving = false, added = true)
                    is Outcome.Err -> it.copy(
                        isSaving = false,
                        template = null,
                        message = UiMessage.of(Res.string.addfood_error_log_template_failed),
                    )
                }
            }
        }
    }

    fun consumeMessage() {
        editor.update { it.copy(message = null) }
    }

    private data class OffSearchState(
        val results: List<ScanDraft> = emptyList(),
        val searching: Boolean = false,
        val searchedQuery: String? = null,
        val error: String? = null,
    )

    private data class Extras(
        val basket: List<BasketEntry>,
        val quickAdd: QuickAddDraft,
        val off: OffSearchState,
        val templateQuery: String,
    )

    private data class Editor(
        val selected: Ingredient? = null,
        val quantity: Double? = null,
        val unit: QuantityUnit = QuantityUnit.G,
        val isSaving: Boolean = false,
        val message: UiMessage? = null,
        val added: Boolean = false,
        val template: MealTemplate? = null,
        val templateServings: Double? = 1.0,
        val templateTotals: MacroTotals? = null,
    )
}
