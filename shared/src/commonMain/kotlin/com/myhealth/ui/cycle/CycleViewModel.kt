package com.myhealth.ui.cycle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.engine.cycle.CycleStatsEngine
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleEntry
import com.myhealth.domain.model.PeriodSessionKind
import com.myhealth.domain.repository.CycleDailyLogRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.ui.common.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Backs [CycleScreen] (PLAN §5 P11.3 & Plan 06 Task 6.3): the status card, daily symptoms log,
 * cycle stats, "Log period start" / "Period ended" / "Edit entry", and the history/forecast lists.
 */
class CycleViewModel(
    private val cycleRepo: CycleRepository,
    private val clock: PlatformClock,
    private val settingsRepo: SettingsRepository? = null,
    private val dailyLogRepo: CycleDailyLogRepository? = null,
) : ViewModel() {

    private val today: Long = clock.today().toEpochDays()

    private data class Extras(
        val showLogStart: Boolean = false,
        val showPeriodEnded: Boolean = false,
        val showDailyLog: Boolean = false,
        val editingEntry: CycleEntry? = null,
        val pendingDeleteId: Long? = null,
        val message: UiMessage? = null,
    )

    private val extras = MutableStateFlow(Extras())

    private val extrasAndLogs = combine(
        extras,
        settingsRepo?.settings?.map { it.periodSessionKinds } ?: flowOf(PeriodSessionKind.ALL),
        dailyLogRepo?.observeAll() ?: flowOf(emptyList()),
    ) { extra, kinds, logs -> Triple(extra, kinds, logs) }

    val state: StateFlow<CycleUiState> = combine(
        cycleRepo.isTrackingEnabled(),
        cycleRepo.observeAll(),
        cycleRepo.observeStatus(today),
        cycleRepo.observeForecast(today),
        extrasAndLogs,
    ) { trackingEnabled, history, status, forecast, (extra, kinds, logs) ->
        CycleUiState(
            isLoading = false,
            trackingEnabled = trackingEnabled,
            today = today,
            status = status,
            forecast = forecast,
            history = history,
            dailyLogs = logs,
            showLogStartDialog = extra.showLogStart,
            showPeriodEndedDialog = extra.showPeriodEnded,
            showDailyLogDialog = extra.showDailyLog,
            editingEntry = extra.editingEntry,
            pendingDeleteId = extra.pendingDeleteId,
            message = extra.message,
            periodSessionKinds = kinds,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CycleUiState(today = today))

    fun openLogStartDialog() {
        extras.update { it.copy(showLogStart = true) }
    }

    fun dismissLogStartDialog() {
        extras.update { it.copy(showLogStart = false) }
    }

    fun openPeriodEndedDialog() {
        extras.update { it.copy(showPeriodEnded = true) }
    }

    fun dismissPeriodEndedDialog() {
        extras.update { it.copy(showPeriodEnded = false) }
    }

    fun openDailyLogDialog() {
        extras.update { it.copy(showDailyLog = true) }
    }

    fun dismissDailyLogDialog() {
        extras.update { it.copy(showDailyLog = false) }
    }

    fun saveDailyLog(log: CycleDailyLog) {
        val repo = dailyLogRepo ?: return
        viewModelScope.launch {
            repo.upsert(log.copy(updatedAtMillis = clock.millis()))
            extras.update {
                it.copy(showDailyLog = false, message = UiMessage.of(Res.string.cycle_symptoms_saved_msg))
            }
        }
    }

    fun openEditEntry(entry: CycleEntry) {
        extras.update { it.copy(editingEntry = entry) }
    }

    fun dismissEditEntry() {
        extras.update { it.copy(editingEntry = null) }
    }

    fun saveEditedEntry(entry: CycleEntry) {
        val error = CycleStatsEngine.validateEdit(entry, state.value.history)
        if (error != null) {
            val res = when {
                error.contains("before start", ignoreCase = true) -> Res.string.cycle_error_period_end_before_start
                error.contains("starts on that date", ignoreCase = true) -> Res.string.cycle_error_duplicate_start
                else -> Res.string.cycle_error_save_failed
            }
            extras.update { it.copy(message = UiMessage.of(res)) }
            return
        }
        viewModelScope.launch {
            val result = cycleRepo.upsert(entry.copy(updatedAtMillis = clock.millis()))
            extras.update {
                it.copy(
                    editingEntry = null,
                    message = when (result) {
                        is Outcome.Ok -> UiMessage.of(Res.string.cycle_msg_period_logged)
                        is Outcome.Err -> UiMessage.of(Res.string.cycle_error_save_failed)
                    },
                )
            }
        }
    }

    fun requestDelete(id: Long) {
        extras.update { it.copy(pendingDeleteId = id) }
    }

    fun cancelDelete() {
        extras.update { it.copy(pendingDeleteId = null) }
    }

    fun confirmDelete() {
        val id = extras.value.pendingDeleteId ?: return
        viewModelScope.launch {
            cycleRepo.delete(id)
            extras.update { it.copy(pendingDeleteId = null) }
        }
    }

    /**
     * "Log period start" (PLAN §5 P11.3). [RoomCycleRepository.upsert] would silently fold a
     * second tap on *today's own* start into an edit, but a start day that already belongs to a
     * *different* logged entry is a mistake the screen should refuse rather than quietly rewrite
     * history — so that check is made here, against the entries already loaded into [state].
     */
    fun logPeriodStart(day: Long) {
        viewModelScope.launch {
            val duplicate = state.value.history.any { it.periodStartDay == day }
            if (duplicate) {
                extras.update {
                    it.copy(showLogStart = false, message = UiMessage.of(Res.string.cycle_error_duplicate_start))
                }
                return@launch
            }
            val now = clock.millis()
            val entry = CycleEntry(periodStartDay = day, createdAtMillis = now, updatedAtMillis = now)
            val result = cycleRepo.upsert(entry)
            extras.update {
                it.copy(
                    showLogStart = false,
                    message = when (result) {
                        is Outcome.Ok -> UiMessage.of(Res.string.cycle_msg_period_logged)
                        is Outcome.Err -> UiMessage.of(Res.string.cycle_error_save_failed)
                    },
                )
            }
        }
    }

    /** "Period ended" (PLAN §5 P11.3): sets `periodEndDay` on the most recently started entry. */
    fun logPeriodEnded(day: Long) {
        viewModelScope.launch {
            val latest = state.value.latestEntry
            if (latest == null) {
                extras.update {
                    it.copy(showPeriodEnded = false, message = UiMessage.of(Res.string.cycle_error_no_period_to_end))
                }
                return@launch
            }
            val result = cycleRepo.upsert(latest.copy(periodEndDay = day, updatedAtMillis = clock.millis()))
            extras.update {
                it.copy(
                    showPeriodEnded = false,
                    message = when (result) {
                        is Outcome.Ok -> UiMessage.of(Res.string.cycle_msg_period_ended)
                        is Outcome.Err -> UiMessage.of(Res.string.cycle_error_period_end_before_start)
                    },
                )
            }
        }
    }

    /** Switches one kind of the "During my period, suggest" setting on or off. */
    fun setPeriodSessionKind(kind: PeriodSessionKind, allowed: Boolean) {
        val repo = settingsRepo ?: return
        viewModelScope.launch {
            repo.update { s ->
                s.copy(periodSessionKinds = if (allowed) s.periodSessionKinds + kind else s.periodSessionKinds - kind)
            }
        }
    }

    fun consumeMessage() {
        extras.update { it.copy(message = null) }
    }
}
