package com.myhealth.ui.meals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.engine.nutrition.ShoppingListEngine
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.ui.common.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Backs [MealTemplatesScreen] (PLAN §4.2 Meal templates, P4.4, Plan 03 search & shopping list).
 */
class MealTemplatesViewModel(
    private val mealRepo: MealRepository,
    private val ingredientRepo: IngredientRepository,
    private val clock: PlatformClock,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val dialog = MutableStateFlow<LogNowDialog?>(null)
    private val message = MutableStateFlow<UiMessage?>(null)
    private val shopping = MutableStateFlow(ShoppingState())

    private val loaded = mealRepo.observeTemplates().map { templates ->
        val ids = templates.flatMap { template -> template.items.map { it.ingredientId } }.distinct()
        val ingredients = if (ids.isEmpty()) emptyMap() else ingredientRepo.getByIds(ids).associateBy { it.id }
        LoadedTemplates(
            rows = templates.map { templateRow(it, ingredients) },
            ingredients = ingredients,
        )
    }

    val state: StateFlow<MealTemplatesUiState> =
        combine(loaded, query, dialog, message, shopping) { data, q, logNow, msg, shop ->
            val selections = data.rows.mapNotNull { row ->
                val srv = shop.servings[row.template.id]?.takeIf { it > 0.0 } ?: return@mapNotNull null
                row.template to srv
            }
            val listItems = if (shop.open && selections.isNotEmpty()) {
                ShoppingListEngine.aggregateTemplates(selections, data.ingredients)
            } else {
                emptyList()
            }
            MealTemplatesUiState(
                isLoading = false,
                query = q,
                rows = data.rows,
                shoppingOpen = shop.open,
                shoppingServings = shop.servings,
                shoppingItems = listItems,
                logTemplate = logNow?.template,
                logDay = logNow?.day ?: today(),
                logSlot = logNow?.slot ?: FALLBACK_SLOT,
                logServings = logNow?.servings ?: 1.0,
                message = msg,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MealTemplatesUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun openShoppingList() {
        shopping.update { it.copy(open = true) }
    }

    fun closeShoppingList() {
        shopping.update { it.copy(open = false) }
    }

    fun adjustShoppingServings(templateId: Long, delta: Double) {
        shopping.update { current ->
            val next = ((current.servings[templateId] ?: 0.0) + delta).coerceAtLeast(0.0)
            val map = if (next <= 0.0) current.servings - templateId else current.servings + (templateId to next)
            current.copy(servings = map)
        }
    }

    fun toggleFavorite(template: MealTemplate) {
        viewModelScope.launch {
            mealRepo.upsertTemplate(template.copy(isFavorite = !template.isFavorite))
        }
    }

    /** Opens the "Log now" dialog with today and the template's default slot pre-selected. */
    fun openLogNow(template: MealTemplate) {
        dialog.value = LogNowDialog(template, today(), defaultSlotFor(template))
    }

    fun setLogDay(day: Long) {
        dialog.update { it?.copy(day = day) }
    }

    fun setLogSlot(slot: MealSlot) {
        dialog.update { it?.copy(slot = slot) }
    }

    fun setLogServings(servings: Double?) {
        dialog.update { it?.copy(servings = servings) }
    }

    fun cancelLogNow() {
        dialog.value = null
    }

    fun confirmLogNow() {
        val current = dialog.value ?: return
        val servings = current.servings?.takeIf { it > 0.0 } ?: return
        dialog.value = null
        viewModelScope.launch {
            val result = mealRepo.logTemplate(current.template.id, current.day, current.slot, servings)
            message.value = when (result) {
                is Outcome.Ok -> UiMessage.of(Res.string.mealtpl_logged_now, current.template.name)
                is Outcome.Err -> UiMessage.of(Res.string.mealtpl_error_log_failed)
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun today(): Long = clock.today().toEpochDays()

    private data class LoadedTemplates(
        val rows: List<TemplateRow>,
        val ingredients: Map<Long, Ingredient>,
    )

    private data class ShoppingState(
        val open: Boolean = false,
        val servings: Map<Long, Double> = emptyMap(),
    )

    private data class LogNowDialog(
        val template: MealTemplate,
        val day: Long,
        val slot: MealSlot,
        val servings: Double? = 1.0,
    )
}
