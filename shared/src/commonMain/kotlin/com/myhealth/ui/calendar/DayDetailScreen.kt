package com.myhealth.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVmWithSavedState
import com.myhealth.domain.model.CalendarDay
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.LinkMethod
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.theme.MyHealthTheme
import com.myhealth.ui.cycle.CycleDailyLogDialog
import com.myhealth.ui.wellness.WellnessCheckInDialog
import com.myhealth.ui.wellness.WellnessSummaryCard
import kotlinx.datetime.LocalDate

/** Callbacks [DayDetailScreen] hands up to the NavHost (§4.1: day detail is a navigation hub).
 * [onEditEvent] also carries the occurrence day, so "delete this occurrence only" in the editor
 * (P3.6) knows which day it was opened from. */
data class DayDetailNavActions(
    val onBack: () -> Unit,
    val onEditEvent: (eventId: Long, occurrenceDay: Long) -> Unit,
    val onEditSession: (Long) -> Unit,
    val onOpenActivity: (Long) -> Unit,
    val onOpenNutrition: (Long) -> Unit,
    /** P30: a planned session's screen; `finish` opens its Finish sheet at once (Mark done of a workout). */
    val onOpenSession: (id: Long, finish: Boolean) -> Unit = { _, _ -> },
    /** Plan 01: quick-add & drill-down actions from Day Detail. */
    val onAddEvent: (Long) -> Unit = {},
    val onAddSession: (Long) -> Unit = {},
    val onOpenSleep: () -> Unit = {},
    val onOpenLoad: () -> Unit = {},
    val onOpenCycle: () -> Unit = {},
)

