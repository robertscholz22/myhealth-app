package com.myhealth.data.ai

import com.myhealth.domain.engine.strength.EquipmentWeightsCodec
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.model.UserExercise
import com.myhealth.domain.share.SharePlanner
import com.myhealth.domain.share.ShareKind
import com.myhealth.data.db.dao.AiDao
import com.myhealth.data.db.entity.AiChangeEntity
import com.myhealth.data.db.entity.AiConfigEntity
import com.myhealth.data.db.entity.AiLinkEntity
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.todayEpochDay
import com.myhealth.domain.ai.AiBodyDto
import com.myhealth.domain.ai.AiConnection
import com.myhealth.domain.ai.AiDataGroup
import com.myhealth.domain.ai.AiDecision
import com.myhealth.domain.ai.AiHrZoneDto
import com.myhealth.domain.ai.AiKind
import com.myhealth.domain.ai.AiLink
import com.myhealth.domain.ai.AiLocalState
import com.myhealth.domain.ai.AiMuscleLoadEntry
import com.myhealth.domain.ai.AiNutritionInput
import com.myhealth.domain.ai.AiOp
import com.myhealth.domain.ai.AiOpPlanner
import com.myhealth.domain.ai.AiPrDto
import com.myhealth.domain.ai.AiSetup
import com.myhealth.domain.ai.AiSleepNightDto
import com.myhealth.domain.ai.AiSnapshot
import com.myhealth.domain.ai.AiSnapshotBuilder
import com.myhealth.domain.ai.AiSnapshotInput
import com.myhealth.domain.ai.AiStep
import com.myhealth.domain.ai.AiWellnessDto
import com.myhealth.domain.engine.bike.BikeDefaults
import com.myhealth.domain.engine.bike.FtpEstimator
import com.myhealth.domain.engine.load.HrBounds
import com.myhealth.domain.engine.load.HrZoneModel
import com.myhealth.domain.engine.running.RiegelPredictor
import com.myhealth.domain.engine.running.VdotCalculator
import com.myhealth.domain.engine.strength.EquipmentSetCodec
import com.myhealth.domain.engine.strength.ExerciseLibrary
import com.myhealth.domain.engine.strength.MuscleLoadEngine
import com.myhealth.domain.engine.strength.MuscleLoadInput
import com.myhealth.domain.engine.strength.MuscleSession
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.RideBestKind
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.AiArrivalBanner
import com.myhealth.domain.repository.AiChange
import com.myhealth.domain.repository.AiChangeResult
import com.myhealth.domain.repository.AiPairingCode
import com.myhealth.domain.repository.AiPlanningRepository
import com.myhealth.domain.repository.AiRelayStatus
import com.myhealth.domain.repository.AiSyncResult
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.LoadRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.QuickAddInput
import com.myhealth.domain.repository.RideBestRepository
import com.myhealth.domain.repository.RunningBestRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.UserExerciseRepository
import com.myhealth.domain.repository.WellnessRepository
import com.myhealth.domain.util.AppError
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/** The content repositories the AI reads from and writes through. */
class AiContent(
    val exercises: UserExerciseRepository,
    val workouts: StrengthRepository,
    val plan: PlanRepository,
    val profile: ProfileRepository,
    val goals: GoalRepository,
    val calendar: CalendarRepository,
    val activities: ActivityRepository,
    val load: LoadRepository,
    val body: BodyRepository,
    val health: HealthRepository,
    val cycle: CycleRepository,
    /** P27: exercises a family member shares are read-only for the AI as on the screens. */
    val share: com.myhealth.domain.repository.ShareRepository? = null,
    /** Plan 07: optional nutrition, wellness, and PR repositories for richer AI coaching. */
    val nutrition: NutritionRepository? = null,
    val meals: MealRepository? = null,
    val ingredients: IngredientRepository? = null,
    val wellness: WellnessRepository? = null,
    val runningBests: RunningBestRepository? = null,
    val rideBests: RideBestRepository? = null,
)

/**
 * P28: the phone's side of AI planning. A sync pulls the AI's ops from the relay, decides each one
 * with [AiOpPlanner] against the current local state, applies it through the repositories, logs it
 * (with what it replaced, for Undo), acks the results and pushes a fresh snapshot.
 */
