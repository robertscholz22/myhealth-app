package com.myhealth.ui

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.myhealth.data.time.PlatformClock
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionRowsCodec
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.domain.model.StrengthWorkoutKind
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.VideoSessions
import com.myhealth.domain.util.Outcome
import com.myhealth.sync.SyncScheduler
import com.myhealth.ui.strength.WorkoutsViewModel
import com.myhealth.ui.training.SessionFinishOptions
import com.myhealth.ui.training.SessionViewModel
import com.myhealth.ui.training.restSecondsAfter
import com.myhealth.ui.training.sessionCards
import com.myhealth.ui.training.supersetRoundInfo
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Unit tests for Plan 04: Start Now, Freestyle, mid-session adaptations, supersets, hold timer, duration override. */
@OptIn(ExperimentalCoroutinesApi::class)
class Plan04StrengthSessionTest {

    private val testDispatcher = StandardTestDispatcher()
    private val clock: PlatformClock = java.time.Clock.fixed(
        java.time.Instant.ofEpochMilli(20_000L * 86_400_000L + 9 * 3_600_000L),
        java.time.ZoneOffset.UTC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleWorkout() = StrengthWorkout(
        id = 10L,
        name = "Upper A",
        kind = StrengthWorkoutKind.UPPER,
        exercises = listOf(
            StrengthWorkoutExercise(1L, 10L, 0, "BARBELL_BENCH_PRESS", sets = 3, reps = 8, loadKg = 60.0, supersetGroup = "A"),
            StrengthWorkoutExercise(2L, 10L, 1, "BARBELL_ROW", sets = 3, reps = 8, loadKg = 60.0, restSec = 90, supersetGroup = "A"),
            StrengthWorkoutExercise(3L, 10L, 2, "PLANK", sets = 2, seconds = 30, isBodyweight = true),
        ),
        createdAtMillis = 0L,
        updatedAtMillis = 0L,
    )

    @Test
    fun supersetRestFiresOnlyAfterLastExerciseOfGroupAndRoundsTrack() {
        val workout = sampleWorkout()
        val logA1 = StrengthSetLog(1L, 20_000L, 1L, null, "BARBELL_BENCH_PRESS", 0, 8, null, 60.0, null, 0L)
        val logA2 = StrengthSetLog(2L, 20_000L, 1L, null, "BARBELL_ROW", 0, 8, null, 60.0, null, 0L)
        val cards = sessionCards(workout, listOf(logA1, logA2))

        // First exercise in superset A has no explicit restSec -> skipped so user jumps to A2
        assertThat(restSecondsAfter(cards[0], cards, defaultRestSec = 90)).isNull()
        // Second (last) exercise in superset A -> fires 90 s rest
        assertThat(restSecondsAfter(cards[1], cards, defaultRestSec = 90)).isEqualTo(90)
        // Both A1 and A2 completed 1 set -> currently on Round 2 of 3
        assertThat(supersetRoundInfo(cards[0], cards)).isEqualTo(2 to 3)
        // Non-superset exercise returns null round info
        assertThat(supersetRoundInfo(cards[2], cards)).isNull()
    }

    @Test
    fun sessionRowsCodecRoundTripsSupersetAndRepRangeFields() {
        val rows = listOf(
            StrengthWorkoutExercise(0L, 10L, 0, "BARBELL_BENCH_PRESS", 4, reps = 6, loadKg = 80.0, supersetGroup = "A", repMin = 5, repMax = 8),
        )
        val decoded = SessionRowsCodec.decode(SessionRowsCodec.encode(rows), workoutId = 10L)
        assertThat(decoded).hasSize(1)
        val row = decoded!!.single()
        assertThat(row.sets).isEqualTo(4)
        assertThat(row.supersetGroup).isEqualTo("A")
        assertThat(row.repMin).isEqualTo(5)
        assertThat(row.repMax).isEqualTo(8)
        assertThat(row.customRepRange).isEqualTo(5..8)
    }

    @Test
    fun workoutsViewModelStartNowAndFreestyleEmitSessionNavigation() = runTest(testDispatcher) {
        val workout = sampleWorkout()
        val strengthRepo = mockk<StrengthRepository>(relaxed = true) {
            every { observeAll() } returns flowOf(listOf(workout))
            coEvery { getById(10L) } returns workout
        }
        val inserted = mutableListOf<PlannedSession>()
        val planRepo = mockk<PlanRepository>(relaxed = true) {
            every { observeActivePlan() } returns flowOf(null)
            coEvery { upsertSession(capture(inserted)) } answers { Outcome.Ok(100L + inserted.size) }
        }
        val vm = WorkoutsViewModel(strengthRepo, planRepo, { 0 }, clock)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        advanceUntilIdle()

        vm.startNow(10L)
        advanceUntilIdle()
        assertThat(vm.state.value.startedSessionId).isEqualTo(101L)
        assertThat(inserted.last().workoutId).isEqualTo(10L)
        assertThat(inserted.last().locked).isTrue()

        vm.consumeStartedSession()
        vm.startFreestyle()
        advanceUntilIdle()
        assertThat(vm.state.value.startedSessionId).isEqualTo(102L)
        assertThat(inserted.last().workoutId).isNull()
        assertThat(inserted.last().sessionRowsJson).isEqualTo("[]")
        collectJob.cancel()
    }

    @Test
    fun midSessionAddSetDoesNotMutateWorkoutAndCustomDurationPassesToMarkSetsDone() = runTest(testDispatcher) {
        val workout = sampleWorkout()
        val sessionFlow = MutableStateFlow(
            PlannedSession(
                id = 50L,
                planId = null,
                day = 20_000L,
                startMinuteOfDay = null,
                sportType = SportType.STRENGTH,
                sessionType = SessionType.STRENGTH_UPPER,
                intensity = Intensity.MODERATE,
                targetDurationMin = 45,
                targetDistanceMeters = null,
                targetPaceSecPerKm = null,
                estimatedTrimp = null,
                description = null,
                rationale = null,
                status = PlannedStatus.PLANNED,
                locked = true,
                linkedActivityId = null,
                sourceSuggestionId = null,
                createdAtMillis = 0L,
                updatedAtMillis = 0L,
                workoutId = 10L,
            ),
        )
        val planRepo = mockk<PlanRepository>(relaxed = true) {
            every { observeSession(50L) } returns sessionFlow
            coEvery { upsertSession(any()) } answers {
                sessionFlow.value = firstArg()
                Outcome.Ok(50L)
            }
        }
        val strengthRepo = mockk<StrengthRepository>(relaxed = true) {
            every { observe(10L) } returns flowOf(workout)
            every { observeSetLogsOfPlannedSession(50L) } returns flowOf(emptyList())
            coEvery { getRecentSetLogs(any(), any()) } returns emptyList()
            coEvery { finishSession(any(), any(), any(), any(), any()) } returns Outcome.Ok(emptyMap())
        }
        val profileRepo = mockk<ProfileRepository>(relaxed = true) {
            every { observeProfile() } returns flowOf(null)
        }
        val syncScheduler = mockk<SyncScheduler>(relaxed = true)
        val videoSessions = mockk<VideoSessions>(relaxed = true) {
            coEvery { markSetsDone(any(), any()) } returns Outcome.Ok(Unit)
        }

        val vm = SessionViewModel(
            sessionId = 50L,
            openFinish = false,
            planRepo = planRepo,
            strengthRepo = strengthRepo,
            profileRepo = profileRepo,
            syncScheduler = syncScheduler,
            bodyWeightKg = { 75.0 },
            clock = clock,
            handle = SavedStateHandle(),
            videoSessions = videoSessions,
        )
        advanceUntilIdle()

        // Mid-session addSet increments card 0 from 3 to 4 sets via sessionRowsJson, without touching StrengthWorkout
        vm.addSet(0)
        advanceUntilIdle()
        assertThat(vm.state.value.cards[0].sets).hasSize(4)
        assertThat(vm.state.value.divergedFromTemplate).isTrue()
        coVerify(exactly = 0) { strengthRepo.upsertWorkout(any()) }

        // Finish with custom duration 52 min & updateWorkoutTemplate = false
        vm.finish(SessionFinishOptions(chosenFeedback = emptyMap(), logUnticked = true, durationMin = 52))
        advanceUntilIdle()
        coVerify { videoSessions.markSetsDone(50L, 52) }
        coVerify(exactly = 0) { strengthRepo.upsertWorkout(any()) }
    }

    @Test
    fun holdTimerAutoTicksSetOnZero() = runTest(testDispatcher) {
        val workout = StrengthWorkout(
            id = 11L,
            name = "Core",
            kind = StrengthWorkoutKind.CORE,
            exercises = listOf(StrengthWorkoutExercise(1L, 11L, 0, "PLANK", sets = 1, seconds = 5, isBodyweight = true)),
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
        )
        val sessionFlow = MutableStateFlow(
            PlannedSession(
                id = 51L, planId = null, day = 20_000L, startMinuteOfDay = null,
                sportType = SportType.STRENGTH, sessionType = SessionType.STRENGTH_FULL,
                intensity = Intensity.MODERATE, targetDurationMin = 20, targetDistanceMeters = null,
                targetPaceSecPerKm = null, estimatedTrimp = null, description = null, rationale = null,
                status = PlannedStatus.PLANNED, locked = true, linkedActivityId = null,
                sourceSuggestionId = null, createdAtMillis = 0L, updatedAtMillis = 0L, workoutId = 11L,
            ),
        )
        val upsertedLog = slot<StrengthSetLog>()
        val planRepo = mockk<PlanRepository>(relaxed = true) { every { observeSession(51L) } returns sessionFlow }
        val strengthRepo = mockk<StrengthRepository>(relaxed = true) {
            every { observe(11L) } returns flowOf(workout)
            every { observeSetLogsOfPlannedSession(51L) } returns flowOf(emptyList())
            coEvery { getRecentSetLogs(any(), any()) } returns emptyList()
            coEvery { upsertSetLog(capture(upsertedLog)) } returns Outcome.Ok(1L)
        }
        val profileRepo = mockk<ProfileRepository>(relaxed = true) { every { observeProfile() } returns flowOf(null) }
        val vm = SessionViewModel(
            sessionId = 51L, openFinish = false, planRepo = planRepo, strengthRepo = strengthRepo,
            profileRepo = profileRepo, syncScheduler = mockk(relaxed = true),
            bodyWeightKg = { 75.0 }, clock = clock, handle = SavedStateHandle(),
        )
        advanceUntilIdle()

        val card = vm.state.value.cards.single()
        vm.startHoldTimer(card, card.sets.single(), includeLeadIn = false)
        advanceTimeBy(5_500L)
        assertThat(vm.state.value.holdTimer).isNull()
        assertThat(upsertedLog.isCaptured).isTrue()
        assertThat(upsertedLog.captured.exerciseId).isEqualTo("PLANK")
        assertThat(upsertedLog.captured.seconds).isEqualTo(5)
        vm.skipRest()
    }
}