@Composable
fun DayDetailScreen(
    epochDay: Long,
    nav: DayDetailNavActions,
    modifier: Modifier = Modifier,
) {
    val vm = rememberVmWithSavedState { graph, handle ->
        DayDetailViewModel(
            epochDay,
            graph.calendarRepo,
            graph.planRepo,
            graph.syncScheduler,
            graph.cycleRepo,
            handle,
            graph.videoSessions,
            graph.wellnessRepo,
            graph.cycleDailyLogRepo,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    DayDetailContent(
        state = state,
        nav = nav,
        onPreviousDay = vm::showPreviousDay,
        onNextDay = vm::showNextDay,
        onDeleteEvent = vm::requestDeleteEvent,
        onOpenLinkSheet = vm::openLinkSheet,
        onSetSessionStatus = vm::setSessionStatus,
        onEditWellness = vm::openWellnessDialog,
        onEditCycleSymptoms = vm::openCycleDailyLogDialog,
        onMessageShown = vm::consumeMessage,
        modifier = modifier,
    )

    if (state.showWellnessDialog) {
        WellnessCheckInDialog(
            day = state.day,
            initial = state.wellness,
            onSave = vm::saveWellness,
            onDismiss = vm::dismissWellnessDialog,
        )
    }

    if (state.showCycleDailyLogDialog) {
        CycleDailyLogDialog(
            day = state.day,
            initial = state.cycleDailyLog,
            onDismiss = vm::dismissCycleDailyLogDialog,
            onSave = vm::saveCycleDailyLog,
        )
    }

    if (state.pendingDeleteEventId != null) {
        DeleteEventDialog(
            isRecurring = state.pendingDeleteIsRecurring,
            onDeleteOccurrence = vm::confirmDeleteOccurrence,
            onDeleteSeries = vm::confirmDeleteEvent,
            onCancel = vm::cancelDeleteEvent,
        )
    }

    state.linkSheetOccurrence?.let { occurrence ->
        LinkActivitySheet(
            occurrence = occurrence,
            proposals = state.linkProposals,
            dayActivities = state.data.activities,
            onSelectSuggested = { activityId -> vm.linkActivity(occurrence.eventId, activityId, LinkMethod.AUTO_ACCEPTED) },
            onSelectManual = { activityId -> vm.linkActivity(occurrence.eventId, activityId, LinkMethod.MANUAL) },
            onUnlink = if (occurrence.linkedActivityId != null) {
                { vm.unlinkActivity(occurrence.eventId) }
            } else {
                null
            },
            onDismiss = vm::closeLinkSheet,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayDetailContent(
    state: DayDetailUiState,
    nav: DayDetailNavActions,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onDeleteEvent: (Long) -> Unit,
    onOpenLinkSheet: (EventOccurrence) -> Unit,
    onSetSessionStatus: (Long, PlannedStatus) -> Unit,
    onEditWellness: () -> Unit = {},
    onEditCycleSymptoms: () -> Unit = {},
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message.resolveText())
            onMessageShown()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(state.title) },
                navigationIcon = {
                    IconButton(onClick = nav.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = onPreviousDay) {
                        Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(Res.string.daydetail_previous_day_desc))
                    }
                    IconButton(onClick = onNextDay) {
                        Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(Res.string.daydetail_next_day_desc))
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("events") {
                EventsSection(
                    events = state.data.events,
                    activities = state.data.activities,
                    onEdit = { occurrence -> nav.onEditEvent(occurrence.eventId, occurrence.occurrenceDay) },
                    onDelete = onDeleteEvent,
                    onLink = onOpenLinkSheet,
                    onAdd = { nav.onAddEvent(state.day) },
                )
            }
            item("planned") {
                PlannedSection(
                    sessions = state.data.planned,
                    onSetStatus = onSetSessionStatus,
                    onEdit = nav.onEditSession,
                    onOpen = nav.onOpenSession,
                    onAdd = { nav.onAddSession(state.day) },
                )
            }
            item("activities") {
                ActivitiesSection(activities = state.data.activities, onOpenActivity = nav.onOpenActivity)
            }
            item("meals") {
                MealsSection(
                    meals = state.data.meals,
                    intake = state.data.intake,
                    onOpenNutrition = { nav.onOpenNutrition(state.day) },
                )
            }
            item("sleep") { SleepSection(state.data.sleep, onOpenSleep = nav.onOpenSleep) }
            item("targets") {
                TargetsSection(
                    target = state.data.target,
                    intake = state.data.intake,
                    onOpenNutrition = { nav.onOpenNutrition(state.day) },
                )
            }
            item("load") { LoadSection(state.data.load, onOpenLoad = nav.onOpenLoad) }
            item("wellness") {
                WellnessSummaryCard(wellness = state.wellness, onEdit = onEditWellness)
            }
            if (state.cycleTrackingEnabled) {
                item("cycle") {
                    CycleSection(
                        status = state.cycleStatus,
                        dailyLog = state.cycleDailyLog,
                        onOpenCycle = nav.onOpenCycle,
                        onLogSymptoms = onEditCycleSymptoms,
                    )
                }
            }
        }
    }
}

private val PREVIEW_NAV = DayDetailNavActions(
    onBack = {},
    onEditEvent = { _, _ -> },
    onEditSession = {},
    onOpenActivity = {},
    onOpenNutrition = {},
)

@Preview(showBackground = true, widthDp = 380, heightDp = 900, name = "Populated day")
@Composable
private fun DayDetailContentPreview() {
    val day = LocalDate(2026, 9, 14).toEpochDays()
    MyHealthTheme(dynamicColor = false) {
        DayDetailContent(
            state = DayDetailUiState(day = day, isLoading = false, data = previewCalendarDay(day)),
            nav = PREVIEW_NAV,
            onPreviousDay = {},
            onNextDay = {},
            onDeleteEvent = {},
            onOpenLinkSheet = {},
            onSetSessionStatus = { _, _ -> },
            onMessageShown = {},
        )
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 900, name = "Empty day")
@Composable
private fun DayDetailContentEmptyPreview() {
    val day = LocalDate(2026, 9, 15).toEpochDays()
    MyHealthTheme(dynamicColor = false) {
        DayDetailContent(
            state = DayDetailUiState(day = day, isLoading = false, data = CalendarDay.empty(day)),
            nav = PREVIEW_NAV,
            onPreviousDay = {},
            onNextDay = {},
            onDeleteEvent = {},
            onOpenLinkSheet = {},
            onSetSessionStatus = { _, _ -> },
            onMessageShown = {},
        )
    }
}
