package com.myhealth.data.repository

import com.google.common.truth.Truth.assertThat
import com.myhealth.data.healthconnect.FakeHealthRepository
import com.myhealth.data.video.VideoSessionService
import com.myhealth.domain.engine.load.StrengthLoad
import com.myhealth.domain.engine.strength.ExerciseCatalog
import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.LoadMethod
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.Profile
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.Sex
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.util.Outcome
import com.myhealth.testutil.Fixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * P31 through the real recompute: a strength recording is scored from the sets its planned session
 * holds, not from heart rate; without sets from the plan's effort × minutes; older strength sessions
 * scored by heart rate move over once; a planned strength session carries its workout's set AU.
 */
class StrengthLoadRecomputeTest {

    private val clock = Fixtures.fixedClock("2026-09-12T20:00:00Z")
    private val today = Fixtures.epochDay("2026-09-12")

    private val activityDao = FakeActivityDao()
    private val activityRepo = RoomActivityRepository(
        activityDao, ActivityIngestor(activityDao, DirectTransactionRunner, clock), clock, ioDispatcher = Dispatchers.Unconfined,
    )
    private val strengthRepo = InMemoryStrengthRepository()
    private val planDao = FakePlanDao()
    private val planRepo = RoomPlanRepository(
        planDao, clock, Dispatchers.Unconfined,
        loadEstimator = { s ->
            StrengthLoad.plannedFor(s.sportType, s.sessionType, s.intensity, s.workoutId?.let { strengthRepo.getById(it) }, ExerciseCatalog::byId)
        },
    )
    private val loadRepo = FakeLoadRepository()
    private val service = LoadRecomputeService(
        activityDao = activityDao,
        activityRepo = activityRepo,
        loadRepo = loadRepo,
        runningBestRepo = FakeRunningBestRepository(),
        rideBestRepo = FakeRideBestRepository(),
        profileRepo = FakeTargetProfileRepository(
            Profile(displayName = "T", sex = Sex.MALE, birthDay = 7000L, heightCm = 180.0, createdAtMillis = 0L, updatedAtMillis = 0L),
        ),
        healthRepo = FakeHealthRepository(),
        settingsRepo = FakeLoadSettingsRepository(),
        clock = clock,
        planRepo = planRepo,
        ioDispatcher = Dispatchers.Unconfined,
        strengthRepo = strengthRepo,
    )
    private val videoSessions = VideoSessionService(planRepo, activityRepo, loadRepo, strengthRepo, clock)

    private fun row(exerciseId: String, sets: Int, reps: Int, restSec: Int?, warmup: Boolean = false) = StrengthWorkoutExercise(
        id = 0L, workoutId = 0L, orderIndex = 0, exerciseId = exerciseId, sets = sets, reps = reps, restSec = restSec, isWarmup = warmup,
    )

    private suspend fun workoutId(): Long {
        val w = StrengthWorkout(
            id = 0L, name = "Upper", kind = StrengthWorkoutKind.UPPER,
            exercises = listOf(row("PUSH_UP", 1, 8, 0, warmup = true), row("PUSH_UP", 3, 12, 60), row("PULL_UP", 3, 6, 90))
                .mapIndexed { i, r -> r.copy(orderIndex = i) },
            createdAtMillis = 0L, updatedAtMillis = 0L,
        )
        return (strengthRepo.upsertWorkout(w) as Outcome.Ok).value
    }

    private suspend fun plannedId(workoutId: Long?, day: Long = today, intensity: Intensity = Intensity.MODERATE): Long {
        val s = PlannedSession(
            id = 0L, planId = null, day = day, startMinuteOfDay = null, sportType = SportType.STRENGTH,
            sessionType = SessionType.STRENGTH_UPPER, intensity = intensity, targetDurationMin = 50, targetDistanceMeters = null,
            targetPaceSecPerKm = null, estimatedTrimp = 99.0, description = null, rationale = null, status = PlannedStatus.PLANNED,
            locked = false, linkedActivityId = null, sourceSuggestionId = null, createdAtMillis = 0L, updatedAtMillis = 0L,
            workoutId = workoutId,
        )
        return (planRepo.upsertSession(s) as Outcome.Ok).value
    }

    private fun logs(sessionId: Long, feedback: Feedback?): List<StrengthSetLog> {
        fun log(id: String, slot: Int, reps: Int, warmup: Boolean = false) = StrengthSetLog(
            id = 0L, day = today, plannedSessionId = sessionId, exerciseId = id, setIndex = slot, reps = reps,
            completedAtMillis = 0L, feedback = if (warmup) null else feedback, isWarmup = warmup,
        )
        return listOf(log("PUSH_UP", 0, 8, warmup = true)) + (1..3).map { log("PUSH_UP", it, 12) } + (0..2).map { log("PULL_UP", it, 6) }
    }

