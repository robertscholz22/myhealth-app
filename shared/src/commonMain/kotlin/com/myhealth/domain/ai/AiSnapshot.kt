package com.myhealth.domain.ai

import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.EquipmentWeightsRules
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadLadders
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.engine.suggest.SessionCatalog
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.DailyLoad
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.Exercise
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MovementPattern
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealLogSummary
import com.myhealth.domain.model.MealTemplate
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.PredictedCycle
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.WaterLog
import com.myhealth.domain.model.WorkoutStructure
import com.myhealth.domain.model.WorkoutStructureCodec
import com.myhealth.domain.engine.nutrition.MealMath
import com.myhealth.domain.engine.nutrition.MealQuantity
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.round

/**
 * P28: what the phone shows the AI, pushed to the relay. Groups that are off leave their fields
 * null; the relay's tools say so instead of guessing. Days are ISO dates in the phone's time zone.
 */
@Serializable
data class AiSnapshot(
    val version: Int = VERSION,
    val generatedAtMillis: Long,
    val today: String,
    val groups: List<String>,
    val window: AiWindow,
    val sports: List<String>,
    val equipment: List<String>,
    val exercises: List<AiExerciseDto>,
    val workouts: List<AiWorkoutDto>,
    val goals: List<AiGoalDto>,
    val sessions: List<AiSessionDto>,
    val events: List<AiEventDto>,
    val activities: List<AiActivityDto>,
    /** `ai-…` id → local snapshot id (`USER_…`, `w12`, `s34`) for every row the AI created. */
    val links: Map<String, String>,
    val load: AiLoadDto? = null,
    val body: AiBodyDto? = null,
    val cycle: AiCycleDto? = null,
    /** Plan 07: opt-in nutrition targets, intake totals, templates and top ingredients. */
    val nutrition: AiNutritionDto? = null,
    /** The values each field accepts, so the relay checks ops without its own copy of the enums. */
    val vocab: AiVocab = AiVocab.CURRENT,
    /** P29: the owner's weights per place; a missing section means the fixed steps. */
    val weights: EquipmentWeights? = null,
    /**
     * P29: `home` / `gym` → kind (`barbell`, `dumbbellPair`, …) → the loads the weights there make,
     * lightest first, at most [AiSnapshotBuilder.MAX_LISTED_LOADS]. Machines and cables are a step.
     */
    val possibleLoads: Map<String, Map<String, List<Double>>>? = null,
) {
    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val VERSION: Int = 1
        val JSON: Json = Json { explicitNulls = false; encodeDefaults = true }
    }
}

@Serializable
data class AiWindow(val from: String, val to: String)

