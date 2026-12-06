package com.myhealth.ui.training

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.today
import com.myhealth.domain.engine.load.HrZoneModel
import com.myhealth.domain.engine.strength.EquipmentSetCodec
import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.engine.strength.StrengthHistoryEngine
import com.myhealth.domain.engine.strength.StrengthPrKind
import com.myhealth.domain.engine.strength.video.VideoEffort
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionRowsCodec
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.TrainingPlace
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
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.strength.formatLoadKg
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
import kotlin.math.ceil

/** The rest countdown after a ticked set (P30). */
data class RestState(val remainingSec: Int, val totalSec: Int)

/** Active phase of a timed-exercise hold countdown (Plan 04 Task 4.4). */
enum class HoldPhase { GET_READY, HOLD, LEFT, SWITCH, RIGHT }

/** Live timed-exercise hold countdown state (Plan 04 Task 4.4). */
data class HoldTimerState(
    val cardIndex: Int,
    val setNumber: Int,
    val phase: HoldPhase,
    val remainingSec: Int,
    val totalSec: Int,
    val paused: Boolean = false,
)

/** [SessionScreen]'s state (P30 + Plan 04). */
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
    /** Plan 04 Task 4.5: compact "Last: 3×8 @ 60 kg (Hard)" per exercise. */
    val lastTimeByExercise: Map<String, String> = emptyMap(),
    /** Plan 04 Task 4.2: user's equipment for ranking mid-session substitutes. */
    val myEquipment: Set<Equipment>? = null,
    val hrZoneModel: HrZoneModel? = null,
    val rest: RestState? = null,
    /** Plan 04 Task 4.4: active hold countdown timer for timed exercises. */
    val holdTimer: HoldTimerState? = null,
    /** Plan 04 Task 4.4: epoch millis when the first set/hold was started (UI ticks elapsed time). */
    val sessionStartedAtMillis: Long? = null,
    /** When the last rest or hold ran out — the screen vibrates / chimes once for it. */
    val restOverAtMillis: Long? = null,
    /** Settings › Workout sessions. */
    val restTimerOn: Boolean = true,
    val restVibrates: Boolean = true,
    val restSoundOn: Boolean = false,
    val defaultRestSec: Int = StrengthWorkout.DEFAULT_REST_SEC,
    val restStepSec: Int = 15,
    val finishOpen: Boolean = false,
    val videoDoneOpen: Boolean = false,
    /** Plan 01: manual recording link picker for this planned session (same day ±1 day). */
    val linkPickerOpen: Boolean = false,
    val nearbyActivities: List<ActivitySummary> = emptyList(),
    val message: UiMessage? = null,
) {
    val status: PlannedStatus? get() = session?.status

    /** True for an ad-hoc freestyle workout created without a template (`sessionRowsJson != null`, `workoutId == null`). */
    val isFreestyle: Boolean get() = session != null && session.workoutId == null && session.sessionRowsJson != null

    /** True when the user made mid-session adaptations that differ from the template workout. */
    val divergedFromTemplate: Boolean get() = workout != null && session?.sessionRowsJson != null

    /** A workout with sets to tick: strength/mobility template, adapted session, or freestyle session (not a video). */
    val hasSets: Boolean
        get() = when {
            workout?.isVideo == true -> false
            isFreestyle -> true
            cards.isNotEmpty() -> true
            workout != null && workout.exercises.isNotEmpty() -> true
            else -> false
        }

    /** Ticking and editing are open while the session is still planned. */
    val canTick: Boolean get() = hasSets && status == PlannedStatus.PLANNED

    val progress: Pair<Int, Int> get() = sessionProgress(cards)

    /** Suggested duration (min) for Finish sheet: live elapsed minutes if ≥2 min, else planned/estimated. */
    fun suggestedDurationMin(nowMillis: Long): Int {
        val elapsedSec = sessionStartedAtMillis?.let { ((nowMillis - it) / 1000L).coerceAtLeast(0L) }
        val elapsedMin = elapsedSec?.takeIf { it >= 120L }?.let { ceil(it / 60.0).toInt() }
        if (elapsedMin != null) return elapsedMin
        val planned = session?.targetDurationMin ?: workout?.estimatedMinutes ?: 45
        return sessionMinutes(cards, planned)
    }
}