    private suspend fun recording(day: Long, durationSec: Int, avgHr: Int?, sport: SportType = SportType.STRENGTH): Long {
        val start = day * 86_400_000L + 17 * 3_600_000L
        val a = ActivitySession(
            id = 0L, startAtMillis = start, endAtMillis = start + durationSec * 1_000L, day = day, sportType = sport,
            sportGroup = sport.group, title = null, durationSec = durationSec, elapsedSec = durationSec, distanceMeters = null,
            activeEnergyKcal = null, totalEnergyKcal = null, avgHr = avgHr, maxHr = avgHr?.plus(30), avgSpeedMps = null,
            maxSpeedMps = null, avgCadenceSpm = null, elevationGainM = null, trimp = null, loadMethod = null, rpe = null, note = null,
            primarySource = ActivitySource.HEALTH_CONNECT, mergedSources = listOf(ActivitySource.HEALTH_CONNECT),
            dedupeBucket = "${sport.group}|${start / 300_000}", userEditedFields = emptyList(), hasStreams = false, streams = null,
            laps = emptyList(), createdAtMillis = start, updatedAtMillis = start,
        )
        return (activityRepo.upsert(a) as Outcome.Ok).value
    }

    @Test
    fun a_watch_recording_of_a_planned_strength_session_counts_its_sets_not_its_heart_rate() = runTest {
        val wid = workoutId()
        val sid = plannedId(wid)
        strengthRepo.plannedLogs[sid] = logs(sid, Feedback.HARD)
        val aid = recording(today, durationSec = 3000, avgHr = 105)

        service.recompute(today)

        // Linked before it was scored (auto-completion runs first now).
        assertThat(planRepo.getSession(sid)!!.linkedActivityId).isEqualTo(aid)
        val stored = activityDao.getById(aid)!!
        assertThat(stored.loadMethod).isEqualTo(LoadMethod.STRENGTH_SETS)
        val expected = StrengthLoad.logged(logs(sid, Feedback.HARD), strengthRepo.getById(wid), ExerciseCatalog::byId, 6.0)!!
        assertThat(stored.trimp!!).isWithin(1e-6).of(expected)
        // Done as planned and rated Hard: the planned AU.
        assertThat(stored.trimp!!).isWithin(1e-6).of(planRepo.getSession(sid)!!.estimatedTrimp!!)
    }

    @Test
    fun without_logged_sets_the_plan_s_effort_times_the_recorded_minutes_counts() = runTest {
        val sid = plannedId(workoutId(), intensity = Intensity.HIGH)
        val aid = recording(today, durationSec = 3000, avgHr = 105)

        service.recompute(today)

        assertThat(planRepo.getSession(sid)!!.linkedActivityId).isEqualTo(aid)
        val stored = activityDao.getById(aid)!!
        assertThat(stored.loadMethod).isEqualTo(LoadMethod.RPE_ESTIMATE)
        // STRENGTH_UPPER at HIGH asks for effort 8: 0.30 × 8 × 50 min.
        assertThat(stored.trimp!!).isWithin(1e-6).of(0.30 * 8 * 50.0)
    }

    @Test
    fun a_strength_recording_without_a_plan_is_the_strength_default_times_minutes() = runTest {
        val aid = recording(today, durationSec = 3000, avgHr = 105)

        service.recompute(today)

        val stored = activityDao.getById(aid)!!
        assertThat(stored.loadMethod).isEqualTo(LoadMethod.RPE_ESTIMATE)
        assertThat(stored.trimp!!).isWithin(1e-6).of(0.30 * 6 * 50.0)
    }

    @Test
    fun older_strength_sessions_scored_by_heart_rate_are_rescored_once_and_runs_are_left_alone() = runTest {
        val oldStrength = recording(today - 60, durationSec = 3000, avgHr = 105)
        val oldRun = recording(today - 60, durationSec = 3000, avgHr = 150, sport = SportType.RUN_OUTDOOR)
        recording(today, durationSec = 1800, avgHr = 140, sport = SportType.RUN_OUTDOOR)
        // Both were scored by heart rate before P31.
        service.recompute(today - 60)
        activityRepo.setTrimp(oldStrength, 20.0, LoadMethod.HR_AVERAGE)
        val runTrimp = activityDao.getById(oldRun)!!.trimp

        // A window run (fromDay = today) never reaches day −60 — the rescore does.
        service.recompute(today)

        val strength = activityDao.getById(oldStrength)!!
        assertThat(strength.loadMethod).isEqualTo(LoadMethod.RPE_ESTIMATE)
        assertThat(strength.trimp!!).isWithin(1e-6).of(0.30 * 6 * 50.0)
        assertThat(activityDao.getById(oldRun)!!.trimp).isEqualTo(runTrimp)
        assertThat(activityDao.getById(oldRun)!!.loadMethod).isEqualTo(LoadMethod.HR_AVERAGE)
    }

