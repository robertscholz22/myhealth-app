package com.myhealth.ui.today

import com.myhealth.ui.sleep.nightTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.ui.text.style.TextOverflow
import com.myhealth.ui.common.cardSurfaceColor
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
import com.myhealth.ui.common.StyledProgressBar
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
            graph.goalRepo,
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
        contentPadding = PaddingValues(horizontal = SCREEN_PADDING, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
            TodayRecoveryAndLoadRow(
                load = state.latestLoad,
                topFlag = state.topRecoveryFlag,
                weeklyTrimp = state.weeklyTrimp,
                muscleLoad = state.muscleLoad,
                onOpenLoad = onOpenLoad,
            )
        }
        item { NutritionCard(state.target, state.intake, onOpenNutrition) }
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
        if (state.activities.isNotEmpty()) {
            item { TodayActivitiesSection(state.activities, onOpenActivity) { onOpenDay(state.day) } }
        }
        item {
            TodaySummaryStrip(
                state = state,
                onOpenSleep = onOpenSleep,
                onOpenBody = onOpenBody,
                onOpenNutrition = onOpenNutrition,
            )
        }
        if (state.cycleTrackingEnabled) {
            item { TodayCycleCard(state.cycleStatus, onOpenCycle) }
        }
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
    val chipColors = AssistChipDefaults.assistChipColors(
        containerColor = cardSurfaceColor(),
        leadingIconContentColor = MaterialTheme.colorScheme.primary,
    )
    val chipBorder = AssistChipDefaults.assistChipBorder(
        enabled = true,
        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item {
            AssistChip(
                onClick = onCheckIn,
                shape = CircleShape,
                colors = chipColors,
                border = chipBorder,
                label = { Text(checkInLabel ?: stringResource(Res.string.today_quick_checkin)) },
                leadingIcon = { Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        item {
            AssistChip(
                onClick = onWater,
                shape = CircleShape,
                colors = chipColors,
                border = chipBorder,
                label = { Text(stringResource(Res.string.today_quick_water)) },
                leadingIcon = { Icon(Icons.Filled.WaterDrop, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        item {
            AssistChip(
                onClick = onFood,
                shape = CircleShape,
                colors = chipColors,
                border = chipBorder,
                label = { Text(stringResource(Res.string.today_quick_food)) },
                leadingIcon = { Icon(Icons.Filled.Restaurant, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        item {
            AssistChip(
                onClick = onWeight,
                shape = CircleShape,
                colors = chipColors,
                border = chipBorder,
                label = { Text(stringResource(Res.string.today_quick_weight)) },
                leadingIcon = { Icon(Icons.Filled.MonitorWeight, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
        item {
            AssistChip(
                onClick = onWorkout,
                shape = CircleShape,
                colors = chipColors,
                border = chipBorder,
                label = { Text(stringResource(Res.string.today_quick_workout)) },
                leadingIcon = { Icon(Icons.Filled.FitnessCenter, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
    }
}

@Composable
private fun TodaySummaryStrip(
    state: TodayUiState,
    onOpenSleep: () -> Unit,
    onOpenBody: () -> Unit,
    onOpenNutrition: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1) Sleep
        val sleepHours = state.sleep?.let { "${fmtDecimal(it.totalSleepMin / 60.0, 1)} h" }
        val sleepSub = state.sleep?.let { nightTitle(it.night, state.day) } ?: stringResource(Res.string.today_no_sleep)
        SummaryMiniCard(
            title = stringResource(Res.string.today_sleep_title),
            value = sleepHours ?: "—",
            subtitle = sleepSub,
            onClick = onOpenSleep,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )

        // 2) Body / Weight
        val latestWeight = state.latestWeight
        val weightVal = latestWeight?.weightKg?.let { "${fmtDecimal(it, 1)} kg" }
        val weightSub = state.healthSummary?.restingHr?.let { "RHR $it bpm" }
            ?: latestWeight?.bodyFatPercent?.let { "${fmtDecimal(it, 1)}% fat" }
            ?: if (weightVal != null) {
                nightTitle(latestWeight.day, state.day)
            } else {
                stringResource(Res.string.today_no_weight)
            }
        SummaryMiniCard(
            title = stringResource(Res.string.today_body_title),
            value = weightVal ?: "—",
            subtitle = weightSub,
            onClick = onOpenBody,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )

        // 3) Water or Steps (from Daily Vitals)
        val steps = state.healthSummary?.steps
        val showWater = state.waterMl > 0 || steps == null
        SummaryMiniCard(
            title = stringResource(if (showWater) Res.string.today_vitals_water else Res.string.today_vitals_steps),
            value = if (showWater) waterLabel(state.target, state.waterMl) else steps.toString(),
            subtitle = state.healthSummary?.activeEnergyKcal?.let { "${fmtDecimal(it, 0)} kcal" }
                ?: steps?.let { "$it steps" }
                ?: "",
            onClick = if (showWater) onOpenNutrition else onOpenBody,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun SummaryMiniCard(
    title: String,
    value: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(
        title = title,
        modifier = modifier.clickable(onClick = onClick),
        compact = true,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        compact = true,
        action = {
            TextButton(
                onClick = onOpenNutrition,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(stringResource(Res.string.today_diary))
            }
        },
    ) {
        if (target == null) {
            Text(NO_TARGET_MESSAGE, style = MaterialTheme.typography.bodySmall)
            return@SectionCard
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "${roundHalfUp(intake.kcal)} / ${target.kcal} kcal",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = remainingLabel(target, intake).orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        StyledProgressBar(
            progress = { energyFraction(target, intake) },
            color = MaterialTheme.colorScheme.primary,
            height = 7.dp,
        )
        val macros = targetProgressRows(target, intake).drop(1)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            macros.forEachIndexed { index, row ->
                val barColor = when (index) {
                    0 -> MaterialTheme.colorScheme.primary
                    1 -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.tertiary
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = row.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Text(
                        text = row.valueLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StyledProgressBar(
                        progress = { row.fraction },
                        color = barColor,
                        height = 5.dp,
                    )
                }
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
        compact = true,
        action = {
            TextButton(
                onClick = onOpenDay,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(stringResource(Res.string.today_day_detail))
            }
        },
    ) {
        activities.forEach { activity ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenActivity(activity.id) },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SportIcon(activity.sportGroup)
                Text(
                    text = activity.title?.takeIf { it.isNotBlank() } ?: activity.sportType.displayName(),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatDuration(activity.durationSec),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
