package com.myhealth.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhealth.domain.model.Feedback
import com.myhealth.resources.*
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.stringResource

/** Choices collected on [SessionFinishSheet] (P30 + Plan 04). */
data class SessionFinishOptions(
    val chosenFeedback: Map<String, Feedback>,
    val logUnticked: Boolean,
    val durationMin: Int? = null,
    val sessionRpe: Int? = null,
    val updateWorkoutTemplate: Boolean = false,
    val saveFreestyleTemplateName: String? = null,
)

/**
 * Finish (P30 + Plan 04): ratings for unrated exercises, optional log-unticked, editable duration
 * & session RPE, opt-in template update when mid-session adaptations diverged, and opt-in save as
 * reusable template for freestyle sessions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFinishSheet(
    cards: List<SessionCard>,
    onSave: (SessionFinishOptions) -> Unit,
    onDismiss: () -> Unit,
    defaultDurationMin: Int? = null,
    divergedWorkoutName: String? = null,
    isFreestyle: Boolean = false,
) {
    val (ticked, total) = sessionProgress(cards)
    val unticked = total - ticked
    var logUnticked by rememberSaveable { mutableStateOf(ticked == 0 && total > 0) }
    var durationDraft by rememberSaveable { mutableStateOf(defaultDurationMin?.toDouble()) }
    var sessionRpe by rememberSaveable { mutableStateOf<Int?>(null) }
    var updateTemplate by rememberSaveable { mutableStateOf(false) }
    var saveAsTemplate by rememberSaveable { mutableStateOf(false) }
    var templateName by rememberSaveable { mutableStateOf("") }
    val chosen = remember { mutableStateMapOf<String, Feedback>() }
    val unrated = unratedExercises(cards, logUnticked)
    val logsNothing = ticked == 0 && !logUnticked

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.session_finish_title), style = MaterialTheme.typography.titleLarge)
            Text(
                text = stringResource(Res.string.session_progress_format, ticked, total),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NumberField(
                label = stringResource(Res.string.session_finish_duration_label),
                value = durationDraft,
                onValueChange = { durationDraft = it },
                decimals = 0,
                min = 1.0,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(Res.string.session_finish_rpe_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (5..10).forEach { rpe ->
                        FilterChip(
                            selected = sessionRpe == rpe,
                            onClick = { sessionRpe = if (sessionRpe == rpe) null else rpe },
                            label = { Text("$rpe") },
                        )
                    }
                }
            }
            if (unticked > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = logUnticked,
                        onCheckedChange = { logUnticked = it },
                        modifier = Modifier.testTag("finish_log_unticked"),
                    )
                    Text(
                        text = stringResource(Res.string.session_finish_log_unticked_format, unticked),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (divergedWorkoutName != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = updateTemplate,
                        onCheckedChange = { updateTemplate = it },
                    )
                    Text(
                        text = stringResource(Res.string.session_finish_update_template, divergedWorkoutName),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (isFreestyle && cards.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = saveAsTemplate,
                        onCheckedChange = { saveAsTemplate = it },
                    )
                    Text(
                        text = stringResource(Res.string.session_finish_save_template),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (saveAsTemplate) {
                    OutlinedTextField(
                        value = templateName,
                        onValueChange = { templateName = it },
                        label = { Text(stringResource(Res.string.session_finish_template_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (unrated.isNotEmpty()) {
                Text(stringResource(Res.string.session_finish_rate_title), style = MaterialTheme.typography.titleSmall)
                unrated.forEach { card ->
                    Column(modifier = Modifier.testTag("finish_rate_${card.exerciseId}")) {
                        Text(card.exerciseName, style = MaterialTheme.typography.bodyLarge)
                        FeedbackButtons(
                            selected = chosen[card.exerciseId] ?: Feedback.HARD,
                            onSelect = { chosen[card.exerciseId] = it },
                            showPrompt = false,
                        )
                    }
                }
            }
            if (logsNothing) {
                Text(
                    text = stringResource(Res.string.session_finish_nothing_logged),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    onSave(
                        SessionFinishOptions(
                            chosenFeedback = chosen.toMap(),
                            logUnticked = logUnticked,
                            durationMin = durationDraft?.toInt()?.takeIf { it > 0 },
                            sessionRpe = sessionRpe,
                            updateWorkoutTemplate = updateTemplate,
                            saveFreestyleTemplateName = if (saveAsTemplate) templateName.trim().ifBlank { null } else null,
                        ),
                    )
                },
                enabled = !saveAsTemplate || templateName.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("finish_save"),
            ) {
                Text(stringResource(if (logsNothing) Res.string.training_mark_done else Res.string.session_finish_save))
            }
        }
    }
}
