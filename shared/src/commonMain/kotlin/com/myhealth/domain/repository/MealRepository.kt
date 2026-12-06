package com.myhealth.domain.repository

import com.myhealth.domain.model.MealLog
import com.myhealth.domain.model.MealLogSummary
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.Flow

/**
 * What the user picked before nutrients are resolved: an ingredient and an amount. The repository
 * turns each entry into a denormalised `meal_log_item` via `MealMath` (§3.7, P4.1) at log time —
 * that snapshot is what makes editing an ingredient later leave past logs untouched (P4.5).
 */
data class MealItemInput(val ingredientId: Long, val quantity: Double, val unit: QuantityUnit)

/** Ad-hoc / quick-add entry (Plan 03, Task 3.1) logged without creating a reusable ingredient. */
data class QuickAddInput(
    val name: String,
    val kcal: Double,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val note: String? = null,
)

/** Result of converting a logged meal slot into a reusable [MealTemplate] (Plan 03, Task 3.3). */
data class SaveSlotTemplateResult(
    val templateId: Long,
    val skippedQuickAddCount: Int = 0,
)

/**
 * `meal_log`/`meal_log_item` and `meal_template`/`meal_template_item` (PLAN §2.2.5, P4.4/P4.5).
 */
interface MealRepository {

    fun observeDay(day: Long): Flow<List<MealLog>>

    fun observeRange(fromDay: Long, toDay: Long): Flow<List<MealLogSummary>>

    suspend fun getLog(id: Long): MealLog?

    /** Snapshots nutrients for every item; returns the new `meal_log` id. */
    suspend fun logMeal(
        day: Long,
        slot: MealSlot,
        items: List<MealItemInput>,
        name: String? = null,
        atMinuteOfDay: Int? = null,
        templateId: Long? = null,
    ): Outcome<Long>

    /** Re-snapshots the item from its ingredient at the new quantity. */
    suspend fun updateItemQuantity(itemId: Long, quantity: Double, unit: QuantityUnit): Outcome<Unit>

    suspend fun deleteItem(itemId: Long): Outcome<Unit>

    suspend fun deleteLog(id: Long): Outcome<Unit>

    /** "Copy yesterday" — copies each log of [fromDay] onto [toDay] with its item snapshots
     * verbatim, so the copy reads exactly like the day it came from (P4.5). */
    suspend fun copyDay(fromDay: Long, toDay: Long): Outcome<Unit>

    /** Plan 03 Task 3.1: logs an ad-hoc entry (`ingredientId = null`) without polluting ingredients. */
    suspend fun logQuickAdd(
        day: Long,
        slot: MealSlot,
        input: QuickAddInput,
        atMinuteOfDay: Int? = null,
    ): Outcome<Long> = Outcome.Err(com.myhealth.domain.util.AppError.Validation("quickAdd", "Not implemented"))

    /** Plan 03 Task 3.2: most recently logged quantity/unit for [ingredientId], if any. */
    suspend fun lastLoggedQuantity(ingredientId: Long): Pair<Double, QuantityUnit>? = null

    /** Plan 03 Task 3.3: copies all logs of [fromSlot] on [fromDay] to [toSlot] on [toDay]. Returns count copied. */
    suspend fun copySlot(
        fromDay: Long,
        fromSlot: MealSlot,
        toDay: Long,
        toSlot: MealSlot,
    ): Outcome<Int> = Outcome.Ok(0)

    /** Plan 03 Task 3.3: moves a meal log to another day and/or slot. */
    suspend fun moveMeal(mealLogId: Long, targetDay: Long, targetSlot: MealSlot): Outcome<Unit> = Outcome.Ok(Unit)

    /** Plan 03 Task 3.3: moves a single logged item to another slot on the same day. */
    suspend fun moveItem(itemId: Long, targetSlot: MealSlot): Outcome<Unit> = Outcome.Ok(Unit)

    /** Plan 03 Task 3.3: updates meal metadata (title, time, note). */
    suspend fun updateMealMeta(
        mealLogId: Long,
        name: String?,
        atMinuteOfDay: Int?,
        note: String?,
    ): Outcome<Unit> = Outcome.Ok(Unit)

    /** Plan 03 Task 3.3: clears all logs in [slot] on [day]. */
    suspend fun clearSlot(day: Long, slot: MealSlot): Outcome<Unit> = Outcome.Ok(Unit)

    /** Plan 03 Task 3.3: turns ingredient-backed items in [slot] on [day] into a reusable [MealTemplate]. */
    suspend fun saveSlotAsTemplate(
        day: Long,
        slot: MealSlot,
        templateName: String,
        servings: Double = 1.0,
    ): Outcome<SaveSlotTemplateResult> =
        Outcome.Err(com.myhealth.domain.util.AppError.Validation("template", "Not implemented"))

    // ---- templates -----------------------------------------------------------------------------

    fun observeTemplates(): Flow<List<MealTemplate>>

    suspend fun getTemplate(id: Long): MealTemplate?

    suspend fun upsertTemplate(template: MealTemplate): Outcome<Long>

    suspend fun deleteTemplate(id: Long): Outcome<Unit>

    /**
     * "Log now": copies the template's items into a `meal_log`, snapshotting nutrients. P24:
     * [servings] is how many servings were eaten; each item is scaled by
     * `servings / template.servings`, so one serving of a template that makes one is the whole
     * template, as before.
     */
    suspend fun logTemplate(templateId: Long, day: Long, slot: MealSlot, servings: Double = 1.0): Outcome<Long>
}
