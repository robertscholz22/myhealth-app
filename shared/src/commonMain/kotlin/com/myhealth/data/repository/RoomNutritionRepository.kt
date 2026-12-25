package com.myhealth.data.repository

import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.engine.suggest.SessionCatalog
import com.myhealth.data.db.dao.NutritionDao
import com.myhealth.data.mapper.toDomain
import com.myhealth.data.mapper.toEntity
import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.todayEpochDay
import com.myhealth.domain.engine.nutrition.DayTypeResolver
import com.myhealth.domain.engine.nutrition.NutritionDefaults
import com.myhealth.domain.engine.nutrition.NutritionTargetEngine
import com.myhealth.domain.engine.nutrition.NutritionTargetInput
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.Profile
import com.myhealth.domain.model.WaterLog
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.util.AppError
import com.myhealth.domain.util.Outcome
import com.myhealth.data.time.timeZone
import com.myhealth.domain.engine.nutrition.GoalNutritionInput
import com.myhealth.domain.engine.nutrition.GoalNutritionResolver
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.util.epochDayDate
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import com.myhealth.domain.util.runCatchingApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/**
 * Room-backed [NutritionRepository] over `nutrition_target_snapshot` / `water_log` (PLAN §2.2.5).
 *
 * [ensureTarget] is the cache-invalidation entry point of P4.12: it gathers the engine inputs
 * (profile, the newest weight and body-fat measurement inside 30 days, the day's Health Connect
 * summary, the day's completed activities and still-planned sessions, and the events of
 * `day - 1 .. day + 1` for [DayTypeResolver]), hashes them together with the TDEE rung the ladder
 * of §3.1.3 lands on, and only recomputes + rewrites the snapshot when that hash differs from the
 * stored one. The BMR/TDEE half of the engine is evaluated to build the hash — it is pure and
 * cheap — while the macro split, the explanation string and the write are what the hash gates.
 */
