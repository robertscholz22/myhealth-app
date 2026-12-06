package com.myhealth.ui.meals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.common.ErrorBanner
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.resolve
import com.myhealth.ui.nutrition.label
import com.myhealth.ui.nutrition.validUnitsFor
import com.myhealth.ui.theme.MyHealthTheme

/** Create/edit a meal template: name, default slot, item rows, live totals (PLAN §4.2, P4.4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealTemplateEditScreen(
    id: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCopy: (com.myhealth.domain.share.ShareRef) -> Unit = {},
    onNewIngredient: ((String) -> Unit)? = null,
    onScanIngredient: (() -> Unit)? = null,
    pickedIngredientId: Long? = null,
    onPickedIngredientConsumed: () -> Unit = {},
    onSavedId: ((Long) -> Unit)? = null,
) {
    val share = com.myhealth.ui.share.rememberShareCard(
        if (id > 0) com.myhealth.domain.share.ShareRef(com.myhealth.domain.share.ShareKind.MEAL, id.toString()) else null,
    )
    val readOnly = share?.state?.collectAsStateWithLifecycle()?.value?.readOnly == true
    val vm = rememberVm { graph ->
        MealTemplateEditViewModel(id, graph.mealRepo, graph.ingredientRepo, graph.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(pickedIngredientId) {
        if (pickedIngredientId != null && pickedIngredientId > 0L) {
            vm.addIngredientById(pickedIngredientId)
            onPickedIngredientConsumed()
        }
    }
    LaunchedEffect(state.saved, state.deleted) {
        if (state.saved) {
            val sid = state.savedId
            if (onSavedId != null && sid != null) onSavedId(sid) else onBack()
        } else if (state.deleted) {
            onBack()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.isNew) {
                            stringResource(Res.string.mealtpl_title_new)
                        } else {
                            stringResource(Res.string.mealtpl_title_edit)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    if (!state.isNew) {
                        IconButton(onClick = vm::requestDelete) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.mealtpl_delete_cd))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            MealTemplateEditContent(
                state = state,
                actions = TemplateEditActions(
                    onNameChange = vm::setName,
                    onSlotChange = vm::setDefaultSlot,
                    onNoteChange = vm::setNote,
                    onFavoriteChange = vm::setFavorite,
                    onServingsChange = vm::setServings,
                    onQuantityChange = vm::setItemQuantity,
                    onUnitChange = vm::setItemUnit,
                    onRemoveItem = vm::removeItem,
                    onMoveItem = vm::moveItem,
                    onAddItemClick = vm::openPicker,
                    onSave = vm::save,
                ),
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                readOnly = readOnly,
                header = { com.myhealth.ui.share.ShareCard(share, onOpenCopy) },
            )
        }
    }

    if (state.pickerOpen) {
        val addedCounts = state.draft.items.groupingBy { it.ingredientId }.eachCount()
        IngredientPickerSheet(
            query = state.pickerQuery,
            results = state.pickerResults,
            addedCounts = addedCounts,
            onQueryChange = vm::setPickerQuery,
            onSelect = vm::addIngredient,
            onNewIngredient = onNewIngredient?.let { openNew ->
                {
                    val q = state.pickerQuery.trim()
                    vm.closePicker()
                    openNew(q)
                }
            },
            onScanIngredient = onScanIngredient?.let { openScan ->
                {
                    vm.closePicker()
                    openScan()
                }
            },
            onDismiss = vm::closePicker,
        )
    }

    if (state.pendingDelete) {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(stringResource(Res.string.mealtpl_delete_confirm_title)) },
            text = { Text(stringResource(Res.string.mealtpl_delete_confirm_message)) },
            confirmButton = { TextButton(onClick = vm::confirmDelete) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = vm::cancelDelete) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }
}

/** Callbacks of [MealTemplateEditContent]. */
data class TemplateEditActions(
    val onNameChange: (String) -> Unit,
    val onSlotChange: (MealSlot?) -> Unit,
    val onNoteChange: (String) -> Unit,
    val onFavoriteChange: (Boolean) -> Unit,
    val onServingsChange: (Double?) -> Unit,
    val onQuantityChange: (Int, Double?) -> Unit,
    val onUnitChange: (Int, QuantityUnit) -> Unit,
    val onRemoveItem: (Int) -> Unit,
    val onAddItemClick: () -> Unit,
    val onSave: () -> Unit,
    val onMoveItem: (Int, Int) -> Unit = { _, _ -> },
)

