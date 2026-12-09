package com.myhealth.ui.activities

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.timeZone
import com.myhealth.data.time.todayEpochDay
import com.myhealth.domain.engine.activity.DedupeKey
import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.GearRepository
import com.myhealth.domain.util.epochDayDate
import com.myhealth.sync.SyncScheduler
import com.myhealth.sync.SyncWorkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant

private data class ActivitiesFilterState(
    val selectedGroups: Set<SportGroup> = emptySet(),
    val selectedSubSport: SportType? = null,
    val searchQuery: String = "",
    val dateRange: ActivityDateRange = ActivityDateRange.ALL,
    val showManualDialog: Boolean = false,
)

/**
 * Backs [ActivitiesScreen] (PLAN §4.2 Activities, P2.9 + Plan 05 Task 5.3): reverse-chronological,
 * unbounded history (500-row cap removed), multi-sport & sub-sport filter, text search, date range,
 * monthly & overall volume rollups, and manual activity logging.
 */
class ActivitiesViewModel(
    private val activityRepo: ActivityRepository,
    private val syncScheduler: SyncScheduler,
    private val clock: PlatformClock? = null,
    private val gearRepo: GearRepository? = null,
) : ViewModel() {

    private val filterState = MutableStateFlow(ActivitiesFilterState())

    private fun todayDay(): Long = clock?.todayEpochDay() ?: 0L

    val state: StateFlow<ActivitiesUiState> = combine(
        activityRepo.observeAll(),
        filterState,
        syncScheduler.observeState(),
    ) { allActivities, f, sync ->
        val sorted = allActivities.sortedByDescending { it.startAtMillis }
        val today = todayDay()
        val availableGroups = availableSportGroupsByFrequency(sorted)
        val activeSelectedGroups = f.selectedGroups.filterTo(mutableSetOf()) { it in availableGroups }
        val subSports = if (activeSelectedGroups.size == 1) {
            availableSubSportsByFrequency(sorted, activeSelectedGroups.first())
        } else {
            emptyList()
        }
        val activeSubSport = f.selectedSubSport.takeIf { it in subSports }
        val filtered = filterActivities(
            all = sorted,
            selectedGroups = activeSelectedGroups,
            selectedSubSport = activeSubSport,
            query = f.searchQuery,
            dateRange = f.dateRange,
            todayDay = today,
        )
        ActivitiesUiState(
            isLoading = false,
            filter = activeSelectedGroups.singleOrNull(),
            selectedGroups = activeSelectedGroups,
            selectedSubSport = activeSubSport,
            searchQuery = f.searchQuery,
            dateRange = f.dateRange,
            groups = filtered.groupByMonth(),
            overallRollup = VolumeRollup.of(filtered),
            availableGroups = availableGroups,
            availableSubSports = subSports,
            todayDay = today,
            showManualDialog = f.showManualDialog,
            isSyncing = sync == SyncWorkState.Running,
            syncError = (sync as? SyncWorkState.Failed)?.reason,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivitiesUiState())

    /** Backward-compatible single-group setter. */
    fun setFilter(group: SportGroup?) {
        filterState.update {
            it.copy(
                selectedGroups = if (group == null) emptySet() else setOf(group),
                selectedSubSport = null,
            )
        }
    }

    /** Multi-select toggle for sport group filter chips. */
    fun toggleSportGroup(group: SportGroup) {
        filterState.update { cur ->
            val next = if (group in cur.selectedGroups) cur.selectedGroups - group else cur.selectedGroups + group
            cur.copy(selectedGroups = next, selectedSubSport = null)
        }
    }

    fun clearSportGroups() {
        filterState.update { it.copy(selectedGroups = emptySet(), selectedSubSport = null) }
    }

    fun setSubSport(subSport: SportType?) {
        filterState.update { it.copy(selectedSubSport = subSport) }
    }

    fun setSearchQuery(query: String) {
        filterState.update { it.copy(searchQuery = query) }
    }

    fun setDateRange(range: ActivityDateRange) {
        filterState.update { it.copy(dateRange = range) }
    }

    fun openManualDialog() {
        filterState.update { it.copy(showManualDialog = true) }
    }

    fun dismissManualDialog() {
        filterState.update { it.copy(showManualDialog = false) }
    }

    /** Plan 05 Task 5.3: persists a watch-less/manual activity and triggers load & nutrition recompute. */
    fun logManualActivity(input: ManualActivityInput) {
        viewModelScope.launch {
            val now = clock?.millis() ?: 0L
            val zone = clock?.timeZone ?: kotlinx.datetime.TimeZone.currentSystemDefault()
            val date = input.day.epochDayDate()
            val time = LocalTime(input.startMinuteOfDay / 60, input.startMinuteOfDay % 60)
            val startMillis = LocalDateTime(date, time).toInstant(zone).toEpochMilliseconds()
            val endMillis = startMillis + input.durationSec * 1_000L
            val avgSpeed = input.distanceMeters
                ?.takeIf { it > 0.0 && input.durationSec > 0 }
                ?.let { it / input.durationSec.toDouble() }
            val defaultGearId = gearRepo?.getDefaultForSport(input.sportType.group)?.id
            val session = ActivitySession(
                id = 0L,
                startAtMillis = startMillis,
                endAtMillis = endMillis,
                day = input.day,
                sportType = input.sportType,
                sportGroup = input.sportType.group,
                title = input.title,
                durationSec = input.durationSec,
                elapsedSec = input.durationSec,
                distanceMeters = input.distanceMeters,
                activeEnergyKcal = input.activeEnergyKcal,
                totalEnergyKcal = input.activeEnergyKcal,
                avgHr = input.avgHr,
                maxHr = null,
                avgSpeedMps = avgSpeed,
                maxSpeedMps = null,
                avgCadenceSpm = null,
                elevationGainM = input.elevationGainM,
                trimp = null,
                loadMethod = null,
                rpe = input.rpe,
                note = input.note,
                primarySource = ActivitySource.MANUAL,
                mergedSources = listOf(ActivitySource.MANUAL),
                dedupeBucket = DedupeKey.of(input.sportType.group, startMillis),
                userEditedFields = emptyList(),
                hasStreams = false,
                streams = null,
                laps = emptyList(),
                createdAtMillis = now,
                updatedAtMillis = now,
                gearId = defaultGearId,
            )
            activityRepo.upsert(session)
            filterState.update { it.copy(showManualDialog = false) }
            syncScheduler.requestLoadRecompute(input.day)
            syncScheduler.requestTargetRecompute()
        }
    }

    fun syncNow() {
        syncScheduler.syncNow()
    }
}