class AiSyncService(
    private val dao: AiDao,
    private val content: AiContent,
    private val clock: PlatformClock,
    private val relay: RelayClient = RelayClient(),
) : AiPlanningRepository {

    private val mutex = Mutex()
    private val _arrivalBanner = MutableStateFlow<AiArrivalBanner?>(null)

    override val setup: Flow<AiSetup?> = dao.observeConfig().map { it?.toSetup() }

    override val arrivalBanner: Flow<AiArrivalBanner?> = _arrivalBanner.asStateFlow()

    override suspend fun dismissArrivalBanner() {
        _arrivalBanner.value = null
    }

    override val changes: Flow<List<AiChange>> = dao.observeChanges(CHANGE_LOG_LIMIT).map { rows ->
        rows.map { r ->
            AiChange(
                id = r.id, batchId = r.batchId, opId = r.opId, summary = r.summary,
                result = AiChangeResult.valueOf(r.result), reason = r.reason, appliedAtMillis = r.appliedAtMillis,
            )
        }
    }

    override val createdByAi: Flow<Set<String>> =
        dao.observeLinks().map { links -> links.mapTo(mutableSetOf()) { "${it.kind}:${it.localKey}" } }

    // --- connection -------------------------------------------------------------------------------

    override suspend fun connect(connection: AiConnection, groups: Set<AiDataGroup>): Outcome<Unit> = mutex.withLock {
        val url = connection.relayUrl.trimEnd('/')
        when (val r = relay.register(url, connection.registrationKey)) {
            is Outcome.Err -> return@withLock Outcome.Err(r.error)
            is Outcome.Ok -> dao.upsertConfig(
                AiConfigEntity(
                    relayUrl = url, spaceId = r.value.spaceId, spaceToken = r.value.spaceToken,
                    groups = (groups + AiDataGroup.BASICS).joinToString(",") { it.name }, connectedAtMillis = clock.millis(),
                ),
            )
        }
        syncLocked()
        Outcome.Ok(Unit)
    }

    override suspend fun setGroups(groups: Set<AiDataGroup>): Outcome<Unit> = mutex.withLock {
        val config = dao.getConfig() ?: return@withLock notConnected()
        dao.upsertConfig(config.copy(groups = (groups + AiDataGroup.BASICS).joinToString(",") { it.name }))
        pushSnapshot(dao.getConfig()!!)
    }

    override suspend fun disconnect(): Outcome<Unit> = mutex.withLock {
        val config = dao.getConfig() ?: return@withLock Outcome.Ok(Unit)
        // Best effort: an offline phone still disconnects; the relay space then just goes stale.
        relay.deleteSpace(config.relayUrl, config.spaceToken)
        dao.deleteConfig()
        dao.deleteLinks()
        dao.deleteChanges()
        Outcome.Ok(Unit)
    }

    override suspend fun pairingCode(): Outcome<AiPairingCode> {
        val config = dao.getConfig() ?: return notConnected()
        return when (val r = relay.pairing(config.relayUrl, config.spaceToken)) {
            is Outcome.Err -> r
            is Outcome.Ok -> Outcome.Ok(AiPairingCode(r.value.code, clock.millis() + r.value.expiresInSec * 1000L))
        }
    }

    override suspend fun relayStatus(): Outcome<AiRelayStatus> {
        val config = dao.getConfig() ?: return notConnected()
        return when (val r = relay.status(config.relayUrl, config.spaceToken)) {
            is Outcome.Err -> r
            is Outcome.Ok -> Outcome.Ok(AiRelayStatus(r.value.pending, r.value.connectors, r.value.snapshotAt))
        }
    }

    // --- sync -------------------------------------------------------------------------------------

    override suspend fun sync(): Outcome<AiSyncResult> = mutex.withLock { syncLocked() }

    override suspend fun syncIfDue(minIntervalMillis: Long): Outcome<AiSyncResult?> = mutex.withLock {
        val config = dao.getConfig() ?: return@withLock Outcome.Ok(null)
        val last = config.lastSyncAtMillis ?: 0L
        if (clock.millis() - last < minIntervalMillis) return@withLock Outcome.Ok(null)
        when (val r = syncLocked()) {
            is Outcome.Ok -> Outcome.Ok(r.value)
            is Outcome.Err -> r
        }
    }

    private suspend fun syncLocked(): Outcome<AiSyncResult> {
        val config = dao.getConfig() ?: return notConnected()
        val pulled = when (val r = relay.pullOps(config.relayUrl, config.spaceToken)) {
            is Outcome.Err -> return failed(config, r.error)
            is Outcome.Ok -> r.value
        }
        val now = clock.millis()
        val batchId = "b$now"
        var state = localState()
        val acks = mutableListOf<RelayClient.AckResult>()
        var applied = 0
        var rejected = 0
        for (p in pulled) {
            val earlier = dao.getChange(p.opId)
            if (earlier != null) {
                // Applied or rejected before, but the ack got lost: report the same result again.
                acks += ack(p.opId, earlier.result != AiChangeResult.REJECTED.name, earlier.reason)
                continue
            }
            val op = AiOp.decode(p.op)
            if (op == null) {
                val reason = "This change needs a newer MyHealth version."
                log(batchId, p.opId, "unknown", AiChangeResult.REJECTED, "Unknown change", reason, now)
                acks += ack(p.opId, false, reason)
                rejected++
                continue
            }
            when (val d = AiOpPlanner.plan(op, state, now)) {
                is AiDecision.Reject -> {
                    log(batchId, op.opId, op.typeName(), AiChangeResult.REJECTED, rejectedSummary(op), d.reason, now)
                    acks += ack(op.opId, false, d.reason)
                    rejected++
                }
                AiDecision.AlreadyApplied -> acks += ack(op.opId, true, null)
                is AiDecision.Apply -> when (val r = apply(d.step, state, now)) {
                    is Outcome.Err -> {
                        val reason = "The phone could not save this change (${r.error.describe()})."
                        log(batchId, op.opId, op.typeName(), AiChangeResult.REJECTED, rejectedSummary(op), reason, now)
                        acks += ack(op.opId, false, reason)
                        rejected++
                    }
                    is Outcome.Ok -> {
                        val done = r.value
                        state = done.state
                        dao.insertChange(
                            AiChangeEntity(
                                batchId = batchId, opId = op.opId, type = op.typeName(), result = AiChangeResult.APPLIED.name,
                                summary = done.summary, kind = done.undo.kind, localKey = done.undo.localKey,
                                beforeJson = AiUndo.encode(done.undo), appliedAtMillis = now,
                            ),
                        )
                        // P29: loads the phone rounded reach the AI through get_sync_status.
                        acks += ack(op.opId, true, done.note)
                        applied++
                    }
                }
            }
        }
        relay.ack(config.relayUrl, config.spaceToken, acks).let { if (it is Outcome.Err) return failed(config, it.error) }
        pushSnapshot(config).let { if (it is Outcome.Err) return it }
        if (applied > 0) {
            _arrivalBanner.value = AiArrivalBanner(batchId = batchId, appliedCount = applied, appliedAtMillis = now)
        }
        return Outcome.Ok(AiSyncResult(applied, rejected, batchId.takeIf { applied + rejected > 0 }))
    }

    private suspend fun pushSnapshot(config: AiConfigEntity): Outcome<Unit> {
        val snapshot = buildSnapshot(config)
        val json = AiSnapshot.JSON.encodeToString(AiSnapshot.serializer(), snapshot)
        return when (val r = relay.putSnapshot(config.relayUrl, config.spaceToken, json)) {
            is Outcome.Err -> failed(config, r.error)
            is Outcome.Ok -> {
                dao.upsertConfig(config.copy(lastSyncAtMillis = clock.millis(), lastError = null))
                Outcome.Ok(Unit)
            }
        }
    }

    private suspend fun failed(config: AiConfigEntity, error: AppError): Outcome.Err {
        val text = if (error is AppError.Network && error.code == 401) {
            "The relay no longer knows this phone. Disconnect, then connect again."
        } else {
            error.describe()
        }
        dao.getConfig()?.let { dao.upsertConfig(it.copy(lastError = text)) } ?: Unit
        return Outcome.Err(error)
    }

    // --- applying ---------------------------------------------------------------------------------

    private class Applied(val state: AiLocalState, val summary: String, val undo: AiUndo, val note: String? = null)

    private suspend fun apply(step: AiStep, state: AiLocalState, now: Long): Outcome<Applied> {
        fun linked(aiId: String, kind: AiKind, key: String) = state.copy(links = state.links + AiLink(aiId, kind, key, now))
        return when (step) {
            is AiStep.InsertExercise -> content.exercises.upsert(step.exercise).then {
                val id = step.exercise.exercise.id
                link(step.aiId, AiKind.EXERCISE, id, now)
                Applied(
                    linked(step.aiId, AiKind.EXERCISE, id).copy(library = ExerciseLibrary(state.library.userExercises + step.exercise)),
                    "New exercise: ${step.exercise.exercise.name}", AiUndo.Created(AiKind.EXERCISE.name, id),
                )
            }
            is AiStep.ReplaceExercise -> content.exercises.upsert(step.after).then {
                Applied(
                    state.copy(library = ExerciseLibrary(state.library.userExercises.map { if (it.exercise.id == step.after.exercise.id) step.after else it })),
                    "Changed exercise: ${step.after.exercise.name}" + changes(step.before, step.after),
                    AiUndo.ExerciseBefore(ExerciseJson.of(step.before)),
                )
            }
            is AiStep.PutEquipment -> {
                val profile = content.profile.getProfile()
                    ?: return Outcome.Err(AppError.Validation("profile", "No profile yet"))
                val all = step.after.containsAll(Equipment.entries)
                content.profile.upsert(profile.copy(availableEquipmentJson = if (all) null else EquipmentSetCodec.encode(step.after))).then {
                    Applied(
                        state.copy(equipment = step.after),
                        "My equipment: ${step.after.sortedBy { it.ordinal }.joinToString { it.label() }}",
                        AiUndo.EquipmentBefore(profile.availableEquipmentJson),
                    )
                }
            }
            is AiStep.PutWeights -> {
                val profile = content.profile.getProfile()
                    ?: return Outcome.Err(AppError.Validation("profile", "No profile yet"))
                content.profile.upsert(profile.copy(equipmentWeightsJson = EquipmentWeightsCodec.encode(step.after))).then {
                    Applied(
                        state.copy(weights = step.after),
                        "My weights (${step.place.name.lowercase()}): ${weightsSummary(step.after.at(step.place))}",
                        AiUndo.WeightsBefore(profile.equipmentWeightsJson),
                    )
                }
            }
            is AiStep.InsertWorkout -> content.workouts.upsertWorkout(step.workout).then { id ->
                link(step.aiId, AiKind.WORKOUT, id.toString(), now)
                val saved = content.workouts.getById(id) ?: step.workout.copy(id = id)
                Applied(
                    linked(step.aiId, AiKind.WORKOUT, id.toString()).copy(workouts = state.workouts + (id to saved)),
                    (if (step.workout.videoUrl != null) "New video workout: " else "New workout: ") + step.workout.name + rounded(step.rounded),
                    AiUndo.Created(AiKind.WORKOUT.name, id.toString()),
                    roundedNote(step.rounded),
                )
            }
            is AiStep.ReplaceWorkout -> content.workouts.upsertWorkout(step.after).then {
                Applied(
                    state.copy(workouts = state.workouts + (step.after.id to step.after)),
                    "Changed workout: ${step.after.name}" + rounded(step.rounded), AiUndo.WorkoutBefore(WorkoutJson.of(step.before)),
                    roundedNote(step.rounded),
                )
            }
            is AiStep.RemoveWorkout -> content.workouts.deleteWorkout(step.before.id).then {
                Applied(
                    state.copy(workouts = state.workouts - step.before.id),
                    "Deleted workout: ${step.before.name}", AiUndo.WorkoutBefore(WorkoutJson.of(step.before)),
                )
            }
            is AiStep.InsertSession -> content.plan.upsertSession(step.session).then { id ->
                link(step.aiId, AiKind.SESSION, id.toString(), now)
                Applied(
                    linked(step.aiId, AiKind.SESSION, id.toString()).copy(sessions = state.sessions + (id to step.session.copy(id = id))),
                    "Planned ${step.session.label()}", AiUndo.Created(AiKind.SESSION.name, id.toString()),
                )
            }
            is AiStep.ReplaceSession -> content.plan.upsertSession(step.after).then {
                Applied(
                    state.copy(sessions = state.sessions + (step.after.id to step.after)),
                    "Changed ${step.after.label()}", AiUndo.SessionBefore(SessionJson.of(step.before)),
                )
            }
            is AiStep.RemoveSession -> content.plan.deleteSession(step.before.id).then {
                Applied(
                    state.copy(sessions = state.sessions - step.before.id),
                    "Deleted ${step.before.label()}", AiUndo.SessionBefore(SessionJson.of(step.before)),
                )
            }
            is AiStep.InsertMealTemplate -> {
                val mealsRepo = content.meals
                    ?: return Outcome.Err(AppError.Validation("nutrition", "Nutrition storage is unavailable."))
                mealsRepo.upsertTemplate(step.template).then { id ->
                    link(step.aiId, AiKind.MEAL_TEMPLATE, id.toString(), now)
                    val saved = step.template.copy(id = id)
                    Applied(
                        linked(step.aiId, AiKind.MEAL_TEMPLATE, id.toString()).copy(mealTemplates = state.mealTemplates + (id to saved)),
                        "New meal template: ${step.template.name}",
                        AiUndo.Created(AiKind.MEAL_TEMPLATE.name, id.toString()),
                    )
                }
            }
            is AiStep.InsertMealLog -> {
                val mealsRepo = content.meals
                    ?: return Outcome.Err(AppError.Validation("nutrition", "Nutrition storage is unavailable."))
                val meal = step.meal
                val res = if (meal.templateId != null) {
                    mealsRepo.logTemplate(meal.templateId, meal.day, meal.slot, meal.items.firstOrNull()?.quantity?.takeIf { meal.items.size == 1 } ?: 1.0)
                } else {
                    val item = meal.items.first()
                    mealsRepo.logQuickAdd(
                        day = meal.day,
                        slot = meal.slot,
                        input = QuickAddInput(
                            name = meal.name ?: item.nameSnapshot,
                            kcal = item.kcal,
                            proteinG = item.proteinG,
                            carbsG = item.carbsG,
                            fatG = item.fatG,
                            note = meal.note,
                        ),
                    )
                }
                res.then { id ->
                    link(step.aiId, AiKind.MEAL_LOG, id.toString(), now)
                    Applied(
                        linked(step.aiId, AiKind.MEAL_LOG, id.toString()),
                        "Logged meal: ${meal.name ?: meal.slot.name.lowercase()} on ${LocalDate.fromEpochDays(meal.day.toInt())}",
                        AiUndo.Created(AiKind.MEAL_LOG.name, id.toString()),
                    )
                }
            }
            is AiStep.InsertCalendarEvent -> content.calendar.upsertEvent(step.event).then { id ->
                link(step.aiId, AiKind.EVENT, id.toString(), now)
                Applied(
                    linked(step.aiId, AiKind.EVENT, id.toString()),
                    "Added event: ${step.event.title} on ${LocalDate.fromEpochDays(step.event.startDay.toInt())}",
                    AiUndo.Created(AiKind.EVENT.name, id.toString()),
                )
            }
        }
    }

    private suspend fun link(aiId: String, kind: AiKind, key: String, now: Long) =
        dao.insertLink(AiLinkEntity(aiId = aiId, kind = kind.name, localKey = key, createdAtMillis = now))

    // --- undo -------------------------------------------------------------------------------------

    override suspend fun undo(batchId: String): Outcome<Int> = mutex.withLock {
        val config = dao.getConfig() ?: return@withLock notConnected()
        var undone = 0
        for (change in dao.getBatch(batchId).sortedByDescending { it.id }) {
            if (change.result != AiChangeResult.APPLIED.name) continue
            val undo = change.beforeJson?.let(AiUndo::decode) ?: continue
            if (revert(undo)) {
                dao.setResult(change.id, AiChangeResult.UNDONE.name)
                undone++
            }
        }
        // The relay should see the reverted state; a failed push is retried by the next sync.
        if (undone > 0) {
            if (_arrivalBanner.value?.batchId == batchId) _arrivalBanner.value = null
            pushSnapshot(dao.getConfig() ?: config)
        }
        Outcome.Ok(undone)
    }

    /** Plan 07: undo a single applied change by id, checking dependencies first. */
    override suspend fun undoChange(changeId: Long): Outcome<Boolean> = mutex.withLock {
        val config = dao.getConfig() ?: return@withLock notConnected()
        val change = dao.observeChanges(CHANGE_LOG_LIMIT).first().firstOrNull { it.id == changeId }
            ?: return@withLock Outcome.Ok(false)
        if (change.result != AiChangeResult.APPLIED.name) return@withLock Outcome.Ok(false)
        val undo = change.beforeJson?.let(AiUndo::decode) ?: return@withLock Outcome.Ok(false)

        // Dependency check: refuse undoing a created workout while an open planned session still references it.
        if (undo is AiUndo.Created && undo.kind == AiKind.WORKOUT.name) {
            val workoutId = undo.localKey.toLongOrNull()
            if (workoutId != null) {
                val today = clock.todayEpochDay()
                val sessions = content.plan.getSessions(today - AiSnapshotBuilder.DAYS_BACK, today + AiOpPlanner.MAX_DAYS_AHEAD)
                if (sessions.any { it.workoutId == workoutId && it.isOpen() }) {
                    return@withLock Outcome.Err(
                        AppError.Validation("undo", "A planned session still uses this workout — undo that session first."),
                    )
                }
            }
        }

        if (!revert(undo)) return@withLock Outcome.Ok(false)
        dao.setResult(change.id, AiChangeResult.UNDONE.name)
        pushSnapshot(dao.getConfig() ?: config)
        Outcome.Ok(true)
    }

    /** False when the row has moved on (e.g. the session was done meanwhile) and stays as it is. */
    private suspend fun revert(undo: AiUndo): Boolean = when (undo) {
        is AiUndo.Created -> when (AiKind.valueOf(undo.kind)) {
            AiKind.EXERCISE -> {
                val ok = if (content.exercises.usageCount(undo.localKey) > 0) {
                    content.exercises.setArchived(undo.localKey, true)
                } else {
                    content.exercises.delete(undo.localKey)
                }
                (ok is Outcome.Ok).also { if (it) dao.deleteLink(AiKind.EXERCISE.name, undo.localKey) }
            }
            AiKind.WORKOUT -> (content.workouts.deleteWorkout(undo.localKey.toLong()) is Outcome.Ok)
                .also { if (it) dao.deleteLink(AiKind.WORKOUT.name, undo.localKey) }
            AiKind.SESSION -> {
                val current = content.plan.getSession(undo.localKey.toLong())
                when {
                    current == null -> true.also { dao.deleteLink(AiKind.SESSION.name, undo.localKey) }
                    !current.isOpen() -> false
                    else -> (content.plan.deleteSession(current.id) is Outcome.Ok)
                        .also { if (it) dao.deleteLink(AiKind.SESSION.name, undo.localKey) }
                }
            }
            AiKind.MEAL_TEMPLATE -> {
                val ok = content.meals?.deleteTemplate(undo.localKey.toLong()) is Outcome.Ok
                ok.also { if (it) dao.deleteLink(AiKind.MEAL_TEMPLATE.name, undo.localKey) }
            }
            AiKind.MEAL_LOG -> {
                val ok = content.meals?.deleteLog(undo.localKey.toLong()) is Outcome.Ok
                ok.also { if (it) dao.deleteLink(AiKind.MEAL_LOG.name, undo.localKey) }
            }
            AiKind.EVENT -> {
                val ok = content.calendar.deleteEvent(undo.localKey.toLong()) is Outcome.Ok
                ok.also { if (it) dao.deleteLink(AiKind.EVENT.name, undo.localKey) }
            }
        }
        is AiUndo.ExerciseBefore -> {
            // Only while it still exists; a deleted exercise stays deleted.
            content.exercises.getLibrary().userExercise(undo.exercise.id) != null &&
                content.exercises.upsert(undo.exercise.toModel()) is Outcome.Ok
        }
        is AiUndo.EquipmentBefore -> {
            val profile = content.profile.getProfile()
            profile != null && content.profile.upsert(profile.copy(availableEquipmentJson = undo.json)) is Outcome.Ok
        }
        is AiUndo.WeightsBefore -> {
            val profile = content.profile.getProfile()
            profile != null && content.profile.upsert(profile.copy(equipmentWeightsJson = undo.json)) is Outcome.Ok
        }
        is AiUndo.WorkoutBefore -> content.workouts.upsertWorkout(undo.workout.toModel()) is Outcome.Ok
        is AiUndo.SessionBefore -> {
            val current = content.plan.getSession(undo.session.id)
            if (current != null && !current.isOpen()) false else content.plan.upsertSession(undo.session.toModel()) is Outcome.Ok
        }
    }

    private fun PlannedSession.isOpen() = status == PlannedStatus.PLANNED && linkedActivityId == null

    // --- state and snapshot -----------------------------------------------------------------------

    private suspend fun localState(): AiLocalState {
        val today = clock.todayEpochDay()
        val profile = content.profile.getProfile()
        return AiLocalState(
            today = today,
            library = content.exercises.getLibrary(),
            workouts = content.workouts.observeAll().first().associateBy { it.id },
            sessions = content.plan.getSessions(today - AiSnapshotBuilder.DAYS_BACK, today + AiOpPlanner.MAX_DAYS_AHEAD).associateBy { it.id },
            links = dao.getLinks().map { it.toLink() },
            equipment = EquipmentSetCodec.decode(profile?.availableEquipmentJson) ?: Equipment.entries.toSet(),
            sharedIn = sharedInExercises(),
            weights = EquipmentWeightsCodec.decode(profile?.equipmentWeightsJson),
            mealTemplates = content.meals?.observeTemplates()?.first()?.associateBy { it.id }.orEmpty(),
            ingredients = loadTopIngredients().associateBy { it.id },
        )
    }

    private suspend fun loadTopIngredients(): List<com.myhealth.domain.model.Ingredient> {
        val repo = content.ingredients ?: return emptyList()
        val favs = repo.observeFavorites().first()
        val recent = repo.observeRecent(200).first()
        return (favs + recent).distinctBy { it.id }
    }

    private suspend fun sharedInExercises(): Set<String> {
        val share = content.share ?: return emptySet()
        val me = share.setup.first()?.uid
        return share.links.first().filter { it.kind == ShareKind.EXERCISE && SharePlanner.isReadOnly(it, me) }.mapTo(mutableSetOf()) { it.localKey }
    }

    /** " (muscles, timed)" — which fields an exercise change touched, for the log. */
    private fun changes(before: UserExercise, after: UserExercise): String {
        val a = before.exercise
        val b = after.exercise
        val fields = listOfNotNull(
            "name".takeIf { a.name != b.name },
            "muscles".takeIf { a.primary != b.primary || a.secondary != b.secondary },
            "equipment".takeIf { a.equipment != b.equipment },
            "pattern".takeIf { a.pattern != b.pattern },
            "timed".takeIf { a.isTimed != b.isTimed },
            "one side".takeIf { a.unilateral != b.unilateral },
            "notes".takeIf { before.notes != after.notes },
        )
        return if (fields.isEmpty()) "" else " (${fields.joinToString()})"
    }

    private suspend fun buildSnapshot(config: AiConfigEntity): AiSnapshot {
        val groups = AiDataGroup.parse(config.groups.split(','))
        val today = clock.todayEpochDay()
        val from = today - AiSnapshotBuilder.DAYS_BACK
        val to = today + AiSnapshotBuilder.DAYS_AHEAD
        val profile = content.profile.getProfile()
        val library = content.exercises.getLibrary()
        val sessions = content.plan.getSessions(from, to)
        val events = content.calendar.observeOccurrences(from, to).first()
        val activities = content.activities.observeRange(from, today).first()
        val loads = content.activities.getRange(from, today).mapNotNull { a -> a.trimp?.let { a.id to it } }.toMap()
        val sports = (activities.map { it.sportType } + sessions.map { it.sportType } + events.mapNotNull { it.sportType })
            .map { it.name }.distinct().sorted()
        val dailyLoads = if (AiDataGroup.LOAD in groups) content.load.getRange(from, today) else emptyList()
        val workoutsList = content.workouts.observeAll().first()
        val muscleLoadMap: Map<String, AiMuscleLoadEntry>? = if (AiDataGroup.LOAD in groups) {
            val latestCtl = dailyLoads.lastOrNull()?.ctl ?: 0.0
            val workoutMap = workoutsList.associateBy { it.id }
            val linkedByActivity = sessions.filter { it.linkedActivityId != null }.associateBy { it.linkedActivityId!! }
            val muscleSessions = activities.filter { it.day >= today - MuscleLoadEngine.WINDOW_DAYS }.map { a ->
                val link = linkedByActivity[a.id]
                MuscleSession(
                    day = a.day,
                    sportGroup = a.sportGroup,
                    sessionType = link?.sessionType,
                    trimp = loads[a.id] ?: a.trimp ?: 0.0,
                    workout = link?.workoutId?.let { workoutMap[it] },
                )
            }
            val ms = MuscleLoadEngine.compute(MuscleLoadInput(today = today, ctl = latestCtl, sessions = muscleSessions))
            ms.byGroup.entries.associate { (g, au) -> g.name to AiMuscleLoadEntry(au.roundToInt(), ms.bandOf(g).name) }
        } else {
            null
        }
        val runningPrsList = if (AiDataGroup.LOAD in groups) {
            content.runningBests?.observeSince(today - RiegelPredictor.MAX_SOURCE_AGE_DAYS)?.first()
        } else {
            null
        }
        val vdotVal = runningPrsList?.let { bests ->
            RiegelPredictor.pickSource(bests, today)?.let { src ->
                VdotCalculator.vdot(src.distanceMeters, src.timeSec.toDouble())
            }
        }
        val runningPrDtos = runningPrsList
            ?.groupBy { it.distanceMeters.roundToInt() }
            ?.values
            ?.map { list -> list.minBy { it.timeSec } }
            ?.map { AiPrDto("${it.distanceMeters.roundToInt()}m", it.timeSec.toDouble(), AiSnapshotBuilder.iso(it.day)) }
            ?.takeIf { it.isNotEmpty() }
        val rideBestDtos = if (AiDataGroup.LOAD in groups) {
            content.rideBests?.observeBestPerKind()?.first()
                ?.map { AiPrDto(it.kind.name, it.value, AiSnapshotBuilder.iso(it.day)) }
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val nutritionInput = if (AiDataGroup.NUTRITION in groups && content.nutrition != null && content.meals != null && content.ingredients != null) {
            AiNutritionInput(
                targets = content.nutrition.observeTargets(today - 14L, today + 7L).first(),
                meals = content.meals.observeRange(today - 14L, today).first(),
                water = content.nutrition.observeWaterRange(today - 14L, today).first(),
                templates = content.meals.observeTemplates().first(),
                ingredients = loadTopIngredients(),
            )
        } else {
            null
        }
        return AiSnapshotBuilder.build(
            AiSnapshotInput(
                nowMillis = clock.millis(),
                today = today,
                groups = groups,
                exercises = library.all,
                ownExerciseIds = library.custom.mapTo(mutableSetOf()) { it.id },
                sharedInExerciseIds = sharedInExercises(),
                exerciseNotes = library.userExercises.mapNotNull { u -> u.notes?.let { u.exercise.id to it } }.toMap(),
                equipment = EquipmentSetCodec.decode(profile?.availableEquipmentJson) ?: Equipment.entries.toSet(),
                sports = sports,
                workouts = workoutsList,
                goals = content.goals.observeAll().first(),
                sessions = sessions,
                events = events,
                activities = activities,
                activityLoad = loads,
                links = dao.getLinks().map { it.toLink() },
                dailyLoads = dailyLoads,
                progress = if (AiDataGroup.LOAD in groups) content.workouts.getAllProgress() else emptyList(),
                muscleLoad = muscleLoadMap,
                vdot = vdotVal,
                runningPrs = runningPrDtos,
                rideBests = rideBestDtos,
                body = if (AiDataGroup.BODY in groups && profile != null) body(profile, today, activities) else null,
                cycle = if (AiDataGroup.CYCLE in groups && content.cycle.isTrackingEnabled().first()) content.cycle.statusFor(today) else null,
                predictedCycles = if (AiDataGroup.CYCLE in groups && content.cycle.isTrackingEnabled().first()) {
                    content.cycle.observeForecast(today).first().cycles
                } else {
                    emptyList()
                },
                weights = EquipmentWeightsCodec.decode(profile?.equipmentWeightsJson),
                nutrition = nutritionInput,
            ),
        )
    }

    private suspend fun body(
        profile: com.myhealth.domain.model.Profile,
        today: Long,
        recentActivities: List<com.myhealth.domain.model.ActivitySummary>,
    ): AiBodyDto {
        val date = LocalDate.fromEpochDays(today.toInt())
        val health14 = content.health.observeRange(today - 13, today).first()
        val restingRecent = health14.filter { it.day >= today - 7 }.mapNotNull { it.restingHr }
        val hrv7 = health14.filter { it.day >= today - 6 }.mapNotNull { it.hrvRmssdMs }
        val sleep14 = content.health.observeSleepRange(today - 13, today).first().sortedBy { it.night }
        val sleep7 = sleep14.filter { it.night >= today - 6 }.map { it.totalSleepMin }
        val latestLoad = content.load.getLatest()
        val bounds = HrBounds.compute(profile, date, restingRecent)
        val zoneModel = HrZoneModel.resolve(profile, bounds)
        val ftpWatts = profile.ftpWattsManual ?: content.rideBests
            ?.observeByKind(RideBestKind.POWER_20MIN, 20)
            ?.first()
            ?.let { bests ->
                FtpEstimator.estimateFromSummaries(
                    manualWatts = null,
                    powerBests = bests,
                    rides = recentActivities.filter { it.day >= today - BikeDefaults.FTP_WINDOW_DAYS },
                    todayDay = today,
                )?.watts
            }
        val wellnessToday = content.wellness?.observeByDay(today)?.first()?.let { w ->
            AiWellnessDto(
                status = w.status.name,
                soreness = w.soreness,
                fatigue = w.fatigue,
                stress = w.stress,
                mood = w.mood,
                soreMuscles = w.affectedMuscles.map { it.name }.sorted(),
                note = w.note,
            )
        }
        return AiBodyDto(
            age = profile.ageYears(date),
            sex = profile.sex.name,
            weightKg = (content.body.latestWeight(WEIGHT_MAX_AGE_DAYS)?.weightKg ?: profile.fallbackWeightKg)?.let { (it * 10).roundToInt() / 10.0 },
            restingHr = profile.restingHrManual ?: restingRecent.lastOrNull(),
            maxHr = bounds.hrMax,
            sleepHoursAvg7d = sleep7.takeIf { it.isNotEmpty() }?.let { (it.average() / 6.0).roundToInt() / 10.0 },
            recoveryToday = latestLoad?.takeIf { it.day == today }?.recoveryScore,
            recoveryBand = latestLoad?.takeIf { it.day == today }?.recoveryBand?.name,
            hrZones = zoneModel.zones.map { z -> AiHrZoneDto(z.index, z.lowBpm, z.highBpm) },
            lthrBpm = profile.lactateThresholdHrManual,
            ftpWatts = ftpWatts,
            sleepNights = sleep14.takeIf { it.isNotEmpty() }?.map { n ->
                AiSleepNightDto(
                    day = AiSnapshotBuilder.iso(n.night),
                    hours = ((n.totalSleepMin / 6.0).roundToInt()) / 10.0,
                    deepMin = n.deepMin,
                    remMin = n.remMin,
                    score = n.sleepScore,
                )
            },
            hrvAvg7dMs = hrv7.takeIf { it.isNotEmpty() }?.let { (it.average() * 10).roundToInt() / 10.0 },
            hrvLatestMs = hrv7.lastOrNull()?.let { (it * 10).roundToInt() / 10.0 },
            wellnessToday = wellnessToday,
        )
    }

    // --- helpers ----------------------------------------------------------------------------------

    private suspend fun log(batchId: String, opId: String, type: String, result: AiChangeResult, summary: String, reason: String?, now: Long) {
        dao.insertChange(
            AiChangeEntity(batchId = batchId, opId = opId, type = type, result = result.name, summary = summary, reason = reason, appliedAtMillis = now),
        )
    }

    private fun ack(opId: String, applied: Boolean, reason: String?) =
        RelayClient.AckResult(opId, if (applied) "applied" else "rejected", reason)

    private fun <T> notConnected(): Outcome<T> = Outcome.Err(AppError.Validation("ai", "AI planning is not connected."))

    private inline fun <A, B> Outcome<A>.then(f: (A) -> B): Outcome<B> = when (this) {
        is Outcome.Ok -> Outcome.Ok(f(value))
        is Outcome.Err -> this
    }

    companion object {
        const val CHANGE_LOG_LIMIT = 200
        private const val WEIGHT_MAX_AGE_DAYS = 60L
    }
}

private fun AiConfigEntity.toSetup() = AiSetup(
    relayUrl = relayUrl, spaceId = spaceId, spaceToken = spaceToken, groups = AiDataGroup.parse(groups.split(',')),
    lastSyncAtMillis = lastSyncAtMillis, connectedAtMillis = connectedAtMillis, lastError = lastError,
)

private fun AiLinkEntity.toLink() = AiLink(aiId, AiKind.valueOf(kind), localKey, createdAtMillis)

private fun AiOp.typeName(): String = when (this) {
    is AiOp.CreateExercise -> "create_exercise"
    is AiOp.UpdateExercise -> "update_exercise"
    is AiOp.SetEquipment -> "set_equipment"
    is AiOp.SetWeights -> "set_weights"
    is AiOp.CreateWorkout -> "create_workout"
    is AiOp.UpdateWorkout -> "update_workout"
    is AiOp.DeleteWorkout -> "delete_workout"
    is AiOp.ScheduleSession -> "schedule_session"
    is AiOp.UpdateSession -> "update_session"
    is AiOp.DeleteSession -> "delete_session"
    is AiOp.CreateMealTemplate -> "create_meal_template"
    is AiOp.LogMeal -> "log_meal"
    is AiOp.CreateCalendarEvent -> "create_calendar_event"
}

private fun rejectedSummary(op: AiOp): String = when (op) {
    is AiOp.CreateExercise -> "New exercise: ${op.name}"
    is AiOp.UpdateExercise -> "Change exercise ${op.ref}"
    is AiOp.SetEquipment -> "My equipment"
    is AiOp.SetWeights -> "My weights (${op.place.lowercase()})"
    is AiOp.CreateWorkout -> "New workout: ${op.name}"
    is AiOp.UpdateWorkout -> "Change workout ${op.ref}"
    is AiOp.DeleteWorkout -> "Delete workout ${op.ref}"
    is AiOp.ScheduleSession -> "Plan a session${op.session.day?.let { " on $it" } ?: ""}"
    is AiOp.UpdateSession -> "Change session ${op.ref}"
    is AiOp.DeleteSession -> "Delete session ${op.ref}"
    is AiOp.CreateMealTemplate -> "New meal template: ${op.name}"
    is AiOp.LogMeal -> "Log meal on ${op.day}"
    is AiOp.CreateCalendarEvent -> "Add event: ${op.title}"
}

private fun PlannedSession.label(): String =
    "${sessionType.name.lowercase().replace('_', ' ')} on ${LocalDate.fromEpochDays(day.toInt())}"

private fun Equipment.label(): String = name.lowercase().replace('_', ' ')

/** " (loads rounded to my weights: Goblet squat 13 → 12 kg)" for the change log, "" when nothing moved. */
private fun rounded(lines: List<String>): String =
    if (lines.isEmpty()) "" else " (loads rounded to my weights: ${lines.joinToString()})"

/** What the AI reads in get_sync_status when the phone moved a load. */
private fun roundedNote(lines: List<String>): String? =
    lines.takeIf { it.isNotEmpty() }?.let { "Applied; loads rounded to the owner's weights: ${it.joinToString()}." }

/** "barbell (1 bar, 12 plates), kettlebells 8/12/16 kg, machines every 5 kg" — or "fixed steps". */
private fun weightsSummary(p: PlaceWeights): String {
    val kg = AiOpPlanner::kgText
    val parts = listOfNotNull(
        p.barbell?.let { b -> "barbell (${b.bars.size.coerceAtLeast(1)} bar${if (b.bars.size > 1) "s" else ""}, ${b.plates.sumOf { it.count }} plates)" },
        p.dumbbells?.let { d ->
            val bits = listOfNotNull(
                d.fixed.takeIf { it.isNotEmpty() }?.let { f -> f.joinToString("/") { kg(it.kg) } + " kg fixed" },
                d.handles.takeIf { it.isNotEmpty() }?.let { h -> "${h.sumOf { it.count }} handles" },
                if (d.useBarbellPlates) "barbell plates" else d.plates.takeIf { it.isNotEmpty() }?.let { pl -> "${pl.sumOf { it.count }} plates" },
            )
            "dumbbells (${bits.joinToString()})"
        },
        p.kettlebells?.let { k -> "kettlebells " + k.joinToString("/") { kg(it.kg) } + " kg" },
        p.medicineBalls?.let { m -> "medicine balls " + m.joinToString("/") { kg(it.kg) } + " kg" },
        p.machineStepKg?.let { "machines every ${kg(it)} kg" },
        p.cableStepKg?.let { "cables every ${kg(it)} kg" },
    )
    return if (parts.isEmpty()) "fixed steps" else parts.joinToString()
}

private fun AppError.describe(): String = when (this) {
    is AppError.Network -> (cause as? RelayException)?.message ?: if (code != null) "HTTP $code" else "no connection"
    is AppError.Validation -> message
    is AppError.Parse -> detail
    is AppError.Storage -> "storage error"
    else -> toString()
}
