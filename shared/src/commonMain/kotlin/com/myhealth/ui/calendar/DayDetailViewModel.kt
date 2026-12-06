package com.myhealth.ui.calendar

import com.myhealth.domain.model.EventOverride
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.domain.engine.calendar.LinkProposal
import com.myhealth.domain.engine.cycle.CycleEngine
import com.myhealth.domain.model.CalendarDay
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.LinkMethod
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.CycleDailyLogRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.VideoSessions
import com.myhealth.domain.repository.WellnessRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.sync.SyncScheduler
import com.myhealth.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val KEY_DAY = "dayDetail.day"

/**
 * Backs [DayDetailScreen] (PLAN §4.2 Day detail, P3.5) — one [CalendarDay] observed through
 * [CalendarRepository.observeDay], plus the [LinkActivitySheet] flow added in P3.7.
 *
 * The shown day lives in the [SavedStateHandle] (seeded from the route argument), so the ±1-day
 * arrows in the top bar survive process death instead of snapping back to the route's day.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DayDetailViewModel(
    initialDay: Long,
    private val calendarRepo: CalendarRepository,
    private val planRepo: PlanRepository,
    private val syncScheduler: SyncScheduler,
    cycleRepo: CycleRepository,
    private val savedState: SavedStateHandle,
    /** P26.5: a reopened / skipped session drops its video estimate. */
    private val videoSessions: VideoSessions? = null,
    private val wellnessRepo: WellnessRepository? = null,
    private val cycleDailyLogRepo: CycleDailyLogRepository? = null,
) : ViewModel() {

    private val dayFlow: StateFlow<Long> = savedState.getStateFlow(KEY_DAY, initialDay)
    private val pendingDelete = MutableStateFlow<Long?>(null)
    private val pendingDeleteRecurring = MutableStateFlow(false)
    private val linkSheetOccurrence = MutableStateFlow<EventOccurrence?>(null)
    private val showWellnessDialog = MutableStateFlow(false)
    private val showCycleDailyLogDialog = MutableStateFlow(false)
    private val message = MutableStateFlow<UiMessage?>(null)

    private val dayData: Flow<CalendarDay> = dayFlow.flatMapLatest { day -> calendarRepo.observeDay(day) }
    private val proposals: Flow<List<LinkProposal>> =
        dayFlow.flatMapLatest { day -> calendarRepo.observeLinkProposals(day, day) }
    private val wellnessFlow: Flow<DailyWellness?> =
        dayFlow.flatMapLatest { day -> wellnessRepo?.observeByDay(day) ?: flowOf(null) }
    private val cycleDailyLogFlow: Flow<CycleDailyLog?> =
        dayFlow.flatMapLatest { day -> cycleDailyLogRepo?.observeByDay(day) ?: flowOf(null) }

    /** The "Cycle" line's source (P11.3): the day's status, computed straight from
     * [com.myhealth.domain.engine.cycle.CycleEngine] — reactive to both the shown day and the
     * logged entries, `null` while tracking is off or nothing is logged yet. */
    private data class DayCycle(
        val trackingEnabled: Boolean,
        val status: CycleStatus?,
        val dailyLog: CycleDailyLog?,
        val showDialog: Boolean,
    )

    private val cycle: Flow<DayCycle> = dayFlow.flatMapLatest { day ->
        combine(
            cycleRepo.isTrackingEnabled(),
            cycleRepo.observeAll(),
            cycleDailyLogFlow,
            showCycleDailyLogDialog,
        ) { enabled, entries, dailyLog, showDlg ->
            DayCycle(enabled, if (enabled) CycleEngine.statusFor(day, entries) else null, dailyLog, showDlg)
        }
    }

    private val extras: Flow<UiExtras> = combine(
        pendingDelete,
        linkSheetOccurrence,
        message,
        wellnessFlow,
        showWellnessDialog,
    ) { pending, linkSheet, msg, wellness, showWellness ->
        UiExtras(pending, linkSheet, msg, wellness, showWellness)
    }

    val state: StateFlow<DayDetailUiState> =
        combine(dayFlow, dayData, proposals, extras, cycle) { day, data, props, extra, cyc ->
            DayDetailUiState(
                day = day,
                isLoading = false,
                data = data,
                pendingDeleteEventId = extra.pendingDelete,
                pendingDeleteIsRecurring = pendingDeleteRecurring.value,
                linkSheetOccurrence = extra.linkSheetOccurrence,
                linkProposals = props,
                message = extra.message,
                cycleTrackingEnabled = cyc.trackingEnabled,
                cycleStatus = cyc.status,
                wellness = extra.wellness,
                showWellnessDialog = extra.showWellnessDialog,
                cycleDailyLog = cyc.dailyLog,
                showCycleDailyLogDialog = cyc.showDialog,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            DayDetailUiState(day = dayFlow.value),
        )

    fun showPreviousDay() {
        savedState[KEY_DAY] = dayFlow.value - 1
    }

    fun showNextDay() {
        savedState[KEY_DAY] = dayFlow.value + 1
    }

    fun requestDeleteEvent(eventId: Long) {
        viewModelScope.launch {
            // Read before the dialog opens, so it opens with the right buttons.
            pendingDeleteRecurring.value = calendarRepo.getEvent(eventId)?.recurrenceRule != null
            pendingDelete.value = eventId
        }
    }

    /** POLISH-24: removes only the shown day's occurrence of a recurring event (a `SKIP` override). */
    fun confirmDeleteOccurrence() {
        val eventId = pendingDelete.value ?: return
        pendingDelete.value = null
        val override = EventOverride(
            id = 0L,
            eventId = eventId,
            occurrenceDay = dayFlow.value,
            action = "SKIP",
            newStartDay = null,
            newStartMinuteOfDay = null,
            newDurationMin = null,
            newTitle = null,
        )
        viewModelScope.launch {
            when (calendarRepo.upsertOverride(override)) {
                is Outcome.Ok -> {
                    syncScheduler.requestTargetRecompute()
                    message.value = UiMessage.of(Res.string.daydetail_msg_event_deleted)
                }
                is Outcome.Err -> message.value = UiMessage.of(Res.string.daydetail_msg_event_delete_failed)
            }
        }
    }

    fun cancelDeleteEvent() {
        pendingDelete.value = null
    }

    fun confirmDeleteEvent() {
        val eventId = pendingDelete.value ?: return
        pendingDelete.value = null
        viewModelScope.launch {
            when (calendarRepo.deleteEvent(eventId)) {
                is Outcome.Ok -> {
                    // The day's DayType may have changed with it (P4.12).
                    syncScheduler.requestTargetRecompute()
                    message.value = UiMessage.of(Res.string.daydetail_msg_event_deleted)
                }
                is Outcome.Err -> message.value = UiMessage.of(Res.string.daydetail_msg_event_delete_failed)
            }
        }
    }

    fun setSessionStatus(sessionId: Long, status: PlannedStatus) {
        viewModelScope.launch {
            if (status != PlannedStatus.COMPLETED) videoSessions?.releaseEstimate(sessionId)
            when (planRepo.setSessionStatus(sessionId, status)) {
                is Outcome.Ok -> {
                    // Completing or skipping a session changes the day's training energy (P4.12).
                    syncScheduler.requestTargetRecompute()
                    message.value = UiMessage.of(Res.string.daydetail_msg_session_marked, status.displayName().lowercase())
                }
                is Outcome.Err -> message.value = UiMessage.of(Res.string.daydetail_msg_session_update_failed)
            }
        }
    }

    /** Opens the [LinkActivitySheet] for this occurrence (P3.7). */
    fun openLinkSheet(occurrence: EventOccurrence) {
        linkSheetOccurrence.value = occurrence
    }

    fun closeLinkSheet() {
        linkSheetOccurrence.value = null
    }

    /** Selecting a candidate in the sheet — `AUTO_ACCEPTED` for a suggestion, `MANUAL` for the
     * fallback list; the repository upgrades a `SOCCER_MATCH` event's activity sport (P3.3/P3.7). */
    fun linkActivity(eventId: Long, activityId: Long, method: LinkMethod) {
        viewModelScope.launch {
            when (calendarRepo.linkActivity(eventId, activityId, method)) {
                is Outcome.Ok -> message.value = UiMessage.of(Res.string.daydetail_msg_activity_linked)
                is Outcome.Err -> message.value = UiMessage.of(Res.string.daydetail_msg_activity_link_failed)
            }
            linkSheetOccurrence.value = null
        }
    }

    fun unlinkActivity(eventId: Long) {
        viewModelScope.launch {
            when (calendarRepo.linkActivity(eventId, null, null)) {
                is Outcome.Ok -> message.value = UiMessage.of(Res.string.daydetail_msg_activity_unlinked)
                is Outcome.Err -> message.value = UiMessage.of(Res.string.daydetail_msg_activity_unlink_failed)
            }
            linkSheetOccurrence.value = null
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    fun openWellnessDialog() {
        showWellnessDialog.value = true
    }

    fun dismissWellnessDialog() {
        showWellnessDialog.value = false
    }

    fun saveWellness(wellness: DailyWellness) {
        val repo = wellnessRepo ?: return
        val day = dayFlow.value
        viewModelScope.launch {
            repo.upsert(wellness.copy(day = day))
            showWellnessDialog.value = false
            syncScheduler.requestLoadRecompute(day)
            message.value = UiMessage.of(Res.string.wellness_saved_msg)
        }
    }

    fun openCycleDailyLogDialog() {
        showCycleDailyLogDialog.value = true
    }

    fun dismissCycleDailyLogDialog() {
        showCycleDailyLogDialog.value = false
    }

    fun saveCycleDailyLog(log: CycleDailyLog) {
        val repo = cycleDailyLogRepo ?: return
        val day = dayFlow.value
        viewModelScope.launch {
            repo.upsert(log.copy(day = day))
            showCycleDailyLogDialog.value = false
            message.value = UiMessage.of(Res.string.cycle_symptoms_saved_msg)
        }
    }

    private data class UiExtras(
        val pendingDelete: Long?,
        val linkSheetOccurrence: EventOccurrence?,
        val message: UiMessage?,
        val wellness: DailyWellness?,
        val showWellnessDialog: Boolean,
    )
}
