package com.myhealth.ui.today

import com.myhealth.ui.sleep.nightTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.platform.testTag
import com.myhealth.ui.calendar.fullDateTitle
import kotlinx.datetime.LocalDate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.appGraph
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.repository.AiArrivalBanner
import kotlinx.coroutines.launch
import com.myhealth.domain.engine.calendar.LinkProposal
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.LoadMethod
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SleepRecord
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import com.myhealth.ui.activities.formatDuration
import com.myhealth.ui.calendar.confidenceLabel
import com.myhealth.ui.calendar.targetProgressRows
import com.myhealth.ui.nutrition.NO_TARGET_MESSAGE
import com.myhealth.ui.nutrition.energyFraction
import com.myhealth.ui.nutrition.remainingLabel
import com.myhealth.ui.nutrition.roundHalfUp
import com.myhealth.ui.nutrition.waterLabel
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.common.ErrorBanner
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.SportIcon
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.StatTile
import com.myhealth.ui.common.displayName
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.theme.MyHealthTheme
import com.myhealth.ui.wellness.WellnessCheckInDialog
import com.myhealth.ui.wellness.wellnessStatusLabel
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    onOpenActivity: (Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onOpenNutrition: () -> Unit,
    onOpenLoad: () -> Unit,
    onOpenTraining: () -> Unit,
    onReviewSuggestions: () -> Unit,
    onOpenCycle: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBody: () -> Unit = {},
    onOpenSleep: () -> Unit = {},
    onOpenIntegrations: () -> Unit = {},
    /** P30: a planned session's screen; `finish` opens its Finish sheet at once (Done on a workout). */
    onOpenSession: (id: Long, finish: Boolean) -> Unit = { _, _ -> },
    /** Plan 02: quick-action & calendar event routes from Today. */
    onQuickAddFood: (epochDay: Long, slot: MealSlot) -> Unit = { _, _ -> },
    onOpenWorkouts: () -> Unit = {},
    onEditEvent: (eventId: Long, occurrenceDay: Long) -> Unit = { _, _ -> },
    /** Plan 07: open AI planning screen from arrival banner. */
    onOpenAiPlanning: () -> Unit = {},
    /** Menu Redesign: top-right Settings & Setup hub button. */
    onOpenSettings: () -> Unit = {},
) {
    val vm = rememberDayVm { graph ->
        TodayViewModel(
            graph.activityRepo,
            graph.bodyRepo,
            graph.profileRepo,
            graph.healthRepo,
            graph.mealRepo,
            graph.nutritionRepo,
            graph.syncStateRepo,
            graph.syncScheduler,
            graph.calendarRepo,
            graph.loadRepo,
            graph.planRepo,
            graph.suggestionRepo,
            graph.cycleRepo,
            graph.strengthRepo,
            graph.clock,
            graph.settings,
            graph.wellnessRepo,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val graph = appGraph()
    val aiBanner by graph.aiPlanning.arrivalBanner.collectAsStateWithLifecycle(initialValue = null)
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it.resolveText())
            vm.consumeMessage()
        }
    }

    val hasSettingsAttention = state.lastSyncError != null

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(Res.string.today_title))
                        val datePart = if (state.day > 0L) fullDateTitle(LocalDate.fromEpochDays(state.day)) else ""
                        val syncPart = lastSyncedLabel(
                            state.lastSyncSuccessAtMillis,
                            TimeZone.currentSystemDefault(),
                            todayEpochDay = state.day.takeIf { it > 0L },
                        )
                        val subtitle = listOf(datePart, syncPart).filter { it.isNotBlank() }.joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = vm::syncNow, enabled = !state.isSyncing) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Filled.Sync,
                                contentDescription = stringResource(Res.string.today_sync_cd),
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("today_settings_button"),
                    ) {
                        if (hasSettingsAttention) {
                            BadgedBox(badge = { Badge() }) {
                                Icon(
                                    Icons.Filled.Settings,
                                    contentDescription = stringResource(Res.string.today_settings_cd),
                                )
                            }
                        } else {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = stringResource(Res.string.today_settings_cd),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            aiBanner?.let { banner ->
                AiArrivalBannerBar(
                    banner = banner,
                    onReview = {
                        coroutineScope.launch { graph.aiPlanning.dismissArrivalBanner() }
                        onOpenAiPlanning()
                    },
                    onUndo = {
                        coroutineScope.launch {
                            graph.aiPlanning.undo(banner.batchId)
                            graph.aiPlanning.dismissArrivalBanner()
                        }
                    },
                    onDismiss = {
                        coroutineScope.launch { graph.aiPlanning.dismissArrivalBanner() }
                    },
                )
            }
            TodayContent(
                state = state,
                onSyncNow = vm::syncNow,
                onOpenActivity = onOpenActivity,
                onOpenDay = onOpenDay,
                onOpenNutrition = onOpenNutrition,
                onOpenLoad = onOpenLoad,
                onAcceptSuggestion = vm::acceptSuggestion,
                onDismissSuggestion = vm::dismissSuggestion,
                onMarkPlannedDone = { id ->
                    // P30: a workout's sets (or a video's minutes) are logged on its session screen.
                    val session = state.plannedToday.firstOrNull { it.id == id }
                    if (session?.workoutId != null) onOpenSession(id, true) else vm.markPlannedDone(id)
                },
                onOpenSession = { id -> onOpenSession(id, false) },
                onOpenTraining = onOpenTraining,
                onReviewSuggestions = onReviewSuggestions,
                onOpenCycle = onOpenCycle,
                onOpenBody = onOpenBody,
                onOpenSleep = onOpenSleep,
                onOpenIntegrations = onOpenIntegrations,
                onQuickWater = { vm.quickAddWater() },
                onQuickFood = { onQuickAddFood(state.day, defaultSlotForMinuteOfDay(vm.currentMinuteOfDay())) },
                onQuickWeight = vm::openQuickWeight,
                onQuickWorkout = {
                    val active = state.plannedToday.firstOrNull { it.status == PlannedStatus.PLANNED }
                    if (active != null) onOpenSession(active.id, false) else onOpenWorkouts()
                },
                onQuickCheckIn = vm::openWellnessDialog,
                onEditEvent = onEditEvent,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    if (state.showQuickWeightDialog) {
        QuickWeightDialog(
            initialWeightKg = state.latestWeight?.weightKg,
            onDismiss = vm::dismissQuickWeight,
            onSave = vm::quickLogWeight,
        )
    }

    if (state.showWellnessDialog) {
        WellnessCheckInDialog(
            day = state.day,
            initial = state.todayWellness,
            onSave = vm::saveWellness,
            onDismiss = vm::dismissWellnessDialog,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayContent(
    state: TodayUiState,
    onSyncNow: () -> Unit,
    onOpenActivity: (Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onOpenNutrition: () -> Unit,
    onOpenLoad: () -> Unit,
    onAcceptSuggestion: (LinkProposal) -> Unit,
    onDismissSuggestion: (LinkProposal) -> Unit,
    onMarkPlannedDone: (Long) -> Unit,
    onOpenTraining: () -> Unit,
    onReviewSuggestions: () -> Unit,
    onOpenCycle: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBody: () -> Unit = {},
    onOpenSleep: () -> Unit = {},
    onOpenIntegrations: () -> Unit = {},
    onOpenSession: (Long) -> Unit = {},
    onQuickWater: () -> Unit = {},
    onQuickFood: () -> Unit = {},
    onQuickWeight: () -> Unit = {},
    onQuickWorkout: () -> Unit = {},
    onQuickCheckIn: () -> Unit = {},
    onEditEvent: (Long, Long) -> Unit = { _, _ -> },
) {
    // P8.6 — pull down anywhere on Today to run the same sync as the banner's "Sync now".
    PullToRefreshBox(
        isRefreshing = state.isSyncing,
        onRefresh = onSyncNow,
        modifier = modifier.fillMaxSize(),
    ) {
        TodayList(
            state = state,
            onSyncNow = onSyncNow,
            onOpenActivity = onOpenActivity,
            onOpenDay = onOpenDay,
            onOpenNutrition = onOpenNutrition,
            onOpenLoad = onOpenLoad,
            onAcceptSuggestion = onAcceptSuggestion,
            onDismissSuggestion = onDismissSuggestion,
            onMarkPlannedDone = onMarkPlannedDone,
            onOpenTraining = onOpenTraining,
            onReviewSuggestions = onReviewSuggestions,
            onOpenCycle = onOpenCycle,
            onOpenBody = onOpenBody,
            onOpenSleep = onOpenSleep,
            onOpenIntegrations = onOpenIntegrations,
            onOpenSession = onOpenSession,
            onQuickWater = onQuickWater,
            onQuickFood = onQuickFood,
            onQuickWeight = onQuickWeight,
            onQuickWorkout = onQuickWorkout,
            onQuickCheckIn = onQuickCheckIn,
            onEditEvent = onEditEvent,
        )
    }
}

@Composable
private fun TodayList(
    state: TodayUiState,
    onSyncNow: () -> Unit,
    onOpenActivity: (Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onOpenNutrition: () -> Unit,
    onOpenLoad: () -> Unit,
    onAcceptSuggestion: (LinkProposal) -> Unit,
    onDismissSuggestion: (LinkProposal) -> Unit,
    onMarkPlannedDone: (Long) -> Unit,
    onOpenTraining: () -> Unit,
    onReviewSuggestions: () -> Unit,
    onOpenCycle: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBody: () -> Unit = {},
    onOpenSleep: () -> Unit = {},
    onOpenIntegrations: () -> Unit = {},
    onOpenSession: (Long) -> Unit = {},
    onQuickWater: () -> Unit = {},
    onQuickFood: () -> Unit = {},
    onQuickWeight: () -> Unit = {},
    onQuickWorkout: () -> Unit = {},
    onQuickCheckIn: () -> Unit = {},
    onEditEvent: (Long, Long) -> Unit = { _, _ -> },
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.lastSyncError != null) {
            item { SyncStatusBanner(state, onSyncNow, onOpenIntegrations) }
        }
        item {
            QuickActionsRow(
                onWater = onQuickWater,
                onFood = onQuickFood,
                onWeight = onQuickWeight,
                onWorkout = onQuickWorkout,
                onCheckIn = onQuickCheckIn,
                checkInLabel = state.todayWellness?.let { wellnessStatusLabel(it.status) },
            )
        }
        if (state.linkSuggestions.isNotEmpty()) {
            item { SuggestedLinksCard(state.linkSuggestions, onAcceptSuggestion, onDismissSuggestion) }
        }
        item {
            TodayPlanCard(
                planned = state.plannedToday,
                suggested = state.suggestedToday,
                isStale = state.suggestionsStale,
                hrZoneModel = state.hrZoneModel,
                videoWorkouts = state.videoWorkouts,
                onMarkDone = onMarkPlannedDone,
                onOpenSession = onOpenSession,
                onReviewSuggestions = onReviewSuggestions,
                onOpenTraining = onOpenTraining,
                todayEvents = state.todayEvents,
                upcomingKeyEvent = state.upcomingKeyEvent,
                todayEpochDay = state.day,
                onEditEvent = onEditEvent,
            )
        }
        item { NutritionCard(state.target, state.intake, onOpenNutrition) }
        if (state.hasVitals) {
            item { DailyVitalsCard(state, onOpenNutrition, onOpenBody) }
        }
        item { RecoveryCard(state.latestLoad, state.topRecoveryFlag, onOpenLoad) }
        item { LoadCard(state.latestLoad, state.weeklyTrimp, state.muscleLoad, onOpenLoad) }
        if (state.cycleTrackingEnabled) {
            item { TodayCycleCard(state.cycleStatus, onOpenCycle) }
        }
        item { TodayActivitiesSection(state.activities, onOpenActivity) { onOpenDay(state.day) } }
        // POLISH-23: both open the Body screen (weight, resting HR and sleep history).
        item { BodyChip(state.weightChipText, onOpenBody) }
        item { SleepTile(state.sleep, state.day, onOpenSleep) }
    }
}

@Composable
private fun QuickActionsRow(
    onWater: () -> Unit,
    onFood: () -> Unit,
    onWeight: () -> Unit,
    onWorkout: () -> Unit,
    onCheckIn: () -> Unit = {},
    checkInLabel: String? = null,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item {
            AssistChip(
                onClick = onCheckIn,
                label = { Text(checkInLabel ?: stringResource(Res.string.today_quick_checkin)) },
                leadingIcon = { Icon(Icons.Filled.MonitorHeart, contentDescription = null) },
            )
        }
        item {
            AssistChip(
                onClick = onWater,
                label = { Text(stringResource(Res.string.today_quick_water)) },
                leadingIcon = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
            )
        }
        item {
            AssistChip(
                onClick = onFood,
                label = { Text(stringResource(Res.string.today_quick_food)) },
                leadingIcon = { Icon(Icons.Filled.Restaurant, contentDescription = null) },
            )
        }
        item {
            AssistChip(
                onClick = onWeight,
                label = { Text(stringResource(Res.string.today_quick_weight)) },
                leadingIcon = { Icon(Icons.Filled.MonitorWeight, contentDescription = null) },
            )
        }
        item {
            AssistChip(
                onClick = onWorkout,
                label = { Text(stringResource(Res.string.today_quick_workout)) },
                leadingIcon = { Icon(Icons.Filled.FitnessCenter, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun DailyVitalsCard(
    state: TodayUiState,
    onOpenNutrition: () -> Unit,
    onOpenBody: () -> Unit,
) {
    SectionCard(
        title = stringResource(Res.string.today_vitals_title),
        modifier = Modifier.clickable(onClick = onOpenBody),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            state.healthSummary?.steps?.let { steps ->
                StatTile(label = stringResource(Res.string.today_vitals_steps), value = steps.toString())
            }
            state.healthSummary?.activeEnergyKcal?.let { active ->
                StatTile(
                    label = stringResource(Res.string.today_vitals_active_kcal),
                    value = fmtDecimal(active, 0),
                    unit = "kcal",
                )
            }
            if (state.waterMl > 0 || state.target != null) {
                Column(modifier = Modifier.clickable(onClick = onOpenNutrition)) {
                    StatTile(
                        label = stringResource(Res.string.today_vitals_water),
                        value = waterLabel(state.target, state.waterMl),
                    )
                }
            }
            state.healthSummary?.restingHr?.let { rhr ->
                StatTile(label = stringResource(Res.string.today_vitals_resting_hr), value = rhr.toString(), unit = "bpm")
            }
        }
    }
}

@Composable
private fun QuickWeightDialog(
    initialWeightKg: Double?,
    onDismiss: () -> Unit,
    onSave: (Double, Double?) -> Unit,
) {
    var weightKg by remember(initialWeightKg) { mutableStateOf(initialWeightKg) }
    var bodyFatPercent by remember { mutableStateOf<Double?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.body_log_weight_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = stringResource(Res.string.body_weight_field),
                    value = weightKg,
                    onValueChange = { weightKg = it },
                    suffix = "kg",
                    decimals = 1,
                    min = 30.0,
                    max = 250.0,
                )
                NumberField(
                    label = stringResource(Res.string.body_body_fat_field),
                    value = bodyFatPercent,
                    onValueChange = { bodyFatPercent = it },
                    suffix = "%",
                    decimals = 1,
                    min = 3.0,
                    max = 60.0,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { weightKg?.let { onSave(it, bodyFatPercent) } },
                enabled = weightKg != null && weightKg!! in 30.0..250.0,
            ) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/** "Suggested links" card (§4.2 Today, P3.7): shown when ≥ 1 undismissed proposal has
 * `confidence >= EventActivityLinker.PROPOSE_THRESHOLD` (already true of everything
 * `TodayViewModel` puts in [TodayUiState.linkSuggestions]). */
@Composable
private fun SuggestedLinksCard(
    suggestions: List<LinkProposal>,
    onAccept: (LinkProposal) -> Unit,
    onDismiss: (LinkProposal) -> Unit,
) {
    SectionCard(title = stringResource(Res.string.today_suggested_links_title)) {
        suggestions.forEach { proposal ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(proposal.eventOccurrence.effectiveTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "${proposal.activity.title ?: proposal.activity.sportType.displayName()} · " +
                            confidenceLabel(proposal.confidence),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onDismiss(proposal) }) { Text(stringResource(Res.string.today_dismiss)) }
                Button(onClick = { onAccept(proposal) }) { Text(stringResource(Res.string.today_accept)) }
            }
        }
    }
}

/**
 * Today's nutrition card (§4.2 Today, P4.12): the energy bar with the remaining kcal, one bar per
 * macro, and a tap through to the diary. Without a snapshot yet it says so instead of showing zeros
 * as if they were targets.
 */
@Composable
private fun NutritionCard(
    target: NutritionTarget?,
    intake: MacroTotals,
    onOpenNutrition: () -> Unit,
) {
    SectionCard(
        title = stringResource(Res.string.today_nutrition_title),
        modifier = Modifier.clickable(onClick = onOpenNutrition),
        action = { TextButton(onClick = onOpenNutrition) { Text(stringResource(Res.string.today_diary)) } },
    ) {
        if (target == null) {
            Text(NO_TARGET_MESSAGE, style = MaterialTheme.typography.bodyMedium)
            return@SectionCard
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${roundHalfUp(intake.kcal)} / ${target.kcal} kcal",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = remainingLabel(target, intake).orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        LinearProgressIndicator(
            progress = { energyFraction(target, intake) },
            modifier = Modifier.fillMaxWidth(),
        )
        targetProgressRows(target, intake).drop(1).forEach { row ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(row.label, style = MaterialTheme.typography.bodyMedium)
                    Text(row.valueLabel, style = MaterialTheme.typography.bodySmall)
                }
                LinearProgressIndicator(
                    progress = { row.fraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SyncStatusBanner(state: TodayUiState, onSyncNow: () -> Unit, onOpenIntegrations: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.lastSyncError != null && state.lastSyncError.contains("permission", ignoreCase = true)) {
            // POLISH-22: a new user has not granted Health Connect access yet. Retrying cannot fix
            // that; the banner says where the access is given and leads there.
            // Retry stays: once access is granted, it is the way out of this banner.
            ErrorBanner(message = stringResource(Res.string.today_sync_needs_permission), onRetry = onSyncNow)
            Button(onClick = onOpenIntegrations) { Text(stringResource(Res.string.today_open_integrations)) }
        } else if (state.lastSyncError != null) {
            ErrorBanner(message = stringResource(Res.string.today_sync_failed, state.lastSyncError), onRetry = onSyncNow)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = lastSyncedLabel(
                        state.lastSyncSuccessAtMillis,
                        TimeZone.currentSystemDefault(),
                        todayEpochDay = state.day.takeIf { it > 0L },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onSyncNow, enabled = !state.isSyncing) {
                    Text(stringResource(Res.string.today_sync_now))
                }
            }
        }
    }
}

@Composable
private fun TodayActivitiesSection(
    activities: List<ActivitySummary>,
    onOpenActivity: (Long) -> Unit,
    onOpenDay: () -> Unit,
) {
    SectionCard(
        title = stringResource(Res.string.today_activities_title),
        action = { TextButton(onClick = onOpenDay) { Text(stringResource(Res.string.today_day_detail)) } },
    ) {
        if (activities.isEmpty()) {
            EmptyState(stringResource(Res.string.today_empty_activities_title), stringResource(Res.string.today_empty_activities_message))
        } else {
            activities.forEach { activity ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenActivity(activity.id) },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SportIcon(activity.sportGroup)
                    Column {
                        Text(
                            text = activity.title?.takeIf { it.isNotBlank() } ?: activity.sportType.displayName(),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(formatDuration(activity.durationSec), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BodyChip(weightChipText: String?, onOpen: () -> Unit) {
    SectionCard(
        title = stringResource(Res.string.today_body_title),
        modifier = Modifier.clickable(onClick = onOpen),
    ) {
        Text(weightChipText ?: stringResource(Res.string.today_no_weight), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SleepTile(sleep: SleepRecord?, today: Long, onOpen: () -> Unit) {
    SectionCard(
        title = stringResource(Res.string.today_sleep_title),
        modifier = Modifier.clickable(onClick = onOpen),
    ) {
        if (sleep == null) {
            Text(stringResource(Res.string.today_no_sleep), style = MaterialTheme.typography.bodyMedium)
        } else {
            val hours = sleep.totalSleepMin / 60.0
            StatTile(label = nightTitle(sleep.night, today), value = fmtDecimal(hours, 1), unit = "h")
        }
    }
}

@Composable
private fun AiArrivalBannerBar(
    banner: AiArrivalBanner,
    onReview: () -> Unit,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val label = if (banner.appliedCount == 1) {
        stringResource(Res.string.ai_banner_applied_one)
    } else {
        stringResource(Res.string.ai_banner_applied_many, banner.appliedCount)
    }
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SCREEN_PADDING, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onReview) { Text(stringResource(Res.string.ai_banner_review)) }
            TextButton(onClick = onUndo) { Text(stringResource(Res.string.ai_undo_single)) }
            TextButton(onClick = onDismiss) { Text("×") }
        }
    }
}