    @Test
    fun finishing_on_the_session_screen_without_a_watch_counts_the_sets() = runTest {
        val wid = workoutId()
        val sid = plannedId(wid)
        strengthRepo.plannedLogs[sid] = logs(sid, Feedback.EASY)

        assertThat(videoSessions.markSetsDone(sid, durationMin = 40)).isInstanceOf(Outcome.Ok::class.java)
        service.recompute(today)

        val session = planRepo.getSession(sid)!!
        assertThat(session.status).isEqualTo(PlannedStatus.COMPLETED)
        val estimate = activityDao.getById(session.linkedActivityId!!)!!
        assertThat(estimate.primarySource).isEqualTo(ActivitySource.MANUAL)
        assertThat(estimate.sportType).isEqualTo(SportType.STRENGTH)
        assertThat(estimate.durationSec).isEqualTo(40 * 60)
        assertThat(estimate.rpe).isNull()
        assertThat(estimate.loadMethod).isEqualTo(LoadMethod.STRENGTH_SETS)
        // Rated Easy: below the planned AU.
        assertThat(estimate.trimp!!).isLessThan(session.estimatedTrimp!!)
    }

    @Test
    fun a_watch_recording_synced_after_finish_replaces_the_estimate_and_keeps_the_sets() = runTest {
        val sid = plannedId(workoutId())
        strengthRepo.plannedLogs[sid] = logs(sid, Feedback.HARD)
        videoSessions.markSetsDone(sid, durationMin = 40)
        service.recompute(today)
        val estimateId = planRepo.getSession(sid)!!.linkedActivityId!!
        val setsAu = activityDao.getById(estimateId)!!.trimp!!

        val watch = recording(today, durationSec = 3300, avgHr = 105)
        service.recompute(today)

        assertThat(planRepo.getSession(sid)!!.linkedActivityId).isEqualTo(watch)
        assertThat(activityDao.getById(estimateId)).isNull()
        assertThat(activityDao.getById(watch)!!.loadMethod).isEqualTo(LoadMethod.STRENGTH_SETS)
        assertThat(activityDao.getById(watch)!!.trimp!!).isWithin(1e-6).of(setsAu)
        // The day counts the session once.
        assertThat(activityRepo.observeRange(today, today).first()).hasSize(1)
    }

    @Test
    fun a_planned_strength_session_carries_its_workout_s_set_au() = runTest {
        val wid = workoutId()
        val sid = plannedId(wid)
        val planned = StrengthLoad.planned(strengthRepo.getById(wid)!!, ExerciseCatalog::byId, 6.0)

        // Saved with the catalog's 99 AU; stored with the sets' AU.
        assertThat(planRepo.getSession(sid)!!.estimatedTrimp!!).isWithin(1e-6).of(planned)
        // Without a workout the given estimate stays.
        assertThat(planRepo.getSession(plannedId(workoutId = null))!!.estimatedTrimp).isEqualTo(99.0)
    }

    @Test
    fun a_changed_workout_re_estimates_its_still_planned_sessions_only() = runTest {
        val wid = workoutId()
        val open = plannedId(wid)
        val done = plannedId(wid, day = today - 1)
        planRepo.setSessionStatus(done, PlannedStatus.COMPLETED)
        val before = planRepo.getSession(open)!!.estimatedTrimp!!
        val doneBefore = planRepo.getSession(done)!!
        val stampBefore = planDao.sessions.value[open]!!.updatedAtMillis
        val w = strengthRepo.getById(wid)!!
        strengthRepo.upsertWorkout(w.copy(exercises = w.exercises + row("PUSH_UP", 2, 12, 60).copy(orderIndex = 3)))

        planRepo.refreshWorkoutEstimates(wid)

        assertThat(planRepo.getSession(open)!!.estimatedTrimp!!).isGreaterThan(before)
        assertThat(planRepo.getSession(done)).isEqualTo(doneBefore)
        // A derived value: the session's own change stamp stays.
        assertThat(planDao.sessions.value[open]!!.updatedAtMillis).isEqualTo(stampBefore)
    }
}
