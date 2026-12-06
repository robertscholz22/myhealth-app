package com.myhealth.ui.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.myhealth.domain.util.utcDateOfMillis
import com.myhealth.domain.util.utcMidnightMillis
import com.myhealth.resources.*
import com.myhealth.ui.common.usText
import org.jetbrains.compose.resources.StringResource
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.engine.cycle.CycleStats
import com.myhealth.domain.engine.cycle.CycleStatsEngine
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleEntry
import com.myhealth.domain.model.CycleForecast
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.CycleSymptom
import com.myhealth.domain.model.FlowLevel
import com.myhealth.domain.model.PeriodSessionKind
import com.myhealth.domain.util.epochDayDate
import com.myhealth.ui.common.DatePickerField
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.UiMessage
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.resolve
import com.myhealth.ui.theme.MyHealthTheme
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** Cycle screen (PLAN §5 P11.3), reached from More → "Cycle" — only shown there while
 * [com.myhealth.domain.repository.CycleRepository.isTrackingEnabled] is true. */
@Composable
fun CycleScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
) {
    val vm = rememberDayVm { graph ->
        CycleViewModel(graph.cycleRepo, graph.clock, graph.settings, graph.cycleDailyLogRepo)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }

    CycleContent(
        state = state,
        onBack = onBack,
        onLogStartClick = vm::openLogStartDialog,
        onPeriodEndedClick = vm::openPeriodEndedDialog,
        onLogSymptomsClick = vm::openDailyLogDialog,
        onEditEntryClick = vm::openEditEntry,
        onDeleteClick = vm::requestDelete,
        onPeriodKindChange = vm::setPeriodSessionKind,
        snackbarHostState = snackbar,
        showTopBar = showTopBar,
        modifier = modifier,
    )

    if (state.showLogStartDialog) {
        CycleDatePickerDialog(
            titleRes = Res.string.cycle_dialog_log_period_start_title,
            initialDay = state.today,
            onDismiss = vm::dismissLogStartDialog,
            onConfirm = vm::logPeriodStart,
        )
    }
    if (state.showPeriodEndedDialog) {
        CycleDatePickerDialog(
            titleRes = Res.string.cycle_dialog_period_ended_title,
            initialDay = state.today,
            onDismiss = vm::dismissPeriodEndedDialog,
            onConfirm = vm::logPeriodEnded,
        )
    }
    if (state.showDailyLogDialog) {
        CycleDailyLogDialog(
            day = state.today,
            initial = state.todayLog,
            onDismiss = vm::dismissDailyLogDialog,
            onSave = vm::saveDailyLog,
        )
    }
    state.editingEntry?.let { entry ->
        EditCycleEntryDialog(
            entry = entry,
            onDismiss = vm::dismissEditEntry,
            onSave = vm::saveEditedEntry,
        )
    }
    state.pendingDeleteId?.let {
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            title = { Text(stringResource(Res.string.cycle_delete_confirm_title)) },
            text = { Text(stringResource(Res.string.cycle_delete_confirm_message)) },
            confirmButton = { TextButton(onClick = vm::confirmDelete) { Text(stringResource(Res.string.action_delete)) } },
            dismissButton = { TextButton(onClick = vm::cancelDelete) { Text(stringResource(Res.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleContent(
    state: CycleUiState,
    onBack: () -> Unit,
    onLogStartClick: () -> Unit,
    onPeriodEndedClick: () -> Unit,
    onDeleteClick: (Long) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    onLogSymptomsClick: () -> Unit = {},
    onEditEntryClick: (CycleEntry) -> Unit = {},
    onPeriodKindChange: (PeriodSessionKind, Boolean) -> Unit = { _, _ -> },
    showTopBar: Boolean = true,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.cycle_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (!state.isLoading && !state.hasEntries) {
            EmptyState(
                title = stringResource(Res.string.cycle_empty_title),
                message = stringResource(Res.string.cycle_empty_message),
                icon = Icons.Filled.Favorite,
                actionLabel = stringResource(Res.string.cycle_action_log_period_start),
                onAction = onLogStartClick,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                StatusCard(
                    status = state.status,
                    confidenceMessage = state.confidenceMessage,
                )
            }
            item {
                ActionsRow(
                    canMarkEnded = state.latestEntry?.periodEndDay == null && state.latestEntry != null,
                    onLogStartClick = onLogStartClick,
                    onPeriodEndedClick = onPeriodEndedClick,
                )
            }
            item {
                TodaySymptomsCard(
                    log = state.todayLog,
                    onEditClick = onLogSymptomsClick,
                )
            }
            if (state.stats.completedCycles > 0 || state.stats.avgPeriodLengthDays != null || state.stats.patterns.isNotEmpty()) {
                item { CycleStatsCard(state.stats) }
            }
            item { PeriodSessionsCard(state.periodSessionKinds, onPeriodKindChange) }
            item { ForecastSection(state.forecast) }
            item { HistorySection(state.historyRows, onEditEntryClick, onDeleteClick) }
        }
    }
}

@Composable
private fun StatusCard(status: CycleStatus?, confidenceMessage: UiMessage?) {
    SectionCard(title = stringResource(Res.string.cycle_status_title)) {
        if (status == null) {
            Text(stringResource(Res.string.cycle_empty_message), style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(phaseLabelRes(status.phase))) })
            if (status.isLateLuteal) {
                AssistChip(onClick = {}, enabled = false, label = { Text(stringResource(Res.string.cycle_late_luteal_chip)) })
            }
        }
        Text(
            text = dayOfCycleLabel(status.dayOfCycle, status.cycleLengthDays),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(countdownLabel(status.day, status.nextPeriodStart), style = MaterialTheme.typography.bodyMedium)
        Text(ovulationLabel(status.ovulationDay), style = MaterialTheme.typography.bodyMedium)
        Text(fertileWindowLabel(status.fertileWindow), style = MaterialTheme.typography.bodyMedium)
        confidenceMessage?.let {
            Text(
                text = it.resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActionsRow(canMarkEnded: Boolean, onLogStartClick: () -> Unit, onPeriodEndedClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onLogStartClick, modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.cycle_action_log_period_start))
        }
        OutlinedButton(onClick = onPeriodEndedClick, enabled = canMarkEnded, modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.cycle_action_period_ended))
        }
    }
}

/** 0.10.3: which kinds of session the suggestions may contain on period days. */
@Composable
private fun PeriodSessionsCard(allowed: Set<PeriodSessionKind>, onChange: (PeriodSessionKind, Boolean) -> Unit) {
    SectionCard(title = stringResource(Res.string.cycle_period_sessions_title)) {
        PeriodSessionKind.entries.forEach { kind ->
            val checked = kind in allowed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onChange(kind, it) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Text(stringResource(periodKindLabel(kind)), style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(
            text = stringResource(Res.string.cycle_period_sessions_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun periodKindLabel(kind: PeriodSessionKind): StringResource = when (kind) {
    PeriodSessionKind.STRENGTH -> Res.string.cycle_period_kind_strength
    PeriodSessionKind.ENDURANCE -> Res.string.cycle_period_kind_endurance
    PeriodSessionKind.RECOVERY -> Res.string.cycle_period_kind_recovery
    PeriodSessionKind.MOBILITY -> Res.string.cycle_period_kind_mobility
}

private const val ROW_DATE_FORMAT = "d MMM yyyy"

@Composable
private fun ForecastSection(forecast: CycleForecast) {
    SectionCard(title = stringResource(Res.string.cycle_forecast_title)) {
        if (forecast.isEmpty) {
            Text(stringResource(Res.string.cycle_forecast_empty), style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        forecast.cycles.forEach { cycle ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${cycle.periodStart.epochDayDate().usText(ROW_DATE_FORMAT)} – " +
                        cycle.periodEnd.epochDayDate().usText(ROW_DATE_FORMAT),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(Res.string.cycle_forecast_ovulation_format, cycle.ovulationDay.epochDayDate().usText(ROW_DATE_FORMAT)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TodaySymptomsCard(log: CycleDailyLog?, onEditClick: () -> Unit) {
    SectionCard(title = stringResource(Res.string.cycle_symptoms_title)) {
        if (log == null) {
            Text(
                text = stringResource(Res.string.cycle_symptoms_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val parts = buildList {
                log.flow?.let { add(it.name.lowercase().replaceFirstChar { c -> c.uppercase() }) }
                log.cramps?.let { add("Cramps $it/3") }
                log.energy?.let { add("Energy $it/5") }
                log.bbtCelsius?.let { add("${fmtDecimal(it, 2)} °C") }
                log.symptoms.forEach { sym ->
                    add(sym.name.lowercase().replace('_', ' ').replaceFirstChar { c -> c.uppercase() })
                }
            }
            Text(
                text = if (parts.isNotEmpty()) parts.joinToString(" · ") else stringResource(Res.string.cycle_symptoms_empty),
                style = MaterialTheme.typography.bodyMedium,
            )
            log.note?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onEditClick) {
                Text(
                    stringResource(
                        if (log == null) Res.string.cycle_symptoms_log_btn else Res.string.cycle_symptoms_update_btn,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CycleStatsCard(stats: CycleStats) {
    SectionCard(title = stringResource(Res.string.cycle_stats_title)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CycleStatsEngine.formatAvgDays(stats.avgCycleLengthDays)?.let { avg ->
                Column {
                    Text(
                        stringResource(Res.string.cycle_stats_avg_cycle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(avg, style = MaterialTheme.typography.titleMedium)
                }
            }
            if (stats.minCycleLengthDays != null && stats.maxCycleLengthDays != null) {
                Column {
                    Text(
                        stringResource(Res.string.cycle_stats_range),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("${stats.minCycleLengthDays}–${stats.maxCycleLengthDays} d", style = MaterialTheme.typography.titleMedium)
                }
            }
            CycleStatsEngine.formatAvgDays(stats.avgPeriodLengthDays)?.let { avgP ->
                Column {
                    Text(
                        stringResource(Res.string.cycle_stats_avg_period),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(avgP, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        stats.patterns.forEach { p ->
            val phaseLabel = stringResource(phaseLabelRes(p.phase))
            Text(
                text = stringResource(
                    Res.string.cycle_stats_pattern_format,
                    p.label,
                    p.cyclesWithSymptom,
                    p.totalCycles,
                    phaseLabel,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HistorySection(
    rows: List<CycleHistoryRow>,
    onEdit: (CycleEntry) -> Unit,
    onDelete: (Long) -> Unit,
) {
    SectionCard(title = stringResource(Res.string.cycle_history_title)) {
        if (rows.isEmpty()) {
            Text(stringResource(Res.string.cycle_history_empty), style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        rows.forEach { row -> HistoryRow(row, onEdit, onDelete) }
    }
}

@Composable
private fun HistoryRow(
    row: CycleHistoryRow,
    onEdit: (CycleEntry) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val entry = row.entry
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.periodStartDay.epochDayDate().usText(ROW_DATE_FORMAT), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = listOfNotNull(
                    entry.periodLengthDays?.let { stringResource(Res.string.cycle_history_period_days_format, it) }
                        ?: stringResource(Res.string.cycle_history_ongoing),
                    row.cycleLengthDays?.let { stringResource(Res.string.cycle_history_cycle_length_format, it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entry.note?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row {
            IconButton(onClick = { onEdit(entry) }) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(Res.string.cycle_edit_entry_title))
            }
            IconButton(onClick = { onDelete(entry.id) }) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CycleDailyLogDialog(
    day: Long,
    initial: CycleDailyLog?,
    onDismiss: () -> Unit,
    onSave: (CycleDailyLog) -> Unit,
) {
    var flow by remember(initial) { mutableStateOf(initial?.flow) }
    var cramps by remember(initial) { mutableStateOf(initial?.cramps) }
    var energy by remember(initial) { mutableStateOf(initial?.energy) }
    var symptoms by remember(initial) { mutableStateOf(initial?.symptoms ?: emptySet()) }
    var bbt by remember(initial) { mutableStateOf(initial?.bbtCelsius) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.cycle_symptoms_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(Res.string.cycle_symptoms_flow_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowLevel.entries.forEach { lvl ->
                        FilterChip(
                            selected = flow == lvl,
                            onClick = { flow = if (flow == lvl) null else lvl },
                            label = { Text(lvl.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
                Text(stringResource(Res.string.cycle_symptoms_cramps_label), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..3).forEach { v ->
                        FilterChip(
                            selected = cramps == v,
                            onClick = { cramps = if (cramps == v) null else v },
                            label = { Text(v.toString()) },
                        )
                    }
                }
                Text(stringResource(Res.string.cycle_symptoms_energy_label), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { v ->
                        FilterChip(
                            selected = energy == v,
                            onClick = { energy = if (energy == v) null else v },
                            label = { Text(v.toString()) },
                        )
                    }
                }
                Text(stringResource(Res.string.cycle_symptoms_tags_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CycleSymptom.entries.forEach { sym ->
                        val selected = sym in symptoms
                        FilterChip(
                            selected = selected,
                            onClick = { symptoms = if (selected) symptoms - sym else symptoms + sym },
                            label = { Text(sym.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
                NumberField(
                    label = stringResource(Res.string.cycle_symptoms_bbt_label),
                    value = bbt,
                    onValueChange = { bbt = it },
                    suffix = "°C",
                    decimals = 2,
                    min = 34.0,
                    max = 40.0,
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.cycle_symptoms_note_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        CycleDailyLog(
                            day = day,
                            flow = flow,
                            cramps = cramps,
                            energy = energy,
                            mood = initial?.mood,
                            symptoms = symptoms,
                            bbtCelsius = bbt,
                            note = note.trim().ifBlank { null },
                        ),
                    )
                },
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
private fun EditCycleEntryDialog(
    entry: CycleEntry,
    onDismiss: () -> Unit,
    onSave: (CycleEntry) -> Unit,
) {
    var startDate by remember(entry) { mutableStateOf<LocalDate?>(entry.periodStartDay.epochDayDate()) }
    var endDate by remember(entry) { mutableStateOf<LocalDate?>(entry.periodEndDay?.epochDayDate()) }
    var note by remember(entry) { mutableStateOf(entry.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.cycle_edit_entry_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DatePickerField(
                    label = stringResource(Res.string.cycle_edit_start_label),
                    value = startDate,
                    onValueChange = { startDate = it },
                )
                DatePickerField(
                    label = stringResource(Res.string.cycle_edit_end_label),
                    value = endDate,
                    onValueChange = { endDate = it },
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.cycle_edit_note_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val start = startDate?.toEpochDays() ?: entry.periodStartDay
                    onSave(
                        entry.copy(
                            periodStartDay = start,
                            periodEndDay = endDate?.toEpochDays(),
                            note = note.trim().ifBlank { null },
                        ),
                    )
                },
                enabled = startDate != null,
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/** Opens directly on [initialDay] (default "today", per PLAN §5 P11.3) — no extra tap to open a
 * text field first, since both actions this backs are a single date pick. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleDatePickerDialog(
    titleRes: StringResource,
    initialDay: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.fromEpochDays(initialDay).utcMidnightMillis(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { millis ->
                    onConfirm(utcDateOfMillis(millis).toEpochDays())
                }
            }) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    ) {
        Column {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            )
            DatePicker(state = pickerState)
        }
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 900)
@Composable
private fun CycleContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        CycleContent(
            state = previewCycleUiState(),
            onBack = {},
            onLogStartClick = {},
            onPeriodEndedClick = {},
            onDeleteClick = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 900, name = "Empty")
@Composable
private fun CycleContentEmptyPreview() {
    MyHealthTheme(dynamicColor = false) {
        CycleContent(
            state = CycleUiState(isLoading = false, trackingEnabled = true, today = LocalDate(2026, 9, 14).toEpochDays()),
            onBack = {},
            onLogStartClick = {},
            onPeriodEndedClick = {},
            onDeleteClick = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
