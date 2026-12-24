package com.myhealth.ui.activities

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.LoadMethod
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import org.junit.Test

/** Pure helpers of `ActivitiesUiState.kt` (PLAN P2.9): month grouping + pace formatting. */
class ActivitiesUiStateTest {

    @Test
    fun act01_groupByMonth_groupsConsecutiveActivitiesByCalendarMonth() {
        // Reverse-chronological input (as the ViewModel supplies it): two September items, one August.
        val activities = listOf(
            fixture(id = 1, day = 19979), // 2024-09-11
            fixture(id = 2, day = 19970), // 2024-09-02
            fixture(id = 3, day = 19960), // 2024-08-23
        )

        val groups = activities.groupByMonth()

        assertThat(groups).hasSize(2)
        assertThat(groups[0].label).isEqualTo("September 2024")
        assertThat(groups[0].items.map { it.id }).containsExactly(1L, 2L).inOrder()
        assertThat(groups[1].label).isEqualTo("August 2024")
        assertThat(groups[1].items.map { it.id }).containsExactly(3L)
    }

    @Test
    fun act02_formatPaceMinPerKm_computesMinutesSecondsPerKilometre() {
        // 1000 m in 300 s -> speed 3.3333 m/s -> pace 300 s/km -> "5:00 /km".
        assertThat(formatPaceMinPerKm(1000.0 / 300.0)).isEqualTo("5:00 /km")
        // 1000 m in 330 s -> pace 330 s/km -> "5:30 /km".
        assertThat(formatPaceMinPerKm(1000.0 / 330.0)).isEqualTo("5:30 /km")
    }

    @Test
    fun act02b_rowing_reads_as_a_split_per_500_m() {
        // 2:00 /500 m is 4.1667 m/s.
        assertThat(formatPacePer500m(500.0 / 120.0)).isEqualTo("2:00 /500 m")
        assertThat(formatPacePer500m(500.0 / 125.4)).isEqualTo("2:05 /500 m")
        assertThat(formatPacePer500m(null)).isNull()
        assertThat(formatPacePer500m(0.0)).isNull()
        assertThat(formatSportPace(SportGroup.ROW, 500.0 / 120.0)).isEqualTo("2:00 /500 m")
        assertThat(formatSportPace(SportGroup.RUN, 500.0 / 120.0)).isEqualTo("4:00 /km")
        assertThat(formatSportPace(SportGroup.CYCLE, 8.0)).isNull()
    }

    @Test
    fun act03_formatPaceMinPerKm_nullWhenSpeedMissingOrNonPositive() {
        assertThat(formatPaceMinPerKm(null)).isNull()
        assertThat(formatPaceMinPerKm(0.0)).isNull()
        assertThat(formatPaceMinPerKm(-1.0)).isNull()
    }

    @Test
    fun act04_availableSportGroupsByFrequency_onlyIncludesPerformedGroupsSortedByFrequencyThenRecency() {
        val activities = listOf(
            fixture(id = 1, day = 19980, sportGroup = SportGroup.STRENGTH, sportType = SportType.STRENGTH),
            fixture(id = 2, day = 19981, sportGroup = SportGroup.STRENGTH, sportType = SportType.STRENGTH),
            fixture(id = 3, day = 19982, sportGroup = SportGroup.STRENGTH, sportType = SportType.STRENGTH),
            fixture(id = 4, day = 19985, sportGroup = SportGroup.WALK, sportType = SportType.WALK),
            fixture(id = 5, day = 19975, sportGroup = SportGroup.RUN, sportType = SportType.RUN_OUTDOOR),
        )

        val groups = availableSportGroupsByFrequency(activities)

        // Strength (3) first, then Walk (1, more recent day 19985) before Run (1, day 19975).
        // Never-performed sports like Soccer/Swim/Cycle are excluded.
        assertThat(groups).containsExactly(
            SportGroup.STRENGTH,
            SportGroup.WALK,
            SportGroup.RUN,
        ).inOrder()
    }

    @Test
    fun act05_availableSubSportsByFrequency_onlyIncludesPerformedSubSportsSortedByFrequency() {
        val activities = listOf(
            fixture(id = 1, day = 19980, sportGroup = SportGroup.RUN, sportType = SportType.RUN_TREADMILL),
            fixture(id = 2, day = 19981, sportGroup = SportGroup.RUN, sportType = SportType.RUN_TREADMILL),
            fixture(id = 3, day = 19982, sportGroup = SportGroup.RUN, sportType = SportType.RUN_OUTDOOR),
            fixture(id = 4, day = 19983, sportGroup = SportGroup.WALK, sportType = SportType.WALK),
        )

        val subs = availableSubSportsByFrequency(activities, SportGroup.RUN)

        assertThat(subs).containsExactly(
            SportType.RUN_TREADMILL,
            SportType.RUN_OUTDOOR,
        ).inOrder()
    }

    private fun fixture(
        id: Long,
        day: Long,
        sportGroup: SportGroup = SportGroup.RUN,
        sportType: SportType = SportType.RUN_OUTDOOR,
    ): ActivitySummary = ActivitySummary(
        id = id,
        startAtMillis = day * 86_400_000L,
        endAtMillis = day * 86_400_000L + 3_600_000L,
        day = day,
        sportType = sportType,
        sportGroup = sportGroup,
        title = null,
        durationSec = 1800,
        elapsedSec = 1800,
        distanceMeters = 5000.0,
        activeEnergyKcal = null,
        totalEnergyKcal = null,
        avgHr = null,
        maxHr = null,
        avgSpeedMps = null,
        maxSpeedMps = null,
        avgCadenceSpm = null,
        elevationGainM = null,
        trimp = null,
        loadMethod = LoadMethod.DURATION_ONLY,
        rpe = null,
        note = null,
        primarySource = ActivitySource.MANUAL,
        mergedSources = listOf(ActivitySource.MANUAL),
        hasStreams = false,
    )
}