@Serializable
data class AiVocab(
    val muscles: List<String>,
    val equipment: List<String>,
    val patterns: List<String>,
    val workoutKinds: List<String>,
    val intensities: List<String>,
    /** Plannable sport → the session types it accepts (the first is the default). */
    val sports: Map<String, List<String>>,
    /** Session types a workout can be planned as. */
    val workoutSessionTypes: List<String>,
    /** The intensity a session type gets when none is given (the catalog's). */
    val typeIntensity: Map<String, String>,
    val limits: Map<String, Double>,
) {
    companion object {
        val CURRENT: AiVocab = AiVocab(
            muscles = MuscleGroup.entries.map { it.name },
            equipment = Equipment.entries.map { it.name },
            patterns = MovementPattern.entries.map { it.name },
            workoutKinds = StrengthWorkoutKind.entries.map { it.name },
            intensities = Intensity.entries.map { it.name },
            sports = AiOpPlanner.PLANNABLE.associate { sport -> sport.name to AiOpPlanner.typesFor(sport).map { it.name } },
            workoutSessionTypes = AiOpPlanner.WORKOUT_TYPES.map { it.name },
            typeIntensity = SessionCatalog.ALL.associate { it.sessionType.name to it.intensity.name },
            limits = mapOf(
                "maxName" to AiOpPlanner.MAX_NAME.toDouble(),
                "maxRows" to AiOpPlanner.MAX_ROWS.toDouble(),
                "maxSets" to AiOpPlanner.MAX_SETS.toDouble(),
                "maxReps" to AiOpPlanner.MAX_REPS.toDouble(),
                "minSeconds" to AiOpPlanner.MIN_SECONDS.toDouble(),
                "maxSeconds" to AiOpPlanner.MAX_SECONDS.toDouble(),
                "maxLoadKg" to AiOpPlanner.MAX_LOAD_KG,
                "maxRestSec" to AiOpPlanner.MAX_REST_SEC.toDouble(),
                "maxDurationMin" to AiOpPlanner.MAX_DURATION_MIN.toDouble(),
                "maxDistanceKm" to AiOpPlanner.MAX_DISTANCE_KM,
                "minPaceSec" to AiOpPlanner.MIN_PACE_SEC.toDouble(),
                "maxPaceSec" to AiOpPlanner.MAX_PACE_SEC.toDouble(),
                "maxDaysAhead" to AiOpPlanner.MAX_DAYS_AHEAD.toDouble(),
                "maxUrl" to AiOpPlanner.MAX_URL.toDouble(),
                "maxVideoTitle" to AiOpPlanner.MAX_VIDEO_TITLE.toDouble(),
                "maxSourceText" to AiOpPlanner.MAX_SOURCE_TEXT.toDouble(),
                "minWeightKg" to EquipmentWeightsRules.MIN_KG,
                "maxWeightKg" to EquipmentWeightsRules.MAX_KG,
                "maxWeightCount" to EquipmentWeightsRules.MAX_COUNT.toDouble(),
                "maxWeightEntries" to EquipmentWeightsRules.MAX_ENTRIES.toDouble(),
                "minStepKg" to EquipmentWeightsRules.MIN_STEP_KG,
                "maxStepKg" to EquipmentWeightsRules.MAX_STEP_KG,
                "defaultBarKg" to EquipmentWeightsRules.DEFAULT_BAR_KG,
            ),
        )
    }
}

@Serializable
data class AiExerciseDto(
    val id: String,
    val name: String,
    val primary: List<String>,
    val secondary: List<String>,
    val equipment: String,
    val pattern: String,
    val timed: Boolean,
    val oneSided: Boolean,
    /** `catalog`, `mine` (made by the owner), `ai` (made by the AI) or `family` (shared by a family member). */
    val source: String,
    /** The AI created it. */
    val byAi: Boolean = false,
    /** update_exercise may change it (`ai` and `mine`). */
    val editable: Boolean = false,
    val notes: String? = null,
    /**
     * P29, dumbbell and kettlebell exercises: 2 = a dumbbell pair, 1 = one implement (goblet
     * squat, every kettlebell exercise — P29.9). The load is always the weight of one implement.
     */
    val implements: Int? = null,
)

@Serializable
data class AiWorkoutDto(
    val id: String,
    val name: String,
    val kind: String,
    val minutes: Int,
    val rows: List<AiWorkoutRow>,
    val video: Boolean,
    val byAi: Boolean,
    val notes: String? = null,
    val videoUrl: String? = null,
    val videoTitle: String? = null,
    val videoMinutes: Int? = null,
    /** P29: HOME or GYM — whose weights the loads are rounded to. */
    val place: String = "GYM",
)

@Serializable
data class AiGoalDto(
    val title: String,
    val type: String,
    val day: String? = null,
    val distanceKm: Double? = null,
    val timeSec: Int? = null,
    val priority: Int,
    /** Plan 07: full target fields for non-running goals too. */
    val targetWeightKg: Double? = null,
    val targetFtpWatts: Int? = null,
    val targetSessionsPerWeek: Int? = null,
    val targetLoadKg: Double? = null,
    val linkedExerciseId: String? = null,
)

