package com.myhealth.ui.activities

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.myhealth.di.rememberVm
import com.myhealth.domain.model.GearItem
import com.myhealth.domain.model.GearUsage
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.repository.GearRepository
import com.myhealth.resources.*
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.displayName
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GearUiState(
    val isLoading: Boolean = true,
    val items: List<GearUsage> = emptyList(),
    val editing: GearItem? = null,
    val isCreating: Boolean = false,
)

class GearViewModel(
    private val gearRepo: GearRepository,
) : ViewModel() {

    private val editing = MutableStateFlow<GearItem?>(null)
    private val creating = MutableStateFlow(false)

    val state: StateFlow<GearUiState> = combine(
        gearRepo.observeAllWithUsage(),
        editing,
        creating,
    ) { items, edit, isCreate ->
        GearUiState(
            isLoading = false,
            items = items,
            editing = edit,
            isCreating = isCreate,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GearUiState())

    fun startCreate() {
        editing.value = null
        creating.value = true
    }

    fun startEdit(item: GearItem) {
        creating.value = false
        editing.value = item
    }

    fun dismissDialog() {
        editing.value = null
        creating.value = false
    }

    fun save(item: GearItem) {
        viewModelScope.launch {
            gearRepo.upsert(item)
            editing.value = null
            creating.value = false
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            gearRepo.delete(id)
            editing.value = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GearScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = rememberVm { graph -> GearViewModel(graph.gearRepo) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.gear_screen_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = vm::startCreate) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.gear_add_button))
            }
        },
    ) { innerPadding ->
        if (!state.isLoading && state.items.isEmpty()) {
            EmptyState(
                title = stringResource(Res.string.gear_empty_title),
                message = stringResource(Res.string.gear_empty_message),
                actionLabel = stringResource(Res.string.gear_add_button),
                onAction = vm::startCreate,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(SCREEN_PADDING),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.items, key = { it.gear.id }) { usage ->
                    GearUsageCard(usage = usage, onClick = { vm.startEdit(usage.gear) })
                }
            }
        }
    }

    if (state.isCreating || state.editing != null) {
        GearEditDialog(
            initial = state.editing,
            onSave = vm::save,
            onDelete = state.editing?.let { g -> { vm.delete(g.id) } },
            onDismiss = vm::dismissDialog,
        )
    }
}

@Composable
private fun GearUsageCard(usage: GearUsage, onClick: () -> Unit) {
    val g = usage.gear
    val title = if (g.brand.isNullOrBlank()) g.name else "${g.brand} ${g.name}"
    SectionCard(
        title = title,
        modifier = Modifier.clickable(onClick = onClick),
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (g.isDefault && !g.retired) {
                    AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(Res.string.gear_badge_default)) })
                }
                if (g.retired) {
                    AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(Res.string.gear_badge_retired)) })
                }
            }
        },
    ) {
        Text(
            text = g.sportGroup.displayName(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val frac = usage.fractionOfMax
        if (frac != null && g.maxDistanceMeters != null) {
            val pct = (frac * 100.0).toInt()
            LinearProgressIndicator(
                progress = { frac.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = if (usage.isOverRetirement) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Text(
                text = stringResource(
                    Res.string.gear_usage_of_max_format,
                    fmtDecimal(usage.totalDistanceKm, 1),
                    fmtDecimal(g.maxDistanceMeters / 1000.0, 0),
                    pct,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(
                text = stringResource(
                    Res.string.gear_usage_format,
                    fmtDecimal(usage.totalDistanceKm, 1),
                    usage.activityCount,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (usage.isOverRetirement) {
            Text(
                text = stringResource(Res.string.gear_warning_over),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (usage.isApproachingRetirement) {
            Text(
                text = stringResource(Res.string.gear_warning_retire),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun GearEditDialog(
    initial: GearItem?,
    onSave: (GearItem) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var brand by remember(initial) { mutableStateOf(initial?.brand.orEmpty()) }
    var sportGroup by remember(initial) { mutableStateOf(initial?.sportGroup ?: SportGroup.RUN) }
    var maxKm by remember(initial) { mutableStateOf<Double?>(initial?.maxDistanceMeters?.div(1000.0) ?: 700.0) }
    var isDefault by remember(initial) { mutableStateOf(initial?.isDefault ?: false) }
    var retired by remember(initial) { mutableStateOf(initial?.retired ?: false) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(if (initial == null) Res.string.gear_add_button else Res.string.gear_edit_title))
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.gear_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text(stringResource(Res.string.gear_brand_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                DropdownField(
                    label = stringResource(Res.string.gear_sport_label),
                    options = listOf(SportGroup.RUN, SportGroup.CYCLE, SportGroup.SOCCER, SportGroup.WALK, SportGroup.ROW, SportGroup.OTHER),
                    selected = sportGroup,
                    optionLabel = { if (it == SportGroup.ROW) "Rowing" else it.name.lowercase().replaceFirstChar(Char::uppercase) },
                    onSelect = { sportGroup = it },
                )
                NumberField(
                    label = stringResource(Res.string.gear_max_km_label),
                    value = maxKm,
                    onValueChange = { maxKm = it },
                    decimals = 0,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.gear_default_label, sportGroup.displayName()),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = isDefault && !retired, onCheckedChange = { isDefault = it }, enabled = !retired)
                }
                if (initial != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.gear_retired_label))
                        Switch(checked = retired, onCheckedChange = { retired = it; if (it) isDefault = false })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.gear_note_label)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onSave(
                            GearItem(
                                id = initial?.id ?: 0L,
                                name = trimmed,
                                brand = brand.trim().ifEmpty { null },
                                sportGroup = sportGroup,
                                purchaseDay = initial?.purchaseDay,
                                maxDistanceMeters = maxKm?.takeIf { it > 0.0 }?.times(1000.0),
                                isDefault = isDefault && !retired,
                                retired = retired,
                                note = note.trim().ifEmpty { null },
                                createdAtMillis = initial?.createdAtMillis ?: 0L,
                            ),
                        )
                    }
                },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}
