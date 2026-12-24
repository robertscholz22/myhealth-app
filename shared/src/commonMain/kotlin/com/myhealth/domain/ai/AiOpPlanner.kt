package com.myhealth.domain.ai

import com.myhealth.domain.engine.nutrition.MealMath
import com.myhealth.domain.engine.nutrition.MealQuantity
import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.EquipmentWeightsRules
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadLadders
import com.myhealth.domain.model.CalendarEvent
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MealLog
import com.myhealth.domain.model.MealLogItem
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.MealTemplateItem
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.model.WorkoutStructureCodec
import com.myhealth.domain.engine.strength.ExerciseLibrary
import com.myhealth.domain.engine.strength.UserExerciseIds
import com.myhealth.domain.engine.strength.video.VideoLink
import com.myhealth.domain.engine.suggest.SessionCatalog
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MovementPattern
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.UserExercise
import kotlinx.datetime.LocalDate
import kotlin.random.Random

/** What the phone knows when it checks an op. */
data class AiLocalState(
    /** Epoch day of today on the phone. */
    val today: Long,
    val library: ExerciseLibrary,
    val workouts: Map<Long, StrengthWorkout>,
    val sessions: Map<Long, PlannedSession>,
    val links: List<AiLink>,
    val equipment: Set<Equipment>,
    /** Exercises a family member shares with me: read-only here, so for the AI too. */
    val sharedIn: Set<String> = emptySet(),
    /** P29: the owner's weights; workout loads are rounded to them. */
    val weights: EquipmentWeights = EquipmentWeights(),
    /** Plan 07: meal templates and ingredients for AI meal planning. */
    val mealTemplates: Map<Long, MealTemplate> = emptyMap(),
    val ingredients: Map<Long, Ingredient> = emptyMap(),
) {
    private val byAiId = links.associateBy { it.aiId }
    private val aiKeys = links.mapTo(mutableSetOf()) { it.kind to it.localKey }

    fun link(aiId: String): AiLink? = byAiId[aiId]

    /** Whether the AI created this row (and therefore may change it). */
    fun createdByAi(kind: AiKind, localKey: String): Boolean = (kind to localKey) in aiKeys
}

/** The one change an op makes, carried out by the sync service; `before` values make Undo possible. */
sealed interface AiStep {
    data class InsertExercise(val aiId: String, val exercise: UserExercise) : AiStep
    data class ReplaceExercise(val before: UserExercise, val after: UserExercise) : AiStep
    data class PutEquipment(val before: Set<Equipment>, val after: Set<Equipment>) : AiStep
    /** P29: [after] differs from [before] only at [place]. */
    data class PutWeights(val place: TrainingPlace, val before: EquipmentWeights, val after: EquipmentWeights) : AiStep
    /**
     * [workout] has id 0 and rows without ids. [rounded] names every load that was moved to one the
     * owner's weights can make ("Goblet squat 13 → 12 kg").
     */
    data class InsertWorkout(val aiId: String, val workout: StrengthWorkout, val rounded: List<String> = emptyList()) : AiStep
    data class ReplaceWorkout(val before: StrengthWorkout, val after: StrengthWorkout, val rounded: List<String> = emptyList()) : AiStep
    data class RemoveWorkout(val before: StrengthWorkout) : AiStep
    /** [session] has id 0. */
    data class InsertSession(val aiId: String, val session: PlannedSession) : AiStep
    data class ReplaceSession(val before: PlannedSession, val after: PlannedSession) : AiStep
    data class RemoveSession(val before: PlannedSession) : AiStep
    /** Plan 07: nutrition & calendar steps (all undoable). */
    data class InsertMealTemplate(val aiId: String, val template: MealTemplate) : AiStep
    data class InsertMealLog(val aiId: String, val meal: MealLog) : AiStep
    data class InsertCalendarEvent(val aiId: String, val event: CalendarEvent) : AiStep
}

sealed interface AiDecision {
    data class Apply(val step: AiStep) : AiDecision
    data class Reject(val reason: String) : AiDecision
    /** The op's `ai-…` id already has a row: it was applied before and only the ack got lost. */
    data object AlreadyApplied : AiDecision
}

/**
 * P28: the AI's write scope, decided on the phone (owner's choice "add + replace unlocked"):
 * - it may create exercises, workouts and planned sessions, and set my equipment;
 * - it may change or delete the workouts it created;
 * - it may change or delete planned sessions that are still planned, not locked, not linked to an
 *   activity and not in the past — its own and the others;
 * - it never changes my own exercises, my workouts, locked or done sessions or calendar events.
 */
object AiOpPlanner {

    const val MAX_NAME = 60
    const val MAX_ROWS = 40
    const val MAX_SETS = 20
    const val MAX_REPS = 100
    const val MIN_SECONDS = 5
    const val MAX_SECONDS = 3600
    const val MAX_LOAD_KG = 500.0
    const val MAX_REST_SEC = 900
    const val MAX_DURATION_MIN = 600
    const val MAX_DISTANCE_KM = 300.0
    const val MIN_PACE_SEC = 120
    const val MAX_PACE_SEC = 900
    const val MAX_TEXT = 1000
    const val MAX_DAYS_AHEAD = 366L
    const val MAX_URL = 500
    const val MAX_VIDEO_TITLE = 200
    const val MAX_SOURCE_TEXT = 5000
    const val MAX_SOURCE_LINE = 200

