package com.myhealth.ui.strength

import com.myhealth.domain.model.TrainingPlace
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import com.myhealth.domain.engine.strength.ExerciseRegistry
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.myhealth.domain.engine.strength.video.VideoEffort
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.domain.engine.strength.ExerciseAnimations
import com.myhealth.domain.engine.strength.ExerciseCatalog
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.body.BodyFigure
import com.myhealth.ui.common.body.StaticBodyFigure
import com.myhealth.ui.common.body.highlightFor
import com.myhealth.ui.common.resolve
import com.myhealth.ui.theme.MyHealthTheme

/** Name, kind, ordered exercise rows, a live figure + estimated minutes (PLAN §4.2 "Workout edit",
 * P14.7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutEditScreen(
    id: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** P26.2: opens the exercise editor with the picker's search text as the name. */
    onCreateExercise: ((String) -> Unit)? = null,
    /** The id the exercise editor handed back; added as a new row once, then [onCreatedConsumed]. */
    createdExerciseId: String? = null,
    onCreatedConsumed: () -> Unit = {},
    /** P26.4: "Check exercises again" on a video workout. */
    onRecheckVideo: (Long) -> Unit = {},
    /** P27.5: "Make my copy" made one; open it. */
    onOpenCopy: (com.myhealth.domain.share.ShareRef) -> Unit = {},
    /** Menu Redesign: optional callback when opened inline from PlannedSessionEditScreen. */
    onSavedId: ((Long) -> Unit)? = null,
) {
    val share = com.myhealth.ui.share.rememberShareCard(
        if (id > 0) com.myhealth.domain.share.ShareRef(com.myhealth.domain.share.ShareKind.WORKOUT, id.toString()) else null,
    )
    val readOnly = share?.state?.collectAsStateWithLifecycle()?.value?.readOnly == true
    val vm = rememberVm { graph ->
        WorkoutEditViewModel(id, graph.strengthRepo, graph.profileRepo, graph.currentBodyWeightKg, graph.clock, graph.videoSessions)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) {
            val sid = state.savedId
            if (onSavedId != null && sid != null) onSavedId(sid) else onBack()
        }
    }
    LaunchedEffect(createdExerciseId, state.isLoading) {
        if (createdExerciseId != null && !state.isLoading) {
            vm.addExercise(createdExerciseId)
            onCreatedConsumed()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (state.isNew) Res.string.workout_edit_new_title else Res.string.workout_edit_title))
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        WorkoutEditContent(
            state = state,
            onChange = vm::update,
            onAddExercise = { showPicker = true },
            onRemoveExercise = vm::removeExercise,
            onMoveUp = vm::moveUp,
            onMoveDown = vm::moveDown,
            onUpdateRow = vm::updateRow,
            onSave = vm::save,
            onRecheckVideo = { onRecheckVideo(state.draft.id) },
            onDoneToday = vm::doneToday,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            readOnly = readOnly,
            header = { com.myhealth.ui.share.ShareCard(share, onOpenCopy) },
        )
    }

    if (showPicker) {
        ExercisePickerSheet(
            myEquipment = state.myEquipment,
            initialKind = if (state.draft.kind.isMobility) {
                com.myhealth.domain.engine.strength.ExerciseKind.MOBILITY
            } else {
                null
            },
            onPick = { exercise -> vm.addExercise(exercise.id); showPicker = false },
            onDismiss = { showPicker = false },
            onCreate = onCreateExercise?.let { create -> { name -> showPicker = false; create(name) } },
        )
    }
}

