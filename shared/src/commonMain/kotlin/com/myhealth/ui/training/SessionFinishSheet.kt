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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import com.myhealth.ui.common.stringResource

/**
 * Finish (P30): how the exercises not rated yet felt (Hard unless changed), and whether the sets
 * not ticked are logged as planned — on when nothing is ticked, the after-the-fact case. Saving
 * with nothing to log only marks the session done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionFinishSheet(
    cards: List<SessionCard>,
    onSave: (chosen: Map<String, Feedback>, logUnticked: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val (ticked, total) = sessionProgress(cards)
    val unticked = total - ticked
    var logUnticked by rememberSaveable { mutableStateOf(ticked == 0) }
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
                onClick = { onSave(chosen.toMap(), logUnticked) },
                modifier = Modifier.fillMaxWidth().testTag("finish_save"),
            ) {
                Text(stringResource(if (logsNothing) Res.string.training_mark_done else Res.string.session_finish_save))
            }
        }
    }
}
