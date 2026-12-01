package com.myhealth.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.myhealth.data.db.entity.PlannedSessionEntity
import com.myhealth.data.repository.RoomStrengthRepository
import com.myhealth.domain.engine.strength.BarbellWeights
import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * PLAN §P29.7 (`rf01`…) against the real Room database: a logged session sets the levels from what
 * was logged and the workout follows them — not a video workout, not a family member's — and a gym
 * level above the home weights holds through a home session (P29.2).
 */
@RunWith(AndroidJUnit4::class)
class StrengthFollowRoomTest {

    private lateinit var db: MyHealthDatabase
    private lateinit var repo: RoomStrengthRepository
    private val clock = Clock.fixed(Instant.parse("2026-11-30T17:00:00Z"), ZoneOffset.UTC)
    private val theirs = mutableSetOf<Long>()

    /** Home: a 20 kg bar with 2 × 1.25, 2 × 2.5, 4 × 5, 2 × 10 (up to 67.5 kg) and kettlebells 12 / 16 / 24. */
    private val weights = EquipmentWeights(
        home = PlaceWeights(
            barbell = BarbellWeights(listOf(20.0), listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2))),
            kettlebells = listOf(WeightCount(12.0, 1), WeightCount(16.0, 1), WeightCount(24.0, 1)),
        ),
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MyHealthDatabase::class.java).build()
        repo = RoomStrengthRepository(
            dao = db.strengthDao(),
            bodyWeightKg = { 80.0 },
            clock = clock,
            equipmentWeights = { weights },
            workoutIsTheirs = { it in theirs },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun rf01_the_workout_follows_what_was_logged() = runTest {
        val id = save(workout("AI home strength"))
        val logs = sets("BARBELL_BACK_SQUAT", 60.0, reps = 5, Feedback.TOO_HARD) + sets("KETTLEBELL_SWING", 16.0, reps = 10, Feedback.TOO_EASY)

        val levels = (repo.saveSetLogs(logs, TrainingPlace.HOME, id) as Outcome.Ok).value

        assertThat(levels.getValue("BARBELL_BACK_SQUAT").loadKg).isEqualTo(57.5)
        assertThat(levels.getValue("KETTLEBELL_SWING").reps).isEqualTo(12)
        val rows = checkNotNull(repo.getById(id)).exercises
        assertThat(rows.map { Triple(it.sets, it.reps, it.loadKg) })
            .containsExactly(Triple(3, 5, 57.5), Triple(3, 12, 16.0), Triple(2, 12, null)).inOrder()
        assertThat(checkNotNull(repo.getById(id)).updatedAtMillis).isEqualTo(clock.millis())
        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")?.loadKg).isEqualTo(57.5)
        assertThat(repo.getRecentSetLogs("BARBELL_BACK_SQUAT", 10)).hasSize(3)
    }

    @Test
    fun rf02_a_video_workout_and_a_family_members_keep_their_rows() = runTest {
        val video = save(workout("Glutes 20 (video)").copy(videoUrl = "https://example.org/v", videoTitle = "Glutes"))
        val shared = save(workout("Their full body"))
        theirs += shared
        val logs = sets("BARBELL_BACK_SQUAT", 60.0, reps = 5, Feedback.TOO_HARD)

        repo.saveSetLogs(logs, TrainingPlace.HOME, video)
        repo.saveSetLogs(logs, TrainingPlace.HOME, shared)

        assertThat(checkNotNull(repo.getById(video)).exercises[0].loadKg).isEqualTo(60.0)
        assertThat(checkNotNull(repo.getById(shared)).exercises[0].loadKg).isEqualTo(60.0)
        // The levels still follow what was logged.
        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")?.loadKg).isEqualTo(57.5)
    }

    @Test
    fun rf03_a_gym_level_above_the_home_weights_holds_while_the_home_workout_follows() = runTest {
        val gym = save(workout("Gym legs").copy(place = TrainingPlace.GYM, exercises = listOf(row("BARBELL_BACK_SQUAT", 3, 5, 100.0))))
        repo.saveSetLogs(sets("BARBELL_BACK_SQUAT", 100.0, reps = 5, Feedback.HARD), TrainingPlace.GYM, gym)
        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")?.loadKg).isEqualTo(100.0)

        val home = save(workout("Home legs").copy(exercises = listOf(row("BARBELL_BACK_SQUAT", 3, 8, 67.5))))
        repo.saveSetLogs(sets("BARBELL_BACK_SQUAT", 67.5, reps = 8, Feedback.TOO_EASY), TrainingPlace.HOME, home)

        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")?.loadKg).isEqualTo(100.0)
        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")?.reps).isEqualTo(5)
        val followed = checkNotNull(repo.getById(home)).exercises.single()
        assertThat(followed.loadKg).isEqualTo(67.5)
        assertThat(followed.reps).isEqualTo(10)
        assertThat(checkNotNull(repo.getById(gym)).exercises.single().loadKg).isEqualTo(100.0)
    }

    @Test
    fun rf04_ticked_sets_are_kept_one_by_one_and_finish_sets_the_levels_once() = runTest {
        // P30: the session screen writes each tick at once; Finish applies the levels.
        val id = save(workout("AI home strength"))
        val session = db.planDao().upsertSession(
            PlannedSessionEntity(
                day = DAY, sportType = SportType.STRENGTH, sessionType = SessionType.STRENGTH_FULL, intensity = Intensity.MODERATE,
                createdAtMillis = 1L, updatedAtMillis = 1L, workoutId = id,
            ),
        )
        fun tick(exerciseId: String, slot: Int, kg: Double, reps: Int) = StrengthSetLog(
            id = 0L, day = DAY, plannedSessionId = session, exerciseId = exerciseId, setIndex = slot, reps = reps, loadKg = kg,
            completedAtMillis = clock.millis(),
        )
        val first = (repo.upsertSetLog(tick("BARBELL_BACK_SQUAT", 0, 60.0, 5)) as Outcome.Ok).value
        val second = (repo.upsertSetLog(tick("BARBELL_BACK_SQUAT", 1, 60.0, 5)) as Outcome.Ok).value
        repo.upsertSetLog(tick("BARBELL_BACK_SQUAT", 1, 60.0, 4).copy(id = second))
        assertThat(repo.observeSetLogsOfPlannedSession(session).first().map { it.id to it.reps })
            .containsExactly(first to 5, second to 4).inOrder()

        repo.deleteSetLog(second)
        repo.setSessionFeedback(session, "BARBELL_BACK_SQUAT", Feedback.TOO_HARD)
        assertThat(repo.observeSetLogsOfPlannedSession(session).first().map { it.feedback }).containsExactly(Feedback.TOO_HARD)
        // Nothing changes before Finish.
        assertThat(repo.getProgress("BARBELL_BACK_SQUAT")).isNull()

        val extra = listOf(tick("BARBELL_BACK_SQUAT", 1, 60.0, 5), tick("BARBELL_BACK_SQUAT", 2, 60.0, 5)) +
            (0 until 3).map { tick("KETTLEBELL_SWING", it, 16.0, 10) }
        val feedback = mapOf("BARBELL_BACK_SQUAT" to Feedback.TOO_HARD, "KETTLEBELL_SWING" to Feedback.TOO_EASY)
        val levels = (repo.finishSession(session, extra, feedback, TrainingPlace.HOME, id) as Outcome.Ok).value

        assertThat(levels.getValue("BARBELL_BACK_SQUAT").loadKg).isEqualTo(57.5)
        assertThat(levels.getValue("KETTLEBELL_SWING").reps).isEqualTo(12)
        assertThat(repo.getSetLogsOfPlannedSession(session).map { it.feedback }.distinct()).containsExactly(Feedback.TOO_HARD, Feedback.TOO_EASY)
        assertThat(checkNotNull(repo.getById(id)).exercises.map { Triple(it.sets, it.reps, it.loadKg) })
            .containsExactly(Triple(3, 5, 57.5), Triple(3, 12, 16.0), Triple(2, 12, null)).inOrder()

        // Reopened and finished again: the same sets give the same levels, nothing is added.
        val again = (repo.finishSession(session, emptyList(), feedback, TrainingPlace.HOME, id) as Outcome.Ok).value
        assertThat(again.mapValues { it.value.loadKg to it.value.reps }).isEqualTo(levels.mapValues { it.value.loadKg to it.value.reps })
        assertThat(repo.getSetLogsOfPlannedSession(session)).hasSize(6)
    }

    @Test
    fun rf05_warm_up_sets_are_kept_but_never_rated_and_never_set_a_level() = runTest {
        // P30 (DB v16): push-ups as a warm-up (20 easy reps) and as working sets (3 × 10).
        val id = save(
            workout("Upper").copy(
                exercises = listOf(row("PUSH_UP", 1, 20, null).copy(isWarmup = true), row("PUSH_UP", 3, 10, null).copy(orderIndex = 1)),
            ),
        )
        assertThat(checkNotNull(repo.getById(id)).exercises.map { it.isWarmup }).containsExactly(true, false).inOrder()
        val session = db.planDao().upsertSession(
            PlannedSessionEntity(
                day = DAY, sportType = SportType.STRENGTH, sessionType = SessionType.STRENGTH_UPPER, intensity = Intensity.MODERATE,
                createdAtMillis = 1L, updatedAtMillis = 1L, workoutId = id,
            ),
        )
        fun tick(slot: Int, reps: Int, warmup: Boolean) = StrengthSetLog(
            id = 0L, day = DAY, plannedSessionId = session, exerciseId = "PUSH_UP", setIndex = slot, reps = reps,
            completedAtMillis = clock.millis(), isWarmup = warmup,
        )
        repo.upsertSetLog(tick(0, 20, warmup = true))
        (1..3).forEach { repo.upsertSetLog(tick(it, 10, warmup = false)) }
        repo.setSessionFeedback(session, "PUSH_UP", Feedback.EASY)
        assertThat(repo.getSetLogsOfPlannedSession(session).map { it.isWarmup to it.feedback })
            .containsExactly(true to null, false to Feedback.EASY, false to Feedback.EASY, false to Feedback.EASY)

        val levels = (repo.finishSession(session, emptyList(), emptyMap(), TrainingPlace.HOME, id) as Outcome.Ok).value

        // The level comes from the working sets (10 + 1), not the warm-up's 20.
        assertThat(levels.getValue("PUSH_UP").reps).isEqualTo(11)
        assertThat(checkNotNull(repo.getById(id)).exercises.map { it.reps to it.isWarmup })
            .containsExactly(20 to true, 11 to false).inOrder()
        // The exercise's history leaves the warm-up out.
        assertThat(repo.getRecentSetLogs("PUSH_UP", 10).map { it.reps }).containsExactly(10, 10, 10)
    }

    private suspend fun save(workout: StrengthWorkout): Long = (repo.upsertWorkout(workout) as Outcome.Ok).value

    private fun workout(name: String) = StrengthWorkout(
        id = 0L, name = name, kind = StrengthWorkoutKind.FULL, createdAtMillis = 1L, updatedAtMillis = 1L, place = TrainingPlace.HOME,
        exercises = listOf(row("BARBELL_BACK_SQUAT", 3, 5, 60.0), row("KETTLEBELL_SWING", 3, 10, 16.0), row("PUSH_UP", 2, 12, null)),
    )

    private fun row(exerciseId: String, sets: Int, reps: Int, kg: Double?) =
        StrengthWorkoutExercise(id = 0L, workoutId = 0L, orderIndex = 0, exerciseId = exerciseId, sets = sets, reps = reps, loadKg = kg)

    private fun sets(exerciseId: String, kg: Double, reps: Int, feedback: Feedback) = (0 until 3).map { i ->
        StrengthSetLog(
            id = 0L, day = DAY, plannedSessionId = null, exerciseId = exerciseId, setIndex = i, reps = reps, loadKg = kg,
            completedAtMillis = clock.millis(), feedback = feedback,
        )
    }

    private companion object {
        const val DAY = 20_422L
    }
}
