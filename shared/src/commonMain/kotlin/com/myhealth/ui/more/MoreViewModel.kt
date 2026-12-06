package com.myhealth.ui.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.model.CalendarImportConfig
import com.myhealth.domain.repository.AiPlanningRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.GearRepository
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.repository.ShareRepository
import com.myhealth.domain.repository.SyncStateRepository
import com.myhealth.domain.share.SharePlanner
import com.myhealth.ui.today.lastSyncedLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json

/** Live status badges for the Connected & Sharing section of [MoreScreen] (Plan 02). */
data class MoreUiState(
    val cycleTrackingEnabled: Boolean = false,
    val healthSyncSubtitle: String? = null,
    val healthSyncNeedsPermission: Boolean = false,
    val aiConnected: Boolean = false,
    val shareConnected: Boolean = false,
    val shareUpdatableCount: Int = 0,
    val activeCalendarsCount: Int = 0,
    val activeGearCount: Int = 0,
    val lastBackupAtMillis: Long? = null,
)

/** Backs [MoreScreen] (§4.1 / Plan 02): cycle visibility + live status subtitles. */
class MoreViewModel(
    cycleRepo: CycleRepository,
    syncStateRepo: SyncStateRepository? = null,
    aiPlanning: AiPlanningRepository? = null,
    shareRepo: ShareRepository? = null,
    settingsRepo: SettingsRepository? = null,
    clock: PlatformClock? = null,
    gearRepo: GearRepository? = null,
) : ViewModel() {

    private val core = combine(
        cycleRepo.isTrackingEnabled(),
        syncStateRepo?.observeAll() ?: flowOf(emptyList()),
        aiPlanning?.setup ?: flowOf(null),
        shareRepo?.setup ?: flowOf(null),
        settingsRepo?.settings ?: flowOf(null),
    ) { cycleEnabled, syncStates, aiSetup, shareSetup, settings ->
        val lastSuccess = syncStates.mapNotNull { it.lastSuccessAtMillis }.maxOrNull()
        val lastError = syncStates.firstOrNull { st ->
            st.lastError != null && (st.lastErrorAtMillis ?: 0L) > (st.lastSuccessAtMillis ?: 0L)
        }?.lastError
        val needsPerm = lastError?.contains("permission", ignoreCase = true) == true
        val today = clock?.today()?.toEpochDays()
        val healthSubtitle = if (lastSuccess != null) {
            lastSyncedLabel(lastSuccess, TimeZone.currentSystemDefault(), today)
        } else {
            null
        }
        val calendarCount = settings?.calendarImportJson
            ?.takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { JSON.decodeFromString<CalendarImportConfig>(raw) }.getOrNull() }
            ?.calendars
            ?.size
            ?: 0

        MoreUiState(
            cycleTrackingEnabled = cycleEnabled,
            healthSyncSubtitle = healthSubtitle,
            healthSyncNeedsPermission = needsPerm,
            aiConnected = aiSetup != null,
            shareConnected = shareSetup != null,
            activeCalendarsCount = calendarCount,
            lastBackupAtMillis = settings?.lastBackupAtMillis,
        )
    }

    private val shareUpdates = combine(
        shareRepo?.setup ?: flowOf(null),
        shareRepo?.library ?: flowOf(null),
        shareRepo?.links ?: flowOf(emptyList()),
    ) { setup, lib, links ->
        if (setup == null || lib == null) {
            0
        } else {
            val byShare = links.filter { it.shareId != null }.associateBy { it.shareId!! }
            SharePlanner.updatable(lib.items, byShare, setup.uid).size
        }
    }

    val state: StateFlow<MoreUiState> = combine(
        core,
        gearRepo?.observeAll() ?: flowOf(emptyList()),
        shareUpdates,
    ) { base, gear, shareUpdatable ->
        base.copy(
            activeGearCount = gear.count { !it.retired },
            shareUpdatableCount = shareUpdatable,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoreUiState())

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
