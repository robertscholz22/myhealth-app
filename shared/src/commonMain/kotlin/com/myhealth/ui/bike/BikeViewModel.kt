package com.myhealth.ui.bike

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.engine.bike.BikeDefaults
import com.myhealth.domain.engine.bike.FtpEstimator
import com.myhealth.domain.model.RideBest
import com.myhealth.domain.model.RideBestKind
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.RideBestRepository
import com.myhealth.sync.SyncScheduler
import com.myhealth.ui.common.charts.ChartPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/** How many `POWER_20MIN` rows the FTP estimate considers (mirrors `GoalsViewModel`, P12.2). */
private const val FTP_BEST_CANDIDATES = 50

/**
 * Backs [BikeScreen] (PLAN "UI.", More → "Bike & power", P12.4 & Plan 06 Task 6.4): FTP + W/kg,
 * FTP progression chart, Coggan Z1–Z7 power zones, manual FTP editing, and power/time PR tables.
 */
class BikeViewModel(
    private val rideBestRepo: RideBestRepository,
    private val profileRepo: ProfileRepository,
    private val activityRepo: ActivityRepository,
    private val clock: PlatformClock,
    private val bodyRepo: BodyRepository? = null,
    private val syncScheduler: SyncScheduler? = null,
) : ViewModel() {

    private fun today(): LocalDate = clock.today()

    private val editFtpDialogOpen = MutableStateFlow(false)

    private data class FtpInputs(
        val twentyMinuteBests: List<RideBest>,
        val manualWatts: Int?,
        val indoorTrainerAvailable: Boolean,
        val latestWeightKg: Double?,
        val showEditFtpDialog: Boolean,
    )

    private val ftpInputs = combine(
        rideBestRepo.observeByKind(RideBestKind.POWER_20MIN, FTP_BEST_CANDIDATES),
        profileRepo.observeProfile(),
        bodyRepo?.observeLatest() ?: flowOf(null),
        editFtpDialogOpen,
    ) { twentyMinuteBests, profile, latestBody, showDialog ->
        FtpInputs(
            twentyMinuteBests = twentyMinuteBests,
            manualWatts = profile?.ftpWattsManual,
            indoorTrainerAvailable = profile?.indoorTrainerAvailable ?: false,
            latestWeightKg = latestBody?.weightKg,
            showEditFtpDialog = showDialog,
        )
    }

    val state: StateFlow<BikeUiState> = combine(
        rideBestRepo.observeBestPerKind(),
        ftpInputs,
        activityRepo.observeRange(today().toEpochDays() - BikeDefaults.FTP_WINDOW_DAYS, today().toEpochDays()),
    ) { bests, inputs, rides ->
        val ftp = FtpEstimator.estimateFromSummaries(
            manualWatts = inputs.manualWatts,
            powerBests = inputs.twentyMinuteBests,
            rides = rides,
            todayDay = today().toEpochDays(),
        )
        val ftpHistory = inputs.twentyMinuteBests
            .groupBy { it.day }
            .entries
            .sortedBy { it.key }
            .map { (day, list) ->
                val max20 = list.maxOf { it.value }
                ChartPoint(x = day.toDouble(), y = (max20 * 0.95).roundToInt().toDouble())
            }
        BikeUiState(
            isLoading = false,
            ftp = ftp,
            latestWeightKg = inputs.latestWeightKg,
            ftpHistory = ftpHistory,
            manualFtpWatts = inputs.manualWatts,
            showEditFtpDialog = inputs.showEditFtpDialog,
            powerBests = bests.powerBests(),
            timeBests = bests.timeBests(),
            indoorTrainerAvailable = inputs.indoorTrainerAvailable,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BikeUiState())

    fun openEditFtpDialog() {
        editFtpDialogOpen.value = true
    }

    fun dismissEditFtpDialog() {
        editFtpDialogOpen.value = false
    }

    fun saveManualFtp(watts: Int?) {
        viewModelScope.launch {
            val current = profileRepo.getProfile()
            if (current != null) {
                profileRepo.upsert(current.copy(ftpWattsManual = watts, updatedAtMillis = clock.millis()))
                syncScheduler?.requestLoadRecompute(today().toEpochDays())
            }
            editFtpDialogOpen.value = false
        }
    }
}
