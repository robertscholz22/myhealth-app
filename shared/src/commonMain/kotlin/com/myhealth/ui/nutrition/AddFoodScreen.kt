package com.myhealth.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.myhealth.ui.common.SectionCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.resources.*
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.camera.ScanDraft
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.ingredients.basisLabel
import com.myhealth.ui.meals.ServingsEatenField
import com.myhealth.ui.meals.fmtServings
import com.myhealth.ui.theme.MyHealthTheme
import kotlin.math.roundToInt

/**
 * Add food to one day + slot (PLAN §4.2 Add food, P4.6, Plan 03):
 * Recents · Favorites · Search (with Open Food Facts text search) · Templates · Quick add · Scan,
 * plus a multi-item staging basket at the bottom so logging a multi-item meal takes one trip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodScreen(
    epochDay: Long,
    slot: MealSlot,
    onBack: () -> Unit,
    onScan: () -> Unit,
    onNewIngredient: (prefillName: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenOffDraft: (String?) -> Unit = { onNewIngredient("") },
    pickedIngredientId: Long? = null,
    onPickedIngredientConsumed: () -> Unit = {},
    onNewTemplate: (() -> Unit)? = null,
    pickedTemplateId: Long? = null,
    onPickedTemplateConsumed: () -> Unit = {},
) {
    val vm = rememberVm { graph ->
        AddFoodViewModel(epochDay, slot, graph.mealRepo, graph.ingredientRepo, graph.offLookup, graph.draftStore)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(pickedIngredientId) {
        if (pickedIngredientId != null && pickedIngredientId > 0L) {
            vm.selectById(pickedIngredientId)
            onPickedIngredientConsumed()
        }
    }
    LaunchedEffect(pickedTemplateId) {
        if (pickedTemplateId != null && pickedTemplateId > 0L) {
            vm.openTemplateById(pickedTemplateId)
            onPickedTemplateConsumed()
        }
    }
    LaunchedEffect(state.added) { if (state.added) onBack() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.addfood_title_add_to, slot.displayName())) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { onNewIngredient(state.query.trim()) }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.addfood_new_ingredient_cd))
                    }
                },
            )
        },
        bottomBar = {
            if (state.basket.isNotEmpty()) {
                BasketBar(
                    entries = state.basket,
                    totals = state.basketTotals,
                    isSaving = state.isSaving,
                    onRemove = vm::removeFromBasket,
                    onLogAll = vm::logBasket,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { innerPadding ->
        AddFoodContent(
            state = state,
            onTabSelected = { tab -> if (tab == AddFoodTab.SCAN) onScan() else vm.setTab(tab) },
            onQueryChange = vm::setQuery,
            onTemplateQueryChange = vm::setTemplateQuery,
            onSelectIngredient = vm::select,
            onLogTemplate = vm::openTemplate,
            onSearchOff = vm::searchOpenFoodFacts,
            onPickOffDraft = { draft ->
                vm.stageOffDraft(draft)
                onOpenOffDraft(draft.barcode.ifBlank { null })
            },
            onUpdateQuickAdd = vm::updateQuickAdd,
            onLogQuickAdd = vm::logQuickAdd,
            onScan = onScan,
            onCreateIngredient = onNewIngredient,
            onCreateTemplate = onNewTemplate,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }

    state.selected?.let { ingredient ->
        QuantityEditor(
            ingredient = ingredient,
            quantity = state.quantity,
            unit = state.unit,
            units = state.validUnits,
            chips = state.quickChips,
            preview = state.preview,
            canAdd = state.canAdd,
            onQuantityChange = vm::setQuantity,
            onUnitChange = vm::setUnit,
            onChipClick = vm::applyChip,
            onAdd = vm::add,
            onAddToBasket = vm::addToBasket,
            onDismiss = vm::cancelSelection,
        )
    }

    state.pendingTemplate?.let { template ->
        val canLog = (state.templateServings ?: 0.0) > 0.0 && !state.isSaving
        AlertDialog(
            onDismissRequest = vm::cancelTemplate,
            title = { Text(stringResource(Res.string.mealtpl_log_dialog_title, template.name)) },
            text = {
                ServingsEatenField(
                    servings = state.templateServings,
                    onServingsChange = vm::setTemplateServings,
                    preview = state.templatePreview,
                    made = template.servings,
                )
            },
            confirmButton = {
                TextButton(onClick = vm::logTemplate, enabled = canLog) {
                    Text(stringResource(Res.string.mealtpl_log_button))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelTemplate) { Text(stringResource(Res.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun AddFoodContent(
    state: AddFoodUiState,
    onTabSelected: (AddFoodTab) -> Unit,
    onQueryChange: (String) -> Unit,
    onTemplateQueryChange: (String) -> Unit,
    onSelectIngredient: (Ingredient) -> Unit,
    onLogTemplate: (MealTemplate) -> Unit,
    onSearchOff: () -> Unit,
    onPickOffDraft: (ScanDraft) -> Unit,
    onUpdateQuickAdd: ((QuickAddDraft) -> QuickAddDraft) -> Unit,
    onLogQuickAdd: () -> Unit,
    onScan: () -> Unit = {},
    onCreateIngredient: (String) -> Unit = {},
    onCreateTemplate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        ScrollableTabRow(selectedTabIndex = state.tab.ordinal) {
            AddFoodTab.entries.forEach { tab ->
                Tab(
                    selected = tab == state.tab,
                    onClick = { onTabSelected(tab) },
                    text = { Text(tab.label()) },
                )
            }
        }
        when (state.tab) {
            AddFoodTab.SEARCH -> {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(Res.string.addfood_search_label)) },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = onScan) {
                            Icon(
                                Icons.Filled.PhotoCamera,
                                contentDescription = stringResource(Res.string.addfood_scan_inline_cd),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
                SearchIngredientList(
                    state = state,
                    onSelect = onSelectIngredient,
                    onSearchOff = onSearchOff,
                    onPickOffDraft = onPickOffDraft,
                    onCreateIngredient = onCreateIngredient,
                    onScan = onScan,
                )
            }
            AddFoodTab.TEMPLATES -> {
                OutlinedTextField(
                    value = state.templateQuery,
                    onValueChange = onTemplateQueryChange,
                    label = { Text(stringResource(Res.string.addfood_template_search_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
                TemplateList(
                    state = state,
                    onLogTemplate = onLogTemplate,
                    onCreateTemplate = onCreateTemplate,
                )
            }
            AddFoodTab.QUICK_ADD -> {
                QuickAddForm(
                    draft = state.quickAdd,
                    canSave = state.canLogQuickAdd,
                    onUpdate = onUpdateQuickAdd,
                    onSave = onLogQuickAdd,
                )
            }
            else -> IngredientList(state = state, onSelect = onSelectIngredient)
        }
    }
}

@Composable
private fun BasketBar(
    entries: List<BasketEntry>,
    totals: com.myhealth.domain.model.MacroTotals,
    isSaving: Boolean,
    onRemove: (Long) -> Unit,
    onLogAll: () -> Unit,
) {
    Surface(
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                entries.forEach { entry ->
                    InputChip(
                        selected = false,
                        onClick = { onRemove(entry.id) },
                        label = {
                            Text("${entry.ingredient.name} (${quantityLabel(entry.quantity, entry.unit)})")
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(Res.string.addfood_basket_remove_cd),
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val summary = if (entries.size == 1) {
                    stringResource(
                        Res.string.addfood_basket_summary_one,
                        roundHalfUp(totals.kcal),
                        totals.proteinG,
                    )
                } else {
                    stringResource(
                        Res.string.addfood_basket_summary,
                        entries.size,
                        roundHalfUp(totals.kcal),
                        totals.proteinG,
                    )
                }
                Text(text = summary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Button(onClick = onLogAll, enabled = !isSaving) {
                    Text(stringResource(Res.string.addfood_basket_log_all))
                }
            }
        }
    }
}

@Composable
private fun QuickAddForm(
    draft: QuickAddDraft,
    canSave: Boolean,
    onUpdate: ((QuickAddDraft) -> QuickAddDraft) -> Unit,
    onSave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.addfood_quick_helper),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draft.name,
            onValueChange = { v -> onUpdate { it.copy(name = v) } },
            label = { Text(stringResource(Res.string.addfood_quick_name_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField(
            label = stringResource(Res.string.addfood_quick_kcal_label),
            value = draft.kcal,
            onValueChange = { v -> onUpdate { it.copy(kcal = v) } },
            decimals = 0,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NumberField(
                label = stringResource(Res.string.addfood_quick_protein_label),
                value = draft.proteinG,
                onValueChange = { v -> onUpdate { it.copy(proteinG = v) } },
                decimals = 1,
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(Res.string.addfood_quick_carbs_label),
                value = draft.carbsG,
                onValueChange = { v -> onUpdate { it.copy(carbsG = v) } },
                decimals = 1,
                modifier = Modifier.weight(1f),
            )
        }
        NumberField(
            label = stringResource(Res.string.addfood_quick_fat_label),
            value = draft.fatG,
            onValueChange = { v -> onUpdate { it.copy(fatG = v) } },
            decimals = 1,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.note,
            onValueChange = { v -> onUpdate { it.copy(note = v) } },
            label = { Text(stringResource(Res.string.addfood_quick_note_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onSave,
            enabled = canSave,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(Res.string.addfood_quick_save_button))
        }
    }
}

@Composable
private fun SearchIngredientList(
    state: AddFoodUiState,
    onSelect: (Ingredient) -> Unit,
    onSearchOff: () -> Unit,
    onPickOffDraft: (ScanDraft) -> Unit,
    onCreateIngredient: (String) -> Unit,
    onScan: () -> Unit,
) {
    val trimmed = state.query.trim()
    val canSearchOff = trimmed.length >= 2
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (state.ingredients.isEmpty() && state.offResults.isEmpty() && !state.offSearching) {
            item {
                EmptyState(
                    title = stringResource(Res.string.addfood_empty_search_title),
                    message = stringResource(Res.string.addfood_empty_ingredients_message),
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(state.ingredients, key = { "local-${it.id}" }) { ingredient ->
            IngredientRow(ingredient = ingredient, onSelect = { onSelect(ingredient) })
            HorizontalDivider()
        }
        if (trimmed.isNotEmpty() || state.ingredients.isEmpty()) {
            item(key = "inline-create-card") {
                SectionCard(
                    title = stringResource(Res.string.addfood_inline_create_heading),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Button(
                        onClick = { onCreateIngredient(trimmed) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(
                            text = if (trimmed.isNotEmpty()) {
                                stringResource(Res.string.addfood_inline_create_manual, trimmed)
                            } else {
                                stringResource(Res.string.addfood_inline_create_generic)
                            },
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    FilledTonalButton(
                        onClick = onScan,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                        Text(
                            text = stringResource(Res.string.addfood_inline_scan),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (canSearchOff) {
                        OutlinedButton(
                            onClick = onSearchOff,
                            enabled = !state.offSearching,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.offSearching) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(Res.string.addfood_off_searching),
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            } else {
                                Icon(Icons.Filled.Search, contentDescription = null)
                                Text(
                                    text = stringResource(Res.string.addfood_off_search_button),
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        state.offError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
        if (state.offResults.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(Res.string.addfood_off_section_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            items(state.offResults.size, key = { idx -> "off-$idx-${state.offResults[idx].barcode}" }) { idx ->
                val hit = state.offResults[idx]
                ListItem(
                    headlineContent = { Text(hit.name) },
                    supportingContent = hit.brand.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                    trailingContent = hit.facts.energyKcal.value?.let { kcal ->
                        {
                            Text(
                                stringResource(Res.string.addfood_kcal_value, kcal.roundToInt()),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().clickable { onPickOffDraft(hit) },
                )
                HorizontalDivider()
            }
        } else if (state.offSearchedQuery != null && !state.offSearching && state.offError == null) {
            item {
                Text(
                    text = stringResource(Res.string.addfood_off_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun IngredientList(state: AddFoodUiState, onSelect: (Ingredient) -> Unit) {
    if (state.ingredients.isEmpty()) {
        EmptyState(
            title = when (state.tab) {
                AddFoodTab.RECENTS -> stringResource(Res.string.addfood_empty_recents_title)
                AddFoodTab.FAVORITES -> stringResource(Res.string.addfood_empty_favorites_title)
                else -> stringResource(Res.string.addfood_empty_search_title)
            },
            message = stringResource(Res.string.addfood_empty_ingredients_message),
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(state.ingredients, key = { it.id }) { ingredient ->
            IngredientRow(ingredient = ingredient, onSelect = { onSelect(ingredient) })
            HorizontalDivider()
        }
    }
}

@Composable
private fun IngredientRow(ingredient: Ingredient, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(ingredient.name) },
        supportingContent = {
            val brand = ingredient.brand
            val basis = ingredient.basisLabel()
            Text(if (brand.isNullOrBlank()) basis else "$brand · $basis")
        },
        trailingContent = {
            Text(
                stringResource(Res.string.addfood_kcal_value, ingredient.kcal.roundToInt()),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
    )
}

@Composable
private fun TemplateList(
    state: AddFoodUiState,
    onLogTemplate: (MealTemplate) -> Unit,
    onCreateTemplate: (() -> Unit)? = null,
) {
    if (state.templates.isEmpty()) {
        EmptyState(
            title = stringResource(Res.string.addfood_empty_templates_title),
            message = stringResource(Res.string.addfood_empty_templates_message),
            actionLabel = onCreateTemplate?.let { stringResource(Res.string.addfood_inline_new_template) },
            onAction = onCreateTemplate,
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(state.templates, key = { it.template.id }) { row ->
            val template = row.template
            val perServing = row.perServing
            ListItem(
                headlineContent = { Text(template.name) },
                supportingContent = {
                    val countText = when {
                        template.servings == 1.0 && template.items.size == 1 ->
                            stringResource(Res.string.addfood_template_item_count_one)
                        template.servings == 1.0 ->
                            stringResource(Res.string.addfood_template_item_count, template.items.size)
                        template.items.size == 1 -> stringResource(
                            Res.string.addfood_template_item_count_one_servings,
                            fmtServings(template.servings),
                        )
                        else -> stringResource(
                            Res.string.addfood_template_item_count_servings,
                            template.items.size,
                            fmtServings(template.servings),
                        )
                    }
                    val macroText = stringResource(
                        Res.string.addfood_template_per_serving,
                        roundHalfUp(perServing.kcal),
                        perServing.proteinG,
                    )
                    Text("$macroText · $countText")
                },
                modifier = Modifier.fillMaxWidth().clickable { onLogTemplate(template) },
            )
            HorizontalDivider()
        }
        if (onCreateTemplate != null) {
            item(key = "create-template-inline") {
                OutlinedButton(
                    onClick = onCreateTemplate,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(
                        text = stringResource(Res.string.addfood_inline_new_template),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 640)
@Composable
private fun AddFoodContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        AddFoodContent(
            state = AddFoodUiState(day = 20_000L, slot = MealSlot.LUNCH, tab = AddFoodTab.RECENTS),
            onTabSelected = {},
            onQueryChange = {},
            onTemplateQueryChange = {},
            onSelectIngredient = {},
            onLogTemplate = {},
            onSearchOff = {},
            onPickOffDraft = {},
            onUpdateQuickAdd = {},
            onLogQuickAdd = {},
        )
    }
}
