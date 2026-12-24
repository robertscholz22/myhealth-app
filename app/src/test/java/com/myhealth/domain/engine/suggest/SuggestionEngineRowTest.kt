package com.myhealth.domain.engine.suggest

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.myhealth.domain.engine.suggest.SuggestFixtures.day
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.SuggestedSession
import com.myhealth.testutil.Fixtures
import org.junit.Test

/** P32: rowing in the suggester — [RowRules], the rowing rows of the catalog and the fillers. */
class SuggestionEngineRowTest {

    private val engine = SuggestionEngine(Fixtures.fixedClock("2026-09-14T06:00:00Z"))

    private val history = SuggestFixtures.loadHistory(ctl = 60.0, dailyTrimp = 60.0)

    private fun sports(row: Int?, run: Int = 3) =
        """{"RUN":$run,"STRENGTH":2,"SOCCER":0,"CYCLE":0${if (row == null) "" else ",\"ROW\":$row"}}"""

    private fun runGoal() = SuggestFixtures.goal(type = GoalType.RACE_TIME, targetDay = day(70))

    private fun SuggestedSession.has(rule: String) = rationale.any { it.ruleId == rule }

    private fun List<SuggestedSession>.plannedRows() =
        filter { it.sportType.group == SportGroup.ROW && !it.has(Rationale.RULE_ACTIVE_RECOVERY) }

    /** The drift guard: cap 0 and a profile from before P32 give the same week, without rows. */
    @Test
    fun row01_without_a_cap_nothing_changes() {
        listOf(emptyList(), listOf(runGoal())).forEach { goals ->
            fun week(row: Int?) = engine.generate(
                SuggestFixtures.input(
                    goals = goals,
                    recentLoad = history,
                    profile = SuggestFixtures.profile(preferredSportsJson = sports(row)),
                    events = listOf(SuggestFixtures.event(day(2), EventType.SOCCER_MATCH)),
                ),
            ).sessions
            assertThat(week(0)).isEqualTo(week(null))
            assertThat(week(0).map { it.sessionType }).containsNoneIn(SessionCatalog.ROW_TYPES)
        }
        assertThat(SessionCatalog.suggestableFor(bikeEnabled = true).map { it.sessionType })
            .containsNoneIn(SessionCatalog.ROW_TYPES)
    }

    @Test
    fun row02_a_cap_brings_rows_and_is_never_exceeded() {
        (1..3).forEach { cap ->
            val sessions = engine.generate(
                SuggestFixtures.input(
                    recentLoad = history,
                    profile = SuggestFixtures.profile(preferredSportsJson = sports(cap, run = 1)),
                ),
            ).sessions
            assertWithMessage("cap $cap").that(sessions.plannedRows()).isNotEmpty()
            assertWithMessage("cap $cap").that(sessions.plannedRows().size).isAtMost(cap)
        }
    }

    /** With a running goal an easy run outscores a row — except the day after hard work for the legs. */
    @Test
    fun row03_the_day_after_impact_an_easy_row_beats_an_easy_run() {
        val hardRun = SuggestFixtures.locked(day(1), SessionType.TEMPO_RUN, intensity = Intensity.HIGH)
        val hardLegs = SuggestFixtures.locked(day(1), SessionType.STRENGTH_LOWER, SportType.STRENGTH, intensity = Intensity.HIGH)
        val upper = SuggestFixtures.locked(day(1), SessionType.STRENGTH_UPPER, SportType.STRENGTH, intensity = Intensity.HIGH)
        fun scores(locked: com.myhealth.domain.model.PlannedSession, remaining: Double): Pair<Double, Double> {
            val input = SuggestFixtures.input(
                goals = listOf(runGoal()),
                recentLoad = history,
                lockedPlanned = listOf(locked),
                profile = SuggestFixtures.profile(preferredSportsJson = sports(2)),
            )
            val ctx = Scorer.contextOf(input, Periodization.compute(input), remaining)
            val grid = SuggestionGrid.seed(input)
            fun score(type: SessionType) =
                Scorer.score(Candidate(checkNotNull(SessionCatalog.entryFor(type)), day(2)), grid, ctx).total
            return score(SessionType.EASY_ROW) to score(SessionType.EASY_RUN)
        }
        // Tight and wide budgets: the longer run fits some of them better, the row still wins.
        listOf(40.0, 54.0, 100.0, 300.0).forEach { remaining ->
            listOf(hardRun, hardLegs).forEach { locked ->
                val (row, run) = scores(locked, remaining)
                assertWithMessage("${locked.sessionType} $remaining").that(row).isGreaterThan(run)
            }
            val (row, run) = scores(upper, remaining)
            assertWithMessage("upper $remaining").that(row).isLessThan(run)
        }
    }

