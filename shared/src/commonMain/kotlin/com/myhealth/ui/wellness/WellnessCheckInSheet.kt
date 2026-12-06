package com.myhealth.ui.wellness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.WellnessStatus
import com.myhealth.resources.*
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.stringResource

@Composable
fun wellnessStatusLabel(status: WellnessStatus): String = when (status) {
    WellnessStatus.HEALTHY -> stringResource(Res.string.wellness_status_healthy)
    WellnessStatus.SICK -> stringResource(Res.string.wellness_status_sick)
    WellnessStatus.INJURED -> stringResource(Res.string.wellness_status_injured)
    WellnessStatus.TRAVELLING -> stringResource(Res.string.wellness_status_travelling)
}

@Composable
fun WellnessSummaryCard(
    wellness: DailyWellness?,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(
        title = stringResource(Res.string.wellness_title),
        modifier = modifier,
        action = {
            TextButton(onClick = onEdit) {
                Text(
                    if (wellness == null) {
                        stringResource(Res.string.wellness_card_edit)
                    } else {
                        stringResource(Res.string.wellness_card_update)
                    },
                )
            }
        },
    ) {
        if (wellness == null) {
            Text(
                text = stringResource(Res.string.wellness_card_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        val parts = buildList {
            add(wellnessStatusLabel(wellness.status))
            wellness.soreness?.let { add(stringResource(Res.string.wellness_summary_soreness, it)) }
            wellness.fatigue?.let { add(stringResource(Res.string.wellness_summary_energy, it)) }
            wellness.mood?.let { add(stringResource(Res.string.wellness_summary_mood, it)) }
        }
        Text(
            text = parts.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (wellness.affectedMuscles.isNotEmpty()) {
            Text(
                text = wellness.affectedMuscles.joinToString(", ") { muscleDisplayName(it) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        wellness.note?.takeIf { it.isNotBlank() }?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WellnessCheckInDialog(
    day: Long,
    initial: DailyWellness?,
    onSave: (DailyWellness) -> Unit,
    onDismiss: () -> Unit,
) {
    var status by remember(initial) { mutableStateOf(initial?.status ?: WellnessStatus.HEALTHY) }
    var soreness by remember(initial) { mutableStateOf(initial?.soreness) }
    var fatigue by remember(initial) { mutableStateOf(initial?.fatigue) }
    var stress by remember(initial) { mutableStateOf(initial?.stress) }
    var mood by remember(initial) { mutableStateOf(initial?.mood) }
    var muscles by remember(initial) { mutableStateOf(initial?.affectedMuscles?.toSet() ?: emptySet()) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.wellness_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(Res.string.wellness_status_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WellnessStatus.entries.forEach { option ->
                        FilterChip(
                            selected = status == option,
                            onClick = { status = option },
                            label = { Text(wellnessStatusLabel(option)) },
                        )
                    }
                }

                RatingRow(
                    label = stringResource(Res.string.wellness_soreness_label),
                    value = soreness,
                    onChange = { soreness = it },
                )
                RatingRow(
                    label = stringResource(Res.string.wellness_fatigue_label),
                    value = fatigue,
                    onChange = { fatigue = it },
                )
                RatingRow(
                    label = stringResource(Res.string.wellness_stress_label),
                    value = stress,
                    onChange = { stress = it },
                )
                RatingRow(
                    label = stringResource(Res.string.wellness_mood_label),
                    value = mood,
                    onChange = { mood = it },
                )

                Text(stringResource(Res.string.wellness_muscles_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MuscleGroup.entries.forEach { group ->
                        val selected = group in muscles
                        FilterChip(
                            selected = selected,
                            onClick = { muscles = if (selected) muscles - group else muscles + group },
                            label = { Text(muscleDisplayName(group)) },
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.wellness_note_label)) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        DailyWellness(
                            day = day,
                            soreness = soreness,
                            fatigue = fatigue,
                            stress = stress,
                            mood = mood,
                            status = status,
                            affectedMuscles = muscles.sortedBy { it.ordinal },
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

@Composable
private fun RatingRow(
    label: String,
    value: Int?,
    onChange: (Int?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { score ->
                FilterChip(
                    selected = value == score,
                    onClick = { onChange(if (value == score) null else score) },
                    label = { Text(score.toString()) },
                )
            }
        }
    }
}

fun muscleDisplayName(group: MuscleGroup): String =
    group.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
