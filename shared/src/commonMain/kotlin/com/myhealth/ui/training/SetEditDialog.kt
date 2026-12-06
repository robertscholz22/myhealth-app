package com.myhealth.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.model.Equipment
import com.myhealth.resources.*
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.strength.LoadHintText
import com.myhealth.ui.strength.loadHintFor

/**
 * "What I actually did" for one set (P30): reps or seconds ±1, the load ± one step of the weights
 * at the workout's place ([ladder]; the exercise's fixed step without one), or typed. Saving ticks
 * the set; the card's later unticked sets take the numbers too.
 */
@Composable
fun SetEditDialog(
    card: SessionCard,
    set: SessionSet,
    ladder: LoadLadder?,
    onSave: (SetNumbers) -> Unit,
    onDismiss: () -> Unit,
) {
    val exercise = ExerciseRegistry.byId(card.exerciseId)
    val increment = ProgressionDefaults.incrementKg(exercise?.equipment ?: Equipment.BARBELL)
    val timed = set.shown.seconds != null && set.shown.reps == null
    val loaded = set.shown.loadKg != null || (exercise != null && ProgressionDefaults.carriesLoad(exercise) && !card.row.isBodyweight)
    var count by remember(set) { mutableStateOf((if (timed) set.shown.seconds else set.shown.reps)?.toDouble()) }
    var load by remember(set) { mutableStateOf(set.shown.loadKg) }
    var rpe by remember(set) { mutableStateOf(set.shown.rpe) }
    val countStep = if (timed) SECONDS_STEP else 1
    val perHand = ProgressionDefaults.isPerHand(card.exerciseId)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.session_edit_title_format, card.exerciseName, set.number + 1)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StepperRow(
                    label = stringResource(if (timed) Res.string.session_edit_seconds else Res.string.session_edit_reps),
                    value = count,
                    decimals = 0,
                    onChange = { count = it },
                    onMinus = { count = ((count ?: 0.0) - countStep).coerceAtLeast(1.0) },
                    onPlus = { count = (count ?: 0.0) + countStep },
                    tag = "edit_count",
                )
                if (loaded) {
                    StepperRow(
                        label = stringResource(if (perHand) Res.string.session_edit_kg_per_hand else Res.string.session_edit_kg),
                        value = load,
                        // 21.25 kg needs two decimals, 19.3 one.
                        decimals = if ((load?.let { LoadLadder.grams(it) } ?: 0L) % 100L != 0L) 2 else 1,
                        onChange = { load = it },
                        onMinus = { load = loadStepDown(load, ladder, increment) },
                        onPlus = { load = loadStepUp(load, ladder, increment) },
                        tag = "edit_load",
                    )
                    loadHintFor(ladder, load)?.let { LoadHintText(it) }
                }
                // Plan 04 Task 4.5: optional per-set RPE (6–10)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(Res.string.session_edit_rpe_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (6..10).forEach { value ->
                            androidx.compose.material3.FilterChip(
                                selected = rpe == value,
                                onClick = { rpe = if (rpe == value) null else value },
                                label = { Text("$value") },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val valid = (count ?: 0.0) >= 1.0
            TextButton(
                enabled = valid,
                onClick = {
                    val n = count?.toInt()
                    onSave(
                        SetNumbers(
                            reps = if (timed) null else n,
                            seconds = if (timed) n else null,
                            loadKg = load?.takeIf { it > 0.0 },
                            rpe = rpe,
                        ),
                    )
                },
                modifier = Modifier.testTag("edit_save"),
            ) { Text(stringResource(Res.string.session_edit_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
private fun StepperRow(
    label: String,
    value: Double?,
    decimals: Int,
    onChange: (Double?) -> Unit,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    tag: String,
) {
    // A focused field keeps its own text (BUG-27): ± first drops the focus so the new value shows.
    val focus = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalIconButton(onClick = { focus.clearFocus(); onMinus() }, colors = stepColors(), modifier = Modifier.testTag("${tag}_minus")) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(Res.string.session_edit_less_desc, label))
        }
        NumberField(
            label = label,
            value = value,
            onValueChange = onChange,
            decimals = decimals,
            min = 0.0,
            modifier = Modifier.weight(1f).testTag(tag),
        )
        FilledTonalIconButton(onClick = { focus.clearFocus(); onPlus() }, colors = stepColors(), modifier = Modifier.testTag("${tag}_plus")) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.session_edit_more_desc, label))
        }
    }
}

@Composable
private fun stepColors() = IconButtonDefaults.filledTonalIconButtonColors(
    containerColor = MaterialTheme.colorScheme.primaryContainer,
    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

/** A timed set changes in 5-second steps. */
private const val SECONDS_STEP = 5
