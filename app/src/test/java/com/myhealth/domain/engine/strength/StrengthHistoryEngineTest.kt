package com.myhealth.domain.engine.strength

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.engine.strength.video.ExerciseListParser
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.ExerciseProgress
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthSetLog
import org.junit.Test

/** Unit tests for Plan 04 pure domain logic: [StrengthHistoryEngine], [ExerciseSubstitution.rankedSubstitutes],
 * custom progression rep ranges, and superset parsing in [ExerciseListParser]. */
class StrengthHistoryEngineTest {

    private fun log(
        id: Long,
        day: Long,
        sessionId: Long,
        exerciseId: String = "BARBELL_BACK_SQUAT",
        setIndex: Int = 0,
        reps: Int? = 8,
        seconds: Int? = null,
        loadKg: Double? = 80.0,
        isWarmup: Boolean = false,
        feedback: Feedback? = Feedback.HARD,
    ) = StrengthSetLog(
        id = id,
        day = day,
        plannedSessionId = sessionId,
        exerciseId = exerciseId,
        setIndex = setIndex,
        reps = reps,
        seconds = seconds,
        loadKg = loadKg,
        rpe = null,
        completedAtMillis = day * 86_400_000L + setIndex * 1000L,
        feedback = feedback,
        isWarmup = isWarmup,
    )

    @Test
    fun epley1RmRespectsCapAndWarmupsAreExcluded() {
        assertThat(StrengthHistoryEngine.epley1Rm(100.0, 1)).isWithin(0.01).of(100.0)
        assertThat(StrengthHistoryEngine.epley1Rm(100.0, 6)).isWithin(0.01).of(120.0)
        assertThat(StrengthHistoryEngine.epley1Rm(100.0, 13)).isNull()
        assertThat(StrengthHistoryEngine.epley1Rm(null, 8)).isNull()

        val logs = listOf(
            // Heavy warm-up should be excluded completely
            log(1, 20_000L, 1L, setIndex = 0, reps = 5, loadKg = 150.0, isWarmup = true),
            log(2, 20_000L, 1L, setIndex = 1, reps = 8, loadKg = 60.0),
            log(3, 20_000L, 1L, setIndex = 2, reps = 8, loadKg = 60.0),
            log(4, 20_000L, 1L, setIndex = 3, reps = 7, loadKg = 60.0),
        )
        val stats = StrengthHistoryEngine.summarize("BARBELL_BACK_SQUAT", logs)
        assertThat(stats.heaviestLoadKg).isWithin(0.01).of(60.0)
        assertThat(stats.bestRepsAtHeaviest).isEqualTo(8)
        assertThat(stats.bestSessionVolumeKg).isWithin(0.01).of((8 + 8 + 7) * 60.0)
        assertThat(StrengthHistoryEngine.formatSessionSets(stats.lastSession!!.sets))
            .isEqualTo("8/8/7 @ 60 kg")
    }

    @Test
    fun detectNewPrsFlagsBeatenRecordsAndSkipsFirstEverSession() {
        val session1 = listOf(
            log(1, 20_000L, 1L, setIndex = 0, reps = 8, loadKg = 80.0),
            log(2, 20_000L, 1L, setIndex = 1, reps = 8, loadKg = 80.0),
        )
        // First session ever -> no PR spam
        assertThat(StrengthHistoryEngine.detectNewPrs("BARBELL_BACK_SQUAT", session1, emptyList())).isEmpty()

        // Second session heavier load + higher 1RM + higher volume
        val session2 = listOf(
            log(3, 20_003L, 2L, setIndex = 0, reps = 8, loadKg = 85.0),
            log(4, 20_003L, 2L, setIndex = 1, reps = 8, loadKg = 85.0),
        )
        val prs = StrengthHistoryEngine.detectNewPrs("BARBELL_BACK_SQUAT", session2, session1)
        assertThat(prs.map { it.kind }).containsAtLeast(
            StrengthPrKind.HEAVIEST_LOAD,
            StrengthPrKind.ESTIMATED_1RM,
            StrengthPrKind.SESSION_VOLUME,
        )
    }

    @Test
    fun customRepRangeOverrideDrivesProgressionStep() {
        val bench = ExerciseCatalog.ALL.first { it.id == "BARBELL_BENCH_PRESS" }
        // Default range for bench is 5..8, but user set a strength override of 3..5.
        val state = ExerciseProgress(
            exerciseId = bench.id,
            loadKg = 80.0,
            reps = 5,
            isEstimated = false,
            updatedDay = 20_000L,
        )
        val next = ProgressionEngine.next(
            state = state,
            feedback = Feedback.EASY,
            exercise = bench,
            day = 20_002L,
            repRangeOverride = 3..5,
        )
        // At top of 3..5 -> load increases and reps reset to custom floor (3)
        assertThat(next.loadKg).isGreaterThan(80.0)
        assertThat(next.reps).isEqualTo(3)
    }

    @Test
    fun rankedSubstitutesPrioritizesSamePatternAndPrimaryAndRespectsEquipment() {
        val bench = ExerciseCatalog.ALL.first { it.id == "BARBELL_BENCH_PRESS" }
        val homeSubs = ExerciseSubstitution.rankedSubstitutes(
            exercise = bench,
            available = setOf(Equipment.DUMBBELL, Equipment.BODYWEIGHT),
        )
        assertThat(homeSubs).isNotEmpty()
        assertThat(homeSubs.all { it.equipment in setOf(Equipment.DUMBBELL, Equipment.BODYWEIGHT) }).isTrue()
        assertThat(homeSubs.first().pattern).isEqualTo(bench.pattern)
    }

    @Test
    fun parserPreservesSupersetGroupFromHeaders() {
        val text = """
            Superset A
            Push ups 3x12
            Bent over row 3x10
            Superset B
            Plank 3x45s
        """.trimIndent()
        val lines = ExerciseListParser.parse(text)
        val entries = ExerciseListParser.entries(lines)
        assertThat(entries.map { it.supersetGroup }).containsExactly("A", "A", "B").inOrder()
    }
}
