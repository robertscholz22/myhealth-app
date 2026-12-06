package com.myhealth.ui.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.today
import com.myhealth.domain.engine.strength.ExerciseCatalog
import com.myhealth.domain.engine.suggest.GoalRules
import com.myhealth.domain.engine.suggest.MacrocyclePlanner
import com.myhealth.domain.engine.suggest.Periodization
import com.myhealth.domain.engine.suggest.RoadmapWeek
import com.myhealth.domain.model.CalendarDay
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SuggestionBatch
import com.myhealth.domain.model.SuggestionStatus
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.model.TrainingPhase
import com.myhealth.domain.model.TrainingPlan
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.LoadRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.TrainingOverrideRepository
import com.myhealth.domain.repository.VideoSessions
import com.myhealth.domain.repository.SuggestionRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.myhealth.data.time.PlatformClock
import kotlinx.datetime.LocalDate

/** Everything outside the displayed week that the header needs. */
private data class TrainingContext(
    val plan: TrainingPlan?,
    val batch: SuggestionBatch?,
    val goals: List<Goal>,
    val matchWithin21Days: Boolean,
    /** POLISH-8: a calendar edit happened under the open `PROPOSED` batch. */
    val suggestionsStale: Boolean = false,
)

private data class Plan05TrainingData(
    val overrides: List<TrainingOverride> = emptyList(),
    val roadmap: List<RoadmapWeek> = emptyList(),
)

/** Transient, VM-owned state: the in-flight generate, its snackbar and its one-shot nav signal. */
private data class TrainingAction(
    val isGenerating: Boolean = false,
    val message: UiMessage? = null,
    val reviewReady: Boolean = false,
    val selectedDay: Long? = null,
    val showRoadmap: Boolean = false,
    val showOverridesDialog: Boolean = false,
    val pendingMoveSession: PlannedSession? = null,
    val pendingSwapSession: PlannedSession? = null,
)

/**
 * Backs [TrainingScreen] (PLAN §4.2 "Training plan", P6.6).
 *
 * One week is on screen at a time, paged by [showPreviousWeek]/[showNextWeek] around the ISO
 * Monday of today. The week itself comes from the [CalendarDay] aggregate (§2.3) so events,
 * planned sessions, completed activities and `daily_load` all arrive from a single observer.
 *
 * The phase badge prefers the phase of the latest suggestion batch when its horizon overlaps the
 * displayed week — that is the phase the sessions on screen were actually generated under — and
 * falls back to [Periodization] recomputed live from the active goals and the next three weeks of
 * events, so the badge is still right before the first batch is ever generated. The weekly target only comes from
 * a batch whose horizon overlaps the displayed week; other weeks show no target rather than a
 * number that was never computed for them.
 */
