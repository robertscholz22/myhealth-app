package com.myhealth.data.repository

import com.google.common.truth.Truth.assertThat
import com.myhealth.data.healthconnect.FakeActivityRepository
import com.myhealth.data.healthconnect.FakeBodyRepository
import com.myhealth.data.healthconnect.FakeHealthRepository
import com.myhealth.domain.engine.nutrition.NutritionTargetEngine
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.EngineWarningCode
import com.myhealth.domain.model.EventType
import com.myhealth.domain.engine.nutrition.NutritionFixtures
import com.myhealth.domain.engine.suggest.SuggestFixtures
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.NeatLevel
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import kotlinx.datetime.LocalDate
import com.myhealth.domain.model.Profile
import com.myhealth.domain.model.Sex
import com.myhealth.domain.util.AppError
import com.myhealth.domain.util.Outcome
import com.myhealth.testutil.Fixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * [RoomNutritionRepository.ensureTarget] against in-memory fakes (PLAN P4.12): it must compute on
 * the first call, do nothing at all on a second call with unchanged inputs, and recompute after a
 * weight change. Plus the water CRUD of P4.13.
 */
class RoomNutritionRepositoryTest {

    private val today = Fixtures.epochDay("2026-09-12")
    private val clock = MutableClock(Fixtures.millis("2026-09-12T08:00:00Z"))

    private val dao = FakeNutritionDao()
    private val profileRepo = FakeTargetProfileRepository(profile())
    private val bodyRepo = FakeBodyRepository { clock.millis() }
    private val healthRepo = FakeHealthRepository()
    private val activityRepo = FakeActivityRepository()
    private val planRepo = FakeTargetPlanRepository()
    private val calendarRepo = FakeTargetCalendarRepository()