@Serializable
data class AiSessionDto(
    val id: String,
    val day: String,
    val start: String? = null,
    val sport: String,
    val sessionType: String,
    val intensity: String,
    val durationMin: Int? = null,
    val distanceKm: Double? = null,
    val pace: String? = null,
    val loadAu: Double? = null,
    val workout: String? = null,
    val description: String? = null,
    val status: String,
    val locked: Boolean,
    /** Whether the AI may change or delete it (not locked, still planned, not in the past). */
    val changeable: Boolean,
    val byAi: Boolean,
    /** Plan 07: structured interval steps when present. */
    val structure: WorkoutStructure? = null,
)

@Serializable
data class AiEventDto(
    val day: String,
    val start: String? = null,
    val durationMin: Int? = null,
    val title: String,
    val type: String,
    val sport: String? = null,
    val intensity: String? = null,
    val key: Boolean,
)

@Serializable
data class AiActivityDto(
    val day: String,
    val sport: String,
    val durationMin: Int,
    val distanceKm: Double? = null,
    val loadAu: Double? = null,
    val avgHr: Int? = null,
    val rpe: Int? = null,
)

@Serializable
data class AiMuscleLoadEntry(
    val au: Int,
    val band: String,
)

@Serializable
data class AiPrDto(
    val kind: String,
    val value: Double,
    val day: String,
)

@Serializable
data class AiLoadDto(
    val days: List<AiDayLoad>,
    val progress: List<AiProgressDto>,
    val muscleLoad: Map<String, AiMuscleLoadEntry>? = null,
    val vdot: Double? = null,
    val runningPrs: List<AiPrDto>? = null,
    val rideBests: List<AiPrDto>? = null,
)

@Serializable
data class AiDayLoad(
    val day: String,
    val loadAu: Double,
    val fitness: Double,
    val fatigue: Double,
    val acwr: Double? = null,
    val recovery: Int? = null,
)

@Serializable
data class AiProgressDto(
    val exerciseId: String,
    val loadKg: Double? = null,
    val reps: Int? = null,
    val seconds: Int? = null,
    val lastFeedback: String? = null,
)

@Serializable
data class AiHrZoneDto(
    val index: Int,
    val lowBpm: Int,
    val highBpm: Int? = null,
)

@Serializable
data class AiSleepNightDto(
    val day: String,
    val hours: Double,
    val deepMin: Int? = null,
    val remMin: Int? = null,
    val score: Int? = null,
)

@Serializable
data class AiWellnessDto(
    val status: String,
    val soreness: Int? = null,
    val fatigue: Int? = null,
    val stress: Int? = null,
    val mood: Int? = null,
    val soreMuscles: List<String> = emptyList(),
    val note: String? = null,
)

@Serializable
data class AiBodyDto(
    val age: Int? = null,
    val sex: String? = null,
    val weightKg: Double? = null,
    val restingHr: Int? = null,
    val maxHr: Int? = null,
    val sleepHoursAvg7d: Double? = null,
    val recoveryToday: Int? = null,
    val recoveryBand: String? = null,
    /** Plan 07: richer physiology & recovery context. */
    val hrZones: List<AiHrZoneDto>? = null,
    val lthrBpm: Int? = null,
    val ftpWatts: Int? = null,
    val sleepNights: List<AiSleepNightDto>? = null,
    val hrvAvg7dMs: Double? = null,
    val hrvLatestMs: Double? = null,
    val wellnessToday: AiWellnessDto? = null,
)

@Serializable
data class AiNutritionTargetDto(
    val day: String,
    val dayType: String,
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val fiberG: Int,
    val waterMl: Int,
)

@Serializable
data class AiDayIntakeDto(
    val day: String,
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val waterMl: Int,
    val slots: Map<String, Int> = emptyMap(),
)

@Serializable
data class AiMealTemplateDto(
    val id: String,
    val name: String,
    val servings: Double,
    val defaultSlot: String? = null,
    val kcalPerServing: Int,
    val proteinPerServing: Int,
    val carbsPerServing: Int,
    val fatPerServing: Int,
    val ingredients: List<String> = emptyList(),
    val byAi: Boolean = false,
)

