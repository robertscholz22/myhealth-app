package com.myhealth.ui.training

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.engine.load.HrZoneModel
import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.engine.strength.video.VideoEffort
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.VideoSessions
import com.myhealth.domain.util.Outcome
import com.myhealth.resources.*
import com.myhealth.sync.SyncScheduler
import com.myhealth.ui.common.UiMessage
import com.myhealth.ui.strength.nextTimeDetails
import com.myhealth.ui.zones.lightweightHrZoneModel
import com.myhealth.ui.zones.resolveHrZoneModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The rest countdown after a ticked set (P30). */
data class RestState(val remainingSec: Int, val totalSec: Int)

/** [SessionScreen]'s state (P30). */
data class SessionUiState(
    val isLoading: Boolean = true,
    val session: PlannedSession? = null,
    /** The session is gone (deleted here, or by the AI on a sync): the screen goes back. */
    val gone: Boolean = false,
    val workout: StrengthWorkout? = null,
    val cards: List<SessionCard> = emptyList(),
    val prescriptions: Map<String, ExercisePrescription> = emptyMap(),
    /** `exerciseId -> ladder` at the workout's place: plate hints and the edit dialog's ± steps. */
    val ladders: Map<String, LoadLadder> = emptyMap(),
    val hrZoneModel: HrZoneModel? = null,
    val rest: RestState? = null,
    /** When the last rest ran out — the screen vibrates once for it. */
    val restOverAtMillis: Long? = null,
    /** Settings › Workout sessions: a tick starts the rest countdown; its end vibrates. */
    val restTimerOn: Boolean = true,
    val restVibrates: Boolean = true,
    val finishOpen: Boolean = false,
    val videoDoneOpen: Boolean = false,
    /** Plan 01: manual recording link picker for this planned session (same day ±1 day). */
    val linkPickerOpen: Boolean = false,
    val nearbyActivities: List<ActivitySummary> = emptyList(),
    val message: UiMessage? = null,
) {
    val status: PlannedStatus? get() = session?.status

    /** A workout with sets to tick: strength or mobility, not a video. */
    val hasSets: Boolean get() = workout != null && !workout.isVideo && workout.exercises.isNotEmpty()

    /** Ticking and editing are open while the session is still planned. */
    val canTick: Boolean get() = hasSets && status == PlannedStatus.PLANNED

    val progress: Pair<Int, Int> get() = sessionProgress(cards)
}

