package com.myhealth.ui.body

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.DailyHealthSummary
import com.myhealth.domain.repository.BodyCircumferenceRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.engine.nutrition.GoalNutritionResolver
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.sync.SyncScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

private data class WindowedBodyData(
    val range: BodyRange,
    val measurements: List<BodyMeasurement>,
    val health: List<DailyHealthSummary>,
    val circumferences: List<BodyCircumference>,
)

private data class BodyDialogFlags(
    val showLogDialog: Boolean,
    val editingMeasurement: BodyMeasurement?,
    val showCircumferenceDialog: Boolean,
)

/**
 * Backs [BodyScreen] — latest weight + goal delta, "Log weight", the P8.3 charts (weight with a
 * 7-day average and the goal line, body fat, resting HR, sleep duration), Plan 06 LBM/fat mass,
 * conditional wearable vitals charts, tape circumferences, and the history list.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BodyViewModel(
    private val profileRepo: ProfileRepository,
    private val bodyRepo: BodyRepository,
    private val healthRepo: HealthRepository,
    private val syncScheduler: SyncScheduler,
    private val clock: PlatformClock,
    private val bodyCircumferenceRepo: BodyCircumferenceRepository? = null,
    private val goalRepo: GoalRepository? = null,
) : ViewModel() {

    private val dialogOpen = MutableStateFlow(false)
    private val editingMeasurement = MutableStateFlow<BodyMeasurement?>(null)
    private val circumferenceDialogOpen = MutableStateFlow(false)
    private val range = MutableStateFlow(BodyRange.D90)
    private fun today(): LocalDate = clock.today()

    private val windowed = range.flatMapLatest { selected ->
        val to = today().toEpochDays()
        val from = to - selected.days + 1
        combine(
            bodyRepo.observeRange(from, to),
            healthRepo.observeRange(from, to),
            bodyCircumferenceRepo?.observeRange(from, to) ?: flowOf(emptyList()),
        ) { measurements, health, circumferences ->
            WindowedBodyData(
                range = selected,
                measurements = measurements,
                health = health,
                circumferences = circumferences.sortedByDescending { it.day },
            )
        }
    }

    private val sleep = healthRepo.observeSleepRange(
        today().toEpochDays() - SLEEP_BAR_NIGHTS + 1,
        today().toEpochDays(),
    )

    private val dialogs = combine(
        dialogOpen,
        editingMeasurement,
        circumferenceDialogOpen,
    ) { showLog, editing, showCirc ->
        BodyDialogFlags(showLog, editing, showCirc)
    }

    val state: StateFlow<BodyUiState> = combine(
        combine(
            profileRepo.observeProfile(),
            goalRepo?.observeAll() ?: flowOf(emptyList()),
        ) { profile, goals -> GoalNutritionResolver.shownGoalWeightKg(goals, profile) },
        windowed,
        sleep,
        dialogs,
    ) { goalWeightKg, data, nights, dialogFlags ->
        BodyUiState(
            isLoading = false,
            goalWeightKg = goalWeightKg,
            range = data.range,
            measurements = data.measurements.withinLastDays(data.range.days, today()).sortedByRecencyDescending(),
            health = data.health,
            sleep = nights,
            circumferences = data.circumferences,
            today = today().toEpochDays(),
            showLogDialog = dialogFlags.showLogDialog,
            editingMeasurement = dialogFlags.editingMeasurement,
            showCircumferenceDialog = dialogFlags.showCircumferenceDialog,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BodyUiState())

    fun setRange(newRange: BodyRange) {
        range.value = newRange
    }

    fun openLogDialog() {
        editingMeasurement.value = null
        dialogOpen.value = true
    }

    fun openEditDialog(measurement: BodyMeasurement) {
        editingMeasurement.value = measurement
        dialogOpen.value = true
    }

    fun dismissLogDialog() {
        dialogOpen.value = false
        editingMeasurement.value = null
    }

    fun openCircumferenceDialog() {
        circumferenceDialogOpen.value = true
    }

    fun dismissCircumferenceDialog() {
        circumferenceDialogOpen.value = false
    }

    fun saveCircumference(item: BodyCircumference) {
        val repo = bodyCircumferenceRepo ?: return
        val now = clock.millis()
        viewModelScope.launch {
            repo.upsert(
                item.copy(
                    createdAtMillis = item.createdAtMillis.takeIf { it > 0L } ?: now,
                    updatedAtMillis = now,
                ),
            )
            circumferenceDialogOpen.value = false
        }
    }

    fun deleteCircumference(id: Long) {
        val repo = bodyCircumferenceRepo ?: return
        viewModelScope.launch { repo.delete(id) }
    }

    fun logWeight(
        weightKg: Double,
        bodyFatPercent: Double?,
        day: Long = today().toEpochDays(),
        muscleMassKg: Double? = null,
        boneMassKg: Double? = null,
        bodyWaterPercent: Double? = null,
        note: String? = null,
        editingId: Long = 0L,
    ) {
        val existing = editingMeasurement.value?.takeIf { it.id == editingId && editingId > 0L }
        val measuredAt = when {
            existing != null && existing.day == day -> existing.measuredAtMillis
            day == today().toEpochDays() -> clock.millis()
            // Noon UTC on a backdated day so recency sorting matches the chosen date cleanly.
            else -> day * 86_400_000L + 43_200_000L
        }
        viewModelScope.launch {
            bodyRepo.insert(
                BodyMeasurement(
                    id = existing?.id ?: 0L,
                    measuredAtMillis = measuredAt,
                    day = day,
                    weightKg = weightKg,
                    bodyFatPercent = bodyFatPercent,
                    muscleMassKg = muscleMassKg,
                    boneMassKg = boneMassKg,
                    bodyWaterPercent = bodyWaterPercent,
                    source = existing?.source ?: ActivitySource.MANUAL,
                    externalId = existing?.externalId,
                    note = note?.trim()?.ifBlank { null },
                ),
            )
            dialogOpen.value = false
            editingMeasurement.value = null
            // A new weight changes BMR, TDEE and every macro floor (P4.12).
            syncScheduler.requestTargetRecompute()
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            bodyRepo.delete(id)
            // Plan 01: deleting a weight can change the latest weight and therefore today's targets.
            syncScheduler.requestTargetRecompute()
        }
    }
}