/**
 * Backs [SessionScreen] (PLAN §P30 + Plan 04): live strength tracking with mid-session adaptations,
 * structured supersets, timed hold countdown timer, stopwatch, in-session history, and PR detection.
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
    private val levels = MutableStateFlow<Pair<String, Map<String, ExercisePrescription>>?>(null)
    private var priorLogsByExercise: Map<String, List<StrengthSetLog>> = emptyMap()
    private var pendingFinish = openFinish && handle.get<Boolean>(KEY_FINISH_SHOWN) != true
    private var restJob: Job? = null
    private var holdJob: Job? = null

    init {
        val session = planRepo.observeSession(sessionId)
        val workout = session.map { it?.workoutId }.distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(null) else strengthRepo.observe(id) }
        combine(session, workout, strengthRepo.observeSetLogsOfPlannedSession(sessionId), overrides, levels) { s, w, logs, changed, lv ->
            val effectiveRows = effectiveRowsOf(s, w)
            val rowsKey = rowsSignature(effectiveRows, w?.place)
            val prescriptions = lv?.takeIf { it.first == rowsKey }?.second.orEmpty()
            Snapshot(s, w, effectiveRows, rowsKey, logs, changed, prescriptions)
        }.onEach { snap ->
            if (snap.effectiveRows.isNotEmpty() && levels.value?.first != snap.rowsKey) {
                loadLevelsAndHistory(snap.effectiveRows, snap.rowsKey, snap.workout?.place)
            }
            val builtCards = if (snap.effectiveRows.isNotEmpty()) {
                sessionCardsFromRows(snap.effectiveRows, snap.logs, snap.prescriptions, snap.overrides)
            } else {
                emptyList()
            }
            _state.update {
                it.copy(
                    isLoading = false,
                    session = snap.session,
                    gone = it.gone || (snap.session == null),
                    workout = snap.workout,
                    cards = builtCards,
                    prescriptions = snap.prescriptions,
                )
            }
            // Record start timestamp if sets were already ticked in this session.
            val existingStart = handle.get<Long>(KEY_STARTED_AT)
                ?: snap.logs.minOfOrNull { it.completedAtMillis }?.also { handle[KEY_STARTED_AT] = it }
            if (existingStart != null && _state.value.sessionStartedAtMillis != existingStart) {
                _state.update { it.copy(sessionStartedAtMillis = existingStart) }
            }
            openFinishOnce()
        }.launchIn(viewModelScope)

        profileRepo.observeProfile()
            .onEach { profile ->
                val equipment = EquipmentSetCodec.decode(profile?.availableEquipmentJson)
                val today = clock.today()
                val health = healthRepo
                val activities = activityRepo
                val model = if (health != null && activities != null) {
                    resolveHrZoneModel(profile, today.toEpochDays(), health, activities)
                } else {
                    lightweightHrZoneModel(profile, today)
                }
                _state.update { it.copy(hrZoneModel = model, myEquipment = equipment) }
            }
            .launchIn(viewModelScope)

        settings?.settings
            ?.distinctUntilChanged()
            ?.onEach { appSettings ->
                _state.update {
                    it.copy(
                        restTimerOn = appSettings.restTimerEnabled,
                        restVibrates = appSettings.restTimerVibrates,
                        restSoundOn = appSettings.restTimerSound,
                        defaultRestSec = appSettings.defaultRestSec.coerceIn(15, 600),
                        restStepSec = appSettings.restStepSec.coerceIn(5, 60),
                    )
                }
                if (!appSettings.restTimerEnabled) skipRest()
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
        val effectiveRows: List<StrengthWorkoutExercise>,
        val rowsKey: String,
        val logs: List<StrengthSetLog>,
        val overrides: Map<String, SetNumbers>,
        val prescriptions: Map<String, ExercisePrescription>,
    )

    private fun effectiveRowsOf(session: PlannedSession?, workout: StrengthWorkout?): List<StrengthWorkoutExercise> {
        if (session == null) return emptyList()
        val decoded = SessionRowsCodec.decode(session.sessionRowsJson, workout?.id ?: 0L)
        if (decoded != null) return decoded
        return workout?.exercises.orEmpty()
    }

    private fun rowsSignature(rows: List<StrengthWorkoutExercise>, place: TrainingPlace?): String =
        "${place?.name.orEmpty()}|" + rows.joinToString(",") { it.exerciseId }

    /** Loads prescriptions, ladders, and "Last time" history for all exercises in the session. */
    private fun loadLevelsAndHistory(
        rows: List<StrengthWorkoutExercise>,
        rowsKey: String,
        place: TrainingPlace?,
    ) {
        levels.value = rowsKey to emptyMap()
        viewModelScope.launch {
            val weight = bodyWeightKg()
            val exerciseIds = rows.map { it.exerciseId }.distinct()
            val exercises = exerciseIds.mapNotNull { ExerciseRegistry.byId(it) }
            val prescriptions = exercises.associate { it.id to strengthRepo.prescriptionFor(it, weight, place) }
            val ladders = exercises.mapNotNull { e -> strengthRepo.ladderFor(e, place)?.let { e.id to it } }.toMap()

            val lastMap = mutableMapOf<String, String>()
            val priorMap = mutableMapOf<String, List<StrengthSetLog>>()
            for (exId in exerciseIds) {
                val recent = strengthRepo.getRecentSetLogs(exId, HISTORY_ROW_LIMIT)
                val prior = recent.filter { it.plannedSessionId != sessionId && !it.isWarmup }
                priorMap[exId] = prior
                val stats = StrengthHistoryEngine.summarize(exId, prior)
                stats.lastSession?.let { last ->
                    val perHand = ProgressionDefaults.isPerHand(exId)
                    val setsText = StrengthHistoryEngine.formatSessionSets(last.sets, perHand)
                    val fb = last.feedback?.let { " · ${feedbackShort(it)}" }.orEmpty()
                    if (setsText.isNotBlank()) lastMap[exId] = setsText + fb
                }
            }
            priorLogsByExercise = priorMap
            _state.update { it.copy(ladders = ladders, lastTimeByExercise = lastMap) }
            levels.value = rowsKey to prescriptions
        }
    }

    private fun feedbackShort(fb: Feedback): String = when (fb) {
        Feedback.TOO_EASY -> "Too easy"
        Feedback.EASY -> "Easy"
        Feedback.HARD -> "Hard"
        Feedback.TOO_HARD -> "Too hard"
    }

    private fun openFinishOnce() {
        val s = _state.value
        if (!pendingFinish || s.isLoading || s.session == null) return
        if (s.session.workoutId != null && s.workout == null) return
        pendingFinish = false
        handle[KEY_FINISH_SHOWN] = true
        if (s.status != PlannedStatus.PLANNED) return
        when {
            s.workout?.isVideo == true -> _state.update { it.copy(videoDoneOpen = true) }
            s.hasSets -> _state.update { it.copy(finishOpen = true) }
            else -> markDone()
        }
    }

    // ---- Stopwatch (Plan 04 Task 4.4) -----------------------------------------------------------

    private fun markSessionStarted() {
        val start = handle.get<Long>(KEY_STARTED_AT) ?: clock.millis().also { handle[KEY_STARTED_AT] = it }
        _state.update { it.copy(sessionStartedAtMillis = start) }
    }

    fun currentMillis(): Long = clock.millis()

    // ---- Mid-session adaptations (Plan 04 Task 4.2, non-destructive) ----------------------------

    private fun mutateSessionRows(transform: (List<StrengthWorkoutExercise>) -> List<StrengthWorkoutExercise>) {
        val s = _state.value
        val session = s.session ?: return
        if (session.status != PlannedStatus.PLANNED) return
        val currentRows = effectiveRowsOf(session, s.workout)
        val nextRows = transform(currentRows).mapIndexed { index, row -> row.copy(orderIndex = index) }
        val encoded = SessionRowsCodec.encode(nextRows)
        viewModelScope.launch {
            planRepo.upsertSession(session.copy(sessionRowsJson = encoded, updatedAtMillis = clock.millis()))
        }
    }

    /** Appends 1 extra set to the card at [cardIndex] for today's session only. */
    fun addSet(cardIndex: Int) {
        mutateSessionRows { rows ->
            rows.mapIndexed { idx, row -> if (idx == cardIndex) row.copy(sets = row.sets + 1) else row }
        }
    }

    /** Removes the last unticked set from [cardIndex] (keeps at least 1 set). */
    fun removeSet(cardIndex: Int) {
        val card = _state.value.cards.getOrNull(cardIndex) ?: return
        if (card.row.sets <= 1) return
        val lastSet = card.sets.lastOrNull()
        if (lastSet?.ticked == true) return
        mutateSessionRows { rows ->
            rows.mapIndexed { idx, row -> if (idx == cardIndex) row.copy(sets = (row.sets - 1).coerceAtLeast(1)) else row }
        }
    }

    /** Toggles warm-up flag on [cardIndex] for today's session only. */
    fun toggleWarmup(cardIndex: Int) {
        mutateSessionRows { rows ->
            rows.mapIndexed { idx, row -> if (idx == cardIndex) row.copy(isWarmup = !row.isWarmup) else row }
        }
    }

    /** Swaps the exercise at [cardIndex] for [replacementExerciseId] for today's session only. */
    fun swapExercise(cardIndex: Int, replacementExerciseId: String) {
        val replacement = ExerciseRegistry.byId(replacementExerciseId) ?: return
        viewModelScope.launch {
            val place = _state.value.workout?.place
            val pres = strengthRepo.prescriptionFor(replacement, bodyWeightKg(), place)
            mutateSessionRows { rows ->
                rows.mapIndexed { idx, row ->
                    if (idx != cardIndex) {
                        row
                    } else {
                        row.copy(
                            exerciseId = replacement.id,
                            reps = if (replacement.isTimed) null else (pres.reps ?: row.reps ?: 10),
                            seconds = if (replacement.isTimed) (pres.seconds ?: row.seconds ?: 30) else null,
                            loadKg = if (replacement.isBodyweightOnly) null else pres.loadKg,
                            isBodyweight = replacement.isBodyweightOnly,
                        )
                    }
                }
            }
        }
    }

    /** Appends [exerciseId] as a new row to today's session (for mid-session add or freestyle). */
    fun addExerciseToSession(exerciseId: String) {
        val exercise = ExerciseRegistry.byId(exerciseId) ?: return
        viewModelScope.launch {
            val place = _state.value.workout?.place
            val pres = strengthRepo.prescriptionFor(exercise, bodyWeightKg(), place)
            val newRow = StrengthWorkoutExercise(
                id = 0L,
                workoutId = _state.value.workout?.id ?: 0L,
                orderIndex = _state.value.cards.size,
                exerciseId = exercise.id,
                sets = 3,
                reps = if (exercise.isTimed) null else (pres.reps ?: 10),
                seconds = if (exercise.isTimed) (pres.seconds ?: 30) else null,
                loadKg = if (exercise.isBodyweightOnly) null else pres.loadKg,
                isBodyweight = exercise.isBodyweightOnly,
                restSec = null,
            )
            mutateSessionRows { rows -> rows + newRow }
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
                markSessionStarted()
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
            markSessionStarted()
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
                strengthRepo.upsertSetLog(
                    logged.copy(reps = numbers.reps, seconds = numbers.seconds, loadKg = numbers.loadKg, rpe = numbers.rpe),
                )
            } else {
                markSessionStarted()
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
            rpe = numbers.rpe,
            completedAtMillis = clock.millis(),
            feedback = rated,
            isWarmup = card.isWarmup,
        )
    }

    // ---- Timed-exercise hold countdown timer (Plan 04 Task 4.4) ---------------------------------

    /** Starts a countdown timer for a timed [set] (bilateral or unilateral Left → Switch → Right). */
    fun startHoldTimer(card: SessionCard, set: SessionSet, includeLeadIn: Boolean = true) {
        if (!_state.value.canTick) return
        val holdSec = set.shown.seconds?.takeIf { it > 0 } ?: return
        val unilateral = ExerciseRegistry.byId(card.exerciseId)?.unilateral == true
        markSessionStarted()
        skipRest()
        holdJob?.cancel()

        val stages = buildList {
            if (includeLeadIn) add(HoldPhase.GET_READY to HOLD_LEAD_IN_SEC)
            if (unilateral) {
                add(HoldPhase.LEFT to holdSec)
                add(HoldPhase.SWITCH to HOLD_SWITCH_SEC)
                add(HoldPhase.RIGHT to holdSec)
            } else {
                add(HoldPhase.HOLD to holdSec)
            }
        }

        holdJob = viewModelScope.launch {
            for ((phase, duration) in stages) {
                var remaining = duration
                while (remaining > 0) {
                    _state.update {
                        it.copy(
                            holdTimer = HoldTimerState(
                                cardIndex = card.index,
                                setNumber = set.number,
                                phase = phase,
                                remainingSec = remaining,
                                totalSec = duration,
                                paused = false,
                            ),
                        )
                    }
                    delay(1_000L)
                    while (_state.value.holdTimer?.paused == true) {
                        delay(200L)
                    }
                    remaining--
                }
            }
            _state.update { it.copy(holdTimer = null, restOverAtMillis = clock.millis()) }
            // Auto-tick the set if still unticked, then trigger rest timer.
            val freshCard = _state.value.cards.getOrNull(card.index)
            val freshSet = freshCard?.sets?.getOrNull(set.number)
            if (freshCard != null && freshSet != null && !freshSet.ticked) {
                strengthRepo.upsertSetLog(newLog(freshCard, freshSet, freshSet.planned))
                startRest(freshCard)
            }
        }
    }

    fun toggleHoldPause() {
        _state.update { s ->
            val current = s.holdTimer ?: return@update s
            s.copy(holdTimer = current.copy(paused = !current.paused))
        }
    }

    fun stopHoldTimer() {
        holdJob?.cancel()
        holdJob = null
        _state.update { it.copy(holdTimer = null) }
    }

    // ---- rest timer ------------------------------------------------------------------------

    private fun startRest(card: SessionCard) {
        val s = _state.value
        if (!s.restTimerOn) return
        val seconds = restSecondsAfter(card, s.cards, s.defaultRestSec) ?: return
        val end = clock.millis() + seconds * 1000L
        handle[KEY_REST_END] = end
        handle[KEY_REST_TOTAL] = seconds
        runRest(end, seconds)
    }

    /** Adds [seconds] (defaulting to configured `restStepSec`) to the running rest timer. */
    fun addRest(seconds: Int? = null) {
        val step = seconds ?: _state.value.restStepSec
        val end = (handle.get<Long>(KEY_REST_END) ?: return) + step * 1000L
        val total = (handle.get<Int>(KEY_REST_TOTAL) ?: 0) + step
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

    /** True once per finished rest/hold alert, returning `(shouldVibrate, shouldChime)`. */
    fun takeTimerAlert(): Pair<Boolean, Boolean> {
        val at = _state.value.restOverAtMillis ?: return false to false
        _state.update { it.copy(restOverAtMillis = null) }
        val fresh = clock.millis() - at < REST_BUZZ_WINDOW_MILLIS
        if (!fresh) return false to false
        return _state.value.restVibrates to _state.value.restSoundOn
    }

    /** Backwards-compatible wrapper for existing tests/callers. */
    fun takeRestOver(): Boolean = takeTimerAlert().first

    /** The same switches as Settings › Workout sessions, from the session's menu. */
    fun setRestTimer(on: Boolean) {
        viewModelScope.launch { settings?.update { it.copy(restTimerEnabled = on) } }
    }

    fun setRestVibration(on: Boolean) {
        viewModelScope.launch { settings?.update { it.copy(restTimerVibrates = on) } }
    }

    fun setRestSound(on: Boolean) {
        viewModelScope.launch { settings?.update { it.copy(restTimerSound = on) } }
    }

    // ---- finishing -------------------------------------------------------------------------

    fun openFinishSheet() = _state.update { it.copy(finishOpen = true) }

    fun closeFinishSheet() = _state.update { it.copy(finishOpen = false) }

    /** Backwards-compatible Finish overload for existing tests. */
    fun finish(chosen: Map<String, Feedback>, logUnticked: Boolean) =
        finish(SessionFinishOptions(chosenFeedback = chosen, logUnticked = logUnticked))

    /**
     * Finish (P30 + Plan 04): logs unticked sets if asked, writes ratings, advances levels,
     * optionally updates the workout template or saves a freestyle template, celebrates any PRs,
     * and marks the session completed with the chosen duration.
     */
    fun finish(options: SessionFinishOptions) {
        val s = _state.value
        val session = s.session ?: return
        _state.update { it.copy(finishOpen = false) }
        skipRest()
        stopHoldTimer()
        viewModelScope.launch {
            val plan = finishPlan(s.cards, options.chosenFeedback, options.logUnticked, session.day, sessionId, clock.millis())
            var success = UiMessage.of(Res.string.training_session_marked_done)

            // Optional opt-in template update when mid-session adaptations diverged.
            if (options.updateWorkoutTemplate && s.workout != null && session.sessionRowsJson != null) {
                val adaptedRows = effectiveRowsOf(session, s.workout)
                if (adaptedRows.isNotEmpty()) {
                    strengthRepo.upsertWorkout(
                        s.workout.copy(
                            exercises = adaptedRows.mapIndexed { idx, row -> row.copy(id = 0L, workoutId = s.workout.id, orderIndex = idx) },
                            updatedAtMillis = clock.millis(),
                        ),
                    )
                }
            }

            // Optional save freestyle session as reusable workout template.
            if (options.saveFreestyleTemplateName != null && s.isFreestyle && s.cards.isNotEmpty()) {
                val now = clock.millis()
                val newWorkout = StrengthWorkout(
                    id = 0L,
                    name = options.saveFreestyleTemplateName,
                    kind = StrengthWorkoutKind.FULL,
                    exercises = s.cards.mapIndexed { idx, card -> card.row.copy(id = 0L, workoutId = 0L, orderIndex = idx) },
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
                strengthRepo.upsertWorkout(newWorkout)
            }

            if (plan.feedback.isNotEmpty()) {
                val outcome = strengthRepo.finishSession(sessionId, plan.extra, plan.feedback, s.workout?.place, session.workoutId)
                val newStates = (outcome as? Outcome.Ok)?.value.orEmpty()
                val details = nextTimeDetails(nextTimeRows(s.cards), newStates)
                val prHeadline = detectSessionPrHeadline(s.cards, plan.extra)
                success = when {
                    prHeadline != null -> UiMessage.of(Res.string.session_new_pr_format, prHeadline)
                    details.isNotEmpty() -> UiMessage.of(Res.string.training_next_time_format, details)
                    else -> success
                }
            }

            val sets = videoSessions?.takeIf { s.hasSets }
            if (sets == null) {
                setStatus(PlannedStatus.COMPLETED, success)
            } else {
                val planned = session.targetDurationMin ?: s.workout?.estimatedMinutes ?: DEFAULT_SESSION_MINUTES
                val minutes = options.durationMin ?: sessionMinutes(s.cards, planned)
                val outcome = sets.markSetsDone(sessionId, minutes)
                if (outcome is Outcome.Ok) syncScheduler.requestTargetRecompute()
                message(outcome, success)
            }
        }
    }

    private fun detectSessionPrHeadline(cards: List<SessionCard>, extra: List<StrengthSetLog>): String? {
        val allSessionLogs = cards.flatMap { c -> c.sets.mapNotNull { it.logged } + c.extraLogs } + extra
        val byExercise = allSessionLogs.filterNot { it.isWarmup }.groupBy { it.exerciseId }
        for ((exerciseId, logs) in byExercise) {
            val prior = priorLogsByExercise[exerciseId].orEmpty()
            val prs = StrengthHistoryEngine.detectNewPrs(exerciseId, logs, prior)
            val top = prs.firstOrNull { it.kind == StrengthPrKind.ESTIMATED_1RM }
                ?: prs.firstOrNull { it.kind == StrengthPrKind.HEAVIEST_LOAD }
                ?: prs.firstOrNull { it.kind == StrengthPrKind.HOLD_SECONDS }
                ?: prs.firstOrNull()
            if (top != null) {
                val name = ExerciseRegistry.byId(exerciseId)?.name ?: exerciseId
                val metric = when (top.kind) {
                    StrengthPrKind.HEAVIEST_LOAD -> "${formatLoadKg(top.value)} kg"
                    StrengthPrKind.ESTIMATED_1RM -> "${fmtDecimal(top.value, 1)} kg est. 1RM"
                    StrengthPrKind.SESSION_VOLUME -> "${fmtDecimal(top.value, 0)} kg volume"
                    StrengthPrKind.HOLD_SECONDS -> "${top.value.toInt()} s hold"
                }
                return "$name $metric"
            }
        }
        return null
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
        stopHoldTimer()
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
        stopHoldTimer()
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
        const val KEY_STARTED_AT = "session_started_at"
        const val REST_TICK_MILLIS = 250L
        const val REST_BUZZ_WINDOW_MILLIS = 5_000L
        const val HOLD_LEAD_IN_SEC = 3
        const val HOLD_SWITCH_SEC = 5
        const val HISTORY_ROW_LIMIT = 80
        const val DEFAULT_SESSION_MINUTES = 45

        fun decodeOverrides(json: String?): Map<String, SetNumbers> =
            json?.let { runCatching { Json.decodeFromString<Map<String, SetNumbers>>(it) }.getOrNull() }.orEmpty()
    }
}
