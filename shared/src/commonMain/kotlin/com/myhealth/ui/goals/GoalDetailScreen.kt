package com.myhealth.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.myhealth.domain.engine.bike.FtpEstimator
import com.myhealth.domain.engine.goal.GoalProgress
import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.StrengthHistoryEngine
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.RideBestKind
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.RideBestRepository
import com.myhealth.domain.repository.RunningBestRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.util.epochDayDate
import com.myhealth.di.rememberVm
import com.myhealth.resources.*
import com.myhealth.ui.common.LoadingBox
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.charts.ChartPoint
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

data class GoalDetailUiState(
    val isLoading: Boolean = true,
    val goal: Goal? = null,
    val progress: GoalProgress.Progress? = null,
    val linkedExerciseName: String? = null,
    val chartPoints: List<ChartPoint> = emptyList(),
    val chartXLabels: List<String> = emptyList(),
    val chartGoalLine: Double? = null,
    val chartUnit: String = "",
)

class GoalDetailViewModel(
    private val goalId: Long,
    goalRepo: GoalRepository,
    runningBestRepo: RunningBestRepository,
    bodyRepo: BodyRepository,
    activityRepo: ActivityRepository,
    rideBestRepo: RideBestRepository,
    profileRepo: ProfileRepository,
    strengthRepo: StrengthRepository,
    calendarRepo: CalendarRepository,
    private val clock: PlatformClock,
) : ViewModel() {

    private fun today(): LocalDate = clock.today()

    private val setLogsAndProgress = flow {
        val goal = goalRepo.getById(goalId)
        val logs = goal?.linkedExerciseId?.let { strengthRepo.getRecentSetLogs(it, 200) }.orEmpty()
        val progress = strengthRepo.getAllProgress()
        emit(logs to progress)
    }

    val state: StateFlow<GoalDetailUiState> = combine(
        goalRepo.observeAll(),
        combine(
            runningBestRepo.observeBestPerDistance(),
            runningBestRepo.observeSince(today().toEpochDays() - GoalProgress.RECENT_FORM_DAYS),
            bodyRepo.observeRange(today().toEpochDays() - 365L, today().toEpochDays()),
            activityRepo.observeRange(today().toEpochDays() - 180L, today().toEpochDays()),
        ) { prs, recent, weights, acts ->
            Quad((prs + recent).distinctBy { it.id }, weights, acts, Unit)
        },
        combine(
            rideBestRepo.observeBestPerKind(),
            rideBestRepo.observeByKind(RideBestKind.POWER_20MIN, 50),
            profileRepo.observeProfile(),
            calendarRepo.observeOccurrences(today().toEpochDays() - 180L, today().toEpochDays()),
        ) { prPerKind, twentyMin, profile, events ->
            Quad(prPerKind, twentyMin, profile, events)
        },
        setLogsAndProgress,
    ) { goals, core, bikeAndCal, strengthData ->
        val goal = goals.firstOrNull { it.id == goalId }
        if (goal == null) {
            return@combine GoalDetailUiState(isLoading = false)
        }
        val (bests, weights, activities, _) = core
        val (prPerKind, twentyMin, profile, events) = bikeAndCal
        val (setLogs, exerciseProgress) = strengthData
        val today = today()
        val ftp = FtpEstimator.estimateFromSummaries(
            manualWatts = profile?.ftpWattsManual,
            powerBests = twentyMin,
            rides = activities,
            todayDay = today.toEpochDays(),
        )
        val progress = GoalProgress.compute(
            goal = goal,
            bests = bests,
            weights = weights,
            today = today,
            activities = activities,
            rideBests = prPerKind,
            ftp = ftp,
            setLogs = setLogs,
            exerciseProgress = exerciseProgress,
            events = events,
        )
        val chart = buildGoalChart(goal, weights, bests, twentyMin, activities, setLogs)
        GoalDetailUiState(
            isLoading = false,
            goal = goal,
            progress = progress,
            linkedExerciseName = goal.linkedExerciseId?.let { ExerciseRegistry.byId(it)?.name },
            chartPoints = chart.points,
            chartXLabels = chart.labels,
            chartGoalLine = chart.goalLine,
            chartUnit = chart.unit,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalDetailUiState())

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private data class ChartData(
        val points: List<ChartPoint>,
        val labels: List<String>,
        val goalLine: Double?,
        val unit: String,
    )

    private fun buildGoalChart(
        goal: Goal,
        weights: List<com.myhealth.domain.model.BodyMeasurement>,
        bests: List<com.myhealth.domain.model.RunningBest>,
        twentyMin: List<com.myhealth.domain.model.RideBest>,
        activities: List<com.myhealth.domain.model.ActivitySummary>,
        setLogs: List<com.myhealth.domain.model.StrengthSetLog>,
    ): ChartData = when (goal.type) {
        GoalType.BODY_WEIGHT -> {
            val rows = weights.filter { it.weightKg != null }.sortedBy { it.day }
            ChartData(
                points = rows.map { ChartPoint(it.day.toDouble(), it.weightKg) },
                labels = edgeLabels(rows.map { it.day }),
                goalLine = goal.targetWeightKg,
                unit = "kg",
            )
        }
        GoalType.STRENGTH_LIFT -> {
            val exId = goal.linkedExerciseId
            val stats = exId?.let { StrengthHistoryEngine.summarize(it, setLogs) }
            val pts = stats?.sessions.orEmpty().mapNotNull { s ->
                val v = s.maxEst1RmKg ?: s.maxLoadKg ?: return@mapNotNull null
                s.day to v
            }
            ChartData(
                points = pts.map { ChartPoint(it.first.toDouble(), it.second) },
                labels = edgeLabels(pts.map { it.first }),
                goalLine = goal.targetValue,
                unit = "kg",
            )
        }
        GoalType.BIKE_FTP -> {
            val pts = twentyMin.sortedBy { it.day }.map { it.day to (it.value * 0.95) }
            ChartData(
                points = pts.map { ChartPoint(it.first.toDouble(), it.second) },
                labels = edgeLabels(pts.map { it.first }),
                goalLine = goal.targetValue,
                unit = "W",
            )
        }
        GoalType.RACE_TIME -> {
            val targetDist = goal.targetDistanceMeters ?: 5000.0
            val pts = bests.filter { kotlin.math.abs(it.distanceMeters - targetDist) < 1.0 }
                .sortedBy { it.day }
                .map { it.day to (it.timeSec / 60.0) }
            ChartData(
                points = pts.map { ChartPoint(it.first.toDouble(), it.second) },
                labels = edgeLabels(pts.map { it.first }),
                goalLine = goal.targetTimeSec?.div(60.0),
                unit = "min",
            )
        }
        GoalType.CONSISTENCY, GoalType.BIKE_VOLUME, GoalType.BUILD_MUSCLE -> {
            val filtered = when (goal.type) {
                GoalType.BIKE_VOLUME -> activities.filter { it.sportGroup == SportGroup.CYCLE }
                GoalType.BUILD_MUSCLE -> activities.filter { it.sportGroup == SportGroup.STRENGTH }
                else -> activities
            }
            val byWeek = filtered.groupBy { it.day / 7L }.toList().sortedBy { it.first }
            val pts = byWeek.map { (wk, list) ->
                val value = if (goal.type == GoalType.BIKE_VOLUME) {
                    list.sumOf { it.durationSec / 3600.0 }
                } else {
                    list.size.toDouble()
                }
                (wk * 7L) to value
            }
            ChartData(
                points = pts.map { ChartPoint(it.first.toDouble(), it.second) },
                labels = edgeLabels(pts.map { it.first }),
                goalLine = goal.targetValue,
                unit = if (goal.type == GoalType.BIKE_VOLUME) "h" else "sess",
            )
        }
        else -> ChartData(emptyList(), emptyList(), null, "")
    }

    private fun edgeLabels(days: List<Long>): List<String> {
        if (days.isEmpty()) return emptyList()
        val first = days.first().epochDayDate().toString()
        val last = days.last().epochDayDate().toString()
        return if (first == last) listOf(first) else listOf(first, last)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalDetailScreen(
    goalId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = rememberVm { graph ->
        GoalDetailViewModel(
            goalId = goalId,
            goalRepo = graph.goalRepo,
            runningBestRepo = graph.runningBestRepo,
            bodyRepo = graph.bodyRepo,
            activityRepo = graph.activityRepo,
            rideBestRepo = graph.rideBestRepo,
            profileRepo = graph.profileRepo,
            strengthRepo = graph.strengthRepo,
            calendarRepo = graph.calendarRepo,
            clock = graph.clock,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.goal?.title ?: stringResource(Res.string.goal_detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
                actions = {
                    if (state.goal != null) {
                        IconButton(onClick = { onEdit(goalId) }) {
                            Icon(
                                Icons.Filled.Edit,
                                contentDescription = stringResource(Res.string.goal_detail_edit_action),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (state.isLoading) {
            LoadingBox(modifier = Modifier.fillMaxSize().padding(innerPadding))
            return@Scaffold
        }
        val goal = state.goal ?: return@Scaffold
        val progress = state.progress
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(SCREEN_PADDING),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionCard(title = goalTypeLabel(goal.type)) {
                    Text(goalHeadline(goal), style = MaterialTheme.typography.titleMedium)
                    state.linkedExerciseName?.let { exName ->
                        Text(
                            text = exName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (progress != null) {
                        if (!progress.isManual && !progress.isUnknown) {
                            LinearProgressIndicator(
                                progress = { progress.percent.toFloat() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = progress.statusText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        progress.projectedCompletionDay?.let { projDay ->
                            Text(
                                text = stringResource(
                                    Res.string.goal_detail_projected_format,
                                    projDay.epochDayDate().toString(),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        progress.requiredWeeklyRateText?.let { rate ->
                            Text(
                                text = rate,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    goal.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                goalNutritionText(goal.type, goal.isRace && goal.targetDay != null, goal.adjustsNutrition)?.let { text ->
                    SectionCard(title = stringResource(Res.string.goal_detail_nutrition_title)) {
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                LineChartCard(
                    title = stringResource(Res.string.goal_detail_chart_title),
                    series = if (state.chartPoints.isEmpty()) {
                        emptyList()
                    } else {
                        listOf(ChartSeries(name = goal.title, points = state.chartPoints))
                    },
                    xLabels = state.chartXLabels,
                    yFormatter = { "${fmtDecimal(it, 1)} ${state.chartUnit}".trim() },
                    goalLine = state.chartGoalLine,
                    emptyMessage = stringResource(Res.string.goal_detail_chart_empty),
                )
            }
        }
    }
}