    private val repo = RoomNutritionRepository(
        nutritionDao = dao,
        profileRepo = profileRepo,
        bodyRepo = bodyRepo,
        healthRepo = healthRepo,
        activityRepo = activityRepo,
        planRepo = planRepo,
        calendarRepo = calendarRepo,
        engine = NutritionTargetEngine(Fixtures.TZ),
        clock = clock,
        ioDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun ensure_target_computes_and_stores_a_snapshot_on_the_first_call() = runTest {
        bodyRepo.measurements += measurement(80.0)

        val outcome = repo.ensureTarget(today)

        assertThat(outcome).isInstanceOf(Outcome.Ok::class.java)
        val target = (outcome as Outcome.Ok).value
        assertThat(target.day).isEqualTo(today)
        assertThat(target.bmrKcal).isEqualTo(1780)
        assertThat(target.tdeeKcal).isEqualTo(2225)
        assertThat(target.kcal).isEqualTo(2230)
        assertThat(target.dayType).isEqualTo(DayType.REST)
        assertThat(target.inputsHash).isNotEmpty()
        assertThat(target.computedAtMillis).isEqualTo(clock.millis())
        assertThat(dao.writeCount).isEqualTo(1)
        assertThat(repo.observeTarget(today).first()?.kcal).isEqualTo(2230)
    }

    @Test
    fun ensure_target_skips_the_recompute_when_the_inputs_hash_is_unchanged() = runTest {
        bodyRepo.measurements += measurement(80.0)
        val first = (repo.ensureTarget(today) as Outcome.Ok).value

        clock.advanceMillis(60 * 60 * 1000L)
        val second = (repo.ensureTarget(today) as Outcome.Ok).value

        assertThat(dao.writeCount).isEqualTo(1)
        assertThat(second.inputsHash).isEqualTo(first.inputsHash)
        assertThat(second.computedAtMillis).isEqualTo(first.computedAtMillis)
    }

    @Test
    fun ensure_target_recomputes_after_a_weight_change() = runTest {
        bodyRepo.measurements += measurement(80.0)
        val first = (repo.ensureTarget(today) as Outcome.Ok).value

        clock.advanceMillis(60 * 60 * 1000L)
        bodyRepo.measurements += measurement(74.0, atIso = "2026-09-12T07:00:00Z")
        val second = (repo.ensureTarget(today) as Outcome.Ok).value

        assertThat(dao.writeCount).isEqualTo(2)
        assertThat(second.inputsHash).isNotEqualTo(first.inputsHash)
        assertThat(second.kcal).isLessThan(first.kcal)
        assertThat(second.bmrKcal).isEqualTo(1720)
        assertThat(second.computedAtMillis).isEqualTo(clock.millis())
    }

    @Test
    fun ensure_target_recomputes_when_the_day_type_changes() = runTest {
        bodyRepo.measurements += measurement(80.0)
        val rest = (repo.ensureTarget(today) as Outcome.Ok).value

        calendarRepo.occurrences = listOf(matchOn(today))
        val matchDay = (repo.ensureTarget(today) as Outcome.Ok).value

        assertThat(matchDay.dayType).isEqualTo(DayType.MATCH_DAY)
        assertThat(matchDay.carbsG).isGreaterThan(rest.carbsG)
        assertThat(dao.writeCount).isEqualTo(2)
    }

    @Test
    fun ensure_target_fails_with_a_validation_error_before_onboarding() = runTest {
        profileRepo.profiles.value = null

        val outcome = repo.ensureTarget(today)

        assertThat(outcome).isInstanceOf(Outcome.Err::class.java)
        assertThat((outcome as Outcome.Err).error).isInstanceOf(AppError.Validation::class.java)
        assertThat(dao.writeCount).isEqualTo(0)
    }

    @Test
    fun water_is_summed_per_day_and_deletable() = runTest {
        val id = (repo.addWater(today, 250, atMinuteOfDay = 8 * 60) as Outcome.Ok).value
        repo.addWater(today, 500, atMinuteOfDay = 12 * 60)
        repo.addWater(today + 1, 750, atMinuteOfDay = 9 * 60)

        assertThat(repo.observeWaterTotalMl(today).first()).isEqualTo(750)
        assertThat(repo.observeWaterLogs(today).first().map { it.ml }).containsExactly(250, 500).inOrder()

        repo.deleteWater(id)

        assertThat(repo.observeWaterTotalMl(today).first()).isEqualTo(500)
        assertThat(repo.observeWaterTotalMl(today + 1).first()).isEqualTo(750)
    }

    @Test
    fun water_rejects_non_positive_and_implausible_amounts() = runTest {
        assertThat(repo.addWater(today, 0, null)).isInstanceOf(Outcome.Err::class.java)
        assertThat(repo.addWater(today, -100, null)).isInstanceOf(Outcome.Err::class.java)
        assertThat(repo.addWater(today, 9_000, null)).isInstanceOf(Outcome.Err::class.java)
        assertThat(repo.observeWaterTotalMl(today).first()).isEqualTo(0)
    }

    // ---- P33: goals ------------------------------------------------------------------------------

    private val goalRepo = RoomGoalRepository(FakeGoalDao(), clock, Dispatchers.Unconfined)
    private val goalAware = RoomNutritionRepository(
        nutritionDao = dao, profileRepo = profileRepo, bodyRepo = bodyRepo, healthRepo = healthRepo,
        activityRepo = activityRepo, planRepo = planRepo, calendarRepo = calendarRepo,
        engine = NutritionTargetEngine(Fixtures.TZ), clock = clock, ioDispatcher = Dispatchers.Unconfined,
        goalRepo = goalRepo,
    )

    private suspend fun kcal(day: Long, on: RoomNutritionRepository = goalAware) =
        (on.ensureTarget(day) as Outcome.Ok).value.kcal

    private fun goal(type: GoalType, weightKg: Double? = null, pace: Double? = null, targetDay: Long? = null) =
        SuggestFixtures.goal(
            id = 0L, type = type, targetWeightKg = weightKg, targetDay = targetDay, createdAtMillis = clock.millis(),
        ).copy(adjustsNutrition = type == GoalType.BODY_WEIGHT, weeklyPaceKg = pace)

    @Test
    fun the_profile_goal_weight_moves_into_a_goal_once_and_the_target_stays() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = 75.0, goalPaceKgPerWeek = -0.4)
        bodyRepo.measurements += measurement(80.0)
        val before = kcal(today, repo)
        val yesterday = kcal(today - 1, repo)

