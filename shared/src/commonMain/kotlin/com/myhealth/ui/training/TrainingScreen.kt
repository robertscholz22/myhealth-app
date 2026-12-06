package com.myhealth.ui.training

import com.myhealth.ui.common.rememberDeleteConfirmation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.myhealth.ui.activities.ActivitiesScreen
import com.myhealth.ui.strength.WorkoutsScreen
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.TrainingPhase
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.CARD_CORNER_RADIUS
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.theme.MyHealthTheme

/** Where the Training screen can navigate (§4.1 + Menu Redesign hub). */
data class TrainingNavActions(
    val onReviewSuggestions: () -> Unit = {},
    val onEditSession: (Long) -> Unit = {},
    val onAddSession: (Long) -> Unit = {},
    val onOpenActivity: (Long) -> Unit = {},
    /** `(eventId, day)`: the event editor, for a match / training / race row. */
    val onEditEvent: (Long, Long) -> Unit = { _, _ -> },
    /** P30: a session's screen; `finish` opens its Finish sheet at once (Mark done of a workout). */
    val onOpenSession: (id: Long, finish: Boolean) -> Unit = { _, _ -> },
    /** Menu Redesign: Workouts segment & Tools bottom sheet routes. */
    val onNewWorkout: () -> Unit = {},
    val onEditWorkout: (Long) -> Unit = {},
    val onNewVideoWorkout: () -> Unit = {},
    val onOpenGoals: () -> Unit = {},
    val onOpenZones: () -> Unit = {},
    val onOpenRunningPrs: () -> Unit = {},
    val onOpenBike: () -> Unit = {},
    val onOpenGear: () -> Unit = {},
    val onOpenExercises: () -> Unit = {},
    val onOpenImport: () -> Unit = {},
)

