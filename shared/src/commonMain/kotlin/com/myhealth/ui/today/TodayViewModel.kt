package com.myhealth.ui.today

import kotlinx.coroutines.flow.distinctUntilChanged
import com.myhealth.domain.repository.SettingsRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.today
import com.myhealth.domain.engine.calendar.EventActivityLinker
import com.myhealth.domain.engine.calendar.LinkProposal
import com.myhealth.domain.engine.strength.MuscleLoadEngine
import com.myhealth.domain.engine.strength.MuscleLoadState
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.DailyHealthSummary
import com.myhealth.domain.model.DailyLoad
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.LinkMethod
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.Profile
import com.myhealth.domain.model.SleepRecord
import com.myhealth.domain.model.SuggestedSession
import com.myhealth.domain.model.SuggestionStatus
import com.myhealth.domain.model.SyncState
import com.myhealth.resources.*
import com.myhealth.ui.common.UiMessage
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.engine.nutrition.GoalNutritionResolver
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.LoadRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.repository.SuggestionRepository
import com.myhealth.domain.repository.SyncStateRepository
import com.myhealth.domain.repository.WellnessRepository
import com.myhealth.sync.SyncScheduler
import com.myhealth.sync.SyncWorkState
import com.myhealth.ui.load.resolveMuscleLoadState
import com.myhealth.ui.zones.resolveHrZoneModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.myhealth.ui.nutrition.intakeOf
import com.myhealth.data.time.PlatformClock
import kotlinx.datetime.LocalDate

/** The four fields combined ahead of [TodaySyncData] — kept typed rather than an `Array<Any?>`
 * cast, since `combine` only has typed overloads up to five flows (PLAN §1.4). */
private data class TodayCoreData(
    val activities: List<ActivitySummary>,
    val latestWeight: BodyMeasurement?,
    val goalWeightKg: Double?,
    val health: DailyHealthSummary?,
)

private data class TodaySyncData(
    val sleep: SleepRecord?,
    val syncStates: List<SyncState>,
    val syncNow: SyncWorkState,
)

/** Today's nutrition card (P4.12): the day's snapshot target against what has been logged. */
private data class TodayNutrition(val target: NutritionTarget?, val intake: MacroTotals, val waterMl: Int = 0)

/** Plan 02: today's events, nearest key event in the next 48h, and quick-action UI flags. */
private data class TodayExtras(
    val todayEvents: List<EventOccurrence> = emptyList(),
    val upcomingKeyEvent: EventOccurrence? = null,
    val showQuickWeightDialog: Boolean = false,
    val todayWellness: DailyWellness? = null,
    val showWellnessDialog: Boolean = false,
    val message: UiMessage? = null,
)

/** Today's recovery + load cards (P5.8): the latest cached `daily_load` row and the last 7 days'
 * summed TRIMP (`daily_load` has no rolling-weekly column of its own). */
private data class TodayLoad(val latest: DailyLoad?, val weeklyTrimp: Double)

/** Today's cycle card (P11.3): whether it should show at all, and today's status. */
private data class TodayCycle(val trackingEnabled: Boolean, val status: CycleStatus?)

/** The five non-load flows combined ahead of the final state, again to stay within `combine`'s
 * five-flow typed overload once [TodayLoad] joins as the sixth (PLAN §1.4). */
private data class CoreAndSync(
    val core: TodayCoreData,
    val sync: TodaySyncData,
    val links: List<LinkProposal>,
    val food: TodayNutrition,
    val cycle: TodayCycle,
)

/** Today's plan card (P6.6/P6.7): what is planned, or the best proposal still awaiting review. */
private data class TodayPlan(
    val planned: List<PlannedSession>,
    /** P26.5: the video workouts today's sessions run, by workout id. */
    val videoWorkouts: Map<Long, StrengthWorkout> = emptyMap(),
    val suggested: SuggestedSession?,
    /** POLISH-8: the open batch predates a calendar change. */
    val stale: Boolean = false,
)

private const val WEEKLY_TRIMP_WINDOW_DAYS = 7L

/**
 * Backs [TodayScreen] (PLAN §4.2 Today (Home), P2.10/P5.8): today's activities, latest weight vs
 * goal, today's [DailyHealthSummary], last night's sleep, the nutrition card of P4.12, the
 * recovery/load cards of P5.8, and the sync-status banner, plus the plan card of P6.6: today's
 * planned sessions, or — when the day has none — the best-scoring suggestion for today from the
 * batch still awaiting review (P6.7).
 *
 * [NutritionRepository.ensureTarget] is called once for today on construction, so the card has a
 * target even if the recompute worker has not run yet (it is a no-op when nothing changed).
 */
