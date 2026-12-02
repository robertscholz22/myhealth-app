package com.myhealth.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.myhealth.data.db.entity.ActivitySessionEntity
import com.myhealth.data.mapper.toEntity
import com.myhealth.data.repository.RoomPlanRepository
import com.myhealth.data.repository.RoomStrengthRepository
import com.myhealth.domain.engine.load.StrengthLoad
import com.myhealth.domain.engine.strength.ExerciseCatalog
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.LoadMethod
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * PLAN §P31 against the real Room database: a planned strength session stores its workout's set
 * AU, a workout edit re-estimates its still-planned sessions without touching their change stamp,
 * the linked-session lookup, and the query that finds strength sessions still scored by heart rate.
 */
@RunWith(AndroidJUnit4::class)
class StrengthLoadRoomTest {

    private lateinit var db: MyHealthDatabase
    private lateinit var strength: RoomStrengthRepository
    private lateinit var plans: RoomPlanRepository
    private val clock = Clock.fixed(Instant.parse("2026-12-01T17:00:00Z"), ZoneOffset.UTC)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MyHealthDatabase::class.java).build()
        strength = RoomStrengthRepository(
            dao = db.strengthDao(),
            bodyWeightKg = { 80.0 },
            clock = clock,
            onWorkoutChanged = { id -> plans.refreshWorkoutEstimates(id) },
        )
        plans = RoomPlanRepository(
            db.planDao(), clock,
            loadEstimator = { s ->
                StrengthLoad.plannedFor(s.sportType, s.sessionType, s.intensity, s.workoutId?.let { strength.getById(it) }, ExerciseCatalog::byId)
            },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sl01_a_planned_strength_session_stores_its_sets_au_and_follows_workout_edits() = runTest {
        val wid = (strength.upsertWorkout(workout(sets = 3)) as Outcome.Ok).value
        val open = session(wid, DAY + 1)
        val done = session(wid, DAY - 1)
        plans.setSessionStatus(done, PlannedStatus.COMPLETED)
        val threeSets = StrengthLoad.planned(checkNotNull(strength.getById(wid)), ExerciseCatalog::byId, 6.0)
        assertThat(checkNotNull(plans.getSession(open)).estimatedTrimp!!).isWithin(1e-6).of(threeSets)
        val stamp = checkNotNull(db.planDao().getSessionById(open)).updatedAtMillis
        val doneBefore = plans.getSession(done)

        strength.upsertWorkout(workout(sets = 5).copy(id = wid))

        val fiveSets = StrengthLoad.planned(checkNotNull(strength.getById(wid)), ExerciseCatalog::byId, 6.0)
        assertThat(fiveSets).isGreaterThan(threeSets)
        assertThat(checkNotNull(plans.getSession(open)).estimatedTrimp!!).isWithin(1e-6).of(fiveSets)
        assertThat(checkNotNull(db.planDao().getSessionById(open)).updatedAtMillis).isEqualTo(stamp)
        assertThat(plans.getSession(done)).isEqualTo(doneBefore)
    }

    @Test
    fun sl02_the_linked_session_and_strength_scored_by_heart_rate_are_found() = runTest {
        val wid = (strength.upsertWorkout(workout(sets = 3)) as Outcome.Ok).value
        val sid = session(wid, DAY - 40)
        val oldHr = activity(DAY - 40, SportType.STRENGTH, LoadMethod.HR_SAMPLES)
        activity(DAY - 41, SportType.STRENGTH, LoadMethod.STRENGTH_SETS)
        val oldRun = activity(DAY - 40, SportType.RUN_OUTDOOR, LoadMethod.HR_AVERAGE)
        val recentHr = activity(DAY, SportType.STRENGTH, LoadMethod.HR_AVERAGE)
        plans.linkActivity(sid, oldHr)
        // Scored by effort before P31 although its session has logged sets — and one without sets.
        val oldEffortWithSets = activity(DAY - 42, SportType.STRENGTH, LoadMethod.RPE_ESTIMATE)
        activity(DAY - 43, SportType.STRENGTH, LoadMethod.RPE_ESTIMATE)
        val logged = session(wid, DAY - 42)
        plans.linkActivity(logged, oldEffortWithSets)
        db.strengthDao().insertSetLogs(
            listOf(
                StrengthSetLog(
                    id = 0L, day = DAY - 42, plannedSessionId = logged, exerciseId = "PUSH_UP", setIndex = 0, reps = 12,
                    completedAtMillis = 1L,
                ).toEntity(),
            ),
        )

        assertThat(plans.getSessionLinkedTo(oldHr)?.id).isEqualTo(sid)
        assertThat(plans.getSessionLinkedTo(oldRun)).isNull()
        assertThat(db.activityDao().getStrengthIdsToRescore(DAY - 28)).containsExactly(oldHr, oldEffortWithSets)
        assertThat(db.activityDao().getStrengthIdsToRescore(DAY + 1)).containsExactly(oldHr, oldEffortWithSets, recentHr)
    }

    private suspend fun session(workoutId: Long, day: Long): Long = (
        plans.upsertSession(
            PlannedSession(
                id = 0L, planId = null, day = day, startMinuteOfDay = null, sportType = SportType.STRENGTH,
                sessionType = SessionType.STRENGTH_UPPER, intensity = Intensity.MODERATE, targetDurationMin = 50,
                targetDistanceMeters = null, targetPaceSecPerKm = null, estimatedTrimp = 99.0, description = null, rationale = null,
                status = PlannedStatus.PLANNED, locked = false, linkedActivityId = null, sourceSuggestionId = null,
                createdAtMillis = 1L, updatedAtMillis = 1L, workoutId = workoutId,
            ),
        ) as Outcome.Ok
        ).value

    private suspend fun activity(day: Long, sport: SportType, method: LoadMethod): Long {
        val start = day * 86_400_000L + 17 * 3_600_000L
        return db.activityDao().upsert(
            ActivitySessionEntity(
                startAtMillis = start, endAtMillis = start + 3_000_000L, day = day, sportType = sport, sportGroup = sport.group,
                title = null, durationSec = 3_000, elapsedSec = 3_000, avgHr = 110, trimp = 30.0, loadMethod = method,
                primarySource = ActivitySource.HEALTH_CONNECT, mergedSourcesCsv = "HEALTH_CONNECT",
                dedupeBucket = "${sport.group}|${start / 300_000}", createdAtMillis = start, updatedAtMillis = start,
            ),
        )
    }

    private fun workout(sets: Int) = StrengthWorkout(
        id = 0L, name = "Upper", kind = StrengthWorkoutKind.UPPER, createdAtMillis = 1L, updatedAtMillis = 1L, place = TrainingPlace.HOME,
        exercises = listOf(
            StrengthWorkoutExercise(id = 0L, workoutId = 0L, orderIndex = 0, exerciseId = "PUSH_UP", sets = sets, reps = 12, restSec = 60),
            StrengthWorkoutExercise(id = 0L, workoutId = 0L, orderIndex = 1, exerciseId = "PULL_UP", sets = 3, reps = 6, restSec = 90),
        ),
    )

    private companion object {
        const val DAY = 20_788L
    }
}
