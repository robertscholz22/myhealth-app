package com.myhealth.ui.meals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.ui.common.DatePickerField
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.theme.MyHealthTheme
import kotlinx.datetime.LocalDate

/** Meal templates list with per-template totals and "Log now" (PLAN §4.2, P4.4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealTemplatesScreen(
    onBack: () -> Unit,
    onEditTemplate: (Long) -> Unit,
    onNewTemplate: () -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
    shoppingTrigger: Int = 0,
) {
    val vm = rememberVm { graph ->
        MealTemplatesViewModel(graph.mealRepo, graph.ingredientRepo, graph.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(shoppingTrigger) {
        if (shoppingTrigger > 0) vm.openShoppingList()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.mealtpl_list_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                        }
                    },
                    actions = {
                        if (state.rows.isNotEmpty()) {
                            IconButton(onClick = vm::openShoppingList) {
                                Icon(
                                    Icons.Filled.ShoppingCart,
                                    contentDescription = stringResource(Res.string.mealtpl_shopping_list_cd),
                                )
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = onNewTemplate) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.mealtpl_new_cd))
            }
        },
    ) { innerPadding ->
        MealTemplatesContent(
            state = state,
            actions = MealTemplateListActions(
                onQueryChange = vm::setQuery,
                onOpen = onEditTemplate,
                onToggleFavorite = vm::toggleFavorite,
                onLogNow = vm::openLogNow,
                onSetLogDay = vm::setLogDay,
                onSetLogSlot = vm::setLogSlot,
                onSetLogServings = vm::setLogServings,
                onCancelLogNow = vm::cancelLogNow,
                onConfirmLogNow = vm::confirmLogNow,
            ),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }

    if (state.shoppingOpen) {
        ShoppingListSheet(
            rows = state.rows,
            servingsByTemplate = state.shoppingServings,
            items = state.shoppingItems,
            onAdjustServings = vm::adjustShoppingServings,
            onDismiss = vm::closeShoppingList,
        )
    }
}

/** Callbacks of [MealTemplatesContent], grouped so the composable keeps a short signature. */
data class MealTemplateListActions(
    val onOpen: (Long) -> Unit,
    val onToggleFavorite: (MealTemplate) -> Unit,
    val onLogNow: (MealTemplate) -> Unit,
    val onSetLogDay: (Long) -> Unit,
    val onSetLogSlot: (MealSlot) -> Unit,
    val onSetLogServings: (Double?) -> Unit,
    val onCancelLogNow: () -> Unit,
    val onConfirmLogNow: () -> Unit,
    val onQueryChange: (String) -> Unit = {},
)

