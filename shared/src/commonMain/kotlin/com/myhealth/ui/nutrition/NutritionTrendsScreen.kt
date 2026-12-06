package com.myhealth.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.di.rememberVm
import com.myhealth.domain.engine.nutrition.NutritionAnalyticsEngine
import com.myhealth.domain.engine.nutrition.NutritionAnalyticsInput
import com.myhealth.domain.engine.nutrition.NutritionAnalyticsReport
import com.myhealth.domain.engine.nutrition.TdeeCalibration
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.util.epochDayDate
import com.myhealth.resources.*
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.charts.ChartPoint
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlin.math.abs

/** Range options for [NutritionTrendsScreen] (Plan 03 Task 3.5). */
enum class NutritionTrendsRange(val days: Int) {
    WEEK(7),
    MONTH(30),
    QUARTER(90),
}

data class NutritionTrendsUiState(
    val range: NutritionTrendsRange = NutritionTrendsRange.MONTH,
    val fromDay: Long = 0L,
    val toDay: Long = 0L,
    val report: NutritionAnalyticsReport? = null,
    val intakePoints: List<ChartPoint> = emptyList(),
    val targetPoints: List<ChartPoint> = emptyList(),
    val xLabels: List<String> = emptyList(),
)

/** Backs [NutritionTrendsScreen]: multi-day intake vs target trends, adherence, and adaptive TDEE. */
@OptIn(ExperimentalCoroutinesApi::class)
class NutritionTrendsViewModel(
    private val mealRepo: MealRepository,
    private val nutritionRepo: NutritionRepository,
    private val bodyRepo: BodyRepository,
    private val clock: PlatformClock,
) : ViewModel() {

    private val rangeFlow = MutableStateFlow(NutritionTrendsRange.MONTH)

    val state: StateFlow<NutritionTrendsUiState> = rangeFlow
        .flatMapLatest { range ->
            val toDay = clock.today().toEpochDays()
            val fromDay = toDay - (range.days - 1L)
            combine(
                mealRepo.observeRange(fromDay, toDay),
                nutritionRepo.observeTargets(fromDay, toDay),
                bodyRepo.observeRange(fromDay, toDay),
                nutritionRepo.observeWaterRange(fromDay, toDay),
            ) { meals, targets, weights, waterLogs ->
                val intakeByDay = meals.groupBy { it.day }.mapValues { (_, list) ->
                    list.fold(MacroTotals.ZERO) { acc, m -> acc + m.totals }
                }
                val targetsByDay = targets.associateBy { it.day }
                val waterByDay = waterLogs.groupBy { it.day }.mapValues { (_, list) -> list.sumOf { it.ml } }

                val report = NutritionAnalyticsEngine.analyze(
                    NutritionAnalyticsInput(
                        fromDay = fromDay,
                        toDay = toDay,
                        dailyIntake = intakeByDay,
                        targets = targetsByDay,
                        weights = weights,
                        waterMl = waterByDay,
                    ),
                )

                val days = (fromDay..toDay).toList()
                val intakePts = days.map { day ->
                    val kcal = intakeByDay[day]?.kcal?.takeIf { it > 0.0 }
                    ChartPoint(x = day.toDouble(), y = kcal)
                }
                val targetPts = days.map { day ->
                    val kcal = targetsByDay[day]?.kcal?.toDouble()?.takeIf { it > 0.0 }
                    ChartPoint(x = day.toDouble(), y = kcal)
                }
                val midDay = fromDay + (toDay - fromDay) / 2L
                val labels = listOf(shortDay(fromDay), shortDay(midDay), shortDay(toDay))

                NutritionTrendsUiState(
                    range = range,
                    fromDay = fromDay,
                    toDay = toDay,
                    report = report,
                    intakePoints = intakePts,
                    targetPoints = targetPts,
                    xLabels = labels,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionTrendsUiState())

    fun selectRange(range: NutritionTrendsRange) {
        rangeFlow.value = range
    }

    private fun shortDay(epochDay: Long): String {
        val d = epochDay.epochDayDate()
        val m = d.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
        return "$m ${d.day}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionTrendsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = rememberVm { graph ->
        NutritionTrendsViewModel(graph.mealRepo, graph.nutritionRepo, graph.bodyRepo, graph.clock)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.trends_nutrition_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NutritionTrendsRange.entries.forEach { option ->
                        val label = when (option) {
                            NutritionTrendsRange.WEEK -> stringResource(Res.string.trends_range_7d)
                            NutritionTrendsRange.MONTH -> stringResource(Res.string.trends_range_30d)
                            NutritionTrendsRange.QUARTER -> stringResource(Res.string.trends_range_90d)
                        }
                        FilterChip(
                            selected = state.range == option,
                            onClick = { vm.selectRange(option) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            item {
                val intakeLabel = stringResource(Res.string.trends_chart_intake_series)
                val targetLabel = stringResource(Res.string.trends_chart_target_series)
                val xRange = if (state.toDay > state.fromDay) {
                    state.fromDay.toDouble()..state.toDay.toDouble()
                } else {
                    null
                }
                LineChartCard(
                    title = stringResource(Res.string.trends_chart_title),
                    series = listOf(
                        ChartSeries(name = intakeLabel, points = state.intakePoints),
                        ChartSeries(name = targetLabel, points = state.targetPoints, dashed = true),
                    ),
                    xLabels = state.xLabels,
                    yFormatter = { fmtDecimal(it, 0) },
                    xRange = xRange,
                )
            }

            state.report?.let { report ->
                item { AveragesCard(report) }
                item { AdherenceCard(report) }
                item { CalibrationCard(report.calibration) }
            }
        }
    }
}

@Composable
private fun AveragesCard(report: NutritionAnalyticsReport) {
    SectionCard(title = stringResource(Res.string.trends_averages_title)) {
        Text(
            text = stringResource(Res.string.trends_days_logged, report.loggedDays, report.totalDays),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrendStat(
                label = stringResource(Res.string.trends_avg_calories),
                value = report.avgKcal?.let { "${roundHalfUp(it)} kcal" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_avg_protein),
                value = report.avgProteinG?.let { "${roundHalfUp(it)} g" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_avg_carbs),
                value = report.avgCarbsG?.let { "${roundHalfUp(it)} g" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrendStat(
                label = stringResource(Res.string.trends_avg_fat),
                value = report.avgFatG?.let { "${roundHalfUp(it)} g" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_avg_fiber),
                value = report.avgFiberG?.let { "${roundHalfUp(it)} g" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_avg_water),
                value = report.avgWaterMl?.let { waterAmountLabel(it) } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AdherenceCard(report: NutritionAnalyticsReport) {
    SectionCard(title = stringResource(Res.string.trends_adherence_title)) {
        if (report.daysWithTarget == 0) {
            Text(
                text = stringResource(Res.string.trends_adherence_no_targets),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrendStat(
                label = stringResource(Res.string.trends_adherence_calories),
                value = report.calorieAdherencePct?.let { "${roundHalfUp(it)}%" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_adherence_protein),
                value = report.proteinAdherencePct?.let { "${roundHalfUp(it)}%" } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        report.netBalanceVsTargetKcal?.let { net ->
            val rounded = roundHalfUp(net)
            val signed = if (rounded > 0) "+$rounded kcal" else "$rounded kcal"
            TrendStat(
                label = stringResource(Res.string.trends_adherence_net_balance),
                value = signed,
            )
        }
    }
}

@Composable
private fun CalibrationCard(calibration: TdeeCalibration?) {
    SectionCard(title = stringResource(Res.string.trends_calibration_title)) {
        if (calibration == null) {
            Text(
                text = stringResource(Res.string.trends_calibration_insufficient),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        val slopeSign = if (calibration.weightChangeKgPerWeek >= 0.0) "+" else ""
        val slopeStr = "$slopeSign${fmtDecimal(calibration.weightChangeKgPerWeek, 2)}"
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TrendStat(
                label = stringResource(Res.string.trends_calibration_observed),
                value = "${calibration.observedTdeeKcal} kcal",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_calibration_formula),
                value = calibration.avgFormulaTdeeKcal?.let { "$it kcal" } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TrendStat(
                label = stringResource(Res.string.trends_calibration_weight_slope),
                value = "$slopeStr kg/wk",
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = stringResource(
                Res.string.trends_calibration_summary,
                calibration.loggedDays,
                calibration.weightSamples,
                roundHalfUp(calibration.avgIntakeKcal),
                slopeStr,
                calibration.observedTdeeKcal,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        calibration.deltaVsFormulaKcal?.let { delta ->
            val note = when {
                abs(delta) < 50 -> stringResource(Res.string.trends_calibration_delta_match)
                delta > 0 -> stringResource(Res.string.trends_calibration_delta_above, delta)
                else -> stringResource(Res.string.trends_calibration_delta_below, -delta)
            }
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun TrendStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleMedium)
    }
}