@Serializable
data class AiIngredientDto(
    val id: Long,
    val name: String,
    val brand: String? = null,
    val basis: String,
    val kcal: Double,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
)

@Serializable
data class AiNutritionDto(
    val targets: List<AiNutritionTargetDto> = emptyList(),
    val intake: List<AiDayIntakeDto> = emptyList(),
    val templates: List<AiMealTemplateDto> = emptyList(),
    val ingredients: List<AiIngredientDto> = emptyList(),
)

data class AiNutritionInput(
    val targets: List<NutritionTarget> = emptyList(),
    val meals: List<MealLogSummary> = emptyList(),
    val water: List<WaterLog> = emptyList(),
    val templates: List<MealTemplate> = emptyList(),
    val ingredients: List<Ingredient> = emptyList(),
)

@Serializable
data class AiCycleDto(
    val phase: String,
    val dayOfCycle: Int,
    val nextPeriodStart: String,
    val predicted: Boolean,
    val periodsAhead: List<AiWindow>,
)

/** Everything the snapshot is built from; the sync service reads it from the repositories. */
data class AiSnapshotInput(
    val nowMillis: Long,
    val today: Long,
    val groups: Set<AiDataGroup>,
    val exercises: List<Exercise>,
    /** Ids of the owner's own (not archived) exercises; the rest of [exercises] is the catalog. */
    val ownExerciseIds: Set<String>,
    /** Own exercises that came from a family member's share (read-only). */
    val sharedInExerciseIds: Set<String> = emptySet(),
    val exerciseNotes: Map<String, String> = emptyMap(),
    val equipment: Set<Equipment>,
    val sports: List<String>,
    val workouts: List<StrengthWorkout>,
    val goals: List<Goal>,
    val sessions: List<PlannedSession>,
    /** Calendar events expanded per day (recurrences included). */
    val events: List<EventOccurrence>,
    val activities: List<ActivitySummary>,
    /** Activity id → load (TRIMP / AU), when computed. */
    val activityLoad: Map<Long, Double>,
    val links: List<AiLink>,
    val dailyLoads: List<DailyLoad> = emptyList(),
    val progress: List<ExerciseProgress> = emptyList(),
    val muscleLoad: Map<String, AiMuscleLoadEntry>? = null,
    val vdot: Double? = null,
    val runningPrs: List<AiPrDto>? = null,
    val rideBests: List<AiPrDto>? = null,
    val body: AiBodyDto? = null,
    val cycle: CycleStatus? = null,
    val predictedCycles: List<PredictedCycle> = emptyList(),
    val weights: EquipmentWeights = EquipmentWeights(),
    val nutrition: AiNutritionInput? = null,
)

object AiSnapshotBuilder {

    const val DAYS_BACK: Int = 28
    const val DAYS_AHEAD: Int = 84

    /** P29: each possible-loads list is cut to its lightest this many (the relay cuts the same). */
    const val MAX_LISTED_LOADS: Int = 200

    /**
     * P29: the loads each kind of equipment can make at one place, by the names the AI reads.
     * Kinds without a limit there are left out; so are machines and cables (a step, no list).
     */
    fun possibleLoads(place: PlaceWeights): Map<String, List<Double>> = buildMap {
        // A pair list only names loads the owner has two of; without a pair it is left out (P29.9).
        fun put(key: String, equipment: Equipment, implements: Int) {
            val ladder = LoadLadders.of(place, equipment, implements, fallBackToOne = false) as? LoadLadder.Discrete ?: return
            put(key, ladder.loads.take(MAX_LISTED_LOADS))
        }
        put("barbell", Equipment.BARBELL, 1)
        put("dumbbellPair", Equipment.DUMBBELL, 2)
        put("dumbbellSingle", Equipment.DUMBBELL, 1)
        put("kettlebellPair", Equipment.KETTLEBELL, 2)
        put("kettlebellSingle", Equipment.KETTLEBELL, 1)
        put("medicineBall", Equipment.MEDICINE_BALL, 1)
    }

