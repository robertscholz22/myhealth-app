package com.myhealth.ui.insights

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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.myhealth.di.rememberDayVm
import com.myhealth.domain.engine.insights.CorrelationEngine
import com.myhealth.domain.engine.insights.CorrelationResult
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.LoadRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.resources.*
import com.myhealth.ui.body.dayAxisLabels
import com.myhealth.ui.common.DropdownField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.charts.ChartPoint
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.charts.dailySeries
import com.myhealth.ui.common.charts.dropGaps
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.StringResource

enum class InsightsRange(val days: Long, val labelRes: StringResource) {
    D30(30, Res.string.body_range_30d),
    D90(90, Res.string.body_range_90d),
    D365(365, Res.string.body_range_365d),
}

enum class InsightsMetric(
    val label: String,
    val unit: String,
    val decimals: Int,
) {
    SLEEP_HOURS("Sleep", "h", 1),
    RECOVERY_SCORE("Recovery", "pts", 0),
    RESTING_HR("Resting HR", "bpm", 0),
    HRV("HRV", "ms", 0),
    DAILY_TRIMP("Daily TRIMP", "AU", 0),
    WEIGHT_KG("Weight", "kg", 1),
    CALORIES("Calories", "kcal", 0),
    STEPS("Steps", "steps", 0);

    fun formatValue(value: Double): String = "${fmtDecimal(value, decimals)} $unit"
}

data class InsightsUiState(
    val isLoading: Boolean = true,
    val range: InsightsRange = InsightsRange.D90,
    val metricX: InsightsMetric = InsightsMetric.SLEEP_HOURS,
    val metricY: InsightsMetric = InsightsMetric.RECOVERY_SCORE,
    val fromDay: Long = 0L,
    val toDay: Long = 0L,
    val normalizedX: List<ChartPoint> = emptyList(),
    val normalizedY: List<ChartPoint> = emptyList(),
    val correlation: CorrelationResult = CorrelationResult(0, null, null, 0, null, 0, null),
)

