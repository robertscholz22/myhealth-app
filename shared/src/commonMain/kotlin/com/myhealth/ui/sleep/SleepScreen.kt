package com.myhealth.ui.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.engine.load.SleepSummary
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.SleepRecord
import com.myhealth.domain.model.SleepStage
import com.myhealth.domain.model.SleepStageInterval
import com.myhealth.domain.util.epochDayDate
import com.myhealth.resources.*
import com.myhealth.ui.body.nightAxisLabels
import com.myhealth.ui.body.sleepHoursBars
import com.myhealth.ui.calendar.formatSleepDuration
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.LoadingBox
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.StatTile
import com.myhealth.ui.common.charts.BarChartCard
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.common.usText
import com.myhealth.ui.common.zeroPad
import com.myhealth.ui.theme.MyHealthTheme
import com.myhealth.ui.theme.PositiveGreen
import com.myhealth.ui.theme.WarningAmber
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** The Sleep screen (0.10.3 + Plan 06 Task 6.1): 14/30/90d ranges, sleep debt, consistency, hypnogram & manual log. */
@Composable
fun SleepScreen(modifier: Modifier = Modifier) {
    val vm = rememberDayVm { graph ->
        SleepViewModel(graph.profileRepo, graph.healthRepo, graph.clock, graph.syncScheduler)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            FloatingActionButton(onClick = vm::openLogDialog) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.sleep_log_fab))
            }
        },
    ) { innerPadding ->
        SleepContent(
            state = state,
            onRangeSelect = vm::setRange,
            onToggleNight = vm::toggleExpandNight,
            onEditManualNight = vm::openEditDialog,
            onLogClick = vm::openLogDialog,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }

    if (state.showLogDialog) {
        ManualSleepDialog(
            defaultNight = state.today,
            initial = state.editingRecord,
            onSave = vm::saveManualSleep,
            onDelete = state.editingRecord?.let { rec -> { vm.deleteManualSleep(rec.id, rec.night) } },
            onDismiss = vm::dismissDialog,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepContent(
    state: SleepUiState,
    onRangeSelect: (SleepRange) -> Unit = {},
    onToggleNight: (Long) -> Unit = {},
    onEditManualNight: (SleepRecord) -> Unit = {},
    onLogClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (state.isLoading) {
        LoadingBox(modifier.fillMaxSize())
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_PADDING, end = SCREEN_PADDING, top = SCREEN_PADDING, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SleepRange.entries.forEachIndexed { index, r ->
                    SegmentedButton(
                        selected = r == state.range,
                        onClick = { onRangeSelect(r) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = SleepRange.entries.size),
                    ) { Text(stringResource(r.labelRes)) }
                }
            }
        }
        if (state.nights.isEmpty()) {
            item {
                EmptyState(
                    title = stringResource(Res.string.sleep_empty_title),
                    message = stringResource(Res.string.sleep_empty_message, state.range.days),
                    icon = Icons.Filled.Bedtime,
                    actionLabel = stringResource(Res.string.sleep_log_fab),
                    onAction = onLogClick,
                )
            }
            return@LazyColumn
        }
        item { LatestNightCard(state.latest, state.today) }
        state.summary?.let { summary ->
            item { SleepAnalyticsCard(summary = summary, targetHours = state.targetHours) }
        }
        item { ChartCard(state) }
        item {
            SectionCard(title = stringResource(Res.string.sleep_nights_title)) {
                state.nightsNewestFirst.forEachIndexed { index, night ->
                    if (index > 0) HorizontalDivider()
                    NightRow(
                        record = night,
                        expanded = state.expandedNight == night.night,
                        onToggle = { onToggleNight(night.night) },
                        onEdit = if (night.source == ActivitySource.MANUAL) {
                            { onEditManualNight(night) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LatestNightCard(record: SleepRecord?, today: Long) {
    if (record == null) return
    SectionCard(title = nightTitle(record.night, today)) {
        Text(formatSleepDuration(record.totalSleepMin), style = MaterialTheme.typography.headlineSmall)
        Text(bedtimeLabel(record), style = MaterialTheme.typography.bodyMedium)
        StagesLine(record)
        record.sleepScore?.let {
            Text(stringResource(Res.string.daydetail_sleep_score, it), style = MaterialTheme.typography.bodyMedium)
        }
        if (!record.stages.isNullOrEmpty()) {
            SleepHypnogram(record.startAtMillis, record.endAtMillis, record.stages)
        }
    }
}

@Composable
private fun SleepAnalyticsCard(summary: SleepSummary, targetHours: Double) {
    SectionCard(title = stringResource(Res.string.sleep_summary_title)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatTile(
                label = stringResource(Res.string.sleep_average_title, summary.nightCount),
                value = summary.averageHours?.let { "${fmtDecimal(it, 1)} h" } ?: "—",
            )
            StatTile(
                label = stringResource(Res.string.sleep_debt_7d_label),
                value = formatSleepDebt(summary.debt7dMin),
            )
            summary.avgEfficiency?.let { eff ->
                StatTile(
                    label = stringResource(Res.string.sleep_efficiency_label),
                    value = "${(eff * 100).roundToInt()}%",
                )
            }
        }
        val medBed = summary.medianBedtimeMin
        val dev = summary.bedtimeDeviationMin
        if (medBed != null && dev != null) {
            Text(
                text = "${stringResource(Res.string.sleep_consistency_label)}: " +
                    stringResource(Res.string.sleep_consistency_value, formatMinuteOfDay(medBed), dev),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val deep = summary.avgStageShares.deepShare
        val rem = summary.avgStageShares.remShare
        if (deep != null && rem != null) {
            Text(
                text = stringResource(
                    Res.string.sleep_stages_avg_label,
                    (deep * 100).roundToInt(),
                    (rem * 100).roundToInt(),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(Res.string.sleep_average_detail, fmtDecimal(targetHours, 1), summary.nightCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartCard(state: SleepUiState) {
    val hours = sleepHoursBars(state.nights, state.fromNight, state.today)
    BarChartCard(
        title = stringResource(Res.string.body_chart_sleep_title, state.range.days),
        values = if (hours.all { it == 0.0 }) emptyList() else hours,
        xLabels = nightAxisLabels(state.fromNight, state.today),
        yFormatter = { fmtDecimal(it, 1) },
        highlightIndex = hours.lastIndex.takeIf { it >= 0 },
        goalLine = state.targetHours,
        emptyMessage = stringResource(Res.string.body_chart_sleep_empty, state.range.days),
    )
}

@Composable
private fun NightRow(
    record: SleepRecord,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(record.night.epochDayDate().usText(NIGHT_ROW_DATE), style = MaterialTheme.typography.bodyLarge)
                Text(
                    bedtimeLabel(record),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StagesLine(record)
            }
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(Res.string.sleep_edit_dialog_title))
                }
            }
            Text(formatSleepDuration(record.totalSleepMin), style = MaterialTheme.typography.titleMedium)
        }
        if (expanded && !record.stages.isNullOrEmpty()) {
            SleepHypnogram(record.startAtMillis, record.endAtMillis, record.stages)
        }
    }
}

/** Plan 06 Task 6.1: Canvas sleep stage hypnogram colored by Awake / REM / Light / Deep. */
@Composable
private fun SleepHypnogram(
    startMillis: Long,
    endMillis: Long,
    stages: List<SleepStageInterval>,
) {
    val span = (endMillis - startMillis).coerceAtLeast(1L).toFloat()
    val awakeColor = MaterialTheme.colorScheme.error
    val remColor = MaterialTheme.colorScheme.tertiary
    val lightColor = MaterialTheme.colorScheme.primary
    val deepColor = PositiveGreen
    val unknownColor = WarningAmber

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(Res.string.sleep_hypnogram_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            val rowH = size.height / 4f
            stages.forEach { seg ->
                val left = ((seg.startAtMillis - startMillis).coerceAtLeast(0L) / span) * size.width
                val right = ((seg.endAtMillis - startMillis).coerceAtLeast(0L) / span) * size.width
                val width = (right - left).coerceAtLeast(2f)
                val (rowIndex, color) = when (seg.stage) {
                    SleepStage.AWAKE, SleepStage.AWAKE_IN_BED, SleepStage.OUT_OF_BED -> 0 to awakeColor
                    SleepStage.REM -> 1 to remColor
                    SleepStage.LIGHT, SleepStage.SLEEPING -> 2 to lightColor
                    SleepStage.DEEP -> 3 to deepColor
                    SleepStage.UNKNOWN -> 2 to unknownColor
                }
                drawRect(
                    color = color,
                    topLeft = Offset(left, rowIndex * rowH + 2f),
                    size = Size(width, (rowH - 4f).coerceAtLeast(2f)),
                )
            }
        }
    }
}

@Composable
private fun ManualSleepDialog(
    defaultNight: Long,
    initial: SleepRecord?,
    onSave: (night: Long, bedtimeMin: Int, wakeMin: Int, awakeMin: Int?, score: Int?, editingId: Long) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val zone = TimeZone.currentSystemDefault()
    val initBed = initial?.let {
        val t = Instant.fromEpochMilliseconds(it.startAtMillis).toLocalDateTime(zone).time
        "${t.hour.zeroPad(2)}:${t.minute.zeroPad(2)}"
    } ?: "23:00"
    val initWake = initial?.let {
        val t = Instant.fromEpochMilliseconds(it.endAtMillis).toLocalDateTime(zone).time
        "${t.hour.zeroPad(2)}:${t.minute.zeroPad(2)}"
    } ?: "07:00"
    var dateText by remember(initial) { mutableStateOf((initial?.night ?: defaultNight).epochDayDate().toString()) }
    var bedText by remember(initial) { mutableStateOf(initBed) }
    var wakeText by remember(initial) { mutableStateOf(initWake) }
    var awakeMin by remember(initial) { mutableStateOf(initial?.awakeMin?.toDouble()) }
    var score by remember(initial) { mutableStateOf(initial?.sleepScore?.toDouble()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        if (initial == null) Res.string.sleep_log_dialog_title else Res.string.sleep_edit_dialog_title,
                    ),
                )
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    label = { Text(stringResource(Res.string.sleep_field_date)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bedText,
                    onValueChange = { bedText = it },
                    label = { Text(stringResource(Res.string.sleep_field_bedtime)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = wakeText,
                    onValueChange = { wakeText = it },
                    label = { Text(stringResource(Res.string.sleep_field_waketime)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                NumberField(
                    label = stringResource(Res.string.sleep_field_awake_min),
                    value = awakeMin,
                    onValueChange = { awakeMin = it },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.sleep_field_score),
                    value = score,
                    onValueChange = { score = it },
                    decimals = 0,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val night = runCatching { LocalDate.parse(dateText.trim()).toEpochDays() }
                        .getOrDefault(initial?.night ?: defaultNight)
                    val bed = parseHm(bedText) ?: (23 * 60)
                    val wake = parseHm(wakeText) ?: (7 * 60)
                    onSave(
                        night,
                        bed,
                        wake,
                        awakeMin?.toInt()?.takeIf { it >= 0 },
                        score?.toInt()?.coerceIn(1, 100),
                        initial?.id ?: 0L,
                    )
                },
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

private fun parseHm(raw: String): Int? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
    val m = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    return h * 60 + m
}

@Composable
private fun StagesLine(record: SleepRecord) {
    val stages = listOfNotNull(
        record.deepMin?.let { stringResource(Res.string.daydetail_sleep_stage_deep, it) },
        record.remMin?.let { stringResource(Res.string.daydetail_sleep_stage_rem, it) },
        record.lightMin?.let { stringResource(Res.string.daydetail_sleep_stage_light, it) },
        record.awakeMin?.let { stringResource(Res.string.daydetail_sleep_stage_awake, it) },
    )
    if (stages.isNotEmpty()) {
        Text(
            text = stages.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** "Last night", or the date of an older newest night ("Tue 10 Nov"). */
@Composable
fun nightTitle(night: Long, today: Long): String =
    if (isLastNight(night, today)) {
        stringResource(Res.string.today_last_night_label)
    } else {
        night.epochDayDate().usText(NIGHT_ROW_DATE)
    }

/** "Fri 13 Nov": the day the user woke up. */
private const val NIGHT_ROW_DATE = "EEE d MMM"

@Preview
@Composable
private fun SleepContentPreview() {
    val today = 20_500L
    MyHealthTheme(dynamicColor = false) {
        SleepContent(
            SleepUiState(
                isLoading = false,
                today = today,
                nights = (0L until 5L).map { i ->
                    val end = (today - i) * 86_400_000L + 6 * 3_600_000L
                    SleepRecord(
                        id = i, startAtMillis = end - 450 * 60_000L, endAtMillis = end, night = today - i,
                        totalSleepMin = 420 + (i * 7).toInt(), lightMin = 230, deepMin = 80, remMin = 95,
                        awakeMin = 25, stages = null, source = ActivitySource.HEALTH_CONNECT, externalId = null,
                        sleepScore = 78,
                    )
                },
            ),
        )
    }
}