    fun build(input: AiSnapshotInput): AiSnapshot {
        val from = input.today - DAYS_BACK
        val to = input.today + DAYS_AHEAD
        val links = input.links.associateBy { it.kind to it.localKey }
        val aiExerciseIds = input.links.filter { it.kind == AiKind.EXERCISE }.mapTo(mutableSetOf()) { it.localKey }
        val groups = input.groups + AiDataGroup.BASICS

        fun inWindow(day: Long) = day in from..to

        return AiSnapshot(
            generatedAtMillis = input.nowMillis,
            today = iso(input.today),
            groups = AiDataGroup.entries.filter { it in groups }.map { it.name },
            window = AiWindow(iso(from), iso(to)),
            sports = input.sports,
            equipment = input.equipment.sortedBy { it.ordinal }.map { it.name },
            exercises = input.exercises.map { e ->
                AiExerciseDto(
                    id = e.id, name = e.name, primary = e.primary.map { it.name }, secondary = e.secondary.map { it.name },
                    equipment = e.equipment.name, pattern = e.pattern.name, timed = e.isTimed, oneSided = e.unilateral,
                    source = when (e.id) {
                        in aiExerciseIds -> "ai"
                        in input.sharedInExerciseIds -> "family"
                        in input.ownExerciseIds -> "mine"
                        else -> "catalog"
                    },
                    byAi = e.id in aiExerciseIds,
                    editable = e.id in input.ownExerciseIds && e.id !in input.sharedInExerciseIds,
                    notes = input.exerciseNotes[e.id],
                    implements = ProgressionDefaults.implementsFor(e)
                        .takeIf { ProgressionDefaults.carriesLoad(e) && (e.equipment == Equipment.DUMBBELL || e.equipment == Equipment.KETTLEBELL) },
                )
            },
            workouts = input.workouts.map { w ->
                AiWorkoutDto(
                    id = AiIds.workout(w.id), name = w.name, kind = w.kind.name, minutes = w.estimatedMinutes,
                    rows = w.exercises.sortedBy { it.orderIndex }.map { r ->
                        AiWorkoutRow(
                            r.exerciseId, r.sets, r.reps, r.seconds, r.loadKg, r.restSec, r.note, r.sourceLine,
                            warmup = r.isWarmup.takeIf { it },
                            supersetGroup = r.supersetGroup,
                        )
                    },
                    video = w.videoUrl != null, byAi = (AiKind.WORKOUT to w.id.toString()) in links, notes = w.notes,
                    videoUrl = w.videoUrl, videoTitle = w.videoTitle, videoMinutes = w.durationMin?.takeIf { w.videoUrl != null },
                    place = w.place.name,
                )
            },
            goals = input.goals.filter { it.status == GoalStatus.ACTIVE }.sortedBy { it.priority }.map { g ->
                AiGoalDto(
                    title = g.title, type = g.type.name, day = g.targetDay?.let(::iso),
                    distanceKm = g.targetDistanceMeters?.let { km(it) }, timeSec = g.targetTimeSec, priority = g.priority,
                    targetWeightKg = g.targetWeightKg,
                    targetSessionsPerWeek = g.targetValue?.toInt().takeIf { g.type == GoalType.BUILD_MUSCLE },
                    targetLoadKg = g.targetValue.takeIf { g.type != GoalType.BUILD_MUSCLE },
                    linkedExerciseId = g.linkedExerciseId,
                )
            },
            sessions = input.sessions.filter { inWindow(it.day) }.sortedWith(compareBy({ it.day }, { it.startMinuteOfDay ?: 0 })).map { s ->
                AiSessionDto(
                    id = AiIds.session(s.id), day = iso(s.day), start = s.startMinuteOfDay?.let(::hhmm),
                    sport = s.sportType.name, sessionType = s.sessionType.name, intensity = s.intensity.name,
                    durationMin = s.targetDurationMin, distanceKm = s.targetDistanceMeters?.let { km(it) },
                    pace = s.targetPaceSecPerKm?.let(::pace), loadAu = s.estimatedTrimp?.let(::one),
                    workout = s.workoutId?.let(AiIds::workout), description = s.description, status = s.status.name,
                    locked = s.locked, changeable = isChangeable(s, input.today),
                    byAi = (AiKind.SESSION to s.id.toString()) in links,
                    structure = WorkoutStructureCodec.decode(s.structureJson),
                )
            },
            events = input.events.filter { inWindow(it.occurrenceDay) }
                .sortedWith(compareBy({ it.occurrenceDay }, { it.effectiveStartMinuteOfDay ?: 0 })).map { e ->
                    AiEventDto(
                        day = iso(e.occurrenceDay), start = e.effectiveStartMinuteOfDay?.let(::hhmm), durationMin = e.effectiveDurationMin,
                        title = e.effectiveTitle, type = e.type.name, sport = e.sportType?.name, intensity = e.intensity?.name,
                        key = e.isKeyEvent,
                    )
                },
            activities = input.activities.filter { it.day in from..input.today }.sortedBy { it.startAtMillis }.map { a ->
                AiActivityDto(
                    day = iso(a.day), sport = a.sportType.name, durationMin = (a.durationSec + 30) / 60,
                    distanceKm = a.distanceMeters?.let { km(it) }, loadAu = input.activityLoad[a.id]?.let(::one),
                    avgHr = a.avgHr, rpe = a.rpe,
                )
            },
            links = input.links.associate { l ->
                l.aiId to when (l.kind) {
                    AiKind.EXERCISE -> l.localKey
                    AiKind.WORKOUT -> "w${l.localKey}"
                    AiKind.SESSION -> "s${l.localKey}"
                    AiKind.MEAL_TEMPLATE -> "m${l.localKey}"
                    AiKind.MEAL_LOG -> "ml${l.localKey}"
                    AiKind.EVENT -> "e${l.localKey}"
                }
            },
            load = if (AiDataGroup.LOAD in groups) {
                AiLoadDto(
                    days = input.dailyLoads.filter { it.day in from..input.today }.sortedBy { it.day }.map { d ->
                        AiDayLoad(iso(d.day), one(d.trimp), one(d.ctl), one(d.atl), d.acwr?.let(::two), d.recoveryScore)
                    },
                    progress = input.progress.map { p -> AiProgressDto(p.exerciseId, p.loadKg, p.reps, p.seconds, p.lastFeedback?.name) },
                    muscleLoad = input.muscleLoad,
                    vdot = input.vdot?.let(::one),
                    runningPrs = input.runningPrs,
                    rideBests = input.rideBests,
                )
            } else {
                null
            },
            weights = input.weights,
            possibleLoads = mapOf("home" to possibleLoads(input.weights.home), "gym" to possibleLoads(input.weights.gym)),
            body = input.body.takeIf { AiDataGroup.BODY in groups },
            cycle = input.cycle?.takeIf { AiDataGroup.CYCLE in groups }?.let { c ->
                AiCycleDto(
                    phase = c.phase.name, dayOfCycle = c.dayOfCycle, nextPeriodStart = iso(c.nextPeriodStart), predicted = c.isPredicted,
                    periodsAhead = input.predictedCycles.filter { it.periodEnd >= input.today && it.periodStart <= to }
                        .map { AiWindow(iso(it.periodStart), iso(it.periodEnd)) },
                )
            },
            nutrition = input.nutrition?.takeIf { AiDataGroup.NUTRITION in groups }?.let { n ->
                buildNutrition(n, input.today, links)
            },
        )
    }

