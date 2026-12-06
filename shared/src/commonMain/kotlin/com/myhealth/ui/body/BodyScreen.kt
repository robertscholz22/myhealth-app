package com.myhealth.ui.body

import com.myhealth.ui.common.rememberDeleteConfirmation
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.ui.common.DatePickerField
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.LoadingBox
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.charts.BarChartCard
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.charts.dropGaps
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.fmtKg
import com.myhealth.ui.theme.MyHealthTheme
import com.myhealth.domain.util.epochDayDate

@Composable
fun BodyScreen(modifier: Modifier = Modifier) {
    val vm = rememberDayVm { graph ->
        BodyViewModel(
            profileRepo = graph.profileRepo,
            bodyRepo = graph.bodyRepo,
            healthRepo = graph.healthRepo,
            syncScheduler = graph.syncScheduler,
            clock = graph.clock,
            bodyCircumferenceRepo = graph.bodyCircumferenceRepo,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    val confirmDelete = rememberDeleteConfirmation(stringResource(Res.string.body_delete_confirm), vm::delete)

    BodyContent(
        state = state,
        onRangeSelect = vm::setRange,
        onLogWeightClick = vm::openLogDialog,
        onEditMeasurement = vm::openEditDialog,
        onDismissDialog = vm::dismissLogDialog,
        onSaveWeight = vm::logWeight,
        onDelete = confirmDelete,
        onOpenCircumferenceDialog = vm::openCircumferenceDialog,
        onDismissCircumferenceDialog = vm::dismissCircumferenceDialog,
        onSaveCircumference = vm::saveCircumference,
        onDeleteCircumference = vm::deleteCircumference,
        modifier = modifier,
    )
}

@Composable
private fun BodyContent(
    state: BodyUiState,
    onRangeSelect: (BodyRange) -> Unit,
    onLogWeightClick: () -> Unit,
    onDismissDialog: () -> Unit,
    onSaveWeight: (Double, Double?, Long, Double?, Double?, Double?, String?, Long) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onEditMeasurement: (BodyMeasurement) -> Unit = {},
    onOpenCircumferenceDialog: () -> Unit = {},
    onDismissCircumferenceDialog: () -> Unit = {},
    onSaveCircumference: (BodyCircumference) -> Unit = {},
    onDeleteCircumference: (Long) -> Unit = {},
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            FloatingActionButton(onClick = onLogWeightClick) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.body_log_weight_title))
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { CurrentWeightCard(state.latest, state.goalWeightKg, state.deltaToGoalKg) }
            item { RangeSelector(state.range, onRangeSelect) }
            item { WeightChartCard(state) }
            item { BodyFatChartCard(state) }
            if (state.hasLbmData) {
                item { LbmChartCard(state) }
            }
            item { RestingHrChartCard(state) }
            item { SleepChartCard(state) }
            if (state.hasAnyVitalsData) {
                item {
                    Text(
                        text = stringResource(Res.string.body_vitals_section_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (state.hasHrvData) item { HrvChartCard(state) }
                if (state.hasStepsData) item { StepsChartCard(state) }
                if (state.hasVo2MaxData) item { Vo2MaxChartCard(state) }
                if (state.hasSpo2OrRespData) item { Spo2AndRespChartCard(state) }
                if (state.hasBodyBatteryOrStressData) item { BodyBatteryAndStressChartCard(state) }
            }
            item {
                TapeMeasurementsCard(
                    state = state,
                    onAddClick = onOpenCircumferenceDialog,
                    onDelete = onDeleteCircumference,
                )
            }
            item {
                Text(
                    text = stringResource(Res.string.body_history_title, state.range.days),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (state.isLoading) {
                item { LoadingBox() }
            } else if (state.measurements.isEmpty()) {
                // P8.6: the same icon + title + message + action shape as every other list screen.
                item {
                    EmptyState(
                        title = stringResource(Res.string.body_empty_title),
                        message = stringResource(Res.string.body_empty_history, state.range.days),
                        icon = Icons.Filled.MonitorWeight,
                        actionLabel = stringResource(Res.string.body_log_weight_title),
                        onAction = onLogWeightClick,
                    )
                }
            } else {
                items(state.measurements, key = { it.id }) { measurement ->
                    MeasurementRow(
                        measurement = measurement,
                        onEdit = if (measurement.source == ActivitySource.MANUAL) {
                            { onEditMeasurement(measurement) }
                        } else {
                            null
                        },
                        onDelete = { onDelete(measurement.id) },
                    )
                }
            }
        }
    }

    if (state.showLogDialog) {
        LogWeightDialog(
            initial = state.editingMeasurement,
            defaultDay = state.today,
            onDismiss = onDismissDialog,
            onSave = onSaveWeight,
        )
    }

    if (state.showCircumferenceDialog) {
        LogCircumferenceDialog(
            defaultDay = state.today,
            onDismiss = onDismissCircumferenceDialog,
            onSave = onSaveCircumference,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeSelector(selected: BodyRange, onSelect: (BodyRange) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        BodyRange.entries.forEachIndexed { index, range ->
            SegmentedButton(
                selected = range == selected,
                onClick = { onSelect(range) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = BodyRange.entries.size),
            ) { Text(stringResource(range.labelRes)) }
        }
    }
}

/** Weight, its dashed 7-day average and the goal-weight line (PLAN P8.3). */
@Composable
private fun WeightChartCard(state: BodyUiState) {
    val daily = weightPoints(state.measurements, state.fromDay, state.today)
    LineChartCard(
        title = stringResource(Res.string.body_chart_weight_title),
        series = listOf(
            // The average is computed on the daily grid, then both lines drop the un-weighed days
            // so an every-third-day routine still reads as one trend rather than a dot cloud.
            ChartSeries(name = stringResource(Res.string.body_chart_weight_series), points = daily.dropGaps()),
            ChartSeries(
                name = stringResource(Res.string.body_chart_weight_avg_series),
                points = movingAveragePoints(daily).dropGaps(),
                dashed = true,
            ),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        goalLine = state.goalWeightKg,
        emptyMessage = stringResource(Res.string.body_chart_weight_empty),
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun BodyFatChartCard(state: BodyUiState) {
    LineChartCard(
        title = stringResource(Res.string.body_chart_body_fat_title),
        series = listOf(
            ChartSeries(
                name = stringResource(Res.string.body_chart_body_fat_series),
                points = bodyFatPoints(state.measurements, state.fromDay, state.today).dropGaps(),
            ),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        emptyMessage = stringResource(Res.string.body_chart_body_fat_empty),
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun RestingHrChartCard(state: BodyUiState) {
    LineChartCard(
        title = stringResource(Res.string.body_chart_resting_hr_title),
        series = listOf(
            ChartSeries(
                name = stringResource(Res.string.body_chart_resting_hr_series),
                points = restingHrPoints(state.health, state.fromDay, state.today),
            ),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = stringResource(Res.string.body_chart_resting_hr_empty),
    )
}

@Composable
private fun SleepChartCard(state: BodyUiState) {
    val hours = sleepHoursBars(state.sleep, state.sleepFromNight, state.today)
    BarChartCard(
        title = stringResource(Res.string.body_chart_sleep_title, SLEEP_BAR_NIGHTS),
        values = if (hours.all { it == 0.0 }) emptyList() else hours,
        xLabels = nightAxisLabels(state.sleepFromNight, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        highlightIndex = hours.lastIndex.takeIf { it >= 0 },
        emptyMessage = stringResource(Res.string.body_chart_sleep_empty, SLEEP_BAR_NIGHTS),
    )
}

@Composable
private fun LbmChartCard(state: BodyUiState) {
    val lbm = leanBodyMassPoints(state.measurements, state.fromDay, state.today).dropGaps()
    val fat = fatMassPoints(state.measurements, state.fromDay, state.today).dropGaps()
    LineChartCard(
        title = stringResource(Res.string.body_lbm_chart_title),
        series = listOf(
            ChartSeries(name = stringResource(Res.string.body_lbm_series), points = lbm),
            ChartSeries(name = stringResource(Res.string.body_fat_mass_series), points = fat, dashed = true),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        emptyMessage = "",
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun HrvChartCard(state: BodyUiState) {
    val daily = hrvPoints(state.health, state.fromDay, state.today)
    LineChartCard(
        title = stringResource(Res.string.body_chart_hrv_title),
        series = listOf(
            ChartSeries(name = stringResource(Res.string.body_chart_hrv_series), points = daily.dropGaps()),
            ChartSeries(
                name = stringResource(Res.string.body_chart_weight_avg_series),
                points = movingAveragePoints(daily).dropGaps(),
                dashed = true,
            ),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = "",
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun StepsChartCard(state: BodyUiState) {
    val bars = stepsBars(state.health, state.fromDay, state.today)
    BarChartCard(
        title = stringResource(Res.string.body_chart_steps_title),
        values = bars,
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 0) },
        highlightIndex = bars.lastIndex.takeIf { it >= 0 },
        goalLine = state.dailyStepGoal.toDouble(),
        emptyMessage = "",
    )
}

@Composable
private fun Vo2MaxChartCard(state: BodyUiState) {
    LineChartCard(
        title = stringResource(Res.string.body_chart_vo2max_title),
        series = listOf(
            ChartSeries(
                name = stringResource(Res.string.body_chart_vo2max_series),
                points = vo2MaxPoints(state.health, state.fromDay, state.today).dropGaps(),
            ),
        ),
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        emptyMessage = "",
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun Spo2AndRespChartCard(state: BodyUiState) {
    val spo2 = spo2Points(state.health, state.fromDay, state.today).dropGaps()
    val resp = respRatePoints(state.health, state.fromDay, state.today).dropGaps()
    val series = buildList {
        if (spo2.size >= 2) add(ChartSeries(name = stringResource(Res.string.body_chart_spo2_series), points = spo2))
        if (resp.size >= 2) add(ChartSeries(name = stringResource(Res.string.body_chart_resp_series), points = resp, dashed = true))
    }
    LineChartCard(
        title = stringResource(Res.string.body_chart_spo2_title),
        series = series,
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        emptyMessage = "",
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun BodyBatteryAndStressChartCard(state: BodyUiState) {
    val bb = bodyBatteryPoints(state.health, state.fromDay, state.today).dropGaps()
    val stress = stressPoints(state.health, state.fromDay, state.today).dropGaps()
    val series = buildList {
        if (bb.size >= 2) add(ChartSeries(name = stringResource(Res.string.body_chart_bb_series), points = bb))
        if (stress.size >= 2) add(ChartSeries(name = stringResource(Res.string.body_chart_stress_series), points = stress, dashed = true))
    }
    LineChartCard(
        title = stringResource(Res.string.body_chart_bb_title),
        series = series,
        xLabels = dayAxisLabels(state.fromDay, state.today),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = "",
        xRange = state.fromDay.toDouble()..state.today.toDouble(),
    )
}

@Composable
private fun TapeMeasurementsCard(
    state: BodyUiState,
    onAddClick: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    SectionCard(title = stringResource(Res.string.body_circumference_title)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onAddClick) {
                Text(stringResource(Res.string.body_circumference_add))
            }
        }
        if (state.hasWaistChart) {
            LineChartCard(
                title = stringResource(Res.string.body_circ_chart_title),
                series = listOf(
                    ChartSeries(
                        name = stringResource(Res.string.body_circ_waist),
                        points = waistPoints(state.circumferences, state.fromDay, state.today).dropGaps(),
                    ),
                ),
                xLabels = dayAxisLabels(state.fromDay, state.today),
                yFormatter = { fmtDecimal(it, 1) },
                emptyMessage = "",
                xRange = state.fromDay.toDouble()..state.today.toDouble(),
            )
        }
        if (state.circumferences.isEmpty()) {
            Text(
                text = stringResource(Res.string.body_circumference_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.circumferences.take(8).forEach { c ->
                val summary = listOfNotNull(
                    c.waistCm?.let { "W ${fmtDecimal(it, 1)}" },
                    c.hipsCm?.let { "H ${fmtDecimal(it, 1)}" },
                    c.chestCm?.let { "Ch ${fmtDecimal(it, 1)}" },
                    c.neckCm?.let { "N ${fmtDecimal(it, 1)}" },
                    c.leftArmCm?.let { "LA ${fmtDecimal(it, 1)}" },
                    c.rightArmCm?.let { "RA ${fmtDecimal(it, 1)}" },
                    c.leftThighCm?.let { "LT ${fmtDecimal(it, 1)}" },
                    c.rightThighCm?.let { "RT ${fmtDecimal(it, 1)}" },
                ).joinToString(" · ")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(c.day.epochDayDate().toString(), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (summary.isNotBlank()) "$summary cm" else "—",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        c.note?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { onDelete(c.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun LogCircumferenceDialog(
    defaultDay: Long,
    onDismiss: () -> Unit,
    onSave: (BodyCircumference) -> Unit,
) {
    var date by remember(defaultDay) { mutableStateOf(defaultDay.takeIf { it > 0L }?.epochDayDate()) }
    var waist by remember { mutableStateOf<Double?>(null) }
    var hips by remember { mutableStateOf<Double?>(null) }
    var chest by remember { mutableStateOf<Double?>(null) }
    var neck by remember { mutableStateOf<Double?>(null) }
    var leftArm by remember { mutableStateOf<Double?>(null) }
    var rightArm by remember { mutableStateOf<Double?>(null) }
    var leftThigh by remember { mutableStateOf<Double?>(null) }
    var rightThigh by remember { mutableStateOf<Double?>(null) }
    var note by remember { mutableStateOf("") }

    val hasAny = listOf(waist, hips, chest, neck, leftArm, rightArm, leftThigh, rightThigh).any { it != null }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.body_circumference_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DatePickerField(
                    label = stringResource(Res.string.body_date_field),
                    value = date,
                    onValueChange = { date = it },
                )
                NumberField(label = stringResource(Res.string.body_circ_waist), value = waist, onValueChange = { waist = it }, suffix = "cm", decimals = 1, min = 30.0, max = 200.0)
                NumberField(label = stringResource(Res.string.body_circ_hips), value = hips, onValueChange = { hips = it }, suffix = "cm", decimals = 1, min = 40.0, max = 220.0)
                NumberField(label = stringResource(Res.string.body_circ_chest), value = chest, onValueChange = { chest = it }, suffix = "cm", decimals = 1, min = 40.0, max = 200.0)
                NumberField(label = stringResource(Res.string.body_circ_neck), value = neck, onValueChange = { neck = it }, suffix = "cm", decimals = 1, min = 20.0, max = 70.0)
                NumberField(label = stringResource(Res.string.body_circ_left_arm), value = leftArm, onValueChange = { leftArm = it }, suffix = "cm", decimals = 1, min = 15.0, max = 80.0)
                NumberField(label = stringResource(Res.string.body_circ_right_arm), value = rightArm, onValueChange = { rightArm = it }, suffix = "cm", decimals = 1, min = 15.0, max = 80.0)
                NumberField(label = stringResource(Res.string.body_circ_left_thigh), value = leftThigh, onValueChange = { leftThigh = it }, suffix = "cm", decimals = 1, min = 25.0, max = 120.0)
                NumberField(label = stringResource(Res.string.body_circ_right_thigh), value = rightThigh, onValueChange = { rightThigh = it }, suffix = "cm", decimals = 1, min = 25.0, max = 120.0)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.body_note_field)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosenDay = date?.toEpochDays() ?: defaultDay
                    onSave(
                        BodyCircumference(
                            day = chosenDay,
                            waistCm = waist,
                            hipsCm = hips,
                            chestCm = chest,
                            neckCm = neck,
                            leftArmCm = leftArm,
                            rightArmCm = rightArm,
                            leftThighCm = leftThigh,
                            rightThighCm = rightThigh,
                            note = note.trim().ifBlank { null },
                        ),
                    )
                },
                enabled = hasAny,
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
private fun CurrentWeightCard(latest: BodyMeasurement?, goalWeightKg: Double?, deltaToGoalKg: Double?) {
    SectionCard(title = stringResource(Res.string.body_current_weight_title)) {
        if (latest?.weightKg == null) {
            Text(stringResource(Res.string.body_no_weight_yet))
        } else {
            Text(
                text = fmtKg(latest.weightKg!!),
                style = MaterialTheme.typography.headlineMedium,
            )
            if (goalWeightKg != null && deltaToGoalKg != null) {
                val delta = fmtDecimal(kotlin.math.abs(deltaToGoalKg), 1)
                val message = when {
                    kotlin.math.abs(deltaToGoalKg) < 0.05 -> stringResource(Res.string.body_goal_reached_message)
                    deltaToGoalKg > 0 -> stringResource(Res.string.body_above_goal_message, delta, fmtDecimal(goalWeightKg, 1))
                    else -> stringResource(Res.string.body_below_goal_message, delta, fmtDecimal(goalWeightKg, 1))
                }
                Text(text = message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MeasurementRow(
    measurement: BodyMeasurement,
    onEdit: (() -> Unit)? = null,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onEdit != null) Modifier.clickable(onClick = onEdit) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(measurement.day.epochDayDate().toString())
            Text(
                text = measurementValueLabel(measurement.weightKg, measurement.bodyFatPercent),
                style = MaterialTheme.typography.bodyMedium,
            )
            val extras = listOfNotNull(
                measurement.muscleMassKg?.let { "${fmtKg(it)} muscle" },
                measurement.bodyWaterPercent?.let { "${fmtDecimal(it, 1)} % water" },
                measurement.boneMassKg?.let { "${fmtKg(it)} bone" },
                measurement.note?.takeIf { it.isNotBlank() },
            )
            if (extras.isNotEmpty()) {
                Text(
                    text = extras.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
        }
    }
}

@Composable
private fun LogWeightDialog(
    initial: BodyMeasurement? = null,
    defaultDay: Long = 0L,
    onDismiss: () -> Unit,
    onSave: (Double, Double?, Long, Double?, Double?, Double?, String?, Long) -> Unit,
) {
    var weightKg by remember(initial) { mutableStateOf(initial?.weightKg) }
    var bodyFatPercent by remember(initial) { mutableStateOf(initial?.bodyFatPercent) }
    var date by remember(initial, defaultDay) {
        mutableStateOf((initial?.day ?: defaultDay).takeIf { it > 0L }?.epochDayDate())
    }
    var showMore by remember(initial) {
        mutableStateOf(
            initial?.muscleMassKg != null ||
                initial?.boneMassKg != null ||
                initial?.bodyWaterPercent != null ||
                !initial?.note.isNullOrBlank(),
        )
    }
    var muscleMassKg by remember(initial) { mutableStateOf(initial?.muscleMassKg) }
    var boneMassKg by remember(initial) { mutableStateOf(initial?.boneMassKg) }
    var bodyWaterPercent by remember(initial) { mutableStateOf(initial?.bodyWaterPercent) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial != null) Res.string.body_edit_weight_title else Res.string.body_log_weight_title,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DatePickerField(
                    label = stringResource(Res.string.body_date_field),
                    value = date,
                    onValueChange = { date = it },
                )
                NumberField(
                    label = stringResource(Res.string.body_weight_field),
                    value = weightKg,
                    onValueChange = { weightKg = it },
                    suffix = "kg",
                    decimals = 1,
                    min = 30.0,
                    max = 250.0,
                    supportingText = stringResource(Res.string.body_weight_range_hint),
                )
                NumberField(
                    label = stringResource(Res.string.body_body_fat_field),
                    value = bodyFatPercent,
                    onValueChange = { bodyFatPercent = it },
                    suffix = "%",
                    decimals = 1,
                    min = 3.0,
                    max = 60.0,
                    supportingText = stringResource(Res.string.body_fat_range_hint),
                )
                TextButton(onClick = { showMore = !showMore }) {
                    Text(
                        stringResource(
                            if (showMore) Res.string.body_more_fields_hide else Res.string.body_more_fields_show,
                        ),
                    )
                }
                if (showMore) {
                    NumberField(
                        label = stringResource(Res.string.body_muscle_mass_field),
                        value = muscleMassKg,
                        onValueChange = { muscleMassKg = it },
                        suffix = "kg",
                        decimals = 1,
                        min = 10.0,
                        max = 150.0,
                    )
                    NumberField(
                        label = stringResource(Res.string.body_water_field),
                        value = bodyWaterPercent,
                        onValueChange = { bodyWaterPercent = it },
                        suffix = "%",
                        decimals = 1,
                        min = 20.0,
                        max = 85.0,
                    )
                    NumberField(
                        label = stringResource(Res.string.body_bone_mass_field),
                        value = boneMassKg,
                        onValueChange = { boneMassKg = it },
                        suffix = "kg",
                        decimals = 1,
                        min = 0.5,
                        max = 15.0,
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(stringResource(Res.string.body_note_field)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosenDay = date?.toEpochDays() ?: defaultDay
                    weightKg?.let {
                        onSave(it, bodyFatPercent, chosenDay, muscleMassKg, boneMassKg, bodyWaterPercent, note, initial?.id ?: 0L)
                    }
                },
                enabled = weightKg != null && weightKg!! in 30.0..250.0,
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Preview(showBackground = true)
@Composable
private fun BodyContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        BodyContent(
            state = BodyUiState(
                isLoading = false,
                goalWeightKg = 75.0,
                today = 19990,
                measurements = listOf(
                    BodyMeasurement(
                        id = 1,
                        measuredAtMillis = 0,
                        day = 19980,
                        weightKg = 78.4,
                        bodyFatPercent = 18.0,
                        muscleMassKg = null,
                        boneMassKg = null,
                        bodyWaterPercent = null,
                        source = ActivitySource.MANUAL,
                    ),
                ),
            ),
            onRangeSelect = {},
            onLogWeightClick = {},
            onDismissDialog = {},
            onSaveWeight = { _, _, _, _, _, _, _, _ -> },
            onDelete = {},
        )
    }
}