@Composable
private fun MealTemplateEditContent(
    state: MealTemplateEditUiState,
    actions: TemplateEditActions,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    header: @Composable () -> Unit = {},
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { header() }
        state.loadError?.let { item { ErrorBanner(message = it.resolve()) } }
        state.saveError?.let { item { ErrorBanner(message = it.resolve()) } }

        item {
            SectionCard(title = stringResource(Res.string.mealtpl_section_template)) {
                OutlinedTextField(
                    value = state.draft.name,
                    onValueChange = actions.onNameChange,
                    label = { Text(stringResource(Res.string.mealtpl_name_label)) },
                    singleLine = true,
                    isError = state.errors.containsKey(TemplateField.NAME),
                    supportingText = state.errors[TemplateField.NAME]?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                NumberField(
                    label = stringResource(Res.string.mealtpl_servings_label),
                    value = state.draft.servings,
                    onValueChange = actions.onServingsChange,
                    decimals = servingsDecimals(state.draft.servings),
                    isError = state.errors.containsKey(TemplateField.SERVINGS),
                    supportingText = state.errors[TemplateField.SERVINGS]
                        ?: stringResource(Res.string.mealtpl_servings_help),
                )
                val noDefaultSlotLabel = stringResource(Res.string.mealtpl_no_default)
                DropdownField(
                    label = stringResource(Res.string.mealtpl_default_slot_label),
                    options = listOf(null) + MealSlot.entries.toList(),
                    selected = state.draft.defaultSlot,
                    optionLabel = { slot -> slot?.displayName() ?: noDefaultSlotLabel },
                    onSelect = actions.onSlotChange,
                )
                OutlinedTextField(
                    value = state.draft.note,
                    onValueChange = actions.onNoteChange,
                    label = { Text(stringResource(Res.string.mealtpl_note_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.mealtpl_favorite_label), style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.draft.isFavorite, onCheckedChange = actions.onFavoriteChange)
                }
            }
        }

        item {
            SectionCard(
                title = stringResource(Res.string.mealtpl_section_ingredients),
                action = {
                    IconButton(onClick = actions.onAddItemClick) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.mealtpl_add_ingredient_cd))
                    }
                },
            ) {
                if (state.draft.items.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.mealtpl_empty_items),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.draft.items.forEachIndexed { index, item ->
                    TemplateItemRow(
                        item = item,
                        canMoveUp = index > 0,
                        canMoveDown = index < state.draft.items.lastIndex,
                        onMoveUp = { actions.onMoveItem(index, -1) },
                        onMoveDown = { actions.onMoveItem(index, 1) },
                        onQuantityChange = { value -> actions.onQuantityChange(index, value) },
                        onUnitChange = { unit -> actions.onUnitChange(index, unit) },
                        onRemove = { actions.onRemoveItem(index) },
                    )
                }
                state.errors[TemplateField.ITEMS]?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        item {
            SectionCard(title = stringResource(Res.string.mealtpl_section_totals)) {
                val perServing = state.draft.perServing(state.totals)
                if (perServing == null || state.draft.servings == 1.0) {
                    Text(text = macroSummary(state.totals), style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text(
                        text = stringResource(Res.string.mealtpl_totals_per_serving, macroSummary(perServing)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(Res.string.mealtpl_totals_whole, macroSummary(state.totals)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (!readOnly) item {
            Button(
                onClick = actions.onSave,
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(Res.string.mealtpl_save_button)) }
        }
    }
}

@Composable
private fun TemplateItemRow(
    item: TemplateItemDraft,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onQuantityChange: (Double?) -> Unit,
    onUnitChange: (QuantityUnit) -> Unit,
    onRemove: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = item.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(Res.string.mealtpl_move_up_cd))
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(Res.string.mealtpl_move_down_cd))
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.mealtpl_remove_item_cd, item.name))
            }
        }
        if (item.ingredient == null) {
            Text(
                text = stringResource(Res.string.mealtpl_ingredient_missing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberField(
                label = stringResource(Res.string.quantity_label),
                value = item.quantity,
                onValueChange = onQuantityChange,
                decimals = com.myhealth.ui.nutrition.quantityDecimals(item.quantity),
                modifier = Modifier.weight(1f),
            )
            val units = item.ingredient?.let { validUnitsFor(it.basis, it) } ?: listOf(item.unit)
            DropdownField(
                label = stringResource(Res.string.quantity_unit_label),
                options = units,
                selected = item.unit,
                optionLabel = { it.label() },
                onSelect = onUnitChange,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider()
    }
}

/** Searchable ingredient picker (§4.2 Meal template edit: "item rows (ingredient + qty + unit)"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IngredientPickerSheet(
    query: String,
    results: List<Ingredient>,
    addedCounts: Map<Long, Int>,
    onQueryChange: (String) -> Unit,
    onSelect: (Ingredient) -> Unit,
    onNewIngredient: (() -> Unit)?,
    onScanIngredient: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text(stringResource(Res.string.addfood_search_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (onNewIngredient != null || onScanIngredient != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onNewIngredient != null) {
                        TextButton(onClick = onNewIngredient) {
                            val trimmed = query.trim()
                            Text(
                                if (trimmed.isNotEmpty()) {
                                    stringResource(Res.string.addfood_inline_create_manual, trimmed)
                                } else {
                                    stringResource(Res.string.mealtpl_picker_new_ingredient)
                                },
                            )
                        }
                    }
                    if (onScanIngredient != null) {
                        TextButton(onClick = onScanIngredient) {
                            Text(stringResource(Res.string.mealtpl_picker_scan))
                        }
                    }
                }
            }
            if (results.isEmpty()) {
                Text(
                    text = stringResource(Res.string.mealtpl_picker_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(results, key = { it.id }) { ingredient ->
                    val count = addedCounts[ingredient.id] ?: 0
                    ListItem(
                        headlineContent = { Text(ingredient.name) },
                        supportingContent = ingredient.brand?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                        trailingContent = if (count > 0) {
                            {
                                Text(
                                    text = stringResource(Res.string.mealtpl_picker_added_count, count),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(ingredient) },
                    )
                    HorizontalDivider()
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) { Text(stringResource(Res.string.mealtpl_close_button)) }
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 800)
@Composable
private fun MealTemplateEditContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        MealTemplateEditContent(
            state = MealTemplateEditUiState(
                isLoading = false,
                isNew = false,
                draft = MealTemplateDraft(
                    id = 1L,
                    name = "Oatmeal with berries",
                    defaultSlot = MealSlot.BREAKFAST,
                    servings = 2.0,
                    items = listOf(
                        TemplateItemDraft(1L, "Rolled oats", 80.0, QuantityUnit.G, null),
                        TemplateItemDraft(2L, "Blueberries", 100.0, QuantityUnit.G, null),
                    ),
                ),
                totals = com.myhealth.domain.model.MacroTotals(
                    kcal = 350.0, proteinG = 12.0, carbsG = 58.0, fatG = 7.0,
                    fiberG = 9.0, sugarG = 12.0, satFatG = 1.0, saltG = 0.1,
                ),
            ),
            actions = TemplateEditActions({}, {}, {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}),
        )
    }
}
