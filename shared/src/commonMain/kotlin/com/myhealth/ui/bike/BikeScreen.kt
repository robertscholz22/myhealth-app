package com.myhealth.ui.bike

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.engine.bike.FtpEstimate
import com.myhealth.domain.engine.bike.FtpSource
import com.myhealth.domain.engine.bike.PowerZone
import com.myhealth.domain.model.RideBest
import com.myhealth.domain.model.RideBestKind
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.theme.MyHealthTheme
import kotlinx.datetime.LocalDate

/** "Bike & power" (PLAN "UI.", More entry, P12.4): the FTP card and the power/time PR tables. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BikeScreen(onBack: () -> Unit, onOpenActivity: (Long) -> Unit, modifier: Modifier = Modifier) {
    val vm = rememberDayVm { graph ->
        BikeViewModel(
            rideBestRepo = graph.rideBestRepo,
            profileRepo = graph.profileRepo,
            activityRepo = graph.activityRepo,
            clock = graph.clock,
            bodyRepo = graph.bodyRepo,
            syncScheduler = graph.syncScheduler,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.bike_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = vm::openEditFtpDialog) {
                        Text(stringResource(Res.string.bike_edit_ftp_action))
                    }
                },
            )
        },
    ) { innerPadding ->
        BikeContent(state = state, onOpenActivity = onOpenActivity, modifier = Modifier.fillMaxSize().padding(innerPadding))
    }

    if (state.showEditFtpDialog) {
        EditFtpDialog(
            initialWatts = state.manualFtpWatts,
            onDismiss = vm::dismissEditFtpDialog,
            onSave = vm::saveManualFtp,
        )
    }
}

@Composable
internal fun BikeContent(state: BikeUiState, onOpenActivity: (Long) -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { FtpCard(state.ftp, state.wattsPerKg, state.indoorTrainerAvailable, onOpenActivity) }
        if (state.ftpHistory.size >= 2) {
            item {
                val labels = listOf(
                    formatShortDate(state.ftpHistory.first().x.toLong()),
                    formatShortDate(state.ftpHistory.last().x.toLong()),
                )
                LineChartCard(
                    title = stringResource(Res.string.bike_ftp_chart_title),
                    series = listOf(ChartSeries(name = stringResource(Res.string.bike_ftp_title), points = state.ftpHistory)),
                    xLabels = labels,
                    yFormatter = { "${fmtDecimal(it, 0)} W" },
                    emptyMessage = "",
                )
            }
        }
        if (state.powerZones.isNotEmpty()) {
            item { PowerZonesCard(state.powerZones) }
        }
        if (state.powerBests.isEmpty() && state.timeBests.isEmpty()) {
            item {
                EmptyState(
                    title = stringResource(Res.string.bike_empty_title),
                    message = stringResource(Res.string.bike_empty_message),
                )
            }
        } else {
            if (state.powerBests.isNotEmpty()) {
                item { BestsTableCard(stringResource(Res.string.bike_power_bests_title), state.powerBests, onOpenActivity) }
            }
            if (state.timeBests.isNotEmpty()) {
                item { BestsTableCard(stringResource(Res.string.bike_time_bests_title), state.timeBests, onOpenActivity) }
            }
        }
    }
}

@Composable
private fun FtpCard(
    ftp: FtpEstimate?,
    wattsPerKg: Double?,
    indoorTrainerAvailable: Boolean,
    onOpenActivity: (Long) -> Unit,
) {
    SectionCard(title = stringResource(Res.string.bike_ftp_title)) {
        if (ftp == null) {
            Text(stringResource(Res.string.bike_ftp_hint_no_estimate), style = MaterialTheme.typography.bodyMedium)
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text("${ftp.watts} W", style = MaterialTheme.typography.headlineSmall)
                wattsPerKg?.let { wkg ->
                    Text(
                        text = stringResource(Res.string.bike_wkg_format, fmtDecimal(wkg, 2)),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(ftp.source.label(), style = MaterialTheme.typography.bodyMedium)
            val basisText = ftp.basisDay?.let { day ->
                stringResource(Res.string.bike_ftp_basis_date_format, formatShortDate(day))
            }
            if (basisText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = ftp.basisActivityId != null) {
                            ftp.basisActivityId?.let(onOpenActivity)
                        },
                ) {
                    Text(
                        text = basisText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            text = if (indoorTrainerAvailable) {
                stringResource(Res.string.bike_indoor_trainer_status_on)
            } else {
                stringResource(Res.string.bike_indoor_trainer_status_off)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun PowerZonesCard(zones: List<PowerZone>) {
    SectionCard(title = stringResource(Res.string.bike_power_zones_title)) {
        zones.forEach { z ->
            val wattsText = z.maxWatts?.let { "${z.minWatts}–$it W" } ?: "${z.minWatts}+ W"
            val pctText = z.maxPct?.let { "${z.minPct}–$it%" } ?: "${z.minPct}%+"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Z${z.index} · ${z.name}", style = MaterialTheme.typography.bodyMedium)
                    Text(pctText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(wattsText, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun EditFtpDialog(
    initialWatts: Int?,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    var watts by remember(initialWatts) { mutableStateOf(initialWatts?.toDouble()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.bike_edit_ftp_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = stringResource(Res.string.bike_ftp_title),
                    value = watts,
                    onValueChange = { watts = it },
                    suffix = "W",
                    decimals = 0,
                    min = 50.0,
                    max = 600.0,
                    supportingText = stringResource(Res.string.bike_edit_ftp_hint),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(watts?.toInt()) },
                enabled = watts == null || watts!! in 50.0..600.0,
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
private fun BestsTableCard(title: String, bests: List<RideBest>, onOpenActivity: (Long) -> Unit) {
    SectionCard(title = title) {
        bests.forEach { best ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = best.activityId != null) { best.activityId?.let(onOpenActivity) },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(rideBestKindLabel(best.kind), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = formatShortDate(best.day),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val estimatedSuffix = if (best.isEstimated) stringResource(Res.string.bike_estimated_suffix) else ""
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatRideBestValue(best) + estimatedSuffix, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BikeContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        BikeContent(
            state = BikeUiState(
                isLoading = false,
                ftp = FtpEstimate(
                    watts = 285,
                    source = FtpSource.STREAM_20MIN,
                    basisActivityId = 1L,
                    basisDay = LocalDate(2026, 9, 2).toEpochDays(),
                ),
                powerBests = listOf(
                    RideBest(
                        id = 1,
                        kind = RideBestKind.POWER_20MIN,
                        value = 300.0,
                        activityId = 1L,
                        day = LocalDate(2026, 9, 2).toEpochDays(),
                        isEstimated = false,
                        createdAtMillis = 0L,
                    ),
                ),
            ),
            onOpenActivity = {},
        )
    }
}