/**
 * The training plan week board (PLAN §4.2 "Training plan", P6.6): phase badge, weekly load bar,
 * seven day rows with their events / planned sessions / recorded activities, and the two entry
 * points into the suggester and the manual editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingScreen(nav: TrainingNavActions, modifier: Modifier = Modifier) {
    val vm = rememberDayVm { graph ->
        TrainingViewModel(
            planRepo = graph.planRepo,
            suggestionRepo = graph.suggestionRepo,
            calendarRepo = graph.calendarRepo,
            goalRepo = graph.goalRepo,
            settingsRepo = graph.settings,
            strengthRepo = graph.strengthRepo,
            clock = graph.clock,
            videoSessions = graph.videoSessions,
            overrideRepo = graph.overrideRepo,
            loadRepo = graph.loadRepo,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state.reviewReady) {
        if (state.reviewReady) {
            vm.consumeReviewReady()
            nav.onReviewSuggestions()
        }
    }

    val confirmDelete = rememberDeleteConfirmation(stringResource(Res.string.training_session_delete_confirm), vm::delete)
    var selectedSegment by rememberSaveable { mutableIntStateOf(0) }
    var showToolsSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectedSegment == 0) {
                            state.planName ?: stringResource(Res.string.nav_training)
                        } else {
                            stringResource(Res.string.nav_training)
                        },
                    )
                },
                actions = {
                    if (selectedSegment == 0) {
                        TextButton(onClick = vm::openOverridesDialog) {
                            Text(stringResource(Res.string.training_adjust_status))
                        }
                        if (!state.isCurrentWeek) {
                            TextButton(onClick = vm::showCurrentWeek) {
                                Text(stringResource(Res.string.training_this_week))
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = { showToolsSheet = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(Res.string.training_tools_button),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SCREEN_PADDING, vertical = 8.dp),
            ) {
                SegmentedButton(
                    selected = selectedSegment == 0,
                    onClick = { selectedSegment = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                ) { Text(stringResource(Res.string.training_tab_plan)) }
                SegmentedButton(
                    selected = selectedSegment == 1,
                    onClick = { selectedSegment = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                ) { Text(stringResource(Res.string.training_tab_activities)) }
                SegmentedButton(
                    selected = selectedSegment == 2,
                    onClick = { selectedSegment = 2 },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                ) { Text(stringResource(Res.string.training_tab_workouts)) }
            }
            when (selectedSegment) {
                0 -> TrainingContent(
                    state = state,
                    actions = PlannedSessionActions(
                        onToggleLock = { session -> vm.setLocked(session.id, !session.locked) },
                        onEdit = nav.onEditSession,
                        onMarkDone = { id ->
                            // P30: a workout's sets (or a video's minutes) are logged on its session screen.
                            val session = state.week.days.flatMap { it.planned }.firstOrNull { it.id == id }
                            if (session?.workoutId != null) nav.onOpenSession(id, true) else vm.markDone(id)
                        },
                        onSkip = vm::skip,
                        onReopen = vm::reopen,
                        onDelete = confirmDelete,
                        onOpen = { id -> nav.onOpenSession(id, false) },
                        onMoveToDay = vm::requestMoveSession,
                        onSwapWith = vm::requestSwapSession,
                    ),
                    nav = nav,
                    onPreviousWeek = vm::showPreviousWeek,
                    onNextWeek = vm::showNextWeek,
                    onSelectDay = vm::selectDay,
                    onGenerate = vm::generateSuggestions,
                    onToggleRoadmap = vm::setShowRoadmap,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                1 -> ActivitiesScreen(
                    onOpenDetail = nav.onOpenActivity,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                else -> WorkoutsScreen(
                    onBack = {},
                    onNewWorkout = nav.onNewWorkout,
                    onEditWorkout = nav.onEditWorkout,
                    onNewVideoWorkout = nav.onNewVideoWorkout,
                    onStartSession = { id -> nav.onOpenSession(id, false) },
                    showTopBar = false,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }

    if (showToolsSheet) {
        TrainingToolsSheet(
            nav = nav,
            onDismiss = { showToolsSheet = false },
        )
    }

    if (state.showOverridesDialog) {
        TrainingOverridesDialog(
            todayDay = state.today,
            activeOverrides = state.activeOverrides,
            onSave = vm::saveOverride,
            onDelete = vm::deleteOverride,
            onDismiss = vm::dismissOverridesDialog,
        )
    }
    state.pendingMoveSession?.let { session ->
        MoveSessionDialog(
            session = session,
            weekDays = state.week.days.map { it.day },
            onMoveTo = { targetDay -> vm.moveSessionToDay(session.id, targetDay) },
            onDismiss = vm::dismissMoveSession,
        )
    }
    state.pendingSwapSession?.let { session ->
        SwapSessionDialog(
            session = session,
            candidates = state.week.days.flatMap { it.planned },
            onSwapWith = { otherId -> vm.swapSessions(session.id, otherId) },
            onDismiss = vm::dismissSwapSession,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrainingContent(
    state: TrainingUiState,
    actions: PlannedSessionActions,
    nav: TrainingNavActions,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onSelectDay: (Long) -> Unit,
    onGenerate: () -> Unit,
    onToggleRoadmap: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !state.showRoadmap,
                    onClick = { onToggleRoadmap(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(Res.string.training_view_week)) }
                SegmentedButton(
                    selected = state.showRoadmap,
                    onClick = { onToggleRoadmap(true) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(Res.string.training_view_roadmap)) }
            }
        }
        if (state.showRoadmap) {
            if (state.roadmap.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(Res.string.training_view_roadmap),
                        message = stringResource(Res.string.training_roadmap_empty),
                    )
                }
            } else {
                val maxAu = state.roadmap.maxOfOrNull { it.projectedTargetAu } ?: 1
                items(state.roadmap, key = { it.weekIndex }) { week ->
                    RoadmapWeekCard(week = week, maxAu = maxAu)
                }
            }
            return@LazyColumn
        }
        item {
            WeekPager(
                label = state.weekLabel,
                onPrevious = onPreviousWeek,
                onNext = onNextWeek,
            )
        }
        item { PlanHeaderCard(state = state, onGenerate = onGenerate, nav = nav) }
        if (state.isEmptyWeek) {
            item {
                EmptyState(
                    title = stringResource(Res.string.training_empty_title),
                    message = stringResource(Res.string.training_empty_message),
                    actionLabel = stringResource(Res.string.training_generate_suggestions),
                    onAction = onGenerate,
                )
            }
        }
        items(state.week.days, key = { it.day }) { row ->
            WeekDayRow(
                row = row,
                isSelected = row.day == state.selectedDay,
                actions = actions,
                onSelectDay = onSelectDay,
                onAddSession = nav.onAddSession,
                onOpenActivity = nav.onOpenActivity,
                onEditEvent = nav.onEditEvent,
                workouts = state.workoutsById,
            )
        }
    }
}

@Composable
private fun WeekPager(label: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(Res.string.training_previous_week_desc),
            )
        }
        Text(text = label, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = onNext) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = stringResource(Res.string.training_next_week_desc),
            )
        }
    }
}

@Composable
private fun PlanHeaderCard(
    state: TrainingUiState,
    onGenerate: () -> Unit,
    nav: TrainingNavActions,
) {
    SectionCard(
        title = stringResource(Res.string.training_this_block_title),
        action = {
            state.phase?.let { phase ->
                AssistChip(onClick = {}, enabled = false, label = { Text(phase.label()) })
            }
        },
    ) {
        state.outlook?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WeeklyLoadBar(state.loads)
        if (state.suggestionsStale) {
            StaleSuggestionsHint(onRegenerate = onGenerate)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onGenerate, enabled = !state.isGenerating) {
                if (state.isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(Res.string.training_generate_suggestions),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            OutlinedButton(onClick = { nav.onAddSession(state.selectedDay) }) {
                Text(stringResource(Res.string.training_add_session))
            }
        }
    }
}

/**
 * POLISH-8: the calendar changed after the open batch was generated, so its assumptions (matches,
 * blocked days, spacing) may no longer hold. Shown on Training and, in a one-line form, on the
 * Today card.
 */
