package com.myhealth.ui.training

import com.myhealth.ui.common.displayName as sportDisplayName
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVmWithSavedState
import com.myhealth.domain.engine.strength.ExerciseAnimations
import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.engine.suggest.IntervalStructures
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.WorkoutStructureCodec
import com.myhealth.resources.*
import com.myhealth.ui.ai.aiSessionIds
import com.myhealth.ui.calendar.OverflowMenu
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.calendar.formatMinuteOfDay
import com.myhealth.ui.calendar.fullDateTitle
import com.myhealth.ui.common.KeepScreenOn
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SportIcon
import com.myhealth.ui.common.body.StaticBodyFigure
import com.myhealth.ui.common.body.highlightFor
import com.myhealth.ui.common.rememberDeleteConfirmation
import com.myhealth.ui.common.rememberPlayChime
import com.myhealth.ui.common.rememberVibrate
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.common.zeroPad
import com.myhealth.ui.strength.ExercisePickerSheet
import com.myhealth.ui.strength.LoadHintText
import com.myhealth.ui.strength.VideoDoneSheet
import com.myhealth.ui.strength.WatchVideoButton
import com.myhealth.ui.strength.label
import com.myhealth.ui.strength.loadHintFor
import com.myhealth.ui.strength.prescriptionLabel
import com.myhealth.ui.theme.MyHealthTheme
import kotlinx.datetime.LocalDate

/** Where [SessionScreen] leads (P30). */
data class SessionNavActions(
    val onBack: () -> Unit,
    val onEditSession: (Long) -> Unit,
    val onEditWorkout: (Long) -> Unit,
    val onOpenExercise: (String) -> Unit,
    val onOpenActivity: (Long) -> Unit,
    /** Menu Redesign: create a custom exercise mid-workout from the Add Exercise picker. */
    val onCreateExercise: ((String) -> Unit)? = null,
)