    private fun buildNutrition(
        n: AiNutritionInput,
        today: Long,
        links: Map<Pair<AiKind, String>, AiLink>,
    ): AiNutritionDto {
        val targetFrom = today - 14L
        val targetTo = today + 7L
        val targets = n.targets
            .filter { it.day in targetFrom..targetTo }
            .sortedBy { it.day }
            .map { t ->
                AiNutritionTargetDto(
                    day = iso(t.day), dayType = t.dayType.name, kcal = t.kcal, proteinG = t.proteinG,
                    carbsG = t.carbsG, fatG = t.fatG, fiberG = t.fiberG, waterMl = t.waterMl,
                )
            }
        val mealsByDay = n.meals.filter { it.day in targetFrom..today }.groupBy { it.day }
        val waterByDay = n.water.filter { it.day in targetFrom..today }.groupBy { it.day }
            .mapValues { (_, list) -> list.sumOf { it.ml } }
        val intakeDays = (mealsByDay.keys + waterByDay.keys).sorted()
        val intake = intakeDays.map { day ->
            val dayMeals = mealsByDay[day].orEmpty()
            val totals = dayMeals.fold(MacroTotals.ZERO) { acc, m -> acc + m.totals }
            val slotKcal = dayMeals.groupBy { it.slot.name }
                .mapValues { (_, list) -> list.sumOf { it.totals.kcal }.toInt() }
            AiDayIntakeDto(
                day = iso(day),
                kcal = totals.kcal.toInt(),
                proteinG = totals.proteinG.toInt(),
                carbsG = totals.carbsG.toInt(),
                fatG = totals.fatG.toInt(),
                waterMl = waterByDay[day] ?: 0,
                slots = slotKcal,
            )
        }
        val ingredientById = n.ingredients.associateBy { it.id }
        val templates = n.templates
            .filter { !it.archived }
            .sortedWith(compareByDescending<MealTemplate> { it.isFavorite }.thenByDescending { it.useCount }.thenBy { it.name })
            .take(60)
            .map { tpl ->
                val totals = tpl.items.fold(MacroTotals.ZERO) { acc, item ->
                    val ing = ingredientById[item.ingredientId] ?: return@fold acc
                    acc + MealMath.nutrientsFor(MealQuantity(item.quantity, item.unit), ing).totals
                }
                val div = tpl.servings.coerceAtLeast(0.1)
                AiMealTemplateDto(
                    id = AiIds.mealTemplate(tpl.id),
                    name = tpl.name,
                    servings = tpl.servings,
                    defaultSlot = tpl.defaultSlot?.name,
                    kcalPerServing = (totals.kcal / div).toInt(),
                    proteinPerServing = (totals.proteinG / div).toInt(),
                    carbsPerServing = (totals.carbsG / div).toInt(),
                    fatPerServing = (totals.fatG / div).toInt(),
                    ingredients = tpl.items.mapNotNull { ingredientById[it.ingredientId]?.name }.distinct().take(12),
                    byAi = (AiKind.MEAL_TEMPLATE to tpl.id.toString()) in links,
                )
            }
        val ingredients = n.ingredients
            .filter { !it.archived }
            .sortedWith(compareByDescending<Ingredient> { it.isFavorite }.thenByDescending { it.useCount }.thenByDescending { it.lastUsedAtMillis ?: 0L })
            .take(120)
            .map { i ->
                AiIngredientDto(
                    id = i.id, name = i.name, brand = i.brand, basis = i.basis.name,
                    kcal = one(i.kcal), proteinG = i.proteinG?.let(::one),
                    carbsG = i.carbsG?.let(::one), fatG = i.fatG?.let(::one),
                )
            }
        return AiNutritionDto(targets = targets, intake = intake, templates = templates, ingredients = ingredients)
    }

    /** The same rule [AiOpPlanner] applies before it changes or deletes a session. */
    fun isChangeable(s: PlannedSession, today: Long): Boolean =
        !s.locked && s.status == PlannedStatus.PLANNED && s.linkedActivityId == null && s.day >= today

    fun iso(day: Long): String = LocalDate.fromEpochDays(day.toInt()).toString()

    fun hhmm(minute: Int): String = "${(minute / 60).toString().padStart(2, '0')}:${(minute % 60).toString().padStart(2, '0')}"

    fun pace(sec: Int): String = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

    private fun km(meters: Double): Double = round(meters / 10.0) / 100.0
    private fun one(v: Double): Double = round(v * 10.0) / 10.0
    private fun two(v: Double): Double = round(v * 100.0) / 100.0
}