    @Test
    fun row04_the_favoured_row_says_why() {
        val sessions = engine.generate(
            SuggestFixtures.input(
                goals = listOf(runGoal()),
                recentLoad = history,
                lockedPlanned = listOf(SuggestFixtures.locked(day(1), SessionType.TEMPO_RUN, intensity = Intensity.HIGH)),
                profile = SuggestFixtures.profile(preferredSportsJson = sports(2)),
            ),
        ).sessions
        val row = sessions.single { it.day == day(2) && it.sessionType == SessionType.EASY_ROW }
        assertThat(row.has(Rationale.RULE_ROW_LOW_IMPACT)).isTrue()
        assertThat(row.targetPaceSecPerKm).isNull()
    }

    /** C4 allows recovery only after a match; with a rowing cap that is a recovery row. */
    @Test
    fun row05_the_day_after_a_match_is_a_recovery_row() {
        val sessions = engine.generate(
            SuggestFixtures.input(
                goals = listOf(runGoal()),
                recentLoad = history,
                events = listOf(SuggestFixtures.event(day(2), EventType.SOCCER_MATCH)),
                profile = SuggestFixtures.profile(preferredSportsJson = sports(2)),
            ),
        ).sessions
        val after = sessions.filter { it.day == day(3) && it.sessionType != SessionType.MOBILITY }
        assertThat(after.map { it.sessionType }).containsExactly(SessionType.RECOVERY_ROW)
    }

    @Test
    fun row06_the_filler_choice_with_a_row() {
        fun choose(d: Long, run: Boolean, spin: Boolean, last: SessionType? = null, impact: Boolean = false) =
            ActiveRecovery.choose(d, run, spin, last, cycle = null, rowAllowed = true, afterImpact = impact)

        assertThat(choose(1L, run = true, spin = true, impact = true)).isEqualTo(SessionType.RECOVERY_ROW)
        assertThat(choose(1L, run = false, spin = false)).isEqualTo(SessionType.RECOVERY_ROW)
        assertThat(choose(1L, run = true, spin = false, last = SessionType.RECOVERY_RUN)).isEqualTo(SessionType.RECOVERY_ROW)
        assertThat(choose(1L, run = true, spin = false, last = SessionType.RECOVERY_ROW)).isEqualTo(SessionType.RECOVERY_RUN)
        assertThat(choose(1L, run = true, spin = true, last = SessionType.RECOVERY_SPIN)).isEqualTo(SessionType.RECOVERY_ROW)
    }

    /** The eve of a match: a steady row is eased to an easy row, not turned into a run. */
    @Test
    fun row07_a_steady_row_before_a_match_becomes_an_easy_row() {
        val input = SuggestFixtures.input(
            events = listOf(SuggestFixtures.event(day(3), EventType.SOCCER_MATCH)),
            profile = SuggestFixtures.profile(preferredSportsJson = sports(3)),
        )
        val steady = Candidate(checkNotNull(SessionCatalog.entryFor(SessionType.STEADY_ROW)), day(2))
        val grid = SuggestionGrid.seed(input).place(day(2), steady.asPlacedItem(0.5, emptyList()))

        val eased = engine.downgradeBeforeKeyEvent(grid, ConstraintContext.of(input)).itemsOn(day(2)).single()

        assertThat(eased.sessionType).isEqualTo(SessionType.EASY_ROW)
        assertThat(eased.rationale.last().text).contains("easy row")
    }

    /** A completed long, hard row counts as leg work for the strength spacing, a short one does not. */
    @Test
    fun row08_a_hard_row_is_leg_work() {
        fun hardLegDays(trimp: Double) = MuscleContext.of(
            SuggestFixtures.input(
                recentActivities = listOf(SuggestFixtures.activity(day(-1), trimp, SportType.ROWING)),
            ).copy(muscleLoad = SuggestFixtures.muscleLoad()),
        ).hardLegDays
        assertThat(hardLegDays(160.0)).containsExactly(day(-1))
        assertThat(hardLegDays(60.0)).isEmpty()
    }
}