/**
 * One planned session (PLAN §P30): what it is and why, its targets or interval steps, and for a
 * workout every exercise in order with its sets to tick off as they are done, a rest timer after
 * each, feedback per exercise, and Finish. [openFinish] is the "Mark done" of a list: the finish
 * sheet opens straight away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    sessionId: Long,
    openFinish: Boolean,
    nav: SessionNavActions,
    modifier: Modifier = Modifier,
    createdExerciseId: String? = null,
    onCreatedExerciseConsumed: () -> Unit = {},
) {
    val vm = rememberVmWithSavedState { graph, handle ->
        SessionViewModel(
            sessionId = sessionId,
            openFinish = openFinish,
            planRepo = graph.planRepo,
            strengthRepo = graph.strengthRepo,
            profileRepo = graph.profileRepo,
            syncScheduler = graph.syncScheduler,
            bodyWeightKg = graph.currentBodyWeightKg,
            clock = graph.clock,
            handle = handle,
            healthRepo = graph.healthRepo,
            activityRepo = graph.activityRepo,
            videoSessions = graph.videoSessions,
            settings = graph.settings,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val vibrate = rememberVibrate()
    val playChime = rememberPlayChime()

    LaunchedEffect(createdExerciseId) {
        if (createdExerciseId != null) {
            vm.addExerciseToSession(createdExerciseId)
            onCreatedExerciseConsumed()
        }
    }
    var editing by remember { mutableStateOf<Pair<SessionCard, SessionSet>?>(null) }
    var swappingCard by remember { mutableStateOf<SessionCard?>(null) }
    var addExerciseOpen by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(state.sessionStartedAtMillis, state.canTick) {
        val started = state.sessionStartedAtMillis
        if (started == null || !state.canTick) {
            elapsedSec = null
        } else {
            while (true) {
                elapsedSec = ((vm.currentMillis() - started) / 1000L).coerceAtLeast(0L).toInt()
                kotlinx.coroutines.delay(1_000L)
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state.gone) { if (state.gone) nav.onBack() }
    LaunchedEffect(state.restOverAtMillis) {
        val (buzz, chime) = vm.takeTimerAlert()
        if (buzz) vibrate()
        if (chime) playChime()
    }
    if (state.canTick) KeepScreenOn()

    val confirmDelete = rememberDeleteConfirmation(stringResource(Res.string.training_session_delete_confirm)) { vm.delete() }
    val session = state.session

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    if (session != null) {
                        Column {
                            Text(
                                text = if (state.isFreestyle) stringResource(Res.string.session_freestyle_title) else session.sessionType.displayName(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    fullDateTitle(LocalDate.fromEpochDays(session.day.toInt())),
                                    formatMinuteOfDay(session.startMinuteOfDay),
                                    elapsedSec?.let { stringResource(Res.string.session_elapsed_format, mmss(it)) },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = nav.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    if (session != null) {
                        IconButton(onClick = { vm.setLocked(!session.locked) }) {
                            Icon(
                                imageVector = if (session.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = stringResource(if (session.locked) Res.string.session_unlock_desc else Res.string.session_lock_desc),
                                tint = if (session.locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OverflowMenu(
                            sessionScreenMenu(
                                session = session,
                                workout = state.workout,
                                onEditSession = { nav.onEditSession(session.id) },
                                onEditWorkout = { id -> nav.onEditWorkout(id) },
                                onSkip = vm::skip,
                                onReopen = vm::reopen,
                                onDelete = { confirmDelete(session.id) },
                                rest = if (state.hasSets) Triple(state.restTimerOn, state.restVibrates, state.restSoundOn) else null,
                                onRestTimer = vm::setRestTimer,
                                onRestVibration = vm::setRestVibration,
                                onRestSound = vm::setRestSound,
                                onLinkRecording = vm::openLinkPicker,
                            ),
                        )
                    }
                },
            )
        },
        bottomBar = {
            SessionBottomBar(
                state = state,
                onAddRest = { vm.addRest() },
                onSkipRest = vm::skipRest,
                onToggleHoldPause = vm::toggleHoldPause,
                onStopHold = vm::stopHoldTimer,
                onFinish = vm::openFinishSheet,
                onMarkDone = vm::markDone,
                onVideoDone = vm::openVideoDone,
                onReopen = vm::reopen,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (session == null) return@Scaffold
        SessionContent(
            state = state,
            session = session,
            nav = nav,
            onToggle = vm::toggle,
            onTickAll = vm::tickAll,
            onEdit = { card, set -> editing = card to set },
            onStartHold = { card, set -> vm.startHoldTimer(card, set) },
            onAddSet = vm::addSet,
            onRemoveSet = vm::removeSet,
            onSwapExercise = { card -> swappingCard = card },
            onToggleWarmup = vm::toggleWarmup,
            onAddExercise = { addExerciseOpen = true },
            onRemoveExtra = vm::removeExtra,
            onRate = vm::rate,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }

    editing?.let { (card, set) ->
        SetEditDialog(
            card = card,
            set = set,
            ladder = state.ladders[card.exerciseId],
            onSave = { numbers ->
                vm.edit(card, set, numbers)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    swappingCard?.let { card ->
        SwapExerciseSheet(
            card = card,
            myEquipment = state.myEquipment,
            onSelect = { replacementId ->
                vm.swapExercise(card.index, replacementId)
                swappingCard = null
            },
            onDismiss = { swappingCard = null },
        )
    }
    if (addExerciseOpen) {
        ExercisePickerSheet(
            myEquipment = state.myEquipment,
            onPick = { exercise ->
                vm.addExerciseToSession(exercise.id)
                addExerciseOpen = false
            },
            onCreate = nav.onCreateExercise?.let { create ->
                { name: String ->
                    addExerciseOpen = false
                    create(name)
                }
            },
            onDismiss = { addExerciseOpen = false },
        )
    }
    if (state.finishOpen) {
        SessionFinishSheet(
            cards = state.cards,
            onSave = vm::finish,
            onDismiss = vm::closeFinishSheet,
            defaultDurationMin = state.suggestedDurationMin(vm.currentMillis()),
            divergedWorkoutName = if (state.divergedFromTemplate) state.workout?.name else null,
            isFreestyle = state.isFreestyle,
        )
    }
    val workout = state.workout
    if (state.videoDoneOpen && session != null && workout != null) {
        VideoDoneSheet(
            name = workout.name,
            defaultMinutes = workout.estimatedMinutes,
            hasRecording = session.linkedActivityId != null,
            onDone = vm::markVideoDone,
            onDismiss = vm::closeVideoDone,
        )
    }
    if (state.linkPickerOpen && session != null) {
        SessionRecordingLinkSheet(
            activities = state.nearbyActivities,
            linkedId = session.linkedActivityId,
            onSelect = vm::linkRecording,
            onUnlink = if (session.linkedActivityId != null) vm::unlinkRecording else null,
            onDismiss = vm::closeLinkPicker,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionRecordingLinkSheet(
    activities: List<com.myhealth.domain.model.ActivitySummary>,
    linkedId: Long?,
    onSelect: (Long) -> Unit,
    onUnlink: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SCREEN_PADDING, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(Res.string.session_link_sheet_title), style = MaterialTheme.typography.titleMedium)
            if (activities.isEmpty()) {
                Text(
                    stringResource(Res.string.session_link_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                activities.forEach { activity ->
                    val isCurrent = activity.id == linkedId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(activity.id) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activity.title?.takeIf { it.isNotBlank() } ?: activity.sportType.sportDisplayName(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = listOfNotNull(
                                    LocalDate.fromEpochDays(activity.day.toInt()).toString(),
                                    com.myhealth.ui.activities.formatDuration(activity.durationSec),
                                    com.myhealth.ui.activities.formatDistanceKm(activity.distanceMeters),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isCurrent) {
                            Text(
                                stringResource(Res.string.training_session_linked),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            if (onUnlink != null) {
                TextButton(onClick = onUnlink, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(Res.string.session_link_unlink))
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}

@Composable
private fun sessionScreenMenu(
    session: PlannedSession,
    workout: StrengthWorkout?,
    onEditSession: () -> Unit,
    onEditWorkout: (Long) -> Unit,
    onSkip: () -> Unit,
    onReopen: () -> Unit,
    onDelete: () -> Unit,
    rest: Triple<Boolean, Boolean, Boolean>?,
    onRestTimer: (Boolean) -> Unit,
    onRestVibration: (Boolean) -> Unit,
    onRestSound: (Boolean) -> Unit = {},
    onLinkRecording: () -> Unit = {},
): List<Pair<String, () -> Unit>> = buildList {
    add(stringResource(Res.string.training_edit) to onEditSession)
    add(
        stringResource(
            if (session.linkedActivityId != null) Res.string.session_menu_manage_recording else Res.string.session_menu_link_recording,
        ) to onLinkRecording,
    )
    // A workout with sets: the rest timer, vibration and chime switches from here too.
    if (rest != null) {
        val (timer, vibrates, sound) = rest
        add(stringResource(if (timer) Res.string.session_menu_rest_timer_off else Res.string.session_menu_rest_timer_on) to { onRestTimer(!timer) })
        if (timer) {
            add(stringResource(if (vibrates) Res.string.session_menu_vibrate_off else Res.string.session_menu_vibrate_on) to { onRestVibration(!vibrates) })
            add(stringResource(if (sound) Res.string.session_menu_sound_off else Res.string.session_menu_sound_on) to { onRestSound(!sound) })
        }
    }
    if (workout != null) add(stringResource(Res.string.session_edit_workout) to { onEditWorkout(workout.id) })
    if (session.status == PlannedStatus.PLANNED) {
        add(stringResource(Res.string.training_skip) to onSkip)
    } else {
        add(stringResource(Res.string.training_reopen) to onReopen)
    }
    add(stringResource(Res.string.action_delete) to onDelete)
}

@Composable
private fun SessionContent(
    state: SessionUiState,
    session: PlannedSession,
    nav: SessionNavActions,
    onToggle: (SessionCard, SessionSet) -> Unit,
    onTickAll: (SessionCard) -> Unit,
    onEdit: (SessionCard, SessionSet) -> Unit,
    onStartHold: (SessionCard, SessionSet) -> Unit = { _, _ -> },
    onAddSet: (Int) -> Unit = {},
    onRemoveSet: (Int) -> Unit = {},
    onSwapExercise: (SessionCard) -> Unit = {},
    onToggleWarmup: (Int) -> Unit = {},
    onAddExercise: () -> Unit = {},
    onRemoveExtra: (StrengthSetLog) -> Unit,
    onRate: (String, Feedback) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratings = remember(state.cards) { sessionRatings(state.cards) }
    val aiSessions = aiSessionIds()
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header") { SessionHeader(state, session, plannedWithAi = session.id in aiSessions, onOpenActivity = nav.onOpenActivity) }
        state.workout?.let { workout ->
            item("workout") { WorkoutHeader(workout) }
        }
        if (state.isFreestyle && state.cards.isEmpty()) {
            item("freestyle_empty") {
                Text(
                    text = stringResource(Res.string.session_freestyle_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.cards.isNotEmpty()) {
            items(state.cards, key = { "card-${it.index}-${it.exerciseId}" }) { card ->
                ExerciseCard(
                    card = card,
                    state = state,
                    rating = ratings[card.exerciseId],
                    onOpenExercise = { nav.onOpenExercise(card.exerciseId) },
                    onToggle = { set -> onToggle(card, set) },
                    onTickAll = { onTickAll(card) },
                    onEdit = { set -> onEdit(card, set) },
                    onStartHold = { set -> onStartHold(card, set) },
                    onAddSet = { onAddSet(card.index) },
                    onRemoveSet = { onRemoveSet(card.index) },
                    onSwapExercise = { onSwapExercise(card) },
                    onToggleWarmup = { onToggleWarmup(card.index) },
                    onRemoveExtra = onRemoveExtra,
                    onRate = { feedback -> onRate(card.exerciseId, feedback) },
                )
            }
        }
        if (state.canTick && !state.workoutIsVideo) {
            item("add_exercise") {
                OutlinedButton(
                    onClick = onAddExercise,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(
                        text = stringResource(Res.string.session_add_exercise),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

/** Sport, intensity, targets, zone, AI mark, "Why", the description and a linked recording. */
@Composable
private fun SessionHeader(state: SessionUiState, session: PlannedSession, plannedWithAi: Boolean, onOpenActivity: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SportIcon(session.sportType.group, modifier = Modifier.size(24.dp))
            AssistChip(onClick = {}, enabled = false, label = { Text(session.intensity.label(), maxLines = 1) })
            TargetZoneChip(session.sessionType, state.hrZoneModel)
        }
        Text(
            text = plannedSessionSubtitle(session, linkedLabel = stringResource(Res.string.training_session_linked)),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (plannedWithAi) {
            Text(
                text = stringResource(Res.string.ai_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("ai_badge"),
            )
        }
        session.rationale?.takeIf { it.isNotBlank() }?.let { why ->
            LabelledText(stringResource(Res.string.session_why_title), why)
        }
        session.description?.takeIf { it.isNotBlank() }?.let { text ->
            LabelledText(stringResource(Res.string.session_description_title), text)
        }
        StructureSteps(session.structureJson)
        session.linkedActivityId?.let { id ->
            TextButton(onClick = { onOpenActivity(id) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(stringResource(Res.string.session_open_recording))
            }
        }
    }
}

@Composable
private fun LabelledText(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A run's or ride's interval steps, all of them (the cards elsewhere fold them away). */
@Composable
private fun StructureSteps(structureJson: String?) {
    val structure = remember(structureJson) { WorkoutStructureCodec.decode(structureJson) } ?: return
    val summary = remember(structure) { IntervalStructures.summary(structure) } ?: return
    val lines = structureStepLines(
        structure,
        stringResource(Res.string.session_structure_warmup_prefix),
        stringResource(Res.string.session_structure_recovery_prefix),
        stringResource(Res.string.session_structure_cooldown_prefix),
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(summary, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** The workout's name, place, length, notes and video. */
@Composable
private fun WorkoutHeader(workout: StrengthWorkout) {
    var expanded by rememberSaveable(workout.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        Text(workout.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            text = listOfNotNull(
                if (workout.isVideo) null else workout.place.label(),
                stringResource(Res.string.workout_edit_estimated_minutes_format, workout.estimatedMinutes),
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        workout.notes?.takeIf { it.isNotBlank() }?.let { notes ->
            Text(
                text = notes,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else NOTES_COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded },
            )
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(stringResource(if (expanded) Res.string.session_show_less else Res.string.session_show_more))
            }
        }
        workout.videoUrl?.let { WatchVideoButton(it) }
    }
}

private const val NOTES_COLLAPSED_LINES = 3

/** One workout row: the exercise, its sets to tick, and how it felt. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExerciseCard(
    card: SessionCard,
    state: SessionUiState,
    rating: Feedback?,
    onOpenExercise: () -> Unit,
    onToggle: (SessionSet) -> Unit,
    onTickAll: () -> Unit,
    onEdit: (SessionSet) -> Unit,
    onStartHold: (SessionSet) -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: () -> Unit,
    onSwapExercise: () -> Unit,
    onToggleWarmup: () -> Unit,
    onRemoveExtra: (StrengthSetLog) -> Unit,
    onRate: (Feedback) -> Unit,
) {
    val exercise = ExerciseRegistry.byId(card.exerciseId)
    val canTick = state.canTick
    val done = card.allTicked && card.sets.isNotEmpty()
    val supersetGroup = card.row.supersetGroup?.takeIf { it.isNotBlank() }
    val roundInfo = remember(card, state.cards) { supersetRoundInfo(card, state.cards) }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("session_card_${card.index}"),
        // A finished exercise turns green (the owner's hue); its feedback stays readable on it.
        colors = if (done) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (supersetGroup != null) {
                val badgeText = if (roundInfo != null) {
                    stringResource(Res.string.session_superset_round_badge, supersetGroup, roundInfo.first, roundInfo.second)
                } else {
                    stringResource(Res.string.session_superset_badge, supersetGroup)
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f).clickable(onClick = onOpenExercise),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StaticBodyFigure(
                        clip = ExerciseAnimations.clipOrStanding(card.exerciseId),
                        highlight = exercise?.let(::highlightFor) ?: emptyMap(),
                        sizeDp = 48.dp,
                    )
                    Column {
                        Text(card.exerciseName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = cardSummary(card),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.lastTimeByExercise[card.exerciseId]?.let { last ->
                            Text(
                                text = stringResource(Res.string.session_last_time_format, last),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                when {
                    done -> Icon(
                        Icons.Filled.Check,
                        contentDescription = stringResource(Res.string.session_all_done_desc),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(8.dp),
                    )
                    canTick && !state.workoutIsVideo -> IconButton(onClick = onTickAll, modifier = Modifier.testTag("tick_all_${card.index}")) {
                        Icon(Icons.Filled.DoneAll, contentDescription = stringResource(Res.string.session_tick_all_desc))
                    }
                }
                if (canTick && !state.workoutIsVideo) {
                    OverflowMenu(
                        actions = listOf(
                            stringResource(Res.string.session_card_swap_today) to onSwapExercise,
                            stringResource(
                                if (card.isWarmup) Res.string.session_card_mark_working else Res.string.session_card_mark_warmup,
                            ) to onToggleWarmup,
                        ),
                    )
                }
            }
            card.row.note?.takeIf { it.isNotBlank() }?.let { note ->
                Text(note, style = MaterialTheme.typography.bodyMedium)
            }
            val open = card.sets.firstOrNull { !it.ticked } ?: card.sets.firstOrNull()
            val load = open?.shown?.loadKg
            val prescription = state.prescriptions[card.exerciseId]
            val capped = prescription?.capped == true && load == prescription.loadKg
            if (state.hasSets) {
                loadHintFor(state.ladders[card.exerciseId], load, capped)?.let { LoadHintText(it) }
                card.sets.forEach { set ->
                    SetRow(
                        set = set,
                        canTick = canTick,
                        onToggle = { onToggle(set) },
                        onEdit = { onEdit(set) },
                        onStartHold = if (canTick && !set.ticked && set.shown.seconds != null) {
                            { onStartHold(set) }
                        } else {
                            null
                        },
                        testTag = "set_${card.index}_${set.number}",
                    )
                }
                card.extraLogs.forEach { log -> ExtraSetRow(log, canTick, onRemove = { onRemoveExtra(log) }) }
                if (canTick && !state.workoutIsVideo) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = onAddSet, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(stringResource(Res.string.session_add_set))
                        }
                        if (card.sets.size > 1 && card.sets.lastOrNull()?.ticked == false) {
                            TextButton(onClick = onRemoveSet, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(stringResource(Res.string.session_remove_set))
                            }
                        }
                    }
                }
                if (card.ratesExercise) {
                    when {
                        canTick && done -> FeedbackButtons(rating, onRate)
                        !canTick && rating != null -> Text(
                            text = stringResource(Res.string.session_felt_format, rating.label()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private val SessionUiState.workoutIsVideo: Boolean get() = workout?.isVideo == true

/** "4 × 8 @ 19.3 kg · rest 75 s" — what the row plans, with the level filling a missing load. */
@Composable
private fun cardSummary(card: SessionCard): String {
    val planned = card.sets.firstOrNull()?.planned ?: SetNumbers(card.row.reps, card.row.seconds, card.row.loadKg)
    val label = prescriptionLabel(card.row.sets, planned.asPrescription(card.exerciseId))
    val rest = card.row.restSec?.takeIf { it > 0 }
    val withRest = if (rest == null) label else label + stringResource(Res.string.session_card_rest_format, rest)
    // P30: a warm-up says so — it is ticked but never rated.
    return if (card.isWarmup) stringResource(Res.string.session_card_warmup_format, withRest) else withRest
}

private fun SetNumbers.asPrescription(exerciseId: String) = ExercisePrescription(
    exerciseId = exerciseId,
    loadKg = loadKg,
    reps = reps,
    seconds = seconds,
    isEstimated = false,
    perHand = ProgressionDefaults.isPerHand(exerciseId) && loadKg != null,
)

@Composable
private fun SetRow(
    set: SessionSet,
    canTick: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onStartHold: (() -> Unit)? = null,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.session_set_format, set.number + 1),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        val text = if (!canTick && !set.ticked) {
            stringResource(Res.string.session_not_done)
        } else {
            setNumbersLabel(set.shown, set.exerciseId)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (!canTick && !set.ticked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .then(if (canTick) Modifier.clickable(onClick = onEdit) else Modifier)
                .padding(vertical = 12.dp),
        )
        if (onStartHold != null) {
            IconButton(onClick = onStartHold) {
                Icon(
                    imageVector = Icons.Filled.Timer,
                    contentDescription = stringResource(Res.string.session_hold_start_cd),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Checkbox(
            checked = set.ticked,
            onCheckedChange = if (canTick) { _ -> onToggle() } else null,
            enabled = canTick || set.ticked,
        )
    }
}

@Composable
private fun ExtraSetRow(log: StrengthSetLog, canTick: Boolean, onRemove: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(Res.string.session_extra_set),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp),
        )
        Text(
            text = setNumbersLabel(SetNumbers(log.reps, log.seconds, log.loadKg), log.exerciseId),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Checkbox(checked = true, onCheckedChange = if (canTick) { _ -> onRemove() } else null, enabled = true)
    }
}

/** How the exercise felt: four buttons, nothing chosen until one is (Finish then asks, default Hard). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackButtons(
    selected: Feedback?,
    onSelect: (Feedback) -> Unit,
    modifier: Modifier = Modifier,
    showPrompt: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showPrompt) Text(stringResource(Res.string.session_feedback_prompt), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            Feedback.entries.forEachIndexed { index, feedback ->
                SegmentedButton(
                    selected = feedback == selected,
                    onClick = { onSelect(feedback) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = Feedback.entries.size),
                    // The chosen one solid: the default tonal fill disappears on a finished (tinted) card.
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    // POLISH-51: without the check icon the longest label ("Moderate") fits on one line.
                    icon = {},
                    label = { Text(feedback.label(), maxLines = 1, softWrap = false) },
                )
            }
        }
    }
}

/** The rest countdown and, while the session is open, Finish / Mark done. */
@Composable
private fun SessionBottomBar(
    state: SessionUiState,
    onAddRest: () -> Unit,
    onSkipRest: () -> Unit,
    onToggleHoldPause: () -> Unit,
    onStopHold: () -> Unit,
    onFinish: () -> Unit,
    onMarkDone: () -> Unit,
    onVideoDone: () -> Unit,
    onReopen: () -> Unit,
) {
    val rest = state.rest
    val hold = state.holdTimer
    if (state.isLoading || state.session == null) return
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (hold != null) {
                val holdLabel = when (hold.phase) {
                    HoldPhase.GET_READY -> stringResource(Res.string.session_hold_ready, hold.remainingSec)
                    HoldPhase.LEFT -> stringResource(Res.string.session_hold_left, mmss(hold.remainingSec))
                    HoldPhase.SWITCH -> stringResource(Res.string.session_hold_switch, hold.remainingSec)
                    HoldPhase.RIGHT -> stringResource(Res.string.session_hold_right, mmss(hold.remainingSec))
                    HoldPhase.HOLD -> stringResource(Res.string.session_hold_running, mmss(hold.remainingSec))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("hold_bar")) {
                    Text(
                        text = holdLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onToggleHoldPause) {
                        Text(stringResource(if (hold.paused) Res.string.session_hold_resume else Res.string.session_hold_pause))
                    }
                    TextButton(onClick = onStopHold) { Text(stringResource(Res.string.session_hold_stop)) }
                }
                LinearProgressIndicator(
                    progress = { if (hold.totalSec > 0) hold.remainingSec.toFloat() / hold.totalSec else 0f },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            if (rest != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("rest_bar")) {
                    Text(
                        text = stringResource(Res.string.session_rest_format, mmss(rest.remainingSec)),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onAddRest) { Text("+${state.restStepSec} s") }
                    TextButton(onClick = onSkipRest) { Text(stringResource(Res.string.session_rest_skip)) }
                }
                LinearProgressIndicator(
                    progress = { if (rest.totalSec > 0) rest.remainingSec.toFloat() / rest.totalSec else 0f },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            if (state.status != PlannedStatus.PLANNED) {
                // Done or skipped: read-only, until reopened.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.hasSets) {
                        val (ticked, total) = state.progress
                        Text(
                            text = stringResource(Res.string.session_progress_format, ticked, total),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).testTag("session_progress"),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    OutlinedButton(onClick = onReopen, modifier = Modifier.testTag("session_reopen")) {
                        Text(stringResource(Res.string.training_reopen))
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.hasSets) {
                        val (ticked, total) = state.progress
                        Text(
                            text = stringResource(Res.string.session_progress_format, ticked, total),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).testTag("session_progress"),
                        )
                        Button(onClick = onFinish, modifier = Modifier.testTag("session_finish")) { Text(stringResource(Res.string.session_finish)) }
                    } else {
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = if (state.workoutIsVideo) onVideoDone else onMarkDone,
                            modifier = Modifier.testTag("session_mark_done"),
                        ) { Text(stringResource(Res.string.training_mark_done)) }
                    }
                }
            }
        }
    }
}

/** "1:15" from seconds. */
private fun mmss(seconds: Int): String = "${seconds / 60}:${(seconds % 60).zeroPad(2)}"

/** Plan 04 Task 4.2: mid-session exercise substitute sheet backed by [com.myhealth.domain.engine.strength.ExerciseSubstitution.rankedSubstitutes]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwapExerciseSheet(
    card: SessionCard,
    myEquipment: Set<com.myhealth.domain.model.Equipment>?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = remember(card.exerciseId) { ExerciseRegistry.byId(card.exerciseId) }
    var query by remember { mutableStateOf("") }
    val recommended = remember(current, myEquipment) {
        if (current != null) {
            com.myhealth.domain.engine.strength.ExerciseSubstitution.rankedSubstitutes(
                exercise = current,
                available = myEquipment,
                catalog = ExerciseRegistry.library.all,
            )
        } else {
            emptyList()
        }
    }
    val allMatching = remember(query, current) {
        val q = query.trim()
        ExerciseRegistry.library.all.filter { ex ->
            ex.id != card.exerciseId &&
                (current == null || (ex.isTimed == current.isTimed && ex.isMobility == current.isMobility)) &&
                (q.isBlank() || ex.name.contains(q, ignoreCase = true))
        }
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SCREEN_PADDING, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.session_swap_sheet_title, card.exerciseName),
                style = MaterialTheme.typography.titleMedium,
            )
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(Res.string.addfood_search_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (query.isBlank() && recommended.isNotEmpty()) {
                    item("rec_hdr") {
                        Text(
                            text = stringResource(Res.string.session_swap_recommended),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    items(recommended.take(8), key = { "rec-${it.id}" }) { ex ->
                        SwapRow(ex = ex, onClick = { onSelect(ex.id) })
                        HorizontalDivider()
                    }
                }
                item("all_hdr") {
                    Text(
                        text = stringResource(Res.string.session_swap_all_exercises),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                }
                items(allMatching, key = { "all-${it.id}" }) { ex ->
                    SwapRow(ex = ex, onClick = { onSelect(ex.id) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun SwapRow(ex: com.myhealth.domain.model.Exercise, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(ex.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = ex.equipment.label(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun SessionContentPreview() {
    val workout = StrengthWorkout(
        id = 7L, name = "Upper body", kind = com.myhealth.domain.model.StrengthWorkoutKind.UPPER,
        createdAtMillis = 0L, updatedAtMillis = 0L, notes = "Supersets: A1/A2 back to back, then rest.",
        exercises = listOf(
            com.myhealth.domain.model.StrengthWorkoutExercise(1L, 7L, 0, "PUSH_UP", sets = 1, reps = 8, restSec = 0, note = "Warm-up"),
            com.myhealth.domain.model.StrengthWorkoutExercise(2L, 7L, 1, "OVERHEAD_PRESS", sets = 3, reps = 8, loadKg = 20.0, restSec = 75, note = "A2"),
        ),
    )
    val session = previewSession(sessionType = com.myhealth.domain.model.SessionType.STRENGTH_UPPER).copy(
        workoutId = 7L,
        rationale = "Upper body while the legs recover from Sunday's match.",
    )
    val log = StrengthSetLog(id = 1L, day = session.day, plannedSessionId = session.id, exerciseId = "OVERHEAD_PRESS", setIndex = 0, reps = 8, loadKg = 20.0, completedAtMillis = 0L)
    val state = SessionUiState(isLoading = false, session = session, workout = workout, cards = sessionCards(workout, listOf(log)))
    MyHealthTheme(dynamicColor = false) {
        SessionContent(
            state = state,
            session = session,
            nav = SessionNavActions({}, {}, {}, {}, {}),
            onToggle = { _, _ -> },
            onTickAll = {},
            onEdit = { _, _ -> },
            onRemoveExtra = {},
            onRate = { _, _ -> },
        )
    }
}
