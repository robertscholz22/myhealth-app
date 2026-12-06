package com.myhealth.ui.activities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.SportType
import com.myhealth.domain.util.epochDayDate
import com.myhealth.resources.*
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.displayName
import com.myhealth.ui.common.stringResource
import kotlinx.datetime.LocalDate

/** Payload produced by [ManualActivityDialog] when creating a new manual activity. */
data class ManualActivityInput(
    val sportType: SportType,
    val title: String?,
    val day: Long,
    val startMinuteOfDay: Int,
    val durationSec: Int,
    val distanceMeters: Double?,
    val elevationGainM: Double?,
    val avgHr: Int?,
    val activeEnergyKcal: Double?,
    val rpe: Int?,
    val note: String?,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualActivityDialog(
    defaultDay: Long,
    onSave: (ManualActivityInput) -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultDate = defaultDay.epochDayDate().toString()
    var sportType by remember { mutableStateOf(SportType.SOCCER_MATCH) }
    var title by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(defaultDate) }
    var timeText by remember { mutableStateOf("18:00") }
    var durationMin by remember { mutableStateOf<Double?>(60.0) }
    var distanceKm by remember { mutableStateOf<Double?>(null) }
    var elevationM by remember { mutableStateOf<Double?>(null) }
    var avgHr by remember { mutableStateOf<Double?>(null) }
    var calories by remember { mutableStateOf<Double?>(null) }
    var rpe by remember { mutableStateOf<Int?>(7) }
    var note by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val durationErr = stringResource(Res.string.manual_activity_error_duration)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.manual_activity_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DropdownField(
                    label = stringResource(Res.string.activity_detail_sport_label),
                    options = SportType.entries.filter { it != SportType.UNKNOWN },
                    selected = sportType,
                    optionLabel = { it.displayName() },
                    onSelect = { sportType = it },
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(Res.string.manual_activity_field_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    label = { Text(stringResource(Res.string.manual_activity_field_date)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = timeText,
                    onValueChange = { timeText = it },
                    label = { Text(stringResource(Res.string.manual_activity_field_time)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_duration),
                    value = durationMin,
                    onValueChange = { durationMin = it; errorText = null },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_distance),
                    value = distanceKm,
                    onValueChange = { distanceKm = it },
                    decimals = 2,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_elevation),
                    value = elevationM,
                    onValueChange = { elevationM = it },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_avg_hr),
                    value = avgHr,
                    onValueChange = { avgHr = it },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_calories),
                    value = calories,
                    onValueChange = { calories = it },
                    decimals = 0,
                )
                Text(
                    text = stringResource(Res.string.manual_activity_field_rpe),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..10).forEach { value ->
                        FilterChip(
                            selected = rpe == value,
                            onClick = { rpe = if (rpe == value) null else value },
                            label = { Text(value.toString()) },
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.manual_activity_field_note)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                errorText?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = durationMin?.toInt() ?: 0
                    if (mins <= 0) {
                        errorText = durationErr
                        return@Button
                    }
                    val parsedDay = runCatching { LocalDate.parse(dateText.trim()).toEpochDays() }
                        .getOrDefault(defaultDay)
                    val minuteOfDay = parseClockMinutes(timeText) ?: (18 * 60)
                    onSave(
                        ManualActivityInput(
                            sportType = sportType,
                            title = title.trim().ifEmpty { null },
                            day = parsedDay,
                            startMinuteOfDay = minuteOfDay,
                            durationSec = mins * 60,
                            distanceMeters = distanceKm?.takeIf { it > 0.0 }?.times(1000.0),
                            elevationGainM = elevationM?.takeIf { it >= 0.0 },
                            avgHr = avgHr?.toInt()?.takeIf { it in 30..240 },
                            activeEnergyKcal = calories?.takeIf { it > 0.0 },
                            rpe = rpe,
                            note = note.trim().ifEmpty { null },
                        ),
                    )
                },
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

/** Dialog to edit core metrics of an existing activity (pinning every edited field in `userEditedFields`). */
@Composable
fun EditActivityMetricsDialog(
    activity: ActivitySession,
    onSave: (
        sportType: SportType,
        durationSec: Int,
        distanceMeters: Double?,
        elevationGainM: Double?,
        activeEnergyKcal: Double?,
        avgHr: Int?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var sportType by remember(activity) { mutableStateOf(activity.sportType) }
    var durationMin by remember(activity) { mutableStateOf<Double?>((activity.durationSec / 60.0)) }
    var distanceKm by remember(activity) { mutableStateOf(activity.distanceMeters?.div(1000.0)) }
    var elevationM by remember(activity) { mutableStateOf(activity.elevationGainM) }
    var calories by remember(activity) { mutableStateOf(activity.activeEnergyKcal) }
    var avgHr by remember(activity) { mutableStateOf(activity.avgHr?.toDouble()) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val durationErr = stringResource(Res.string.manual_activity_error_duration)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.manual_activity_edit_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DropdownField(
                    label = stringResource(Res.string.activity_detail_sport_label),
                    options = SportType.entries.filter { it != SportType.UNKNOWN },
                    selected = sportType,
                    optionLabel = { it.displayName() },
                    onSelect = { sportType = it },
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_duration),
                    value = durationMin,
                    onValueChange = { durationMin = it; errorText = null },
                    decimals = 1,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_distance),
                    value = distanceKm,
                    onValueChange = { distanceKm = it },
                    decimals = 2,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_elevation),
                    value = elevationM,
                    onValueChange = { elevationM = it },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_calories),
                    value = calories,
                    onValueChange = { calories = it },
                    decimals = 0,
                )
                NumberField(
                    label = stringResource(Res.string.manual_activity_field_avg_hr),
                    value = avgHr,
                    onValueChange = { avgHr = it },
                    decimals = 0,
                )
                errorText?.let { err ->
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sec = ((durationMin ?: 0.0) * 60.0).toInt()
                    if (sec <= 0) {
                        errorText = durationErr
                        return@Button
                    }
                    onSave(
                        sportType,
                        sec,
                        distanceKm?.takeIf { it > 0.0 }?.times(1000.0),
                        elevationM?.takeIf { it >= 0.0 },
                        calories?.takeIf { it > 0.0 },
                        avgHr?.toInt()?.takeIf { it in 30..240 },
                    )
                },
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

private fun parseClockMinutes(raw: String): Int? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull()?.takeIf { it in 0..23 } ?: return null
    val m = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    return h * 60 + m
}