/**
 * Backs [SessionScreen] (PLAN §P30): one planned session, its workout and the sets logged in it,
 * all live. Each tick is written at once (`strength_set_log`, `setIndex` = the set's slot), so a
 * closed or killed app keeps them; Finish applies the levels once. With [openFinish] (the "Mark
 * done" of a list) the finish sheet — or a video's done sheet — opens as soon as it has loaded.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModel(
    private val sessionId: Long,
    openFinish: Boolean,
    private val planRepo: PlanRepository,
    private val strengthRepo: StrengthRepository,
    private val profileRepo: ProfileRepository,
    private val syncScheduler: SyncScheduler,
    private val bodyWeightKg: suspend () -> Double,
    private val clock: PlatformClock,
    private val handle: SavedStateHandle,
    private val healthRepo: HealthRepository? = null,
    private val activityRepo: ActivityRepository? = null,
    private val videoSessions: VideoSessions? = null,
    private val settings: SettingsRepository? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val overrides = MutableStateFlow(decodeOverrides(handle.get<String>(KEY_OVERRIDES)))
    private val levels = MutableStateFlow<Pair<Long, Map<String, ExercisePrescription>>?>(null)
    private var pendingFinish = openFinish && handle.get<Boolean>(KEY_FINISH_SHOWN) != true
    private var restJob: Job? = null

    init {
        val session = planRepo.observeSession(sessionId)
        val workout = session.map { it?.workoutId }.distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(null) else strengthRepo.observe(id) }
        combine(session, workout, strengthRepo.observeSetLogsOfPlannedSession(sessionId), overrides, levels) { s, w, logs, changed, lv ->
            val prescriptions = lv?.takeIf { w != null && it.first == w.updatedAtMillis }?.second.orEmpty()
            Snapshot(s, w, logs, changed, prescriptions)
        }.onEach { snap ->
            if (snap.workout != null && levels.value?.first != snap.workout.updatedAtMillis) loadLevels(snap.workout)
            _state.update {
                it.copy(
                    isLoading = false,
                    session = snap.session,
                    gone = it.gone || (snap.session == null),
                    workout = snap.workout,
                    cards = snap.workout?.let { w -> sessionCards(w, snap.logs, snap.prescriptions, snap.overrides) }.orEmpty(),
                    prescriptions = snap.prescriptions,
                )
            }
            openFinishOnce()
        }.launchIn(viewModelScope)

        profileRepo.observeProfile()
            .map { profile ->
                val today = clock.today()
                val health = healthRepo
                val activities = activityRepo
                if (health != null && activities != null) {
                    resolveHrZoneModel(profile, today.toEpochDays(), health, activities)
                } else {
                    lightweightHrZoneModel(profile, today)
                }
            }
            .onEach { model -> _state.update { it.copy(hrZoneModel = model) } }
            .launchIn(viewModelScope)

        settings?.settings
            ?.map { it.restTimerEnabled to it.restTimerVibrates }
            ?.distinctUntilChanged()
            ?.onEach { (timer, vibrates) ->
                _state.update { it.copy(restTimerOn = timer, restVibrates = vibrates) }
                // Turned off while a rest runs: the bar goes.
                if (!timer) skipRest()
            }
            ?.launchIn(viewModelScope)

        if (activityRepo != null) {
            session.map { it?.day }.distinctUntilChanged()
                .flatMapLatest { day ->
                    if (day == null) flowOf(emptyList()) else activityRepo.observeRange(day - 1, day + 1)
                }
                .onEach { list -> _state.update { it.copy(nearbyActivities = list) } }
                .launchIn(viewModelScope)
        }

        handle.get<Long>(KEY_REST_END)?.let { end ->
            val total = handle.get<Int>(KEY_REST_TOTAL) ?: 0
            if (end > clock.millis()) runRest(end, total) else clearRest()
        }
    }

    private data class Snapshot(
        val session: PlannedSession?,
        val workout: StrengthWorkout?,
        val logs: List<StrengthSetLog>,
        val overrides: Map<String, SetNumbers>,
        val prescriptions: Map<String, ExercisePrescription>,
    )

    /** Today's level per exercise and the ladders at the workout's place — what fills a missing load. */
    private fun loadLevels(workout: StrengthWorkout) {
        levels.value = workout.updatedAtMillis to emptyMap()
        viewModelScope.launch {
            val weight = bodyWeightKg()
            val exercises = workout.exercises.map { it.exerciseId }.distinct().mapNotNull { ExerciseRegistry.byId(it) }
            val prescriptions = exercises.associate { it.id to strengthRepo.prescriptionFor(it, weight, workout.place) }
            val ladders = exercises.mapNotNull { e -> strengthRepo.ladderFor(e, workout.place)?.let { e.id to it } }.toMap()
            _state.update { it.copy(ladders = ladders) }
            levels.value = workout.updatedAtMillis to prescriptions
        }
    }

    private fun openFinishOnce() {
        val s = _state.value
        if (!pendingFinish || s.isLoading || s.session == null) return
        if (s.session.workoutId != null && s.workout == null) return // the workout is still loading
        pendingFinish = false
        handle[KEY_FINISH_SHOWN] = true
        if (s.status != PlannedStatus.PLANNED) return
        when {
            s.workout?.isVideo == true -> _state.update { it.copy(videoDoneOpen = true) }
            s.hasSets -> _state.update { it.copy(finishOpen = true) }
            else -> markDone()
        }
    }

    // ---- ticking ---------------------------------------------------------------------------

    /** Ticks [set] as shown, or unticks it (its row is deleted). */
    fun toggle(card: SessionCard, set: SessionSet) {
        if (!_state.value.canTick) return
        val logged = set.logged
        viewModelScope.launch {
            if (logged != null) {
                strengthRepo.deleteSetLog(logged.id)
            } else {
                strengthRepo.upsertSetLog(newLog(card, set, set.planned))
                startRest(card)
            }
        }
    }

    /** Ticks every set of [card] not ticked yet, as shown. */
    fun tickAll(card: SessionCard) {
        if (!_state.value.canTick) return
        val open = card.sets.filterNot { it.ticked }
        if (open.isEmpty()) return
        viewModelScope.launch {
            open.forEach { strengthRepo.upsertSetLog(newLog(card, it, it.planned)) }
            startRest(card)
        }
    }

    /** "I did this": [set] is logged with [numbers], and the card's later unticked sets show them too. */
    fun edit(card: SessionCard, set: SessionSet, numbers: SetNumbers) {
        if (!_state.value.canTick) return
        val changed = carryOver(card, set, numbers, overrides.value)
        overrides.value = changed
        handle[KEY_OVERRIDES] = Json.encodeToString(changed)
        viewModelScope.launch {
            val logged = set.logged
            if (logged != null) {
                strengthRepo.upsertSetLog(logged.copy(reps = numbers.reps, seconds = numbers.seconds, loadKg = numbers.loadKg))
            } else {
                strengthRepo.upsertSetLog(newLog(card, set, numbers))
                startRest(card)
            }
        }
    }

    /** Unticks a logged set the workout has no slot for any more. */
    fun removeExtra(log: StrengthSetLog) {
        if (!_state.value.canTick) return
        viewModelScope.launch { strengthRepo.deleteSetLog(log.id) }
    }

    /** How [exerciseId] felt — stored on its rows at once; Finish uses it. */
    fun rate(exerciseId: String, feedback: Feedback) {
        if (!_state.value.canTick) return
        viewModelScope.launch { strengthRepo.setSessionFeedback(sessionId, exerciseId, feedback) }
    }

    /** A tick of [set] on [card]: a warm-up set carries the flag and never a rating. */
    private fun newLog(card: SessionCard, set: SessionSet, numbers: SetNumbers): StrengthSetLog {
        val session = checkNotNull(_state.value.session)
        val rated = if (card.isWarmup) null else sessionRatings(_state.value.cards)[set.exerciseId]
        return StrengthSetLog(
            id = 0L,
            day = session.day,
            plannedSessionId = sessionId,
            exerciseId = set.exerciseId,
            setIndex = set.slot,
            reps = numbers.reps,
            seconds = numbers.seconds,
            loadKg = numbers.loadKg,
            completedAtMillis = clock.millis(),
            feedback = rated,
            isWarmup = card.isWarmup,
        )
    }

    // ---- rest timer ------------------------------------------------------------------------

    private fun startRest(card: SessionCard) {
        if (!_state.value.restTimerOn) return
        val seconds = restSecondsAfter(card.row) ?: return
        val end = clock.millis() + seconds * 1000L
        handle[KEY_REST_END] = end
        handle[KEY_REST_TOTAL] = seconds
        runRest(end, seconds)
    }

    /** Fifteen seconds more rest. */
    fun addRest(seconds: Int = REST_EXTRA_SEC) {
        val end = (handle.get<Long>(KEY_REST_END) ?: return) + seconds * 1000L
        val total = (handle.get<Int>(KEY_REST_TOTAL) ?: 0) + seconds
        handle[KEY_REST_END] = end
        handle[KEY_REST_TOTAL] = total
        runRest(end, total)
    }

    fun skipRest() {
        restJob?.cancel()
        clearRest()
    }

    private fun runRest(end: Long, total: Int) {
        restJob?.cancel()
        restJob = viewModelScope.launch {
            while (true) {
                val left = end - clock.millis()
                if (left <= 0L) break
                _state.update { it.copy(rest = RestState(((left + 999L) / 1000L).toInt(), total)) }
                delay(minOf(left, REST_TICK_MILLIS))
            }
            clearRest()
            _state.update { it.copy(restOverAtMillis = clock.millis()) }
        }
    }

    private fun clearRest() {
        handle.remove<Long>(KEY_REST_END)
        handle.remove<Int>(KEY_REST_TOTAL)
        _state.update { it.copy(rest = null) }
    }

    /** True once per finished rest, and only right after it ended (not when coming back later). */
    fun takeRestOver(): Boolean {
        val at = _state.value.restOverAtMillis ?: return false
        _state.update { it.copy(restOverAtMillis = null) }
        return _state.value.restVibrates && clock.millis() - at < REST_BUZZ_WINDOW_MILLIS
    }

    /** The same switches as Settings › Workout sessions, from the session's menu. */
    fun setRestTimer(on: Boolean) {
        viewModelScope.launch { settings?.update { it.copy(restTimerEnabled = on) } }
    }

    fun setRestVibration(on: Boolean) {
        viewModelScope.launch { settings?.update { it.copy(restTimerVibrates = on) } }
    }

    // ---- finishing -------------------------------------------------------------------------

    fun openFinishSheet() = _state.update { it.copy(finishOpen = true) }

    fun closeFinishSheet() = _state.update { it.copy(finishOpen = false) }

    /**
     * Finish (P30): [logUnticked] logs the sets not ticked as planned; every logged exercise gets a
     * rating ([chosen], else the one given, else Hard); the levels are set once from all the
     * session's sets, the workout follows, and the session is done.
     */
    fun finish(chosen: Map<String, Feedback>, logUnticked: Boolean) {
        val s = _state.value
        val session = s.session ?: return
        _state.update { it.copy(finishOpen = false) }
        skipRest()
        viewModelScope.launch {
            val plan = finishPlan(s.cards, chosen, logUnticked, session.day, sessionId, clock.millis())
            var success = UiMessage.of(Res.string.training_session_marked_done)
            if (plan.feedback.isNotEmpty()) {
                val outcome = strengthRepo.finishSession(sessionId, plan.extra, plan.feedback, s.workout?.place, session.workoutId)
                val newStates = (outcome as? Outcome.Ok)?.value.orEmpty()
                val details = nextTimeDetails(nextTimeRows(s.cards), newStates)
                if (details.isNotEmpty()) success = UiMessage.of(Res.string.training_next_time_format, details)
            }
            val sets = videoSessions?.takeIf { s.hasSets }
            if (sets == null) {
                setStatus(PlannedStatus.COMPLETED, success)
            } else {
                // P31: the logged sets are the session's load — an estimate activity without a
                // recording, and a recompute either way.
                val planned = session.targetDurationMin ?: s.workout?.estimatedMinutes ?: DEFAULT_SESSION_MINUTES
                val outcome = sets.markSetsDone(sessionId, sessionMinutes(s.cards, planned))
                if (outcome is Outcome.Ok) syncScheduler.requestTargetRecompute()
                message(outcome, success)
            }
        }
    }

    fun openVideoDone() = _state.update { it.copy(videoDoneOpen = true) }

    fun closeVideoDone() = _state.update { it.copy(videoDoneOpen = false) }

    /** P26.5: a video workout done — an estimate unless a recording is linked. */
    fun markVideoDone(durationMin: Int, effort: VideoEffort) {
        _state.update { it.copy(videoDoneOpen = false) }
        viewModelScope.launch {
            val outcome = videoSessions?.markDone(sessionId, durationMin, effort)
                ?: planRepo.setSessionStatus(sessionId, PlannedStatus.COMPLETED)
            syncScheduler.requestTargetRecompute()
            message(outcome, UiMessage.of(Res.string.training_session_marked_done))
        }
    }

    /** A session without sets to log (a run, a ride, a soccer session…). */
    fun markDone() {
        viewModelScope.launch { setStatus(PlannedStatus.COMPLETED, UiMessage.of(Res.string.training_session_marked_done)) }
    }

    fun skip() {
        skipRest()
        viewModelScope.launch {
            videoSessions?.releaseEstimate(sessionId)
            setStatus(PlannedStatus.SKIPPED, UiMessage.of(Res.string.training_session_skipped))
        }
    }

    fun reopen() {
        viewModelScope.launch {
            videoSessions?.releaseEstimate(sessionId)
            setStatus(PlannedStatus.PLANNED, UiMessage.of(Res.string.training_session_reopened))
        }
    }

    fun setLocked(locked: Boolean) {
        viewModelScope.launch {
            val text = if (locked) Res.string.training_session_locked else Res.string.training_session_unlocked
            message(planRepo.setSessionLocked(sessionId, locked), UiMessage.of(text))
        }
    }

    fun delete() {
        skipRest()
        viewModelScope.launch {
            videoSessions?.releaseEstimate(sessionId)
            when (planRepo.deleteSession(sessionId)) {
                is Outcome.Ok -> {
                    syncScheduler.requestTargetRecompute()
                    _state.update { it.copy(gone = true) }
                }
                is Outcome.Err -> _state.update { it.copy(message = UiMessage.of(Res.string.training_update_error)) }
            }
        }
    }

    private suspend fun setStatus(status: PlannedStatus, success: UiMessage) {
        val outcome = planRepo.setSessionStatus(sessionId, status)
        // Completing or skipping a session changes the day's training energy (P4.12).
        if (outcome is Outcome.Ok) syncScheduler.requestTargetRecompute()
        message(outcome, success)
    }

    private fun message(outcome: Outcome<*>, success: UiMessage) {
        val text = if (outcome is Outcome.Ok) success else UiMessage.of(Res.string.training_update_error)
        _state.update { it.copy(message = text) }
    }

    fun openLinkPicker() = _state.update { it.copy(linkPickerOpen = true) }

    fun closeLinkPicker() = _state.update { it.copy(linkPickerOpen = false) }

    /** Plan 01: manually links this planned session to a synced recording and recomputes its load. */
    fun linkRecording(activityId: Long) {
        val day = _state.value.session?.day
        _state.update { it.copy(linkPickerOpen = false) }
        viewModelScope.launch {
            val outcome = planRepo.linkActivity(sessionId, activityId)
            if (outcome is Outcome.Ok) {
                day?.let { syncScheduler.requestLoadRecompute(it - 1) }
                syncScheduler.requestTargetRecompute()
            }
            message(outcome, UiMessage.of(Res.string.session_msg_recording_linked))
        }
    }

    /** Plan 01: unlinks the recording from this planned session and recomputes load. */
    fun unlinkRecording() {
        val day = _state.value.session?.day
        _state.update { it.copy(linkPickerOpen = false) }
        viewModelScope.launch {
            val outcome = planRepo.linkActivity(sessionId, null)
            if (outcome is Outcome.Ok) {
                day?.let { syncScheduler.requestLoadRecompute(it - 1) }
                syncScheduler.requestTargetRecompute()
            }
            message(outcome, UiMessage.of(Res.string.session_msg_recording_unlinked))
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private companion object {
        const val KEY_OVERRIDES = "session_overrides"
        const val KEY_FINISH_SHOWN = "session_finish_shown"
        const val KEY_REST_END = "session_rest_end"
        const val KEY_REST_TOTAL = "session_rest_total"
        const val REST_EXTRA_SEC = 15
        const val REST_TICK_MILLIS = 250L
        const val REST_BUZZ_WINDOW_MILLIS = 5_000L

        /** The estimate's length when neither the session nor its workout names one. */
        const val DEFAULT_SESSION_MINUTES = 45

        fun decodeOverrides(json: String?): Map<String, SetNumbers> =
            json?.let { runCatching { Json.decodeFromString<Map<String, SetNumbers>>(it) }.getOrNull() }.orEmpty()
    }
}
