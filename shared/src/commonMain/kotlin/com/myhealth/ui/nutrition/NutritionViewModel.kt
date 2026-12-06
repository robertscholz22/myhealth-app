package com.myhealth.ui.nutrition

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.minuteOfDay
import com.myhealth.data.time.timeZone
import com.myhealth.data.time.today
import com.myhealth.domain.model.MealLog
import com.myhealth.domain.model.MealLogItem
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.model.WaterLog
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val KEY_DAY = "nutrition.day"

/**
 * Backs [NutritionScreen] (PLAN §4.2 Nutrition diary, P4.5, Plan 03).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NutritionViewModel(
    initialDay: Long,
    private val mealRepo: MealRepository,
    private val nutritionRepo: NutritionRepository,
    private val ingredientRepo: IngredientRepository,
    private val clock: PlatformClock,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val dayFlow: StateFlow<Long> = savedState.getStateFlow(KEY_DAY, initialDay)
    private val editing = MutableStateFlow<QuantityEdit?>(null)
    private val waterDraft = MutableStateFlow<WaterDraft?>(null)
    private val explanationExpanded = MutableStateFlow(false)
    private val message = MutableStateFlow<UiMessage?>(null)
    private val modals = MutableStateFlow(ModalState())

    private val logs: Flow<List<MealLog>> = dayFlow.flatMapLatest { mealRepo.observeDay(it) }
    private val target: Flow<NutritionTarget?> = dayFlow.flatMapLatest { nutritionRepo.observeTarget(it) }
    private val water: Flow<Water> = dayFlow.flatMapLatest { day ->
        combine(
            nutritionRepo.observeWaterTotalMl(day),
            nutritionRepo.observeWaterLogs(day),
        ) { total, logs -> Water(total, logs) }
    }

    init {
        dayFlow.onEach { nutritionRepo.ensureTarget(it) }.launchIn(viewModelScope)
    }

    private val extras: Flow<Extras> =
        combine(editing, explanationExpanded, message, waterDraft, modals) { edit, expanded, msg, draft, m ->
            Extras(edit, expanded, msg, draft, m)
        }

    val state: StateFlow<NutritionUiState> =
        combine(dayFlow, logs, target, water, extras) { day, dayLogs, dayTarget, dayWater, extra ->
            NutritionUiState(
                isLoading = false,
                day = day,
                target = dayTarget,
                sections = sectionsOf(dayLogs),
                intake = intakeOf(dayLogs),
                editing = extra.editing,
                explanationExpanded = extra.explanationExpanded,
                waterMl = dayWater.totalMl,
                waterLogs = dayWater.logs,
                waterDraftMl = extra.waterDraft?.amountMl,
                waterEditingId = extra.waterDraft?.editingId,
                waterDialogOpen = extra.waterDraft != null,
                copyYesterdayConfirmOpen = extra.modals.copyConfirmOpen,
                saveTemplateDraft = extra.modals.saveTemplate,
                moveTarget = extra.modals.moveTarget,
                message = extra.message,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            NutritionUiState(day = dayFlow.value),
        )

    fun showPreviousDay() {
        savedState[KEY_DAY] = dayFlow.value - 1
    }

    fun showNextDay() {
        savedState[KEY_DAY] = dayFlow.value + 1
    }

    fun setDay(day: Long) {
        savedState[KEY_DAY] = day
    }

    fun toggleExplanation() {
        explanationExpanded.value = !explanationExpanded.value
    }

    fun editItem(item: MealLogItem) {
        viewModelScope.launch {
            val ingredient = item.ingredientId?.let { ingredientRepo.getById(it) }
            editing.value = QuantityEdit(
                itemId = item.id,
                name = item.nameSnapshot,
                quantity = item.quantity,
                unit = item.unit,
                units = ingredient?.let { validUnitsFor(it.basis, it) } ?: listOf(item.unit),
            )
        }
    }

    fun setEditQuantity(quantity: Double?) {
        editing.value = editing.value?.copy(quantity = quantity)
    }

    fun setEditUnit(unit: QuantityUnit) {
        editing.value = editing.value?.copy(unit = unit)
    }

    fun cancelEdit() {
        editing.value = null
    }

    fun confirmEdit() {
        val edit = editing.value ?: return
        val quantity = edit.quantity
        if (quantity == null || quantity <= 0.0) {
            message.value = UiMessage.of(Res.string.quantity_error_zero)
            return
        }
        editing.value = null
        viewModelScope.launch {
            if (mealRepo.updateItemQuantity(edit.itemId, quantity, edit.unit) is Outcome.Err) {
                message.value = UiMessage.of(Res.string.diary_error_update_item)
            }
        }
    }

    fun deleteItem(itemId: Long) {
        viewModelScope.launch {
            message.value = when (mealRepo.deleteItem(itemId)) {
                is Outcome.Ok -> UiMessage.of(Res.string.diary_item_removed)
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_remove_item)
            }
        }
    }

    fun deleteLog(logId: Long) {
        viewModelScope.launch {
            message.value = when (mealRepo.deleteLog(logId)) {
                is Outcome.Ok -> UiMessage.of(Res.string.diary_meal_removed)
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_remove_meal)
            }
        }
    }

    /**
     * Plan 03 Task 3.3: asks for confirmation before duplicating onto a day that already has meals.
     */
    fun requestCopyYesterday() {
        if (state.value.hasAnyMeal) {
            modals.update { it.copy(copyConfirmOpen = true) }
        } else {
            copyYesterday()
        }
    }

    fun cancelCopyYesterday() {
        modals.update { it.copy(copyConfirmOpen = false) }
    }

    /** "Copy yesterday" (§4.2): copies the previous day's logs onto the shown day verbatim. */
    fun copyYesterday() {
        modals.update { it.copy(copyConfirmOpen = false) }
        val day = dayFlow.value
        viewModelScope.launch {
            message.value = when (mealRepo.copyDay(day - 1, day)) {
                is Outcome.Ok -> UiMessage.of(Res.string.diary_copied_yesterday)
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_copy_yesterday)
            }
        }
    }

    // ---- Slot actions (Plan 03 Task 3.3) --------------------------------------------------------

    fun copySlotFromYesterday(slot: MealSlot, slotLabel: String) {
        val day = dayFlow.value
        viewModelScope.launch {
            message.value = when (val res = mealRepo.copySlot(day - 1, slot, day, slot)) {
                is Outcome.Ok -> if (res.value > 0) {
                    UiMessage.of(Res.string.mealslot_slot_copied, slotLabel)
                } else {
                    UiMessage.of(Res.string.mealslot_slot_copy_empty, slotLabel)
                }
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_copy_yesterday)
            }
        }
    }

    fun clearSlot(slot: MealSlot, slotLabel: String) {
        val day = dayFlow.value
        viewModelScope.launch {
            message.value = when (mealRepo.clearSlot(day, slot)) {
                is Outcome.Ok -> UiMessage.of(Res.string.mealslot_slot_cleared, slotLabel)
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_remove_meal)
            }
        }
    }

    fun openSaveSlotAsTemplate(slot: MealSlot, defaultName: String) {
        modals.update { it.copy(saveTemplate = SaveSlotTemplateDraft(slot = slot, name = defaultName)) }
    }

    fun setSaveTemplateName(name: String) {
        modals.update { m -> m.copy(saveTemplate = m.saveTemplate?.copy(name = name)) }
    }

    fun setSaveTemplateServings(servings: Double?) {
        modals.update { m -> m.copy(saveTemplate = m.saveTemplate?.copy(servings = servings)) }
    }

    fun cancelSaveSlotAsTemplate() {
        modals.update { it.copy(saveTemplate = null) }
    }

    fun confirmSaveSlotAsTemplate() {
        val draft = modals.value.saveTemplate ?: return
        val servings = draft.servings?.takeIf { it > 0.0 } ?: 1.0
        val name = draft.name.trim()
        if (name.isBlank()) return
        modals.update { it.copy(saveTemplate = null) }
        val day = dayFlow.value
        viewModelScope.launch {
            message.value = when (val res = mealRepo.saveSlotAsTemplate(day, draft.slot, name, servings)) {
                is Outcome.Ok -> if (res.value.skippedQuickAddCount > 0) {
                    UiMessage.of(
                        Res.string.mealslot_save_template_saved_skipped,
                        name,
                        res.value.skippedQuickAddCount,
                    )
                } else {
                    UiMessage.of(Res.string.mealslot_save_template_saved, name)
                }
                is Outcome.Err -> UiMessage.of(Res.string.mealslot_save_template_error)
            }
        }
    }

    fun openMoveMeal(log: MealLog) {
        modals.update { it.copy(moveTarget = MoveTarget.Meal(log.id, log.day, log.slot)) }
    }

    fun openMoveItem(item: MealLogItem, currentSlot: MealSlot) {
        modals.update { it.copy(moveTarget = MoveTarget.Item(item.id, currentSlot)) }
    }

    fun cancelMove() {
        modals.update { it.copy(moveTarget = null) }
    }

    fun confirmMove(targetSlot: MealSlot, targetSlotLabel: String) {
        val target = modals.value.moveTarget ?: return
        modals.update { it.copy(moveTarget = null) }
        viewModelScope.launch {
            val res = when (target) {
                is MoveTarget.Meal -> mealRepo.moveMeal(target.mealLogId, target.day, targetSlot)
                is MoveTarget.Item -> mealRepo.moveItem(target.itemId, targetSlot)
            }
            message.value = when (res) {
                is Outcome.Ok -> UiMessage.of(Res.string.mealslot_moved_msg, targetSlotLabel)
                is Outcome.Err -> UiMessage.of(Res.string.diary_error_update_item)
            }
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    // ---- water (P4.13 + Plan 03 past-day timestamp fix & editing) -------------------------------

    /** The +250 / +500 ml quick buttons and the confirmed custom amount all land here. */
    fun addWater(ml: Int) {
        val day = dayFlow.value
        val today = clock.today().toEpochDays()
        viewModelScope.launch {
            // Plan 03: only attach current wall-clock time when logging on today.
            val minuteOfDay = if (day == today) minuteOfDay(clock.millis(), clock.timeZone) else null
            if (nutritionRepo.addWater(day, ml, minuteOfDay) is Outcome.Err) {
                message.value = UiMessage.of(Res.string.water_error_log_drink)
            }
        }
    }

    fun openWaterDialog() {
        waterDraft.value = WaterDraft(amountMl = null, editingId = null)
    }

    fun openEditWaterDialog(log: WaterLog) {
        waterDraft.value = WaterDraft(amountMl = log.ml.toDouble(), editingId = log.id)
    }

    fun setWaterDraft(ml: Double?) {
        waterDraft.update { current -> current?.copy(amountMl = ml) ?: WaterDraft(amountMl = ml) }
    }

    fun cancelWaterDialog() {
        waterDraft.value = null
    }

    fun confirmWaterDialog() {
        val current = waterDraft.value ?: return
        val amount = current.amountMl
        if (amount == null || amount <= 0.0) {
            message.value = UiMessage.of(Res.string.water_error_amount_zero)
            return
        }
        waterDraft.value = null
        val editId = current.editingId
        if (editId == null) {
            addWater(amount.toInt())
        } else {
            viewModelScope.launch {
                if (nutritionRepo.updateWater(editId, amount.toInt()) is Outcome.Err) {
                    message.value = UiMessage.of(Res.string.water_error_log_drink)
                }
            }
        }
    }

    fun deleteWater(id: Long) {
        viewModelScope.launch {
            if (nutritionRepo.deleteWater(id) is Outcome.Err) {
                message.value = UiMessage.of(Res.string.water_error_remove_drink)
            }
        }
    }

    private data class Water(val totalMl: Int, val logs: List<WaterLog>)

    private data class WaterDraft(val amountMl: Double?, val editingId: Long? = null)

    private data class ModalState(
        val copyConfirmOpen: Boolean = false,
        val saveTemplate: SaveSlotTemplateDraft? = null,
        val moveTarget: MoveTarget? = null,
    )

    private data class Extras(
        val editing: QuantityEdit?,
        val explanationExpanded: Boolean,
        val message: UiMessage?,
        val waterDraft: WaterDraft?,
        val modals: ModalState,
    )
}