    fun plan(op: AiOp, state: AiLocalState, now: Long, random: Random = Random.Default): AiDecision = when (op) {
        is AiOp.CreateExercise -> createExercise(op, state, now, random)
        is AiOp.UpdateExercise -> updateExercise(op, state, now)
        is AiOp.SetEquipment -> setEquipment(op, state)
        is AiOp.SetWeights -> setWeights(op, state)
        is AiOp.CreateWorkout -> createWorkout(op, state, now)
        is AiOp.UpdateWorkout -> updateWorkout(op, state, now)
        is AiOp.DeleteWorkout -> deleteWorkout(op, state)
        is AiOp.ScheduleSession -> scheduleSession(op, state, now)
        is AiOp.UpdateSession -> updateSession(op, state, now)
        is AiOp.DeleteSession -> deleteSession(op, state)
        is AiOp.CreateMealTemplate -> createMealTemplate(op, state, now)
        is AiOp.LogMeal -> logMeal(op, state, now)
        is AiOp.CreateCalendarEvent -> createCalendarEvent(op, state, now)
    }

    // --- exercises and equipment -------------------------------------------------------------------

    private fun createExercise(op: AiOp.CreateExercise, state: AiLocalState, now: Long, random: Random): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val name = op.name.trim()
        if (name.isEmpty() || name.length > MAX_NAME) return reject("The exercise needs a name of up to $MAX_NAME characters.")
        val primary = muscles(op.primary) ?: return reject("Unknown muscle in ${op.primary}. Use: ${MuscleGroup.entries.joinToString()}.")
        if (primary.isEmpty()) return reject("Give at least one primary muscle.")
        val secondary = (muscles(op.secondary) ?: return reject("Unknown muscle in ${op.secondary}.")) - primary
        val equipment = enumOf<Equipment>(op.equipment) ?: return reject("Unknown equipment ${op.equipment}. Use: ${Equipment.entries.joinToString()}.")
        val pattern = enumOf<MovementPattern>(op.pattern) ?: return reject("Unknown movement pattern ${op.pattern}.")
        state.library.all.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
            return reject("An exercise named \"${it.name}\" exists already (id ${it.id}); use it instead.")
        }
        val exercise = Exercise(
            id = UserExerciseIds.next(random), name = name, primary = primary, secondary = secondary,
            equipment = equipment, pattern = pattern, unilateral = op.oneSided, isTimed = op.timed, cue = "",
        )
        val notes = op.notes?.trim()?.take(MAX_TEXT)?.takeIf { it.isNotEmpty() }
        return AiDecision.Apply(AiStep.InsertExercise(op.aiId, UserExercise(exercise, notes, false, now, now)))
    }

    private fun updateExercise(op: AiOp.UpdateExercise, state: AiLocalState, now: Long): AiDecision {
        val id = if (AiIds.isAi(op.ref)) state.link(op.ref)?.takeIf { it.kind == AiKind.EXERCISE }?.localKey else op.ref
        val before = id?.let { state.library.userExercise(it) }
        if (before == null) {
            return if (id != null && state.library.byId(id) != null) {
                reject("${op.ref} is a built-in exercise and stays as it is; create a new one instead.")
            } else {
                reject("No exercise ${op.ref}; list_exercises shows the ids.")
            }
        }
        if (before.archived) return reject("${before.exercise.name} is archived; create a new one instead.")
        if (before.exercise.id in state.sharedIn) return reject("${before.exercise.name} is shared by a family member and read-only; create a new one instead.")
        val e = before.exercise
        val name = op.name?.trim()?.also {
            if (it.isEmpty() || it.length > MAX_NAME) return reject("The exercise needs a name of up to $MAX_NAME characters.")
            state.library.all.firstOrNull { other -> other.id != e.id && other.name.equals(it, ignoreCase = true) }?.let { other ->
                return reject("An exercise named \"${other.name}\" exists already (id ${other.id}).")
            }
        } ?: e.name
        val primary = op.primary?.let { muscles(it) ?: return reject("Unknown muscle in $it. Use: ${MuscleGroup.entries.joinToString()}.") } ?: e.primary
        if (primary.isEmpty()) return reject("Give at least one primary muscle.")
        val secondary = (op.secondary?.let { muscles(it) ?: return reject("Unknown muscle in $it.") } ?: e.secondary) - primary
        val equipment = op.equipment?.let { enumOf<Equipment>(it) ?: return reject("Unknown equipment $it. Use: ${Equipment.entries.joinToString()}.") } ?: e.equipment
        val pattern = op.pattern?.let { enumOf<MovementPattern>(it) ?: return reject("Unknown movement pattern $it.") } ?: e.pattern
        val timed = op.timed ?: e.isTimed
        if (timed != e.isTimed) {
            val users = state.workouts.values.filter { w -> w.exercises.any { it.exerciseId == e.id } }
            if (users.isNotEmpty()) {
                return reject("${e.name} is used by ${users.joinToString { "\"${it.name}\"" }} with ${if (e.isTimed) "seconds" else "reps"}; timed can only change while no workout uses it.")
            }
        }
        val after = before.copy(
            exercise = e.copy(name = name, primary = primary, secondary = secondary, equipment = equipment, pattern = pattern, isTimed = timed, unilateral = op.oneSided ?: e.unilateral),
            notes = if (op.notes == null) before.notes else op.notes.trim().take(MAX_TEXT).takeIf { it.isNotEmpty() },
            updatedAtMillis = now,
        )
        if (after.copy(updatedAtMillis = before.updatedAtMillis) == before) return reject("Nothing to change for ${e.name}.")
        return AiDecision.Apply(AiStep.ReplaceExercise(before, after))
    }

    private fun setEquipment(op: AiOp.SetEquipment, state: AiLocalState): AiDecision {
        val set = op.equipment.map { enumOf<Equipment>(it) ?: return reject("Unknown equipment $it. Use: ${Equipment.entries.joinToString()}.") }
            .toSet() + Equipment.BODYWEIGHT
        return AiDecision.Apply(AiStep.PutEquipment(state.equipment, set))
    }

    /**
     * P29: one place's weights. Each given section replaces the stored one, [AiOp.SetWeights.remove]
     * takes sections back to the fixed steps, and the result must pass [EquipmentWeightsRules.problem].
     */
    private fun setWeights(op: AiOp.SetWeights, state: AiLocalState): AiDecision {
        val place = enumOf<TrainingPlace>(op.place) ?: return reject("Unknown place ${op.place}. Use: HOME, GYM.")
        op.remove.firstOrNull { it !in WEIGHT_SECTIONS }?.let { return reject("Unknown section $it. Use: ${WEIGHT_SECTIONS.joinToString()}.") }
        val given = buildList {
            if (op.barbell != null) add("barbell")
            if (op.dumbbells != null) add("dumbbells")
            if (op.kettlebells != null) add("kettlebells")
            if (op.medicineBalls != null) add("medicineBalls")
            if (op.machineStepKg != null) add("machineStepKg")
            if (op.cableStepKg != null) add("cableStepKg")
        }
        if (given.isEmpty() && op.remove.isEmpty()) return reject("Give at least one section to set, or name sections in remove.")
        given.firstOrNull { it in op.remove }?.let { return reject("$it is both given and removed.") }
        op.dumbbells?.let { if (it.fixed.isEmpty() && it.handles.isEmpty()) return reject("dumbbells: give fixed dumbbells or handles, or remove the section.") }
        if (op.kettlebells?.isEmpty() == true) return reject("kettlebells: give at least one, or remove the section.")
        if (op.medicineBalls?.isEmpty() == true) return reject("medicineBalls: give at least one, or remove the section.")
        val before = state.weights.at(place)
        var edited = before.copy(
            barbell = op.barbell ?: before.barbell,
            dumbbells = op.dumbbells ?: before.dumbbells,
            kettlebells = op.kettlebells ?: before.kettlebells,
            medicineBalls = op.medicineBalls ?: before.medicineBalls,
            machineStepKg = op.machineStepKg ?: before.machineStepKg,
            cableStepKg = op.cableStepKg ?: before.cableStepKg,
        )
        for (section in op.remove) {
            edited = when (section) {
                "barbell" -> edited.copy(barbell = null)
                "dumbbells" -> edited.copy(dumbbells = null)
                "kettlebells" -> edited.copy(kettlebells = null)
                "medicineBalls" -> edited.copy(medicineBalls = null)
                "machineStepKg" -> edited.copy(machineStepKg = null)
                else -> edited.copy(cableStepKg = null)
            }
        }
        EquipmentWeightsRules.problem(edited)?.let { return reject(it) }
        val after = EquipmentWeightsRules.normalise(edited)
        if (after == EquipmentWeightsRules.normalise(before)) return reject("These are already the weights at ${place.name.lowercase()}.")
        return AiDecision.Apply(AiStep.PutWeights(place, state.weights, state.weights.with(place, after)))
    }

    // --- workouts ----------------------------------------------------------------------------------

    private fun createWorkout(op: AiOp.CreateWorkout, state: AiLocalState, now: Long): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val name = workoutName(op.name) ?: return reject("The workout needs a name of up to $MAX_NAME characters.")
        val kind = enumOf<StrengthWorkoutKind>(op.kind) ?: return reject("Unknown workout kind ${op.kind}. Use: ${StrengthWorkoutKind.entries.joinToString()}.")
        val place = op.place?.let { enumOf<TrainingPlace>(it) ?: return reject("Unknown place $it. Use: HOME, GYM.") } ?: defaultPlace(state.weights)
        val rows = rows(op.rows, state, workoutId = 0L).getOrElse { return reject(it.message!!) }
        val video = video(op.videoUrl, op.videoTitle, op.videoMinutes, op.sourceText, base = null).getOrElse { return reject(it.message!!) }
        val (snapped, rounded) = snapLoads(rows, place, state)
        val workout = video.applyTo(
            StrengthWorkout(
                id = 0L, name = name, kind = kind, notes = text(op.notes), exercises = snapped,
                createdAtMillis = now, updatedAtMillis = now, useInSuggestions = false, place = place,
            ),
        )
        return AiDecision.Apply(AiStep.InsertWorkout(op.aiId, workout, rounded))
    }

    private fun updateWorkout(op: AiOp.UpdateWorkout, state: AiLocalState, now: Long): AiDecision {
        val before = aiWorkout(op.ref, state).getOrElse { return reject(it.message!!) }
        val name = op.name?.let { workoutName(it) ?: return reject("The workout needs a name of up to $MAX_NAME characters.") } ?: before.name
        val kind = op.kind?.let { enumOf<StrengthWorkoutKind>(it) ?: return reject("Unknown workout kind $it.") } ?: before.kind
        val place = op.place?.let { enumOf<TrainingPlace>(it) ?: return reject("Unknown place $it. Use: HOME, GYM.") } ?: before.place
        val rows = op.rows?.let { rows(it, state, before.id).getOrElse { e -> return reject(e.message!!) } } ?: before.exercises
        val video = video(op.videoUrl, op.videoTitle, op.videoMinutes, op.sourceText, base = before).getOrElse { return reject(it.message!!) }
        // Loads are rounded when the rows or the place change; a rename leaves them as they are.
        val (snapped, rounded) = if (op.rows != null || op.place != null) snapLoads(rows, place, state) else rows to emptyList()
        val after = video.applyTo(
            before.copy(
                name = name, kind = kind, exercises = snapped, notes = op.notes?.let(::text) ?: before.notes,
                updatedAtMillis = now, place = place,
            ),
        )
        return AiDecision.Apply(AiStep.ReplaceWorkout(before, after, rounded))
    }

    /**
     * P29: every load moved to the nearest one the weights at [place] can make (a tie goes to the
     * heavier one), and one line per move. Exercises without a limit there keep their load.
     */
    private fun snapLoads(
        rows: List<StrengthWorkoutExercise>,
        place: TrainingPlace,
        state: AiLocalState,
    ): Pair<List<StrengthWorkoutExercise>, List<String>> {
        val rounded = mutableListOf<String>()
        val snapped = rows.map { row ->
            val load = row.loadKg?.takeIf { it > 0.0 } ?: return@map row
            val exercise = state.library.byId(row.exerciseId) ?: return@map row
            val ladder = LoadLadders.forExercise(state.weights, place, exercise) ?: return@map row
            val near = ladder.nearest(load)
            if (LoadLadder.grams(near) == LoadLadder.grams(load)) return@map row
            rounded += "${exercise.name} ${kgText(load)} → ${kgText(near)} kg"
            row.copy(loadKg = near)
        }
        return snapped to rounded
    }

    private fun deleteWorkout(op: AiOp.DeleteWorkout, state: AiLocalState): AiDecision {
        val before = aiWorkout(op.ref, state).getOrElse { return reject(it.message!!) }
        val users = state.sessions.values.filter { it.workoutId == before.id }
        if (users.isNotEmpty()) {
            return reject("Sessions use this workout (${users.joinToString { AiIds.session(it.id) }}); delete or change them first.")
        }
        return AiDecision.Apply(AiStep.RemoveWorkout(before))
    }

    private fun aiWorkout(ref: String, state: AiLocalState): Result<StrengthWorkout> {
        val id = resolve(ref, AiKind.WORKOUT, state, AiIds::parseWorkout) ?: return fail("No workout $ref.")
        val workout = state.workouts[id] ?: return fail("No workout $ref.")
        if (!state.createdByAi(AiKind.WORKOUT, id.toString())) {
            return fail("\"${workout.name}\" is not a workout the AI created; create a new one instead.")
        }
        return Result.success(workout)
    }

    private fun rows(rows: List<AiWorkoutRow>, state: AiLocalState, workoutId: Long): Result<List<StrengthWorkoutExercise>> {
        if (rows.isEmpty() || rows.size > MAX_ROWS) return fail("A workout needs 1 to $MAX_ROWS exercises.")
        return Result.success(
            rows.mapIndexed { i, row ->
                val exercise = exercise(row.exerciseId, state) ?: return fail("Unknown exercise ${row.exerciseId}; list_exercises shows the ids.")
                if (row.sets !in 1..MAX_SETS) return fail("${exercise.name}: sets must be 1–$MAX_SETS.")
                when {
                    row.reps != null && row.seconds != null -> return fail("${exercise.name}: give reps or seconds, not both.")
                    row.reps == null && row.seconds == null -> return fail("${exercise.name}: give ${if (exercise.isTimed) "seconds" else "reps"}.")
                    row.reps != null && exercise.isTimed -> return fail("${exercise.name} is timed: give seconds.")
                    row.reps != null && row.reps !in 1..MAX_REPS -> return fail("${exercise.name}: reps must be 1–$MAX_REPS.")
                    row.seconds != null && row.seconds !in MIN_SECONDS..MAX_SECONDS -> return fail("${exercise.name}: seconds must be $MIN_SECONDS–$MAX_SECONDS.")
                }
                row.loadKg?.let { if (it < 0.0 || it > MAX_LOAD_KG) return fail("${exercise.name}: load must be 0–$MAX_LOAD_KG kg.") }
                row.restSec?.let { if (it !in 0..MAX_REST_SEC) return fail("${exercise.name}: rest must be 0–$MAX_REST_SEC s.") }
                StrengthWorkoutExercise(
                    id = 0L, workoutId = workoutId, orderIndex = i, exerciseId = exercise.id, sets = row.sets,
                    reps = row.reps, seconds = row.seconds, loadKg = row.loadKg,
                    isBodyweight = exercise.equipment == Equipment.BODYWEIGHT && row.loadKg == null,
                    restSec = row.restSec, note = text(row.note),
                    sourceLine = row.sourceLine?.trim()?.take(MAX_SOURCE_LINE)?.takeIf { it.isNotEmpty() },
                    isWarmup = row.warmup == true,
                    supersetGroup = row.supersetGroup?.trim()?.take(4)?.takeIf { it.isNotEmpty() },
                )
            },
        )
    }

    /** A catalog or own (not archived) exercise, or one the AI created, by any id it may use. */
    private fun exercise(ref: String, state: AiLocalState): Exercise? {
        val id = if (AiIds.isAi(ref)) state.link(ref)?.takeIf { it.kind == AiKind.EXERCISE }?.localKey ?: return null else ref
        if (state.library.userExercise(id)?.archived == true) return null
        return state.library.byId(id)
    }

    // --- planned sessions --------------------------------------------------------------------------

    private fun scheduleSession(op: AiOp.ScheduleSession, state: AiLocalState, now: Long): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val f = op.session
        if (f.day == null) return reject("A new session needs a day (YYYY-MM-DD).")
        if (f.sport == null && f.workout == null) return reject("A new session needs a sport.")
        val base = PlannedSession(
            id = 0L, planId = null, day = state.today, startMinuteOfDay = null, sportType = SportType.STRENGTH,
            sessionType = SessionType.STRENGTH_FULL, intensity = Intensity.MODERATE, targetDurationMin = null,
            targetDistanceMeters = null, targetPaceSecPerKm = null, estimatedTrimp = null, description = null,
            rationale = null, status = PlannedStatus.PLANNED, locked = false, linkedActivityId = null,
            sourceSuggestionId = null, createdAtMillis = now, updatedAtMillis = now,
        )
        val session = merge(base, f, state, now, isNew = true).getOrElse { return reject(it.message!!) }
        return AiDecision.Apply(AiStep.InsertSession(op.aiId, session))
    }

    private fun updateSession(op: AiOp.UpdateSession, state: AiLocalState, now: Long): AiDecision {
        val before = changeableSession(op.ref, state).getOrElse { return reject(it.message!!) }
        val after = merge(before, op.session, state, now, isNew = false).getOrElse { return reject(it.message!!) }
        return AiDecision.Apply(AiStep.ReplaceSession(before, after))
    }

    private fun deleteSession(op: AiOp.DeleteSession, state: AiLocalState): AiDecision {
        val before = changeableSession(op.ref, state).getOrElse { return reject(it.message!!) }
        return AiDecision.Apply(AiStep.RemoveSession(before))
    }

    private fun changeableSession(ref: String, state: AiLocalState): Result<PlannedSession> {
        val id = resolve(ref, AiKind.SESSION, state, AiIds::parseSession) ?: return fail("No planned session $ref.")
        val s = state.sessions[id] ?: return fail("No planned session $ref.")
        return when {
            s.locked -> fail("Session $ref is locked by the owner and stays as it is.")
            s.status != PlannedStatus.PLANNED || s.linkedActivityId != null -> fail("Session $ref is done or skipped and stays as it is.")
            s.day < state.today -> fail("Session $ref is in the past and stays as it is.")
            else -> Result.success(s)
        }
    }

    /** [base] with the fields the AI gave; type, intensity and load estimate follow sport and workout. */
    private fun merge(base: PlannedSession, f: AiSessionFields, state: AiLocalState, now: Long, isNew: Boolean): Result<PlannedSession> {
        val day = f.day?.let { parseDay(it) ?: return fail("Day $it is not a date (YYYY-MM-DD).") } ?: base.day
        if (day < state.today) return fail("Day ${f.day} is in the past.")
        if (day > state.today + MAX_DAYS_AHEAD) return fail("Plan at most a year ahead.")
        val start = when (f.start) {
            null -> base.startMinuteOfDay
            "" -> null
            else -> parseTime(f.start) ?: return fail("Start ${f.start} is not a time (HH:MM).")
        }
        val workoutId = when (f.workout) {
            null -> base.workoutId
            "", "none" -> null
            else -> {
                val id = resolve(f.workout, AiKind.WORKOUT, state, AiIds::parseWorkout) ?: return fail("No workout ${f.workout}.")
                state.workouts[id]?.id ?: return fail("No workout ${f.workout}.")
            }
        }
        val workout = workoutId?.let { state.workouts[it] }
        val sport = f.sport?.let { enumOf<SportType>(it)?.takeIf { s -> s in PLANNABLE } ?: return fail("Unknown sport $it. Use: ${PLANNABLE.joinToString()}.") }
            ?: if (isNew && workout != null) workoutSport(workout) else base.sportType
        val type = f.sessionType?.let { enumOf<SessionType>(it) ?: return fail("Unknown session type $it.") }
            ?: when {
                workout != null && f.workout != null -> workout.kind.sessionType
                !isNew && f.sport == null -> base.sessionType
                else -> typesFor(sport).first()
            }
        if (workout != null && (type !in WORKOUT_TYPES || typesFor(sport).none { it in WORKOUT_TYPES })) {
            return fail("A workout can only be planned as a strength or mobility session.")
        }
        if (type !in typesFor(sport)) return fail("Session type $type does not fit $sport; use one of ${typesFor(sport).joinToString()}.")
        val intensity = f.intensity?.let { enumOf<Intensity>(it) ?: return fail("Unknown intensity $it. Use: ${Intensity.entries.joinToString()}.") }
            ?: if (f.sessionType != null || f.sport != null || isNew) SessionCatalog.entryFor(type)?.intensity ?: base.intensity else base.intensity
        val duration = f.durationMin ?: base.targetDurationMin ?: workout?.estimatedMinutes
        if (duration != null && duration !in 1..MAX_DURATION_MIN) return fail("Duration must be 1–$MAX_DURATION_MIN minutes.")
        val distance = f.distanceKm?.let {
            if (it <= 0.0 || it > MAX_DISTANCE_KM) return fail("Distance must be more than 0 and at most $MAX_DISTANCE_KM km.")
            it * METERS_PER_KM
        } ?: base.targetDistanceMeters
        if (sport == SportType.ROWING && !f.pace.isNullOrEmpty()) {
            return fail("A rowing session takes no pace per km; put the split per 500 m in the description.")
        }
        val pace = if (sport == SportType.ROWING) null else when (f.pace) {
            null -> base.targetPaceSecPerKm
            "" -> null
            else -> (parsePace(f.pace) ?: return fail("Pace ${f.pace} is not m:ss per km.")).also {
                if (it !in MIN_PACE_SEC..MAX_PACE_SEC) return fail("Pace must be between 2:00 and 15:00 per km.")
            }
        }
        val structureJson = when (val st = f.structure) {
            null -> base.structureJson
            else -> {
                if (!WorkoutStructureCodec.isNestingValid(st)) {
                    return fail("Structured workout steps may only nest one level deep.")
                }
                WorkoutStructureCodec.encode(st)
            }
        }
        val trimp = duration?.let { SessionCatalog.entryFor(type)?.estTrimpFor(it, intensity) }
        return Result.success(
            base.copy(
                day = day, startMinuteOfDay = start, sportType = sport, sessionType = type, intensity = intensity,
                targetDurationMin = duration, targetDistanceMeters = distance, targetPaceSecPerKm = pace,
                estimatedTrimp = trimp, workoutId = workoutId,
                structureJson = structureJson,
                description = f.description?.let(::text) ?: base.description,
                rationale = f.rationale?.let(::text) ?: base.rationale,
                updatedAtMillis = now,
            ),
        )
    }

    // --- Plan 07: nutrition & calendar events -----------------------------------------------------

    private fun createMealTemplate(op: AiOp.CreateMealTemplate, state: AiLocalState, now: Long): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val name = op.name.trim()
        if (name.isEmpty() || name.length > MAX_NAME) return reject("The meal template needs a name of up to $MAX_NAME characters.")
        if (op.servings <= 0.0 || op.servings > 50.0) return reject("Servings must be between 0.1 and 50.")
        if (op.items.isEmpty() || op.items.size > 40) return reject("A meal template needs 1 to 40 ingredients.")
        val defaultSlot = op.defaultSlot?.let {
            enumOf<MealSlot>(it) ?: return reject("Unknown meal slot $it. Use: ${MealSlot.entries.joinToString()}.")
        }
        val builtItems = op.items.mapIndexed { idx, spec ->
            val ing = state.ingredients[spec.ingredientId]
                ?: return reject("Unknown ingredient id ${spec.ingredientId}; list_ingredients shows available ids.")
            if (spec.quantity <= 0.0 || spec.quantity > 10_000.0) return reject("${ing.name}: quantity must be positive.")
            val unit = enumOf<QuantityUnit>(spec.unit)
                ?: return reject("Unknown unit ${spec.unit}. Use: ${QuantityUnit.entries.joinToString()}.")
            MealTemplateItem(
                id = 0L, templateId = 0L, ingredientId = ing.id, quantity = spec.quantity, unit = unit, sortOrder = idx,
            )
        }
        val tpl = MealTemplate(
            id = 0L, name = name, defaultSlot = defaultSlot, note = text(op.note),
            isFavorite = false, useCount = 0, lastUsedAtMillis = null, archived = false,
            items = builtItems, createdAtMillis = now, updatedAtMillis = now, servings = op.servings,
        )
        return AiDecision.Apply(AiStep.InsertMealTemplate(op.aiId, tpl))
    }

    private fun logMeal(op: AiOp.LogMeal, state: AiLocalState, now: Long): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val day = parseDay(op.day) ?: return reject("Day ${op.day} is not a date (YYYY-MM-DD).")
        if (day < state.today - 7L) return reject("Cannot log meals more than 7 days in the past.")
        if (day > state.today + 30L) return reject("Plan meals at most 30 days ahead.")
        val slot = enumOf<MealSlot>(op.slot)
            ?: return reject("Unknown meal slot ${op.slot}. Use: ${MealSlot.entries.joinToString()}.")
        if (op.servings <= 0.0 || op.servings > 20.0) return reject("Servings must be between 0.1 and 20.")

        val meal: MealLog = if (op.templateRef != null) {
            val tplId = resolve(op.templateRef, AiKind.MEAL_TEMPLATE, state, AiIds::parseMealTemplate)
                ?: return reject("No meal template ${op.templateRef}.")
            val tpl = state.mealTemplates[tplId] ?: return reject("No meal template ${op.templateRef}.")
            val ratio = op.servings / tpl.servings.coerceAtLeast(0.1)
            val logItems = tpl.items.mapNotNull { item ->
                val ing = state.ingredients[item.ingredientId] ?: return@mapNotNull null
                val qty = item.quantity * ratio
                val totals = MealMath.nutrientsFor(MealQuantity(qty, item.unit), ing).totals
                MealLogItem(
                    id = 0L, mealLogId = 0L, ingredientId = ing.id, nameSnapshot = ing.name,
                    quantity = qty, unit = item.unit, kcal = totals.kcal, proteinG = totals.proteinG,
                    carbsG = totals.carbsG, sugarG = totals.sugarG, fatG = totals.fatG,
                    satFatG = totals.satFatG, fiberG = totals.fiberG, saltG = totals.saltG,
                )
            }
            if (logItems.isEmpty()) return reject("Template \"${tpl.name}\" has no resolvable ingredients.")
            MealLog(
                id = 0L, day = day, atMinuteOfDay = null, slot = slot,
                name = op.name?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() } ?: tpl.name,
                templateId = tpl.id, note = text(op.note), items = logItems,
                createdAtMillis = now, updatedAtMillis = now,
            )
        } else {
            val name = op.name?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_NAME }
                ?: return reject("Give either templateRef or a meal name + kcal.")
            val kcal = op.kcal?.takeIf { it >= 0.0 && it <= 10_000.0 }
                ?: return reject("Quick-add meal needs kcal between 0 and 10000.")
            val item = MealLogItem(
                id = 0L, mealLogId = 0L, ingredientId = null, nameSnapshot = name,
                quantity = op.servings, unit = QuantityUnit.SERVING,
                kcal = kcal,
                proteinG = (op.proteinG ?: 0.0).coerceAtLeast(0.0),
                carbsG = (op.carbsG ?: 0.0).coerceAtLeast(0.0),
                sugarG = 0.0,
                fatG = (op.fatG ?: 0.0).coerceAtLeast(0.0),
                satFatG = 0.0, fiberG = 0.0, saltG = 0.0,
            )
            MealLog(
                id = 0L, day = day, atMinuteOfDay = null, slot = slot, name = name,
                templateId = null, note = text(op.note), items = listOf(item),
                createdAtMillis = now, updatedAtMillis = now,
            )
        }
        return AiDecision.Apply(AiStep.InsertMealLog(op.aiId, meal))
    }

    private fun createCalendarEvent(op: AiOp.CreateCalendarEvent, state: AiLocalState, now: Long): AiDecision {
        newAiId(op.aiId, state)?.let { return it }
        val day = parseDay(op.day) ?: return reject("Day ${op.day} is not a date (YYYY-MM-DD).")
        if (day < state.today) return reject("Day ${op.day} is in the past.")
        if (day > state.today + MAX_DAYS_AHEAD) return reject("Plan at most a year ahead.")
        val title = op.title.trim()
        if (title.isEmpty() || title.length > MAX_NAME) return reject("Event title must be 1–$MAX_NAME characters.")
        val type = enumOf<EventType>(op.eventType)
            ?: return reject("Unknown event type ${op.eventType}. Use: ${EventType.entries.joinToString()}.")
        val start = op.start?.takeIf { it.isNotBlank() }?.let {
            parseTime(it) ?: return reject("Start $it is not a time (HH:MM).")
        }
        if (op.durationMin != null && op.durationMin !in 1..MAX_DURATION_MIN) {
            return reject("Duration must be 1–$MAX_DURATION_MIN minutes.")
        }
        val sport = op.sport?.takeIf { it.isNotBlank() }?.let {
            enumOf<SportType>(it) ?: return reject("Unknown sport $it.")
        }
        val event = CalendarEvent(
            id = 0L, type = type, title = title, startDay = day, startMinuteOfDay = start,
            durationMin = op.durationMin, location = null, sportType = sport, targetDistanceMeters = null,
            isKeyEvent = op.isKeyEvent, recurrenceRule = null, recurrenceUntilDay = null,
            parentEventId = null, linkedActivityId = null, linkMethod = null,
            notes = text(op.note), createdAtMillis = now, updatedAtMillis = now,
            externalSource = null, externalId = null, intensity = null,
        )
        return AiDecision.Apply(AiStep.InsertCalendarEvent(op.aiId, event))
    }

    private fun workoutSport(workout: StrengthWorkout): SportType =
        if (workout.kind.isMobility) SportType.MOBILITY else SportType.STRENGTH

    /** The session types the editor offers for [sport] ([com.myhealth.ui.training.sessionTypesFor]). */
    fun typesFor(sport: SportType): List<SessionType> =
        SessionCatalog.ALL.filter { it.sportType.group == sport.group }.map { it.sessionType }.ifEmpty { listOf(SessionType.CROSS_TRAINING) }

    /** The sports a session can be planned for (the editor's list). */
    val PLANNABLE: List<SportType> = listOf(
        SportType.RUN_OUTDOOR, SportType.RUN_TREADMILL, SportType.RUN_TRAIL, SportType.STRENGTH,
        SportType.CYCLING, SportType.CYCLING_INDOOR, SportType.ROWING, SportType.SOCCER_TRAINING, SportType.SOCCER_MATCH,
        SportType.MOBILITY, SportType.SWIM, SportType.WALK, SportType.OTHER,
    )

    /** P29: a new workout is a home workout once home weights exist (the editor's rule). */
    fun defaultPlace(weights: EquipmentWeights): TrainingPlace =
        if (weights.home.isEmpty) TrainingPlace.GYM else TrainingPlace.HOME

    /** The sections of [com.myhealth.domain.engine.strength.PlaceWeights], as set_weights names them. */
    val WEIGHT_SECTIONS: List<String> = listOf("barbell", "dumbbells", "kettlebells", "medicineBalls", "machineStepKg", "cableStepKg")

    /** 12 → "12", 2.5 → "2.5", 1.25 → "1.25": a load as the AI and the change log read it. */
    fun kgText(kg: Double): String {
        val g = LoadLadder.grams(kg)
        val frac = g % 1000
        return if (frac == 0L) "${g / 1000}" else "${g / 1000}." + frac.toString().padStart(3, '0').trimEnd('0')
    }

    val WORKOUT_TYPES: Set<SessionType> = setOf(SessionType.STRENGTH_FULL, SessionType.STRENGTH_UPPER, SessionType.STRENGTH_LOWER, SessionType.MOBILITY)

    // --- helpers -----------------------------------------------------------------------------------

    /** Null when [aiId] can be used for a new row; otherwise the decision to return. */
    private fun newAiId(aiId: String, state: AiLocalState): AiDecision? = when {
        !AiIds.isAi(aiId) || aiId.length > 64 -> reject("New rows need an id starting with \"$AI_ID_PREFIX\".")
        state.link(aiId) != null -> AiDecision.AlreadyApplied
        else -> null
    }

    private fun resolve(ref: String, kind: AiKind, state: AiLocalState, parse: (String) -> Long?): Long? =
        if (AiIds.isAi(ref)) state.link(ref)?.takeIf { it.kind == kind }?.localKey?.toLongOrNull() else parse(ref)

    private fun muscles(names: List<String>): Set<MuscleGroup>? =
        names.map { enumOf<MuscleGroup>(it) ?: return null }.toSet()

    private inline fun <reified E : Enum<E>> enumOf(name: String): E? {
        val key = name.trim().uppercase().replace(' ', '_').replace('-', '_')
        return enumValues<E>().firstOrNull { it.name == key }
    }

    /** The video fields of a workout after an op; [base] is the workout before (null for a new one). */
    private data class Video(val url: String?, val title: String?, val minutes: Int?, val sourceText: String?) {
        fun applyTo(w: StrengthWorkout) = w.copy(videoUrl = url, videoTitle = title, durationMin = minutes, sourceText = sourceText)
    }

    private fun video(url: String?, title: String?, minutes: Int?, source: String?, base: StrengthWorkout?): Result<Video> {
        val removing = url != null && url.isBlank()
        val newUrl = when {
            url == null -> base?.videoUrl
            removing -> null
            else -> {
                val u = url.trim()
                if (u.length > MAX_URL || !u.startsWith("https://", ignoreCase = true) || !VideoLink.isWebLink(u)) {
                    return fail("videoUrl must be an https link to the video, e.g. https://www.youtube.com/watch?v=….")
                }
                VideoLink.normalise(u)
            }
        }
        if (newUrl == null) {
            if (!removing && (title != null || minutes != null || source != null)) return fail("videoTitle, videoMinutes and sourceText need a videoUrl.")
            return Result.success(Video(null, null, if (base?.videoUrl != null) null else base?.durationMin, null))
        }
        if (title != null && title.trim().length > MAX_VIDEO_TITLE) return fail("videoTitle: up to $MAX_VIDEO_TITLE characters.")
        if (minutes != null && minutes !in 1..MAX_DURATION_MIN) return fail("videoMinutes must be 1–$MAX_DURATION_MIN.")
        if (source != null && source.length > MAX_SOURCE_TEXT) return fail("sourceText: up to $MAX_SOURCE_TEXT characters; keep the exercise part.")
        return Result.success(
            Video(
                url = newUrl,
                title = title?.trim()?.takeIf { it.isNotEmpty() } ?: base?.videoTitle,
                minutes = minutes ?: base?.durationMin,
                sourceText = source?.trim()?.takeIf { it.isNotEmpty() } ?: base?.sourceText,
            ),
        )
    }

    private fun workoutName(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME }

    private fun text(raw: String?): String? = raw?.trim()?.take(MAX_TEXT)?.takeIf { it.isNotEmpty() }

    fun parseDay(iso: String): Long? = runCatching { LocalDate.parse(iso.trim()).toEpochDays() }.getOrNull()

    fun parseTime(hhmm: String): Int? {
        val m = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$").matchEntire(hhmm.trim()) ?: return null
        return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    }

    fun parsePace(mss: String): Int? {
        val m = Regex("^(\\d{1,2}):([0-5]\\d)$").matchEntire(mss.trim()) ?: return null
        return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    }

    private fun reject(reason: String) = AiDecision.Reject(reason)

    private fun <T> fail(reason: String): Result<T> = Result.failure(IllegalArgumentException(reason))

    private const val METERS_PER_KM = 1000.0
}