@Composable
private fun MealTemplatesContent(
    state: MealTemplatesUiState,
    actions: MealTemplateListActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        if (state.rows.isNotEmpty()) {
            OutlinedTextField(
                value = state.query,
                onValueChange = actions.onQueryChange,
                label = { Text(stringResource(Res.string.mealtpl_search_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        val visible = state.filteredRows
        if (visible.isEmpty()) {
            EmptyState(
                title = stringResource(Res.string.addfood_empty_templates_title),
                message = stringResource(Res.string.mealtpl_empty_message),
                modifier = Modifier.padding(16.dp),
            )
        } else {
            val badges = com.myhealth.ui.share.shareBadges(com.myhealth.domain.share.ShareKind.MEAL)
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                items(visible, key = { it.template.id }) { row ->
                    TemplateListRow(
                        row = row,
                        badge = badges[row.template.id.toString()],
                        onOpen = { actions.onOpen(row.template.id) },
                        onToggleFavorite = { actions.onToggleFavorite(row.template) },
                        onLogNow = { actions.onLogNow(row.template) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    val template = state.logTemplate
    if (template != null) {
        LogNowDialog(
            template = template,
            day = state.logDay,
            slot = state.logSlot,
            servings = state.logServings,
            preview = state.logPreview,
            onSetDay = actions.onSetLogDay,
            onSetSlot = actions.onSetLogSlot,
            onSetServings = actions.onSetLogServings,
            onDismiss = actions.onCancelLogNow,
            onConfirm = actions.onConfirmLogNow,
        )
    }
}

@Composable
private fun TemplateListRow(
    row: TemplateRow,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLogNow: () -> Unit,
    badge: String? = null,
) {
    ListItem(
        headlineContent = { Text(row.template.name) },
        supportingContent = { Text(rowSummary(row) + (badge?.let { " · $it" } ?: "")) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onLogNow) { Text(stringResource(Res.string.mealtpl_log_now_button)) }
                IconButton(onClick = onToggleFavorite) {
                    if (row.template.isFavorite) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = stringResource(Res.string.mealtpl_unfavorite_cd),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(Icons.Outlined.StarBorder, contentDescription = stringResource(Res.string.mealtpl_favorite_cd))
                    }
                }
            }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    )
}

@Composable
private fun LogNowDialog(
    template: MealTemplate,
    day: Long,
    slot: MealSlot,
    servings: Double?,
    preview: MacroTotals?,
    onSetDay: (Long) -> Unit,
    onSetSlot: (MealSlot) -> Unit,
    onSetServings: (Double?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.mealtpl_log_dialog_title, template.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DatePickerField(
                    label = stringResource(Res.string.mealtpl_date_label),
                    value = LocalDate.fromEpochDays(day),
                    onValueChange = { onSetDay(it.toEpochDays()) },
                )
                DropdownField(
                    label = stringResource(Res.string.mealtpl_slot_label),
                    options = MealSlot.entries.toList(),
                    selected = slot,
                    optionLabel = { it.displayName() },
                    onSelect = onSetSlot,
                )
                ServingsEatenField(
                    servings = servings,
                    onServingsChange = onSetServings,
                    preview = preview,
                    made = template.servings,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = (servings ?: 0.0) > 0.0) {
                Text(stringResource(Res.string.mealtpl_log_button))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShoppingListSheet(
    rows: List<TemplateRow>,
    servingsByTemplate: Map<Long, Double>,
    items: List<com.myhealth.domain.engine.nutrition.ShoppingListItem>,
    onAdjustServings: (Long, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var checked by remember { mutableStateOf(emptySet<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Text(
                    text = stringResource(Res.string.shopping_list_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            item {
                Text(
                    text = stringResource(Res.string.shopping_list_pick_templates),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(rows, key = { "tpl-${it.template.id}" }) { row ->
                val count = servingsByTemplate[row.template.id] ?: 0.0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.template.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onAdjustServings(row.template.id, -1.0) },
                            enabled = count > 0.0,
                        ) {
                            Icon(Icons.Filled.Remove, contentDescription = null)
                        }
                        Text(
                            text = stringResource(Res.string.shopping_list_servings_short, fmtServings(count)),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        IconButton(onClick = { onAdjustServings(row.template.id, 1.0) }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    }
                }
            }
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = stringResource(Res.string.shopping_list_items_heading),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (items.isEmpty()) {
                item {
                    Text(
                        text = stringResource(Res.string.shopping_list_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(items, key = { "shop-${it.ingredientId}-${it.unit.name}" }) { item ->
                    val key = "${item.ingredientId}-${item.unit.name}"
                    val isChecked = key in checked
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                checked = if (isChecked) checked - key else checked + key
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { on ->
                                checked = if (on) checked + key else checked - key
                            },
                        )
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = com.myhealth.ui.nutrition.quantityLabel(item.quantity, item.unit),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A list row's macros: the whole template when it makes one serving, else one serving of it and
 * how many it makes (P24), with the missing-ingredient note either way.
 */
@Composable
private fun rowSummary(row: TemplateRow): String {
    if (row.template.servings == 1.0) return macroSummary(row.totals, row.missingIngredients)
    val perServing = stringResource(
        Res.string.mealtpl_row_per_serving,
        macroSummary(row.perServing),
        fmtServings(row.template.servings),
    )
    return if (row.missingIngredients) stringResource(Res.string.mealtpl_macro_summary_missing, perServing) else perServing
}

/** "520 kcal · 31 g P · 54 g C · 18 g F", with a note when an ingredient is missing. */
@Composable
internal fun macroSummary(totals: MacroTotals, missingIngredients: Boolean = false): String {
    val base = stringResource(
        Res.string.mealtpl_macro_summary,
        totals.kcal,
        totals.proteinG,
        totals.carbsG,
        totals.fatG,
    )
    return if (missingIngredients) stringResource(Res.string.mealtpl_macro_summary_missing, base) else base
}

@Preview(showBackground = true, widthDp = 380, heightDp = 640)
@Composable
private fun MealTemplatesContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        MealTemplatesContent(
            state = MealTemplatesUiState(isLoading = false, rows = previewTemplateRows()),
            actions = MealTemplateListActions({}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

private fun previewTemplateRows(): List<TemplateRow> {
    fun template(id: Long, name: String, slot: MealSlot?, favorite: Boolean, servings: Double = 1.0) = MealTemplate(
        id = id,
        name = name,
        defaultSlot = slot,
        note = null,
        isFavorite = favorite,
        useCount = 3,
        lastUsedAtMillis = null,
        archived = false,
        items = emptyList(),
        createdAtMillis = 0L,
        updatedAtMillis = 0L,
        servings = servings,
    )
    return listOf(
        TemplateRow(
            template = template(1L, "Oatmeal with berries", MealSlot.BREAKFAST, true, servings = 2.0),
            totals = MacroTotals(kcal = 1024.0, proteinG = 21.0, carbsG = 74.0, fatG = 13.0, fiberG = 9.0, sugarG = 18.0, satFatG = 3.0, saltG = 0.4),
            missingIngredients = false,
        ),
        TemplateRow(
            template = template(2L, "Post-match shake", MealSlot.POST_WORKOUT, false),
            totals = MacroTotals(kcal = 340.0, proteinG = 38.0, carbsG = 32.0, fatG = 6.0, fiberG = 2.0, sugarG = 22.0, satFatG = 2.0, saltG = 0.3),
            missingIngredients = true,
        ),
    )
}
