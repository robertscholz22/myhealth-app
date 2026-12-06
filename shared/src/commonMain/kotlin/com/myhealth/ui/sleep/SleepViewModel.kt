package com.myhealth.ui.sleep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.timeZone
import com.myhealth.data.time.today
import com.myhealth.domain.engine.load.SleepAnalytics
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.SleepRecord
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.util.epochDayDate
import com.myhealth.sync.SyncScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant

private data class SleepUiControls(
    val expandedNight: Long? = null,
    val showLogDialog: Boolean = false,
    val editingRecord: SleepRecord? = null,
)

/** Backs [SleepScreen] (Plan 06, Task 6.1): 14/30/90d ranges, sleep analytics, hypnogram & manual log. */
@OptIn(ExperimentalCoroutinesApi::class)
class SleepViewModel(
    profileRepo: ProfileRepository,
    private val healthRepo: HealthRepository,
    private val clock: PlatformClock,
    private val syncScheduler: SyncScheduler? = null,
) : ViewModel() {

    private val today: Long = clock.today().toEpochDays()
    private val range = MutableStateFlow(SleepRange.D14)
    private val controls = MutableStateFlow(SleepUiControls())

    private val nightsFlow = range.flatMapLatest { r ->
        healthRepo.observeSleepRange(today - r.days + 1, today)
    }

    val state: StateFlow<SleepUiState> = combine(
        profileRepo.observeProfile(),
        range,
        nightsFlow,
        controls,
    ) { profile, selectedRange, nights, ctrl ->
        val targetHours = profile?.sleepTargetHours ?: 8.0
        val summary = SleepAnalytics.summarize(nights, today, targetHours, clock.timeZone)
        SleepUiState(
            isLoading = false,
            today = today,
            range = selectedRange,
            nights = nights,
            targetHours = targetHours,
            summary = summary,
            expandedNight = ctrl.expandedNight,
            showLogDialog = ctrl.showLogDialog,
            editingRecord = ctrl.editingRecord,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SleepUiState(today = today))

    fun setRange(newRange: SleepRange) {
        range.value = newRange
    }

    fun toggleExpandNight(night: Long) {
        controls.update { it.copy(expandedNight = if (it.expandedNight == night) null else night) }
    }

    fun openLogDialog() {
        controls.update { it.copy(showLogDialog = true, editingRecord = null) }
    }

    fun openEditDialog(record: SleepRecord) {
        controls.update { it.copy(showLogDialog = true, editingRecord = record) }
    }

    fun dismissDialog() {
        controls.update { it.copy(showLogDialog = false, editingRecord = null) }
    }

    fun saveManualSleep(
        night: Long,
        bedtimeMinuteOfDay: Int,
        wakeMinuteOfDay: Int,
        awakeMin: Int?,
        sleepScore: Int?,
        editingId: Long = 0L,
    ) {
        viewModelScope.launch {
            val zone = clock.timeZone
            val wakeDate = night.epochDayDate()
            // If bedtime is later in the day than wake time (e.g. 23:00 -> 07:00), bedtime is on `night - 1`.
            val bedDate = if (bedtimeMinuteOfDay > wakeMinuteOfDay) (night - 1).epochDayDate() else wakeDate
            val startMillis = LocalDateTime(
                bedDate,
                LocalTime(bedtimeMinuteOfDay / 60, bedtimeMinuteOfDay % 60),
            ).toInstant(zone).toEpochMilliseconds()
            val endMillis = LocalDateTime(
                wakeDate,
                LocalTime(wakeMinuteOfDay / 60, wakeMinuteOfDay % 60),
            ).toInstant(zone).toEpochMilliseconds()
            val totalInBedMin = ((endMillis - startMillis) / 60_000L).toInt().coerceAtLeast(1)
            val awake = (awakeMin ?: 0).coerceIn(0, totalInBedMin - 1)
            val totalSleepMin = (totalInBedMin - awake).coerceAtLeast(1)
            val record = SleepRecord(
                id = editingId,
                startAtMillis = startMillis,
                endAtMillis = endMillis,
                night = night,
                totalSleepMin = totalSleepMin,
                lightMin = null,
                deepMin = null,
                remMin = null,
                awakeMin = awakeMin,
                stages = null,
                source = ActivitySource.MANUAL,
                externalId = null,
                sleepScore = sleepScore,
            )
            healthRepo.saveManualSleep(record)
            controls.update { it.copy(showLogDialog = false, editingRecord = null) }
            syncScheduler?.requestLoadRecompute(night)
        }
    }

    fun deleteManualSleep(id: Long, night: Long) {
        viewModelScope.launch {
            healthRepo.deleteSleepById(id)
            controls.update { it.copy(showLogDialog = false, editingRecord = null) }
            syncScheduler?.requestLoadRecompute(night)
        }
    }
}
