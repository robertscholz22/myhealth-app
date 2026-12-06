package com.myhealth.domain.ai

import com.myhealth.domain.engine.strength.BarbellWeights
import com.myhealth.domain.engine.strength.DumbbellWeights
import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.ExerciseCatalog
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.CycleConfidence
import com.myhealth.domain.model.CyclePhase
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.DailyLoad
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.EventType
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
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * P28: the snapshot the relay's tests run against (`relay/test/fixtures/snapshot.json`), built by the
 * real [AiSnapshotBuilder] from made-up data, so the TypeScript side reads exactly what the phone
 * sends. `AI_FIXTURE_OUT=1` rewrites the file; otherwise the test checks it is current.
 */
class AiRelayFixture {

    @Test
    fun relay_fixture_matches_the_builder() {
        val json = snapshot().toJson()
        val file = listOf(File("relay/test/fixtures/snapshot.json"), File("../relay/test/fixtures/snapshot.json"))
            .first { it.parentFile.parentFile.isDirectory }
        if (System.getenv("AI_FIXTURE_OUT") != null) {
            file.parentFile.mkdirs()
            file.writeText(json + "\n")
        }
        assertTrue("relay fixture is stale: run with AI_FIXTURE_OUT=1", file.isFile && file.readText().trim() == json)
    }

    companion object {
        val TODAY: Long = LocalDate(2026, 12, 1).toEpochDays()

        /**
         * P29: home is an ordinary set; the gym is odd on purpose (two bars, pound plates, shared
         * dumbbell plates, a pair and a single kettlebell) so the relay's copy of the ladder is
         * checked against this one on more than round numbers.
         */
        val WEIGHTS = EquipmentWeights(
            home = PlaceWeights(
                barbell = BarbellWeights(
                    bars = listOf(20.0),
                    plates = listOf(WeightCount(1.25, 2), WeightCount(2.5, 2), WeightCount(5.0, 4), WeightCount(10.0, 2), WeightCount(15.0, 2)),
                ),
                dumbbells = DumbbellWeights(
                    handles = listOf(WeightCount(2.0, 2)),
                    plates = listOf(WeightCount(1.25, 4), WeightCount(2.5, 4), WeightCount(5.0, 4)),
                ),
                kettlebells = listOf(WeightCount(8.0, 1), WeightCount(12.0, 1), WeightCount(16.0, 2), WeightCount(24.0, 1)),
                machineStepKg = 5.0,
            ),
            gym = PlaceWeights(
                barbell = BarbellWeights(
                    bars = listOf(10.0, 20.0),
                    plates = listOf(WeightCount(0.5, 2), WeightCount(1.134, 2), WeightCount(2.268, 4), WeightCount(4.536, 2), WeightCount(11.34, 4), WeightCount(20.412, 6)),
                ),
                dumbbells = DumbbellWeights(
                    fixed = listOf(WeightCount(7.5, 1), WeightCount(9.0, 2), WeightCount(22.5, 2)),
                    handles = listOf(WeightCount(1.8, 3)),
                    useBarbellPlates = true,
                ),
                kettlebells = listOf(WeightCount(6.0, 1), WeightCount(10.0, 2)),
                medicineBalls = listOf(WeightCount(3.0, 1), WeightCount(5.0, 1)),
                cableStepKg = 2.5,
            ),
        )

        fun session(id: Long, day: Long, type: SessionType, sport: SportType, minutes: Int, locked: Boolean = false, status: PlannedStatus = PlannedStatus.PLANNED, workoutId: Long? = null) =
            PlannedSession(
                id = id, planId = null, day = day, startMinuteOfDay = null, sportType = sport, sessionType = type,
                intensity = Intensity.LOW, targetDurationMin = minutes, targetDistanceMeters = null, targetPaceSecPerKm = null,
                estimatedTrimp = minutes * 1.2, description = null, rationale = null, status = status, locked = locked,
                linkedActivityId = null, sourceSuggestionId = null, createdAtMillis = 1L, updatedAtMillis = 1L, workoutId = workoutId,
            )

        fun snapshot(): AiSnapshot {
            val mine = Exercise("USER_TOWELROW01", "Towel row", setOf(MuscleGroup.LATS), setOf(MuscleGroup.BICEPS), Equipment.BODYWEIGHT, MovementPattern.HORIZONTAL_PULL, false, false, "")
            val owner = StrengthWorkout(
                id = 1, name = "My full body", kind = StrengthWorkoutKind.FULL, createdAtMillis = 1L, updatedAtMillis = 1L,
                place = TrainingPlace.HOME,
                exercises = listOf(
                    StrengthWorkoutExercise(1, 1, 0, "GOBLET_SQUAT", 3, reps = 10, loadKg = 16.0),
                    StrengthWorkoutExercise(2, 1, 1, "PUSH_UP", 3, reps = 12),
                    StrengthWorkoutExercise(3, 1, 2, "PLANK", 3, seconds = 40),
                ),
            )
            val event = EventOccurrence(
                eventId = 5, occurrenceDay = TODAY + 2, type = EventType.entries.first(), effectiveTitle = "Team training",
                effectiveStartMinuteOfDay = 19 * 60, effectiveDurationMin = 90, isOverride = false, linkedActivityId = null,
                sportType = SportType.SOCCER_TRAINING, targetDistanceMeters = null, isKeyEvent = false, intensity = Intensity.MODERATE,
            )
            return AiSnapshotBuilder.build(
                AiSnapshotInput(
                    nowMillis = 1_796_100_000_000L,
                    today = TODAY,
                    groups = AiDataGroup.DEFAULT,
                    exercises = ExerciseCatalog.ALL + mine,
                    ownExerciseIds = setOf(mine.id),
                    equipment = setOf(Equipment.BODYWEIGHT, Equipment.DUMBBELL, Equipment.BAND),
                    sports = listOf("RUN_OUTDOOR", "SOCCER_TRAINING", "STRENGTH"),
                    workouts = listOf(owner),
                    goals = emptyList(),
                    sessions = listOf(
                        session(9, TODAY - 2, SessionType.EASY_RUN, SportType.RUN_OUTDOOR, 40, status = PlannedStatus.COMPLETED),
                        session(10, TODAY + 1, SessionType.EASY_RUN, SportType.RUN_OUTDOOR, 45),
                        session(11, TODAY + 4, SessionType.LONG_RUN, SportType.RUN_OUTDOOR, 80, locked = true),
                        session(12, TODAY + 3, SessionType.STRENGTH_FULL, SportType.STRENGTH, 45, workoutId = 1),
                    ),
                    events = listOf(event),
                    activities = emptyList(),
                    activityLoad = emptyMap(),
                    links = emptyList(),
                    dailyLoads = listOf(DailyLoad(TODAY - 1, 60.0, 1, 48.0, 42.0, 1.14, -6.0, null, null, 70, null, 1.0, emptyList(), 1L)),
                    body = AiBodyDto(age = 35, sex = "MALE", restingHr = 50, maxHr = 188),
                    weights = WEIGHTS,
                    cycle = CycleStatus(
                        day = TODAY, dayOfCycle = 10, phase = CyclePhase.FOLLICULAR, isLateLuteal = false, isPredicted = true,
                        cycleLengthDays = 28, periodLengthDays = 5, nextPeriodStart = TODAY + 18, ovulationDay = TODAY + 4,
                        fertileWindow = (TODAY - 1)..(TODAY + 5), confidence = CycleConfidence.LOW,
                    ),
                ),
            )
        }
    }
}