/** Normalizes a daily metric map onto `[0, 100]` for dual-series visual overlay. */
internal fun normalizeMetricSeries(
    values: Map<Long, Double>,
    fromDay: Long,
    toDay: Long,
): List<ChartPoint> {
    if (values.isEmpty() || toDay < fromDay) return emptyList()
    val finite = values.values.filter { it.isFinite() }
    if (finite.isEmpty()) return emptyList()
    val min = finite.min()
    val max = finite.max()
    val span = max - min
    return dailySeries(fromDay, toDay) { day ->
        values[day]?.takeIf { it.isFinite() }?.let { v ->
            if (span <= 1e-9) 50.0 else ((v - min) / span) * 100.0
        }
    }.dropGaps()
}

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModel(
    private val healthRepo: HealthRepository,
    private val loadRepo: LoadRepository,
    private val bodyRepo: BodyRepository,
    private val mealRepo: MealRepository,
    private val clock: PlatformClock,
) : ViewModel() {

    private val rangeFlow = MutableStateFlow(InsightsRange.D90)
    private val metricXFlow = MutableStateFlow(InsightsMetric.SLEEP_HOURS)
    private val metricYFlow = MutableStateFlow(InsightsMetric.RECOVERY_SCORE)

    private val rawData = rangeFlow.flatMapLatest { range ->
        val toDay = clock.today().toEpochDays()
        val fromDay = toDay - range.days + 1
        combine(
            healthRepo.observeRange(fromDay, toDay),
            healthRepo.observeSleepRange(fromDay, toDay),
            loadRepo.observeRange(fromDay, toDay),
            bodyRepo.observeRange(fromDay, toDay),
            mealRepo.observeRange(fromDay, toDay),
        ) { health, sleep, loads, weights, meals ->
            val mapByMetric = mapOf(
                InsightsMetric.SLEEP_HOURS to sleep.associate { it.night to (it.totalSleepMin / 60.0) },
                InsightsMetric.RECOVERY_SCORE to loads.mapNotNull { l -> l.recoveryScore?.let { l.day to it.toDouble() } }.toMap(),
                InsightsMetric.RESTING_HR to health.mapNotNull { h -> h.restingHr?.let { h.day to it.toDouble() } }.toMap(),
                InsightsMetric.HRV to health.mapNotNull { h -> h.hrvRmssdMs?.let { h.day to it } }.toMap(),
                InsightsMetric.DAILY_TRIMP to loads.associate { it.day to it.trimp },
                InsightsMetric.WEIGHT_KG to weights
                    .mapNotNull { w -> w.weightKg?.let { w.day to it } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, list) -> list.average() },
                InsightsMetric.CALORIES to meals
                    .groupBy { it.day }
                    .mapValues { (_, list) -> list.fold(MacroTotals.ZERO) { acc, m -> acc + m.totals }.kcal }
                    .filterValues { it > 0.0 },
                InsightsMetric.STEPS to health.mapNotNull { h -> h.steps?.takeIf { it > 0 }?.let { h.day to it.toDouble() } }.toMap(),
            )
            RawInsightsBundle(range, fromDay, toDay, mapByMetric)
        }
    }

    val state: StateFlow<InsightsUiState> = combine(
        rawData,
        metricXFlow,
        metricYFlow,
    ) { bundle, metricX, metricY ->
        val seriesX = bundle.seriesByMetric[metricX].orEmpty()
        val seriesY = bundle.seriesByMetric[metricY].orEmpty()
        val corr = CorrelationEngine.compute(seriesX, seriesY)
        InsightsUiState(
            isLoading = false,
            range = bundle.range,
            metricX = metricX,
            metricY = metricY,
            fromDay = bundle.fromDay,
            toDay = bundle.toDay,
            normalizedX = normalizeMetricSeries(seriesX, bundle.fromDay, bundle.toDay),
            normalizedY = normalizeMetricSeries(seriesY, bundle.fromDay, bundle.toDay),
            correlation = corr,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsUiState())

    fun setRange(range: InsightsRange) {
        rangeFlow.value = range
    }

    fun setMetricX(metric: InsightsMetric) {
        metricXFlow.value = metric
    }

    fun setMetricY(metric: InsightsMetric) {
        metricYFlow.value = metric
    }

    private data class RawInsightsBundle(
        val range: InsightsRange,
        val fromDay: Long,
        val toDay: Long,
        val seriesByMetric: Map<InsightsMetric, Map<Long, Double>>,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
) {
    val vm = rememberDayVm { graph ->
        InsightsViewModel(
            healthRepo = graph.healthRepo,
            loadRepo = graph.loadRepo,
            bodyRepo = graph.bodyRepo,
            mealRepo = graph.mealRepo,
            clock = graph.clock,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.insights_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.action_back),
                            )
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    InsightsRange.entries.forEachIndexed { idx, r ->
                        SegmentedButton(
                            selected = r == state.range,
                            onClick = { vm.setRange(r) },
                            shape = SegmentedButtonDefaults.itemShape(idx, InsightsRange.entries.size),
                        ) { Text(stringResource(r.labelRes)) }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        DropdownField(
                            label = stringResource(Res.string.insights_metric_x_label),
                            selected = state.metricX,
                            options = InsightsMetric.entries,
                            onSelect = vm::setMetricX,
                            optionLabel = { it.label },
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        DropdownField(
                            label = stringResource(Res.string.insights_metric_y_label),
                            selected = state.metricY,
                            options = InsightsMetric.entries,
                            onSelect = vm::setMetricY,
                            optionLabel = { it.label },
                        )
                    }
                }
            }
            item {
                val hasOverlay = state.normalizedX.size >= 2 && state.normalizedY.size >= 2
                LineChartCard(
                    title = stringResource(Res.string.insights_chart_title),
                    series = if (hasOverlay) {
                        listOf(
                            ChartSeries(name = state.metricX.label, points = state.normalizedX),
                            ChartSeries(name = state.metricY.label, points = state.normalizedY, dashed = true),
                        )
                    } else {
                        emptyList()
                    },
                    xLabels = dayAxisLabels(state.fromDay, state.toDay),
                    yFormatter = { "${fmtDecimal(it, 0)}%" },
                    emptyMessage = stringResource(Res.string.insights_chart_empty),
                    xRange = if (state.toDay >= state.fromDay) {
                        state.fromDay.toDouble()..state.toDay.toDouble()
                    } else {
                        null
                    },
                )
            }
            item {
                CorrelationSummaryCard(state)
            }
        }
    }
}

@Composable
private fun CorrelationSummaryCard(state: InsightsUiState) {
    val c = state.correlation
    SectionCard(title = stringResource(Res.string.insights_summary_title)) {
        val threshold = c.splitThreshold
        val highAvg = c.highBucketAvgY
        val lowAvg = c.lowBucketAvgY
        if (threshold != null && highAvg != null && lowAvg != null && c.sampleCount >= 2) {
            Text(
                text = stringResource(
                    Res.string.insights_bucket_summary,
                    state.metricX.label,
                    state.metricX.formatValue(threshold),
                    state.metricY.label,
                    state.metricY.formatValue(highAvg),
                    state.metricY.formatValue(lowAvg),
                    c.sampleCount,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(
                text = stringResource(Res.string.insights_chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val r = c.pearsonR
        if (r != null) {
            Text(
                text = stringResource(Res.string.insights_pearson_format, fmtDecimal(r, 2), c.sampleCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Text(
                text = stringResource(Res.string.insights_need_more_samples, c.sampleCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