class TodayViewModel(
    activityRepo: ActivityRepository,
    private val bodyRepo: BodyRepository,
    profileRepo: ProfileRepository,
    healthRepo: HealthRepository,
    mealRepo: MealRepository,
    private val nutritionRepo: NutritionRepository,
    syncStateRepo: SyncStateRepository,
    private val syncScheduler: SyncScheduler,
    private val calendarRepo: CalendarRepository,
    loadRepo: LoadRepository,
    private val planRepo: PlanRepository,
    private val suggestionRepo: SuggestionRepository,
    private val cycleRepo: CycleRepository,
    private val strengthRepo: StrengthRepository,
    private val clock: PlatformClock,
    private val settingsRepo: SettingsRepository? = null,
    private val wellnessRepo: WellnessRepository? = null,
    goalRepo: GoalRepository? = null,
) : ViewModel() {

    private val today = clock.today().toEpochDays()

    init {
        viewModelScope.launch { nutritionRepo.ensureTarget(today) }
    }

    /** Dismissals of this session; with a settings store they are also persisted (POLISH-48). */
    private val dismissed = MutableStateFlow<Set<String>>(emptySet())

    private val settledKeys: Flow<Set<String>> =
        settingsRepo?.settings?.map { it.settledLinkKeys }?.distinctUntilChanged() ?: flowOf(emptySet())

    private val linkSuggestions = combine(
        calendarRepo.observeLinkProposals(today - 7, today),
        dismissed,
        settledKeys,
    ) { proposals, dismissedKeys, settled ->
        proposals.filter {
            val key = linkProposalKey(it)
            it.confidence >= EventActivityLinker.PROPOSE_THRESHOLD && key !in dismissedKeys && key !in settled &&
                // An auto-apply match is linked by [autoLink] and never shown as a question.
                !(it.autoApply && settingsRepo != null)
        }
    }

    init {
        autoLink()
    }

    /**
     * POLISH-25 (PLAN P3.3): a unique best match at or above
     * [EventActivityLinker.AUTO_APPLY_THRESHOLD] is linked without asking — once. The key is
     * settled first, so unlinking it by hand later does not bring the link back.
     */
    private fun autoLink() {
        val settings = settingsRepo ?: return
        viewModelScope.launch {
            combine(calendarRepo.observeLinkProposals(today - 7, today), settledKeys) { proposals, settled ->
                proposals.filter { it.autoApply && linkProposalKey(it) !in settled }
            }.collect { pending ->
                pending.forEach { proposal ->
                    settle(settings, linkProposalKey(proposal))
                    calendarRepo.linkActivity(
                        proposal.eventOccurrence.eventId,
                        proposal.activity.id,
                        LinkMethod.AUTO_TIME_OVERLAP,
                    )
                }
            }
        }
    }

    private suspend fun settle(settings: SettingsRepository, key: String) {
        settings.update { it.copy(settledLinkKeys = (it.settledLinkKeys + key).keepNewest()) }
    }

    /** Keys start with the event id and day; the newest [MAX_SETTLED_LINK_KEYS] by day are kept. */
    private fun Set<String>.keepNewest(): Set<String> =
        if (size <= MAX_SETTLED_LINK_KEYS) this
        else sortedByDescending { it.split('|').getOrNull(1)?.toLongOrNull() ?: 0L }.take(MAX_SETTLED_LINK_KEYS).toSet()

    private val core = combine(
        activityRepo.observeRange(today, today),
        bodyRepo.observeLatest(),
        profileRepo.observeProfile(),
        healthRepo.observeDay(today),
        goalRepo?.observeAll() ?: flowOf(emptyList()),
    ) { activities, latestWeight, profile, health, goals ->
        TodayCoreData(activities, latestWeight, GoalNutritionResolver.shownGoalWeightKg(goals, profile), health)
    }

    private val nutrition = combine(
        nutritionRepo.observeTarget(today),
        mealRepo.observeDay(today),
        nutritionRepo.observeWaterTotalMl(today),
    ) { target, logs, waterMl -> TodayNutrition(target, intakeOf(logs), waterMl) }

    private val showQuickWeightDialog = MutableStateFlow(false)
    private val showWellnessDialog = MutableStateFlow(false)
    private val quickMessage = MutableStateFlow<UiMessage?>(null)
    private val todayWellnessFlow: Flow<DailyWellness?> = wellnessRepo?.observeByDay(today) ?: flowOf(null)

    private val calendarWindow = calendarRepo.observeRange(today, today + 2)

    private val extras = combine(
        calendarWindow,
        showQuickWeightDialog,
        todayWellnessFlow,
        showWellnessDialog,
        quickMessage,
    ) { days, showWeight, wellness, showWellness, msg ->
        val todayEvents = days[today]?.events.orEmpty()
        val upcomingKey = days.values
            .filter { it.day > today }
            .sortedBy { it.day }
            .flatMap { it.events }
            .firstOrNull { it.isKeyEvent || it.type == EventType.SOCCER_MATCH || it.type == EventType.RACE }
        TodayExtras(todayEvents, upcomingKey, showWeight, wellness, showWellness, msg)
    }

    private val syncData = combine(
        healthRepo.observeLatestSleep(),
        syncStateRepo.observeAll(),
        syncScheduler.observeState(),
    ) { sleep, syncStates, syncNow -> TodaySyncData(sleep, syncStates, syncNow) }

    private val load = combine(
        loadRepo.observeLatest(),
        loadRepo.observeRange(today - WEEKLY_TRIMP_WINDOW_DAYS + 1, today),
    ) { latest, week -> TodayLoad(latest, week.sumOf { it.trimp }) }

    private val cycle: Flow<TodayCycle> = combine(
        cycleRepo.isTrackingEnabled(),
        cycleRepo.observeStatus(today),
    ) { trackingEnabled, status -> TodayCycle(trackingEnabled, status) }

    /** The best still-open suggestion for today, from the latest batch that is still `PROPOSED`. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val suggestedToday: Flow<SuggestedSession?> =
        suggestionRepo.observeLatestBatch().flatMapLatest { batch ->
            if (batch == null || batch.status != SuggestionStatus.PROPOSED) {
                flowOf(null)
            } else {
                suggestionRepo.observeSessions(batch.id).map { sessions ->
                    sessions
                        .filter { it.day == today && it.status == SuggestionStatus.PROPOSED }
                        .maxByOrNull { it.score }
                }
            }
        }

    private val plan = combine(
        planRepo.observeSessions(today, today),
        suggestedToday,
        suggestionRepo.observeStale(),
        strengthRepo.observeAll(),
    ) { planned, suggested, stale, workouts ->
        val ids = planned.mapNotNull { it.workoutId }.toSet() + listOfNotNull(suggested?.workoutId)
        TodayPlan(
            planned = planned,
            videoWorkouts = workouts.filter { it.id in ids && it.isVideo }.associateBy { it.id },
            suggested = suggested,
            stale = stale,
        )
    }

    /** Today's [com.myhealth.domain.engine.strength.MuscleLoadState] (P14.8) — resolved the same
     * way [LoadViewModel] resolves it, since `ui/` may not import `data/repository`'s own
     * assembly (`ArchitectureTest`). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val muscleLoad = combine(
        activityRepo.observeRange(today - MuscleLoadEngine.WINDOW_DAYS, today),
        loadRepo.observeLatest(),
    ) { activities, latest -> activities to (latest?.ctl ?: 0.0) }
        .flatMapLatest { (activities, ctl) ->
            flow { emit(resolveMuscleLoadState(activities, ctl, today, planRepo, strengthRepo)) }
        }

    private val coreAndSync = combine(core, syncData, linkSuggestions, nutrition, cycle) { c, s, links, food, cyc ->
        CoreAndSync(c, s, links, food, cyc)
    }

    /** NOTE-21: the chip's zone model, resolved like the Zones screen (resting HR + observed max). */
    private val zoneModel = profileRepo.observeProfile().map { profile ->
        resolveHrZoneModel(profile, today, healthRepo, activityRepo)
    }

    val state: StateFlow<TodayUiState> = combine(
        coreAndSync, load, plan, combine(muscleLoad, zoneModel) { m, z -> m to z }, extras,
    ) { cs, l, p, mz, ex ->
        val m = mz.first
        TodayUiState(
            isLoading = false,
            day = today,
            activities = cs.core.activities,
            latestWeight = cs.core.latestWeight,
            goalWeightKg = cs.core.goalWeightKg,
            healthSummary = cs.core.health,
            sleep = cs.sync.sleep,
            lastSyncSuccessAtMillis = cs.sync.syncStates.mapNotNull { it.lastSuccessAtMillis }.maxOrNull(),
            lastSyncError = cs.sync.syncStates.firstOrNull { st ->
                st.lastError != null && (st.lastErrorAtMillis ?: 0L) > (st.lastSuccessAtMillis ?: 0L)
            }?.lastError,
            isSyncing = cs.sync.syncNow == SyncWorkState.Running,
            linkSuggestions = cs.links,
            target = cs.food.target,
            intake = cs.food.intake,
            latestLoad = l.latest,
            weeklyTrimp = l.weeklyTrimp,
            plannedToday = p.planned,
            videoWorkouts = p.videoWorkouts,
            suggestedToday = p.suggested.takeIf { p.planned.isEmpty() },
            suggestionsStale = p.stale,
            cycleTrackingEnabled = cs.cycle.trackingEnabled,
            cycleStatus = cs.cycle.status,
            hrZoneModel = mz.second,
            muscleLoad = m,
            todayEvents = ex.todayEvents,
            upcomingKeyEvent = ex.upcomingKeyEvent,
            waterMl = cs.food.waterMl,
            showQuickWeightDialog = ex.showQuickWeightDialog,
            todayWellness = ex.todayWellness,
            showWellnessDialog = ex.showWellnessDialog,
            message = ex.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    fun syncNow() {
        syncScheduler.syncNow()
    }

    /** Plan 02: current local minute of day for choosing a sensible "+ Food" meal slot. */
    fun currentMinuteOfDay(): Int {
        val local = Instant.fromEpochMilliseconds(clock.millis()).toLocalDateTime(TimeZone.currentSystemDefault())
        return local.hour * 60 + local.minute
    }

    /** Plan 02: 1-tap "+250 ml" water logging directly from Today. */
    fun quickAddWater(ml: Int = 250) {
        viewModelScope.launch {
            nutritionRepo.addWater(today, ml, currentMinuteOfDay())
            quickMessage.value = UiMessage.of(Res.string.today_water_logged_msg)
        }
    }

    fun openQuickWeight() {
        showQuickWeightDialog.value = true
    }

    fun dismissQuickWeight() {
        showQuickWeightDialog.value = false
    }

    fun openWellnessDialog() {
        showWellnessDialog.value = true
    }

    fun dismissWellnessDialog() {
        showWellnessDialog.value = false
    }

    /** Plan 05: save today's subjective wellness check-in & refresh recovery/suggestions. */
    fun saveWellness(wellness: DailyWellness) {
        val repo = wellnessRepo ?: return
        viewModelScope.launch {
            repo.upsert(wellness.copy(day = today))
            showWellnessDialog.value = false
            syncScheduler.requestLoadRecompute(today)
            suggestionRepo.markProposedStale()
            quickMessage.value = UiMessage.of(Res.string.wellness_saved_msg)
        }
    }

    /** Plan 02: quick weight entry directly from Today without leaving the dashboard. */
    fun quickLogWeight(weightKg: Double, bodyFatPercent: Double?) {
        viewModelScope.launch {
            bodyRepo.insert(
                BodyMeasurement(
                    measuredAtMillis = clock.millis(),
                    day = today,
                    weightKg = weightKg,
                    bodyFatPercent = bodyFatPercent,
                    muscleMassKg = null,
                    boneMassKg = null,
                    bodyWaterPercent = null,
                    source = ActivitySource.MANUAL,
                ),
            )
            showQuickWeightDialog.value = false
            syncScheduler.requestTargetRecompute()
            quickMessage.value = UiMessage.of(Res.string.today_weight_logged_msg)
        }
    }

    fun consumeMessage() {
        quickMessage.value = null
    }

    /** "Done" on the plan card (§4.2 Today, section 2). */
    fun markPlannedDone(sessionId: Long) {
        viewModelScope.launch { planRepo.setSessionStatus(sessionId, PlannedStatus.COMPLETED) }
    }

    /** Accepting a suggestion (P3.7): links it (upgrading a `SOCCER_MATCH` event's activity sport
     * happens inside the repository) and dismisses the card row. */
    fun acceptSuggestion(proposal: LinkProposal) {
        viewModelScope.launch {
            calendarRepo.linkActivity(proposal.eventOccurrence.eventId, proposal.activity.id, LinkMethod.AUTO_ACCEPTED)
            dismissed.update { it + linkProposalKey(proposal) }
        }
    }

    fun dismissSuggestion(proposal: LinkProposal) {
        dismissed.update { it + linkProposalKey(proposal) }
        val settings = settingsRepo ?: return
        viewModelScope.launch { settle(settings, linkProposalKey(proposal)) }
    }
}

private const val MAX_SETTLED_LINK_KEYS = 300