class RoomNutritionRepository(
    private val nutritionDao: NutritionDao,
    private val profileRepo: ProfileRepository,
    private val bodyRepo: BodyRepository,
    private val healthRepo: HealthRepository,
    private val activityRepo: ActivityRepository,
    private val planRepo: PlanRepository,
    private val calendarRepo: CalendarRepository,
    private val engine: NutritionTargetEngine,
    private val clock: PlatformClock,
    /**
     * P11.2: `null` wherever cycle tracking is not wired (and in the tests that predate it). The
     * repository asks it for a day's [com.myhealth.domain.model.CycleStatus] only while
     * `isTrackingEnabled()` is true; the target itself never changes, only its explanation.
     */
    private val cycleRepo: CycleRepository? = null,
    /** P33: the goals that steer the target. `null` (older tests) keeps the profile's goal weight. */
    private val goalRepo: GoalRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : NutritionRepository {

    private val weightGoalMover = goalRepo?.let { WeightGoalMover(profileRepo, it, clock) }

    override fun observeTarget(day: Long): Flow<NutritionTarget?> =
        nutritionDao.observeTarget(day).map { it?.toDomain() }

    override fun observeTargets(fromDay: Long, toDay: Long): Flow<List<NutritionTarget>> =
        nutritionDao.observeTargets(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getTarget(day: Long): NutritionTarget? =
        withContext(ioDispatcher) { nutritionDao.getTarget(day)?.toDomain() }

    override suspend fun ensureTarget(day: Long): Outcome<NutritionTarget> = withContext(ioDispatcher) {
        val storedProfile = profileRepo.getProfile()
            ?: return@withContext Outcome.Err(
                AppError.Validation("profile", "Complete onboarding to get nutrition targets."),
            )

        val profile = weightGoalMover?.moveIfNeeded(storedProfile) ?: storedProfile
        val date = day.epochDayDate()
        val input = gatherInput(date, profile)
        val dayHash = dayHash(input)
        val hash = input.goals?.let { dayHash + GOAL_HASH_SEPARATOR + goalHash(it) } ?: dayHash

        val stored = nutritionDao.getTarget(day)?.toDomain()
        // P33: a new or changed goal is about the days to come, so past days ignore the goal part.
        val unchanged = stored != null && if (input.isDayComplete) {
            val storedDayHash = stored.inputsHash.substringBefore(GOAL_HASH_SEPARATOR)
            // 0.20.1: a past day computed before the last measured weight counted stays as it was.
            storedDayHash == dayHash ||
                (input.olderWeight != null && storedDayHash == dayHash(input.copy(olderWeight = null)))
        } else {
            stored.inputsHash == hash
        }
        if (stored != null && unchanged) return@withContext Outcome.Ok(stored)

        val computed = engine.compute(input).copy(inputsHash = hash, computedAtMillis = clock.millis())
        when (val write = runCatchingApp { nutritionDao.upsertTarget(computed.toEntity()) }) {
            is Outcome.Err -> write
            is Outcome.Ok -> Outcome.Ok(computed)
        }
    }

    override suspend fun upsertTarget(target: NutritionTarget): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { nutritionDao.upsertTarget(target.toEntity()) }
    }

    override suspend fun deleteTarget(day: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { nutritionDao.deleteById(day) }
    }

    // ---- target inputs -----------------------------------------------------------------------

    private suspend fun gatherInput(
        date: LocalDate,
        profile: Profile,
    ): NutritionTargetInput {
        val day = date.toEpochDays()
        val window = NutritionDefaults.MEASUREMENT_MAX_AGE_DAYS
        val latestWeight = bodyRepo.latestWeight(window)
        val completed = activityRepo.getByDay(day)
        val events = calendarRepo.observeOccurrences(day - 1, day + 1).first()
        val doneGroups = completed.map { it.sportGroup }.toSet()
        // POLISH-36: a session ticked off without a recorded activity was still trained, and a
        // calendar match / soccer training / race costs energy although it is not a plan session.
        // Both used to count for nothing: a match day got the rest-day energy.
        val planned = planRepo.getSessions(day, day).filter {
            it.status == PlannedStatus.PLANNED ||
                (it.status == PlannedStatus.COMPLETED && it.linkedActivityId == null && it.sportType.group !in doneGroups)
        } + eventSessions(day, events, doneGroups)
        val goals = goalInput(day, profile, completed)
        val dayType = DayTypeResolver.resolve(
            DayTypeResolver.Input(
                date = date,
                events = events + raceGoalEvents(day, events, goals?.goals.orEmpty()),
                plannedSessions = planned,
                completedSessions = completed,
            ),
        )
        return NutritionTargetInput(
            date = date,
            profile = profile,
            latestWeight = latestWeight,
            latestBodyFat = bodyRepo.latestWithBodyFat(window),
            actualDailySummary = healthRepo.getDay(day),
            completedSessions = completed,
            plannedSessions = planned,
            dayType = dayType,
            isDayComplete = day < clock.todayEpochDay(),
            cycleStatus = cycleStatusFor(day),
            goals = goals,
            olderWeight = if (latestWeight == null) bodyRepo.latestWeight(NutritionDefaults.ANY_AGE_DAYS) else null,
        )
    }

    /** P33: the goals of [day] and what they need to know, or `null` for days the profile still rules. */
    private suspend fun goalInput(
        day: Long,
        profile: Profile,
        completed: List<ActivitySummary>,
    ): GoalNutritionInput? {
        val repo = goalRepo ?: return null
        val movedDay = profile.weightGoalMovedDay
        if (movedDay != null && day < movedDay) return null
        val goals = GoalNutritionResolver.goalsOn(repo.observeAll().first(), day) { millis ->
            Instant.fromEpochMilliseconds(millis).toLocalDateTime(clock.timeZone).date.toEpochDays()
        }
        if (goals.isEmpty()) return GoalNutritionInput(day, goals, null, trainsStrength = false, hasLongSession = false)

        // Future days look at the weight and the training around today, the newest that is known.
        val anchor = minOf(day, clock.todayEpochDay())
        val weights = bodyRepo.observeRange(anchor - AVERAGE_WEIGHT_DAYS + 1, anchor).first().mapNotNull { it.weightKg }
        return GoalNutritionInput(
            day = day,
            goals = goals,
            averageWeightKg = weights.takeIf { it.isNotEmpty() }?.average(),
            trainsStrength = goals.any { it.type == GoalType.BUILD_MUSCLE } &&
                strengthSessionsAround(anchor) >= NutritionDefaults.MUSCLE_MIN_SESSIONS,
            hasLongSession = hasLongSession(day, completed),
        )
    }

    /** Strength sessions done in the last week or planned for the next one, each counted once. */
    private suspend fun strengthSessionsAround(anchor: Long): Int {
        val from = anchor - NutritionDefaults.MUSCLE_WINDOW_BACK_DAYS
        val to = anchor + NutritionDefaults.MUSCLE_WINDOW_AHEAD_DAYS
        val today = clock.todayEpochDay()
        val done = activityRepo.observeRange(from, to).first().filter { it.sportGroup == SportGroup.STRENGTH }
        val doneDays = done.map { it.day }.toSet()
        val planned = planRepo.getSessions(from, to).count { session ->
            session.sportType.group == SportGroup.STRENGTH && session.day !in doneDays &&
                (session.status == PlannedStatus.COMPLETED ||
                    (session.status == PlannedStatus.PLANNED && session.day >= today))
        }
        return done.size + planned
    }

    /** A long run in the plan, or 75 minutes and more of endurance, planned or done. */
    private suspend fun hasLongSession(day: Long, completed: List<ActivitySummary>): Boolean =
        planRepo.getSessions(day, day).any {
            it.status != PlannedStatus.SKIPPED && (
                it.sessionType == SessionType.LONG_RUN ||
                    (it.sportType.group in ENDURANCE_GROUPS &&
                        (it.targetDurationMin ?: 0) >= NutritionDefaults.LONG_SESSION_MIN)
                )
        } || completed.any {
            it.sportGroup in ENDURANCE_GROUPS && it.durationSec / 60.0 >= NutritionDefaults.LONG_SESSION_MIN
        }

    /**
     * P33: a race goal without a calendar entry still makes its date a race day. Only the day type
     * sees these events: the race itself has no known duration to take energy from.
     */
    private fun raceGoalEvents(day: Long, events: List<EventOccurrence>, goals: List<Goal>): List<EventOccurrence> =
        GoalNutritionResolver.raceDays(goals)
            .filterKeys { raceDay ->
                raceDay in day - 1..day + 1 && events.none { it.occurrenceDay == raceDay && it.type == EventType.RACE }
            }
            .map { (raceDay, goal) ->
                EventOccurrence(
                    eventId = -goal.id,
                    occurrenceDay = raceDay,
                    type = EventType.RACE,
                    effectiveTitle = goal.title,
                    effectiveStartMinuteOfDay = null,
                    effectiveDurationMin = null,
                    isOverride = false,
                    linkedActivityId = null,
                    sportType = null,
                    targetDistanceMeters = goal.targetDistanceMeters,
                    isKeyEvent = true,
                )
            }

    private fun goalHash(input: GoalNutritionInput): String = TargetInputsHash.of(
        mapOf(
            "goals" to input.goals.sortedBy { it.id }.joinToString(";") { goal ->
                listOf(
                    goal.id, goal.type.name, goal.status.name, goal.priority, goal.targetDay, goal.isRace,
                    TargetInputsHash.num(goal.targetWeightKg), TargetInputsHash.num(goal.targetDistanceMeters),
                    goal.adjustsNutrition, TargetInputsHash.num(goal.weeklyPaceKg),
                ).joinToString(",")
            },
            "averageWeight" to TargetInputsHash.num(input.averageWeightKg),
            "trainsStrength" to input.trainsStrength.toString(),
            "longSession" to input.hasLongSession.toString(),
        ),
    )

    /**
     * The day's match / soccer training / race events as planned sessions with the catalog's
     * duration and load. An event is left out once an activity of its sport was recorded on the
     * day: the activity then carries the energy, and counting the event too would count it twice.
     */
    private fun eventSessions(
        day: Long,
        events: List<EventOccurrence>,
        doneGroups: Set<SportGroup>,
    ): List<PlannedSession> =
        events.filter { it.occurrenceDay == day && it.linkedActivityId == null }.mapNotNull { event ->
            val entry = SessionCatalog.forEvent(event.type) ?: return@mapNotNull null
            if (entry.sportType.group in doneGroups) return@mapNotNull null
            val minutes = event.effectiveDurationMin ?: entry.defaultMin
            PlannedSession(
                id = -event.eventId,
                planId = null,
                day = day,
                startMinuteOfDay = event.effectiveStartMinuteOfDay,
                sportType = entry.sportType,
                sessionType = entry.sessionType,
                intensity = entry.intensity,
                targetDurationMin = minutes,
                targetDistanceMeters = event.targetDistanceMeters,
                targetPaceSecPerKm = null,
                estimatedTrimp = entry.estTrimpFor(minutes),
                description = event.effectiveTitle,
                rationale = null,
                status = PlannedStatus.PLANNED,
                locked = true,
                linkedActivityId = null,
                sourceSuggestionId = null,
                createdAtMillis = 0L,
                updatedAtMillis = 0L,
            )
        }

    /** The day's cycle status, or `null` when there is no tracker or it is switched off (P11.2). */
    private suspend fun cycleStatusFor(day: Long) = cycleRepo
        ?.takeIf { it.isTrackingEnabled().first() }
        ?.statusFor(day)

    private fun dayHash(input: NutritionTargetInput): String {
        val energy = engine.energySummary(input)
        return TargetInputsHash.of(hashFields(input, energy.tdeeSource.name, energy.tdeeKcal))
    }

    /** The `inputsHash` field set of P4.12. Keys are sorted by [TargetInputsHash]. */
    private fun hashFields(
        input: NutritionTargetInput,
        tdeeSource: String,
        tdeeValue: Double,
    ): Map<String, String?> = mapOf(
        "profileUpdatedAt" to input.profile.updatedAtMillis.toString(),
        "weight" to TargetInputsHash.num(input.latestWeight?.weightKg),
        "bodyFat" to TargetInputsHash.num(input.latestBodyFat?.bodyFatPercent),
        "goalWeight" to TargetInputsHash.num(input.profile.goalWeightKg),
        "pace" to TargetInputsHash.num(input.profile.goalPaceKgPerWeek),
        "neat" to input.profile.neatLevel.name,
        "dayType" to input.dayType.name,
        "plannedIds" to TargetInputsHash.ids(input.plannedSessions.map { it.id }),
        "completedIds" to TargetInputsHash.ids(input.completedSessions.map { it.id }),
        "tdeeSource" to tdeeSource,
        "tdeeValue" to TargetInputsHash.num(tdeeValue),
        // P11.2: the luteal note is part of the stored explanation, so the phase is part of the hash.
        "cyclePhase" to input.cycleStatus?.phase?.name,
    ) + input.olderWeight?.let { mapOf("olderWeight" to TargetInputsHash.num(it.weightKg)) }.orEmpty()

    // ---- water (P4.13) -----------------------------------------------------------------------

    override fun observeWaterTotalMl(day: Long): Flow<Int> = nutritionDao.observeWaterTotal(day)

    override fun observeWaterLogs(day: Long): Flow<List<WaterLog>> =
        nutritionDao.observeWaterDay(day).map { rows -> rows.map { it.toDomain() } }

    override fun observeWaterRange(fromDay: Long, toDay: Long): Flow<List<WaterLog>> =
        nutritionDao.observeWaterRange(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override suspend fun addWater(day: Long, ml: Int, atMinuteOfDay: Int?): Outcome<Long> =
        withContext(ioDispatcher) {
            if (ml <= 0) {
                return@withContext Outcome.Err(AppError.Validation("ml", "Amount must be positive."))
            }
            if (ml > MAX_WATER_ML) {
                return@withContext Outcome.Err(AppError.Validation("ml", "That is more than 5 litres."))
            }
            runCatchingApp {
                nutritionDao.upsertWater(
                    WaterLog(id = 0L, day = day, atMinuteOfDay = atMinuteOfDay, ml = ml).toEntity(),
                )
            }
        }

    override suspend fun updateWater(id: Long, ml: Int): Outcome<Unit> =
        withContext(ioDispatcher) {
            if (ml <= 0) {
                return@withContext Outcome.Err(AppError.Validation("ml", "Amount must be positive."))
            }
            if (ml > MAX_WATER_ML) {
                return@withContext Outcome.Err(AppError.Validation("ml", "That is more than 5 litres."))
            }
            runCatchingApp {
                val existing = nutritionDao.getWaterById(id) ?: return@runCatchingApp
                nutritionDao.upsertWater(existing.copy(ml = ml))
            }
        }

    override suspend fun deleteWater(id: Long): Outcome<Unit> =
        withContext(ioDispatcher) { runCatchingApp { nutritionDao.deleteWaterById(id) } }

    private companion object {
        const val GOAL_HASH_SEPARATOR = ":"
        const val AVERAGE_WEIGHT_DAYS = 7L
        val ENDURANCE_GROUPS = setOf(SportGroup.RUN, SportGroup.CYCLE, SportGroup.ROW, SportGroup.SWIM)

        /** A single entry above 5 l is a typo, not a drink. */
        const val MAX_WATER_ML = 5_000
    }
}
