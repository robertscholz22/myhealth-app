package com.myhealth.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.suggest.RoadmapWeek
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.OverrideKind
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.resources.*
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.displayName
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.wellness.muscleDisplayName

@Composable
fun overrideKindLabel(kind: OverrideKind): String = when (kind) {
    OverrideKind.SICK -> stringResource(Res.string.training_override_kind_sick)
    OverrideKind.INJURED -> stringResource(Res.string.training_override_kind_injured)
    OverrideKind.TRAVEL -> stringResource(Res.string.training_override_kind_travel)
    OverrideKind.MANUAL_DELOAD -> stringResource(Res.string.training_override_kind_deload)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainingOverridesDialog(
    todayDay: Long,
    activeOverrides: List<TrainingOverride>,
    onSave: (TrainingOverride) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(OverrideKind.SICK) }
    var durationDays by remember { mutableStateOf<Double?>(7.0) }
    var blockedSports by remember { mutableStateOf(setOf(SportGroup.RUN)) }
    var blockedMuscles by remember { mutableStateOf(emptySet<MuscleGroup>()) }
    var travelEquip by remember { mutableStateOf(setOf(Equipment.BODYWEIGHT, Equipment.BAND)) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.training_override_sheet_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (activeOverrides.isNotEmpty()) {
                    Text(
                        text = stringResource(Res.string.training_override_active_heading),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    activeOverrides.forEach { ov ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${overrideKindLabel(ov.kind)} · ${dayHeaderLabel(ov.startDay)} – ${dayHeaderLabel(ov.endDay)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                ov.note?.takeIf { it.isNotBlank() }?.let { n ->
                                    Text(
                                        text = n,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { onDelete(ov.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete))
                            }
                        }
                    }
                    HorizontalDivider()
                }

                Text(
                    text = stringResource(Res.string.training_override_add_heading),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OverrideKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            label = { Text(overrideKindLabel(option)) },
                        )
                    }
                }

                NumberField(
                    label = stringResource(Res.string.training_override_days_label),
                    value = durationDays,
                    onValueChange = { durationDays = it },
                    decimals = 0,
                )

                if (kind == OverrideKind.INJURED) {
                    Text(
                        text = stringResource(Res.string.training_override_blocked_sports),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(SportGroup.RUN, SportGroup.CYCLE, SportGroup.ROW, SportGroup.SOCCER, SportGroup.STRENGTH).forEach { sp ->
                            val selected = sp in blockedSports
                            FilterChip(
                                selected = selected,
                                onClick = { blockedSports = if (selected) blockedSports - sp else blockedSports + sp },
                                label = { Text(sp.displayName()) },
                            )
                        }
                    }
                    Text(
                        text = stringResource(Res.string.training_override_blocked_muscles),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MuscleGroup.entries.forEach { mg ->
                            val selected = mg in blockedMuscles
                            FilterChip(
                                selected = selected,
                                onClick = { blockedMuscles = if (selected) blockedMuscles - mg else blockedMuscles + mg },
                                label = { Text(muscleDisplayName(mg)) },
                            )
                        }
                    }
                }

                if (kind == OverrideKind.TRAVEL) {
                    Text(
                        text = stringResource(Res.string.training_override_travel_equip),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Equipment.entries.forEach { eq ->
                            val selected = eq in travelEquip
                            FilterChip(
                                selected = selected,
                                onClick = { travelEquip = if (selected) travelEquip - eq else travelEquip + eq },
                                label = { Text(trainingLabelOf(eq.name)) },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(Res.string.training_override_note_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val days = (durationDays?.toInt() ?: 7).coerceIn(1, 90)
                    onSave(
                        TrainingOverride(
                            startDay = todayDay,
                            endDay = todayDay + days - 1L,
                            kind = kind,
                            blockedSports = if (kind == OverrideKind.INJURED) blockedSports.toList() else emptyList(),
                            blockedMuscles = if (kind == OverrideKind.INJURED) blockedMuscles.toList() else emptyList(),
                            equipmentOverride = if (kind == OverrideKind.TRAVEL) travelEquip else null,
                            note = note.trim().ifEmpty { null },
                        ),
                    )
                },
            ) { Text(stringResource(Res.string.training_override_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@Composable
fun MoveSessionDialog(
    session: PlannedSession,
    weekDays: List<Long>,
    onMoveTo: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.training_move_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                weekDays.filter { it != session.day }.forEach { day ->
                    OutlinedButton(
                        onClick = { onMoveTo(day) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(dayHeaderLabel(day))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@Composable
fun SwapSessionDialog(
    session: PlannedSession,
    candidates: List<PlannedSession>,
    onSwapWith: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.training_swap_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                candidates.filter { it.id != session.id && it.day != session.day }.forEach { other ->
                    OutlinedButton(
                        onClick = { onSwapWith(other.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("${dayHeaderLabel(other.day)} · ${trainingLabelOf(other.sessionType.name)}")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoadmapWeekCard(
    week: RoadmapWeek,
    maxAu: Int,
    modifier: Modifier = Modifier,
) {
    SectionCard(
        title = weekRangeLabel(week.startDay),
        modifier = modifier,
        action = {
            Text(
                text = stringResource(Res.string.training_roadmap_target_au, week.projectedTargetAu),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        },
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AssistChip(onClick = {}, enabled = false, label = { Text(week.phase.label()) })
            if (week.isPlannedDeload) {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = { Text(stringResource(Res.string.training_roadmap_deload_pill)) },
                )
            }
            week.daysToRace?.let { d ->
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = { Text(stringResource(Res.string.training_roadmap_race_countdown, d)) },
                )
            }
            week.overrides.forEach { ov ->
                AssistChip(onClick = {}, enabled = false, label = { Text(overrideKindLabel(ov.kind)) })
            }
        }
        val fraction = if (maxAu > 0) (week.projectedTargetAu.toFloat() / maxAu.toFloat()).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        )
        week.keyEvents.forEach { ev ->
            Text(
                text = "• ${dayHeaderLabel(ev.occurrenceDay)}: ${ev.effectiveTitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