class TrainingViewModel(
    private val planRepo: PlanRepository,
    private val suggestionRepo: SuggestionRepository,
    private val calendarRepo: CalendarRepository,
    private val goalRepo: GoalRepository,
    private val settingsRepo: SettingsRepository,
    private val strengthRepo: StrengthRepository,
    private val clock: PlatformClock,
    /** P26.5: estimates for video workouts done without the watch. */
    private val videoSessions: VideoSessions? = null,
    private val overrideRepo: TrainingOverrideRepository? = null,
    private val loadRepo: LoadRepository? = null,
) : ViewModel() {

    private val weekOffset = MutableStateFlow(0)
    private val action = MutableStateFlow(TrainingAction())

    private fun todayDay(): Long = clock.today().toEpochDays()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val week: Flow<Pair<TrainingWeek, List<com.myhealth.domain.model.DailyLoad>>> =
        weekOffset.flatMapLatest { offset ->
            val start = mondayOf(todayDay()) + offset * DAYS_PER_WEEK
            calendarRepo.observeRange(start, start + DAYS_PER_WEEK - 1).map { days ->
                TrainingWeek(
                    startDay = start,
                    offset = offset,
                    days = trainingDayRows(start, todayDay(), days),
                ) to weekLoads(start, days)
            }
        }

    private val context: Flow<TrainingContext> = combine(
        planRepo.observeActivePlan(),
        suggestionRepo.observeLatestBatch(),
        goalRepo.observeByStatus(GoalStatus.ACTIVE),
        calendarRepo.observeOccurrences(todayDay(), todayDay() + PHASE_EVENT_WINDOW_DAYS),
        suggestionRepo.observeStale(),
    ) { plan, batch, goals, events, stale ->
        TrainingContext(
            plan = plan,
            batch = batch,
            goals = goals.sortedBy { it.priority },
            matchWithin21Days = Periodization.matchWithinWindow(events, todayDay()),
            suggestionsStale = stale,
        )
    }

    private val plan05Data: Flow<Plan05TrainingData> = combine(
        overrideRepo?.observeOverlapping(todayDay(), todayDay() + ROADMAP_WINDOW_DAYS) ?: flowOf(emptyList()),
        goalRepo.observeByStatus(GoalStatus.ACTIVE),
        calendarRepo.observeOccurrences(todayDay(), todayDay() + ROADMAP_WINDOW_DAYS),
        loadRepo?.observeLatest() ?: flowOf(null),
    ) { overrides, goals, events, latestLoad ->
        val roadmap = MacrocyclePlanner.build(
            todayDay = mondayOf(todayDay()),
            currentCtl = latestLoad?.ctl ?: 0.0,
            goals = goals.sortedBy { it.priority },
            events = events,
            overrides = overrides,
        )
        Plan05TrainingData(overrides = overrides, roadmap = roadmap)
    }

    val state: StateFlow<TrainingUiState> = combine(
        week,
        context,
        action,
        strengthRepo.observeAll(),
        plan05Data,
    ) { weekAndLoads, ctx, act, workouts, p05 ->
        val (currentWeek, loads) = weekAndLoads
        val planned = currentWeek.days.flatMap { it.planned }
        TrainingUiState(
            isLoading = false,
            today = todayDay(),
            week = currentWeek,
            planName = ctx.plan?.name,
            phase = phaseOf(ctx, currentWeek),
            outlook = GoalRules.outlook(ctx.goals, todayDay())?.let(::outlookLine),
            loads = weeklyLoadSums(
                planned = planned,
                target = targetFor(currentWeek, ctx.batch),
                actual = loads,
                events = currentWeek.days.flatMap { it.events },
                today = todayDay(),
            ),
            selectedDay = act.selectedDay ?: defaultSelectedDay(currentWeek),
            isGenerating = act.isGenerating,
            suggestionsStale = ctx.suggestionsStale,
            message = act.message,
            reviewReady = act.reviewReady,
            workoutsById = workouts.associateBy { it.id },
            activeOverrides = p05.overrides,
            roadmap = p05.roadmap,
            showRoadmap = act.showRoadmap,
            showOverridesDialog = act.showOverridesDialog,
            pendingMoveSession = act.pendingMoveSession,
            pendingSwapSession = act.pendingSwapSession,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TrainingUiState())

    // ---- week paging -----------------------------------------------------------------------

    fun showPreviousWeek() = shiftWeek(-1)

    fun showNextWeek() = shiftWeek(1)

    fun showCurrentWeek() {
        weekOffset.value = 0
        action.update { it.copy(selectedDay = null) }
    }

    fun selectDay(day: Long) = action.update { it.copy(selectedDay = day) }

    private fun shiftWeek(delta: Int) {
        weekOffset.value = (weekOffset.value + delta).coerceIn(-MAX_WEEK_OFFSET, MAX_WEEK_OFFSET)
        action.update { it.copy(selectedDay = null) }
    }

    // ---- actions ---------------------------------------------------------------------------

    /** Runs the suggester over `settings.suggestionHorizonDays` and opens the review on success. */
    fun generateSuggestions() {
        if (action.value.isGenerating) return
        viewModelScope.launch {
            action.update { it.copy(isGenerating = true, message = null) }
            val horizon = settingsRepo.settings.first().suggestionHorizonDays
            action.update {
                when (suggestionRepo.generate(horizon)) {
                    is Outcome.Ok -> it.copy(isGenerating = false, reviewReady = true)
                    is Outcome.Err -> it.copy(
                        isGenerating = false,
                        message = UiMessage.of(Res.string.training_generate_error),
                    )
                }
            }
        }
    }

    fun setLocked(sessionId: Long, locked: Boolean) = run(
        if (locked) UiMessage.of(Res.string.training_session_locked) else UiMessage.of(Res.string.training_session_unlocked),
    ) { planRepo.setSessionLocked(sessionId, locked) }

    fun markDone(sessionId: Long) = run(UiMessage.of(Res.string.training_session_marked_done)) {
        planRepo.setSessionStatus(sessionId, PlannedStatus.COMPLETED)
    }

    fun skip(sessionId: Long) = run(UiMessage.of(Res.string.training_session_skipped)) {
        videoSessions?.releaseEstimate(sessionId)
        planRepo.setSessionStatus(sessionId, PlannedStatus.SKIPPED)
    }

    fun reopen(sessionId: Long) = run(UiMessage.of(Res.string.training_session_reopened)) {
        videoSessions?.releaseEstimate(sessionId)
        planRepo.setSessionStatus(sessionId, PlannedStatus.PLANNED)
    }

    fun delete(sessionId: Long) = run(UiMessage.of(Res.string.training_session_deleted)) {
        videoSessions?.releaseEstimate(sessionId)
        planRepo.deleteSession(sessionId)
    }

    fun consumeMessage() = action.update { it.copy(message = null) }

    fun consumeReviewReady() = action.update { it.copy(reviewReady = false) }

    fun setShowRoadmap(show: Boolean) = action.update { it.copy(showRoadmap = show) }

    fun openOverridesDialog() = action.update { it.copy(showOverridesDialog = true) }

    fun dismissOverridesDialog() = action.update { it.copy(showOverridesDialog = false) }

    fun saveOverride(override: TrainingOverride) {
        val repo = overrideRepo ?: return
        viewModelScope.launch {
            repo.upsert(override)
            action.update {
                it.copy(
                    showOverridesDialog = false,
                    message = UiMessage.of(Res.string.training_override_saved_msg),
                )
            }
        }
    }

    fun deleteOverride(id: Long) {
        val repo = overrideRepo ?: return
        viewModelScope.launch {
            repo.delete(id)
            action.update { it.copy(message = UiMessage.of(Res.string.training_override_deleted_msg)) }
        }
    }

    fun requestMoveSession(session: PlannedSession) = action.update { it.copy(pendingMoveSession = session) }

    fun dismissMoveSession() = action.update { it.copy(pendingMoveSession = null) }

    fun moveSessionToDay(sessionId: Long, targetDay: Long) {
        action.update { it.copy(pendingMoveSession = null) }
        run(UiMessage.of(Res.string.training_moved_msg)) {
            val current = planRepo.getSession(sessionId) ?: return@run Outcome.Ok(Unit)
            planRepo.upsertSession(current.copy(day = targetDay, locked = true, updatedAtMillis = clock.millis()))
        }
    }

    fun requestSwapSession(session: PlannedSession) = action.update { it.copy(pendingSwapSession = session) }

    fun dismissSwapSession() = action.update { it.copy(pendingSwapSession = null) }

    fun swapSessions(firstId: Long, secondId: Long) {
        action.update { it.copy(pendingSwapSession = null) }
        run(UiMessage.of(Res.string.training_swapped_msg)) {
            val a = planRepo.getSession(firstId) ?: return@run Outcome.Ok(Unit)
            val b = planRepo.getSession(secondId) ?: return@run Outcome.Ok(Unit)
            val now = clock.millis()
            planRepo.upsertSession(a.copy(day = b.day, locked = true, updatedAtMillis = now))
            planRepo.upsertSession(b.copy(day = a.day, locked = true, updatedAtMillis = now))
        }
    }

    private fun run(success: UiMessage, block: suspend () -> Outcome<*>) {
        viewModelScope.launch {
            val message = when (block()) {
                is Outcome.Ok -> success
                is Outcome.Err -> UiMessage.of(Res.string.training_update_error)
            }
            action.update { it.copy(message = message) }
        }
    }

    // ---- header ----------------------------------------------------------------------------

    /**
     * The batch's phase when it covers the displayed week, else §3.5.2 recomputed from goals and
     * events. A down week (P19.6) needs the load history and is only decided when suggestions are
     * generated. BUG-21: a batch is only about the week its horizon covers — last week's recovery
     * week used to label every later week too.
     */
    private fun phaseOf(ctx: TrainingContext, week: TrainingWeek): TrainingPhase {
        val batch = ctx.batch
        if (batch != null && batch.status != SuggestionStatus.SUPERSEDED && batch.mostlyIn(week)) return batch.phase
        return Periodization.phase(
            daysToRace = Periodization.daysToRace(ctx.goals, todayDay()),
            matchWithin21Days = ctx.matchWithin21Days,
        )
    }

    /** A batch's weekly budget only describes the week its horizon covers. */
    private fun targetFor(week: TrainingWeek, batch: SuggestionBatch?): Double =
        if (batch != null && batch.overlaps(week)) batch.weeklyLoadTarget else 0.0

    private fun SuggestionBatch.overlaps(week: TrainingWeek): Boolean =
        horizonStartDay < week.startDay + DAYS_PER_WEEK && horizonEndDay > week.startDay

    /**
     * POLISH-41: a horizon that starts mid-week reaches into the next week. The phase badge belongs
     * to the week that holds most of the horizon (a tie goes to the earlier week).
     */
    private fun SuggestionBatch.mostlyIn(week: TrainingWeek): Boolean {
        if (!overlaps(week)) return false
        fun daysIn(start: Long): Long =
            (minOf(horizonEndDay, start + DAYS_PER_WEEK) - maxOf(horizonStartDay, start)).coerceAtLeast(0)
        val here = daysIn(week.startDay)
        return here >= daysIn(week.startDay - DAYS_PER_WEEK) && here > daysIn(week.startDay + DAYS_PER_WEEK) ||
            here == horizonEndDay - horizonStartDay
    }

    private fun defaultSelectedDay(week: TrainingWeek): Long {
        val today = todayDay()
        return if (today in week.startDay until week.startDay + DAYS_PER_WEEK) today else week.startDay
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L

        /** How far the fallback phase computation looks for a match (§3.5.2's 21-day window). */
        const val PHASE_EVENT_WINDOW_DAYS = 21L

        /** The board pages a year either way; further than that is a different plan. */
        const val MAX_WEEK_OFFSET = 52

        const val ROADMAP_WINDOW_DAYS = 168L
    }
}
