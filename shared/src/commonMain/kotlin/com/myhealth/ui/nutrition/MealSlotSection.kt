package com.myhealth.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealLog
import com.myhealth.domain.model.MealLogItem
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.resources.*
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.theme.MyHealthTheme

/**
 * One slot of the diary (PLAN §4.2 Nutrition diary, P4.5, Plan 03):
 * - Suppresses redundant header when a single-item [MealLog] has `name == item.nameSnapshot`.
 * - Adds slot-level overflow menu: copy yesterday's slot, save as template, clear slot.
 * - Adds item/meal move actions.
 */
@Composable
fun MealSlotSection(
    section: SlotSection,
    onAdd: () -> Unit,
    onEditItem: (MealLogItem) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onDeleteLog: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onCopyYesterdaySlot: (() -> Unit)? = null,
    onSaveAsTemplate: (() -> Unit)? = null,
    onClearSlot: (() -> Unit)? = null,
    onMoveLog: ((MealLog) -> Unit)? = null,
    onMoveItem: ((MealLogItem) -> Unit)? = null,
) {
    val slotName = section.slot.displayName()
    SectionCard(
        title = slotName,
        modifier = modifier,
        action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onAdd) { Text(stringResource(Res.string.mealslot_add_button)) }
                val menuActions = buildList {
                    if (onCopyYesterdaySlot != null) {
                        add(stringResource(Res.string.mealslot_menu_copy_yesterday, slotName) to onCopyYesterdaySlot)
                    }
                    if (!section.isEmpty && onSaveAsTemplate != null) {
                        add(stringResource(Res.string.mealslot_menu_save_template) to onSaveAsTemplate)
                    }
                    if (!section.isEmpty && onClearSlot != null) {
                        add(stringResource(Res.string.mealslot_menu_clear) to onClearSlot)
                    }
                }
                if (menuActions.isNotEmpty()) {
                    ItemOverflow(
                        actions = menuActions,
                        contentDescription = stringResource(Res.string.mealslot_menu_cd),
                    )
                }
            }
        },
    ) {
        if (section.isEmpty) {
            Text(
                text = stringResource(Res.string.mealslot_empty_slot),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        section.logs.forEach { log ->
            MealLogBlock(
                log = log,
                onEditItem = onEditItem,
                onDeleteItem = onDeleteItem,
                onDeleteLog = onDeleteLog,
                onMoveLog = onMoveLog,
                onMoveItem = onMoveItem,
            )
        }
        Text(
            text = slotTotalsLabel(section.totals),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** True when [log] should show its own title header above its items (Plan 03 Task 3.2). */
fun shouldShowMealHeader(log: MealLog): Boolean {
    val name = log.name?.trim()?.takeIf { it.isNotBlank() } ?: return false
    if (log.items.size == 1 && log.items.single().nameSnapshot.trim() == name) return false
    return true
}

@Composable
private fun MealLogBlock(
    log: MealLog,
    onEditItem: (MealLogItem) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onMoveLog: ((MealLog) -> Unit)? = null,
    onMoveItem: ((MealLogItem) -> Unit)? = null,
) {
    if (shouldShowMealHeader(log)) {
        val name = log.name!!.trim()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            val actions = buildList {
                if (onMoveLog != null) {
                    add(stringResource(Res.string.mealslot_move_meal) to { onMoveLog(log) })
                }
                add(stringResource(Res.string.mealslot_remove_meal) to { onDeleteLog(log.id) })
            }
            ItemOverflow(
                actions = actions,
                contentDescription = stringResource(Res.string.mealslot_meal_actions_cd),
            )
        }
    }
    log.items.forEach { item ->
        ItemRow(
            item = item,
            onClick = { onEditItem(item) },
            onDelete = { onDeleteItem(item.id) },
            onMove = onMoveItem?.let { move -> { move(item) } },
        )
    }
}

@Composable
private fun ItemRow(
    item: MealLogItem,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onMove: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.nameSnapshot,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (item.ingredientId == null && item.quantity == 1.0 && item.unit == QuantityUnit.SERVING) {
                stringResource(Res.string.mealslot_quick_add_badge)
            } else {
                quantityLabel(item.quantity, item.unit)
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(Res.string.mealslot_item_kcal_protein, roundHalfUp(item.kcal), item.proteinG),
            style = MaterialTheme.typography.bodySmall,
        )
        val actions = buildList {
            if (onMove != null) add(stringResource(Res.string.mealslot_move_item) to onMove)
            add(stringResource(Res.string.action_delete) to onDelete)
        }
        ItemOverflow(
            actions = actions,
            contentDescription = stringResource(Res.string.mealslot_item_actions_cd),
        )
    }
}

/** Overflow menu for a row (the alternative to swipe-to-delete, §4.2). */
@Composable
private fun ItemOverflow(actions: List<Pair<String, () -> Unit>>, contentDescription: String) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = contentDescription)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        action()
                    },
                )
            }
        }
    }
}

@Composable
internal fun slotTotalsLabel(totals: MacroTotals): String = stringResource(
    Res.string.mealslot_totals_summary,
    roundHalfUp(totals.kcal),
    totals.proteinG,
    totals.carbsG,
    totals.fatG,
)

@Preview(showBackground = true, widthDp = 380)
@Composable
private fun MealSlotSectionPreview() {
    MyHealthTheme(dynamicColor = false) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MealSlotSection(
                section = previewSection(),
                onAdd = {},
                onEditItem = {},
                onDeleteItem = {},
                onDeleteLog = {},
            )
            MealSlotSection(
                section = SlotSection(MealSlot.EVENING_SNACK, emptyList(), MacroTotals.ZERO),
                onAdd = {},
                onEditItem = {},
                onDeleteItem = {},
                onDeleteLog = {},
            )
        }
    }
}

internal fun previewSection(): SlotSection {
    val items = listOf(
        previewItem(1L, "Rolled oats", 80.0, QuantityUnit.G, 296.0, 10.5),
        previewItem(2L, "Whole milk", 200.0, QuantityUnit.ML, 128.0, 7.0),
    )
    return SlotSection(MealSlot.BREAKFAST, listOf(previewLog(items)), totalsOf(items))
}

private fun previewLog(items: List<MealLogItem>) = MealLog(
    id = 1L,
    day = 20_000L,
    atMinuteOfDay = 7 * 60 + 30,
    slot = MealSlot.BREAKFAST,
    name = "Oatmeal with berries",
    templateId = 1L,
    note = null,
    items = items,
    createdAtMillis = 0L,
    updatedAtMillis = 0L,
)

private fun previewItem(
    id: Long,
    name: String,
    quantity: Double,
    unit: QuantityUnit,
    kcal: Double,
    protein: Double,
) = MealLogItem(
    id = id,
    mealLogId = 1L,
    ingredientId = id,
    nameSnapshot = name,
    quantity = quantity,
    unit = unit,
    kcal = kcal,
    proteinG = protein,
    carbsG = 40.0,
    sugarG = 6.0,
    fatG = 6.0,
    satFatG = 2.0,
    fiberG = 8.0,
    saltG = 0.1,
)