@Composable
internal fun StaleSuggestionsHint(onRegenerate: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_CORNER_RADIUS),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.EventRepeat,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = stringResource(Res.string.training_suggestions_stale),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRegenerate) { Text(stringResource(Res.string.training_action_regenerate)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrainingToolsSheet(
    nav: TrainingNavActions,
    onDismiss: () -> Unit,
) {
    val entries = listOf(
        Triple(Res.string.more_entry_goals, Res.string.training_tools_goals_sub, Icons.Filled.Flag to nav.onOpenGoals),
        Triple(Res.string.more_entry_zones, Res.string.training_tools_zones_sub, Icons.Filled.Favorite to nav.onOpenZones),
        Triple(Res.string.more_entry_running_prs, Res.string.training_tools_prs_sub, Icons.Filled.Speed to nav.onOpenRunningPrs),
        Triple(Res.string.more_entry_bike, Res.string.training_tools_bike_sub, Icons.Filled.PedalBike to nav.onOpenBike),
        Triple(Res.string.more_gear_title, Res.string.more_gear_subtitle_empty, Icons.Filled.Inventory2 to nav.onOpenGear),
        Triple(Res.string.more_entry_exercises, Res.string.training_tools_exercises_sub, Icons.Filled.SelfImprovement to nav.onOpenExercises),
        Triple(Res.string.more_entry_import, Res.string.training_tools_import_sub, Icons.Filled.UploadFile to nav.onOpenImport),
    )
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                text = stringResource(Res.string.training_tools_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = SCREEN_PADDING, vertical = 8.dp),
            )
            entries.forEachIndexed { index, (titleRes, subRes, iconAndAction) ->
                val (icon: ImageVector, action: () -> Unit) = iconAndAction
                ListItem(
                    leadingContent = {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    headlineContent = { Text(stringResource(titleRes)) },
                    supportingContent = { Text(stringResource(subRes)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable {
                        onDismiss()
                        action()
                    },
                )
                if (index < entries.lastIndex) HorizontalDivider(modifier = Modifier.padding(horizontal = SCREEN_PADDING))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TrainingContentPreview() {
    val monday = 20_709L
    MyHealthTheme(dynamicColor = false) {
        Column {
            TrainingContent(
                state = TrainingUiState(
                    isLoading = false,
                    today = monday + 1,
                    week = TrainingWeek(
                        startDay = monday,
                        offset = 0,
                        days = (0L until 7L).map { offset ->
                            TrainingDayRow(
                                day = monday + offset,
                                isToday = offset == 1L,
                                events = emptyList(),
                                planned = if (offset == 1L) listOf(previewSession()) else emptyList(),
                                activities = emptyList(),
                            )
                        },
                    ),
                    planName = "My plan",
                    phase = TrainingPhase.BUILD,
                    loads = WeeklyLoadSums(planned = 420.0, target = 620.0, actual = 300.0),
                    selectedDay = monday + 1,
                ),
                actions = PlannedSessionActions(),
                nav = TrainingNavActions(),
                onPreviousWeek = {},
                onNextWeek = {},
                onSelectDay = {},
                onGenerate = {},
            )
        }
    }
}