        assertThat(kcal(today)).isEqualTo(before)
        assertThat(kcal(today)).isEqualTo(before)
        assertThat(kcal(today - 1)).isEqualTo(yesterday)

        val goals = goalRepo.observeAll().first()
        assertThat(goals).hasSize(1)
        assertThat(goals.single().targetWeightKg).isEqualTo(75.0)
        assertThat(goals.single().weeklyPaceKg).isEqualTo(0.4)
        assertThat(goals.single().adjustsNutrition).isTrue()
        assertThat(profileRepo.profiles.value?.weightGoalMovedDay).isEqualTo(today)
    }

    @Test
    fun deleting_the_moved_goal_does_not_bring_it_back() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = 75.0, goalPaceKgPerWeek = -0.4)
        bodyRepo.measurements += measurement(80.0)
        val losing = kcal(today)
        goalRepo.delete(goalRepo.observeAll().first().single().id)

        assertThat(kcal(today)).isGreaterThan(losing)
        assertThat(goalRepo.observeAll().first()).isEmpty()
    }

    @Test
    fun an_existing_weight_goal_takes_over_the_profile_pace_instead_of_a_second_goal() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = 75.0, goalPaceKgPerWeek = -0.3)
        goalRepo.upsert(goal(GoalType.BODY_WEIGHT, 76.0).copy(adjustsNutrition = false))
        bodyRepo.measurements += measurement(80.0)
        kcal(today)

        val moved = goalRepo.observeAll().first().single()
        assertThat(moved.targetWeightKg).isEqualTo(76.0)
        assertThat(moved.weeklyPaceKg).isEqualTo(0.3)
        assertThat(moved.adjustsNutrition).isTrue()
    }

    @Test
    fun a_new_goal_changes_today_and_tomorrow_but_not_yesterday() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = null)
        bodyRepo.measurements += measurement(80.0, atIso = "2026-09-10T06:00:00Z")
        val before = kcal(today)
        val yesterday = kcal(today - 1)
        val tomorrow = kcal(today + 1)
        val writes = dao.writeCount

        goalRepo.upsert(goal(GoalType.BODY_WEIGHT, 75.0, pace = 0.4))
        assertThat(kcal(today)).isLessThan(before)
        assertThat(kcal(today + 1)).isLessThan(tomorrow)
        assertThat(kcal(today - 1)).isEqualTo(yesterday)
        assertThat(dao.writeCount).isEqualTo(writes + 2)
    }

    @Test
    fun an_old_measured_weight_beats_the_goal_weight() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = 78.0, goalPaceKgPerWeek = -0.4)
        // No weight at all: the goal weight is assumed, so the goal looks reached.
        val assumed = (goalAware.ensureTarget(today) as Outcome.Ok).value
        val yesterday = kcal(today - 1)
        assertThat(assumed.explanation).contains("78.0 kg")

        bodyRepo.measurements += measurement(83.0, atIso = "2026-06-01T06:00:00Z")
        val target = (goalAware.ensureTarget(today) as Outcome.Ok).value

        assertThat(target.explanation).contains("83.0 kg")
        assertThat(target.kcal).isLessThan(target.tdeeKcal)
        assertThat(target.warnings.map { it.code }).contains(EngineWarningCode.MISSING_WEIGHT)
        // Days that are over keep the target they had.
        assertThat(kcal(today - 1)).isEqualTo(yesterday)
        val writes = dao.writeCount
        kcal(today)
        assertThat(dao.writeCount).isEqualTo(writes)
    }

    @Test
    fun a_recent_weight_beats_an_older_one_and_clears_the_warning() = runTest {
        bodyRepo.measurements += measurement(83.0, atIso = "2026-06-01T06:00:00Z")
        kcal(today)
        bodyRepo.measurements += measurement(75.0)
        val target = (goalAware.ensureTarget(today) as Outcome.Ok).value

        assertThat(target.explanation).contains("75.0 kg")
        assertThat(target.warnings.map { it.code }).doesNotContain(EngineWarningCode.MISSING_WEIGHT)
    }

    @Test
    fun build_muscle_counts_planned_strength_sessions() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = null)
        bodyRepo.measurements += measurement(80.0)
        val before = kcal(today)
        goalRepo.upsert(goal(GoalType.BUILD_MUSCLE))
        assertThat(kcal(today)).isEqualTo(before)

        fun strength(id: Long, day: Long, status: PlannedStatus = PlannedStatus.PLANNED) = NutritionFixtures.planned(
            id = id, day = LocalDate.fromEpochDays(day), sportType = SportType.STRENGTH,
            sessionType = SessionType.STRENGTH_LOWER, status = status,
        )
        planRepo.sessions = listOf(strength(1, today + 2), strength(2, today - 2))
        // A missed session does not count …
        assertThat(kcal(today)).isEqualTo(before)
        // … a done one does.
        planRepo.sessions = listOf(strength(1, today + 2), strength(2, today - 2, PlannedStatus.COMPLETED))
        assertThat(kcal(today)).isEqualTo(before + 200)
    }

    @Test
    fun a_race_goal_without_a_calendar_event_makes_a_race_day() = runTest {
        profileRepo.profiles.value = profile().copy(goalWeightKg = null)
        bodyRepo.measurements += measurement(80.0)
        goalRepo.upsert(goal(GoalType.RACE_TIME, targetDay = today + 1).copy(isRace = true, targetDistanceMeters = 21_097.5))
        assertThat((goalAware.ensureTarget(today + 1) as Outcome.Ok).value.dayType).isEqualTo(DayType.RACE_DAY)
        assertThat((goalAware.ensureTarget(today) as Outcome.Ok).value.dayType).isEqualTo(DayType.PRE_RACE)
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private fun profile(): Profile = Profile(
        displayName = "Test",
        sex = Sex.MALE,
        birthDay = Fixtures.epochDay("1996-09-12"),
        heightCm = 180.0,
        neatLevel = NeatLevel.DESK,
        goalWeightKg = 80.0,
        goalPaceKgPerWeek = 0.0,
        createdAtMillis = 1L,
        updatedAtMillis = 1L,
    )

    private fun measurement(
        weightKg: Double,
        atIso: String = "2026-09-12T06:00:00Z",
    ): BodyMeasurement = BodyMeasurement(
        id = 0L,
        measuredAtMillis = Fixtures.millis(atIso),
        day = Fixtures.epochDay(atIso.substringBefore('T')),
        weightKg = weightKg,
        bodyFatPercent = null,
        muscleMassKg = null,
        boneMassKg = null,
        bodyWaterPercent = null,
        source = ActivitySource.MANUAL,
    )

    private fun matchOn(day: Long): EventOccurrence = EventOccurrence(
        eventId = 1L,
        occurrenceDay = day,
        type = EventType.SOCCER_MATCH,
        effectiveTitle = "League match",
        effectiveStartMinuteOfDay = 19 * 60,
        effectiveDurationMin = 100,
        isOverride = false,
        linkedActivityId = null,
        sportType = null,
        targetDistanceMeters = null,
        isKeyEvent = true,
    )
}

/** A [Clock] whose "now" the test moves by hand, so `computedAtMillis` is observable. */
internal class MutableClock(
    private var nowMillis: Long,
    private val zone: ZoneId = Fixtures.ZONE,
) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(nowMillis, zone)
    override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
    fun advanceMillis(delta: Long) {
        nowMillis += delta
    }
}