@Composable
internal fun WorkoutEditContent(
    state: WorkoutEditUiState,
    onChange: ((WorkoutEditDraft) -> WorkoutEditDraft) -> Unit,
    onAddExercise: () -> Unit,
    onRemoveExercise: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onUpdateRow: (Int, (WorkoutExerciseDraft) -> WorkoutExerciseDraft) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onRecheckVideo: () -> Unit = {},
    onDoneToday: (Int, VideoEffort) -> Unit = { _, _ -> },
    readOnly: Boolean = false,
    header: @Composable () -> Unit = {},
) {
    val draft = state.draft
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { header() }
        item {
            SectionCard(title = stringResource(Res.string.workout_edit_section_details)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { name -> onChange { it.copy(name = name) } },
                    label = { Text(stringResource(Res.string.workout_edit_name_label)) },
                    isError = state.validation.nameError,
                    supportingText = if (state.validation.nameError) {
                        { Text(stringResource(Res.string.workout_edit_error_name_required)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                DropdownField(
                    label = stringResource(Res.string.workout_edit_kind_label),
                    options = StrengthWorkoutKind.entries,
                    selected = draft.kind,
                    optionLabel = { it.label() },
                    onSelect = { kind -> onChange { it.copy(kind = kind) } },
                )
                PlaceSelector(
                    selected = draft.place,
                    enabled = !readOnly,
                    onSelect = { place -> onChange { it.copy(place = place) } },
                )
            }
        }
        if (draft.isVideo) {
            item {
                VideoSection(
                    draft = draft,
                    onChange = onChange,
                    onRecheck = onRecheckVideo,
                    doneToday = state.doneToday,
                    onDoneToday = onDoneToday,
                )
            }
        }
        item {
            SectionCard(title = stringResource(Res.string.workout_edit_section_figure)) {
                BodyFigure(highlight = state.highlight, modifier = Modifier.fillMaxWidth().height(160.dp))
                Text(
                    text = stringResource(Res.string.workout_edit_estimated_minutes_format, draft.estimatedMinutes),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item {
            Text(stringResource(Res.string.workout_edit_section_exercises), style = MaterialTheme.typography.titleMedium)
        }
        draft.exercises.forEachIndexed { index, row ->
            item(key = "row-$index") {
                ExerciseRowCard(
                    row = row,
                    error = state.validation.rowErrors[index],
                    canMoveUp = index > 0,
                    canMoveDown = index < draft.exercises.lastIndex,
                    onRemove = { onRemoveExercise(index) },
                    onMoveUp = { onMoveUp(index) },
                    onMoveDown = { onMoveDown(index) },
                    onChange = { transform -> onUpdateRow(index, transform) },
                )
            }
        }
        if (state.validation.noExercises && draft.exercises.isEmpty()) {
            item {
                Text(
                    text = stringResource(Res.string.workout_edit_error_no_exercises),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            OutlinedButton(onClick = onAddExercise, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(stringResource(Res.string.workout_edit_add_exercise))
            }
        }
        item {
            state.saveError?.let { Text(text = it.resolve(), color = MaterialTheme.colorScheme.error) }
            state.loadError?.let { Text(text = it.resolve(), color = MaterialTheme.colorScheme.error) }
            if (!readOnly) Button(
                onClick = onSave,
                enabled = !state.isSaving && state.loadError == null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.action_save))
            }
        }
    }
}

@Composable
private fun ExerciseRowCard(
    row: WorkoutExerciseDraft,
    error: com.myhealth.ui.common.UiMessage?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onChange: ((WorkoutExerciseDraft) -> WorkoutExerciseDraft) -> Unit,
) {
    val exercise = ExerciseRegistry.byId(row.exerciseId)
    SectionCard(
        title = exercise?.name ?: row.exerciseId,
        action = {
            Row {
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(Res.string.workout_edit_move_up))
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(Res.string.workout_edit_move_down))
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.workout_edit_remove_exercise))
                }
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StaticBodyFigure(
                clip = ExerciseAnimations.clipOrStanding(row.exerciseId),
                highlight = exercise?.let(::highlightFor) ?: emptyMap(),
                sizeDp = 48.dp,
            )
            if (row.reps != null || row.seconds != null) {
                Text(
                    text = prescriptionLabel(row.sets, row.asPrescription()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                label = stringResource(Res.string.workout_edit_sets_label),
                value = row.sets.toDouble(),
                onValueChange = { value -> onChange { r -> r.copy(sets = (value ?: 1.0).toInt()) } },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
            if (row.seconds != null) {
                NumberField(
                    label = stringResource(Res.string.workout_edit_seconds_label),
                    value = row.seconds.toDouble(),
                    onValueChange = { value -> onChange { r -> r.copy(seconds = value?.toInt()) } },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
            } else {
                NumberField(
                    label = stringResource(Res.string.workout_edit_reps_label),
                    value = row.reps?.toDouble(),
                    onValueChange = { value -> onChange { r -> r.copy(reps = value?.toInt()) } },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(
                label = stringResource(Res.string.workout_edit_load_label),
                value = row.loadKg,
                onValueChange = { value -> onChange { r -> r.copy(loadKg = value) } },
                suffix = "kg",
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = stringResource(Res.string.workout_edit_rest_label),
                value = row.restSec?.toDouble(),
                onValueChange = { value -> onChange { r -> r.copy(restSec = value?.toInt()) } },
                decimals = 0,
                modifier = Modifier.weight(1f),
            )
        }
        if (row.seconds == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = stringResource(Res.string.workout_edit_rep_min_label),
                    value = row.repMin?.toDouble(),
                    onValueChange = { value -> onChange { r -> r.copy(repMin = value?.toInt()) } },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
                NumberField(
                    label = stringResource(Res.string.workout_edit_rep_max_label),
                    value = row.repMax?.toDouble(),
                    onValueChange = { value -> onChange { r -> r.copy(repMax = value?.toInt()) } },
                    decimals = 0,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Plan 04 Task 4.3: superset group chip row
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.workout_edit_superset_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val noneLabel = stringResource(Res.string.workout_edit_superset_none)
                listOf(null, "A", "B", "C", "D").forEach { group ->
                    androidx.compose.material3.FilterChip(
                        selected = row.supersetGroup == group,
                        onClick = { onChange { r -> r.copy(supersetGroup = group) } },
                        label = { Text(group ?: noneLabel) },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.workout_edit_bodyweight_label))
            Switch(
                checked = row.isBodyweight,
                onCheckedChange = { checked -> onChange { r -> r.copy(isBodyweight = checked) } },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.workout_edit_warmup_label))
                Text(
                    text = stringResource(Res.string.workout_edit_warmup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = row.isWarmup,
                onCheckedChange = { checked -> onChange { r -> r.copy(isWarmup = checked) } },
                modifier = Modifier.testTag("row_warmup_switch"),
            )
        }
        OutlinedTextField(
            value = row.note,
            onValueChange = { note -> onChange { r -> r.copy(note = note) } },
            label = { Text(stringResource(Res.string.workout_edit_note_label)) },
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(text = it.resolve(), color = MaterialTheme.colorScheme.error) }
    }
}

@Preview(showBackground = true)
@Composable
private fun WorkoutEditContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        WorkoutEditContent(
            state = WorkoutEditUiState(
                isLoading = false,
                draft = WorkoutEditDraft(
                    name = "Upper A",
                    kind = StrengthWorkoutKind.UPPER,
                    exercises = listOf(WorkoutExerciseDraft("BARBELL_BENCH_PRESS", reps = 10)),
                ),
            ),
            onChange = {},
            onAddExercise = {},
            onRemoveExercise = {},
            onMoveUp = {},
            onMoveDown = {},
            onUpdateRow = { _, _ -> },
            onSave = {},
        )
    }
}

/** P26.4: a video workout's link, title and length, with Watch and "Check exercises again". */
@Composable
private fun VideoSection(
    draft: WorkoutEditDraft,
    onChange: ((WorkoutEditDraft) -> WorkoutEditDraft) -> Unit,
    onRecheck: () -> Unit,
    doneToday: Boolean?,
    onDoneToday: (Int, VideoEffort) -> Unit,
) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var showDone by remember { mutableStateOf(false) }
    val url = draft.videoUrl.orEmpty()
    SectionCard(title = stringResource(Res.string.workout_edit_section_video)) {
        OutlinedTextField(
            value = url,
            onValueChange = { v -> onChange { it.copy(videoUrl = v) } },
            label = { Text(stringResource(Res.string.video_import_link_label)) },
            singleLine = true,
            isError = !com.myhealth.domain.engine.strength.video.VideoLink.isWebLink(url.trim()),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.videoTitle,
            onValueChange = { v -> onChange { it.copy(videoTitle = v) } },
            label = { Text(stringResource(Res.string.video_import_video_title_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.durationMin?.toString().orEmpty(),
            onValueChange = { t -> onChange { it.copy(durationMin = t.filter(Char::isDigit).take(3).toIntOrNull()) } },
            label = { Text(stringResource(Res.string.video_import_duration_label)) },
            suffix = { Text(stringResource(Res.string.video_import_minutes_suffix)) },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { runCatching { uriHandler.openUri(url.trim()) } },
                enabled = com.myhealth.domain.engine.strength.video.VideoLink.isWebLink(url.trim()),
            ) { Text(stringResource(Res.string.video_watch)) }
            OutlinedButton(onClick = onRecheck, enabled = draft.id != 0L) {
                Text(stringResource(Res.string.workout_edit_recheck_video))
            }
        }
        if (draft.id != 0L) {
            OutlinedButton(onClick = { showDone = true }, modifier = Modifier.testTag("video_done_today")) {
                Text(stringResource(Res.string.video_done_today))
            }
        }
        when (doneToday) {
            true -> Text(stringResource(Res.string.video_done_today_saved), color = MaterialTheme.colorScheme.primary)
            false -> Text(stringResource(Res.string.video_done_today_failed), color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
    }
    if (showDone) {
        VideoDoneSheet(
            name = draft.name,
            defaultMinutes = draft.estimatedMinutes,
            hasRecording = false,
            onDone = { minutes, effort -> showDone = false; onDoneToday(minutes, effort) },
            onDismiss = { showDone = false },
        )
    }
}

/**
 * P29: "Where" — home rounds the loads to the owner's weights (Settings › My weights), the gym
 * keeps the fixed steps unless the gym's weights are filled in too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceSelector(selected: TrainingPlace, enabled: Boolean, onSelect: (TrainingPlace) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.workout_edit_place_label), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            TrainingPlace.entries.forEachIndexed { index, place ->
                SegmentedButton(
                    selected = place == selected,
                    onClick = { onSelect(place) },
                    enabled = enabled,
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = TrainingPlace.entries.size),
                    label = { Text(place.label()) },
                )
            }
        }
        Text(
            stringResource(Res.string.workout_edit_place_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun TrainingPlace.label(): String = stringResource(
    when (this) {
        TrainingPlace.HOME -> Res.string.place_home
        TrainingPlace.GYM -> Res.string.place_gym
    },
)
