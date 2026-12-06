package com.myhealth.domain

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.engine.activity.ActivityFields
import com.myhealth.domain.engine.activity.ActivityMerger
import com.myhealth.domain.engine.activity.RouteProjection
import com.myhealth.domain.engine.goal.GoalProgress
import com.myhealth.domain.engine.load.RecoveryComponents
import com.myhealth.domain.engine.load.RecoveryEngine
import com.myhealth.domain.engine.load.RecoveryFlags
import com.myhealth.domain.engine.load.RecoveryInput
import com.myhealth.domain.engine.suggest.DisruptionRules
import com.myhealth.domain.engine.suggest.DownWeekReason
import com.myhealth.domain.engine.suggest.MacrocyclePlanner
import com.myhealth.domain.engine.suggest.Periodization
import com.myhealth.domain.engine.suggest.SuggestionEngine
import com.myhealth.domain.engine.suggest.SuggestionInput
import com.myhealth.domain.engine.suggest.SuggestionInputsHash
import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.ActivityStreams
import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.DailyLoad
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.GearItem
import com.myhealth.domain.model.GearUsage
import com.myhealth.domain.model.GeoPoint
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.NeatLevel
import com.myhealth.domain.model.OverrideKind
import com.myhealth.domain.model.Profile
import com.myhealth.domain.model.RecoveryBand
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.Sex
import com.myhealth.domain.model.SleepRecord
import com.myhealth.domain.model.SoccerMatchStats
import com.myhealth.domain.model.SoccerMatchStatsCodec
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.model.TrainingPhase
import com.myhealth.domain.model.WellnessStatus
import com.myhealth.ui.activities.ActivityDateRange
import com.myhealth.ui.activities.VolumeRollup
import com.myhealth.ui.activities.filterActivities
import com.myhealth.ui.activities.groupByMonth
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import org.junit.Test

class Plan05DisruptionsWellnessActivitiesTest {

    private val fixedClock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_760_000_000_000L)
    }

    private val baseDay = LocalDate(2026, 10, 5).toEpochDays() // Monday

    private fun testProfile() = Profile(
        id = 1L,
        displayName = "Alex",
        sex = Sex.MALE,
        birthDay = LocalDate(1992, 4, 10).toEpochDays(),
        heightCm = 180.0,
        neatLevel = NeatLevel.LIGHT_ACTIVE,
        goalWeightKg = 75.0,
        goalPaceKgPerWeek = 0.0,
        maxHrManual = 190,
        restingHrManual = 52,
        sleepTargetHours = 8.0,
        preferredSportsJson = """{"RUN":4,"STRENGTH":3}""",
        mobilityOnRestDays = true,
        createdAtMillis = 1_000L,
        updatedAtMillis = 1_000L,
    )

    private fun healthyLoad(day: Long) = DailyLoad(
        day = day,
        trimp = 60.0,
        sessionCount = 1,
        atl = 55.0,
        ctl = 55.0,
        acwr = 1.0,
        tsb = 0.0,
        monotony = 1.1,
        strain = 400.0,
        recoveryScore = 82,
        recoveryBand = RecoveryBand.FRESH,
        recoveryConfidence = 1.0,
        flags = emptyList(),
        computedAtMillis = 1_000L,
    )

    private fun goodSleep(day: Long) = SleepRecord(
        id = 1L,
        startAtMillis = 0L,
        endAtMillis = 8 * 3600_000L,
        night = day,
        totalSleepMin = 480,
        lightMin = 240,
        deepMin = 96,
        remMin = 108,
        awakeMin = 16,
        stages = null,
        source = ActivitySource.HEALTH_CONNECT,
        externalId = null,
        sleepScore = 88,
    )

    // ---- Task 5.1: Daily Wellness & RecoveryEngine ----------------------------------------------

    @Test
    fun recovery_sick_wellness_caps_band_to_strained_and_emits_illness_flag() {
        val baseInput = RecoveryInput(
            day = baseDay,
            lastNight = goodSleep(baseDay),
            bedtimeMinuteOfDay = 23 * 60,
            bedtimeMinutesLast14 = List(14) { 23 * 60 },
            sleepMinutesLast7 = List(7) { 480 },
            restingHrToday = 52,
            restingHrLast30 = List(30) { 52 },
            load = healthyLoad(baseDay),
            hrvTodayMs = 65.0,
            hrvLast7Ms = List(7) { 65.0 },
        )
        val baseline = RecoveryEngine.compute(baseInput)
        assertThat(baseline.band).isEqualTo(RecoveryBand.FRESH)
        assertThat(baseline.flags).doesNotContain(RecoveryFlags.ILLNESS_ACTIVE)

        val sick = RecoveryEngine.compute(
            baseInput.copy(
                wellness = DailyWellness(day = baseDay, status = WellnessStatus.SICK),
            ),
        )
        assertThat(sick.band).isEqualTo(RecoveryBand.STRAINED)
        assertThat(sick.score!!).isAtMost(34)
        assertThat(sick.flags).contains(RecoveryFlags.ILLNESS_ACTIVE)
        assertThat(sick.components.map { it.name }).contains(RecoveryComponents.WELLNESS)
    }

    @Test
    fun recovery_high_soreness_and_fatigue_lowers_score_proportionally() {
        val baseInput = RecoveryInput(
            day = baseDay,
            lastNight = goodSleep(baseDay),
            load = healthyLoad(baseDay),
        )
        val fresh = RecoveryEngine.compute(
            baseInput.copy(
                wellness = DailyWellness(
                    day = baseDay,
                    soreness = 1,
                    fatigue = 5,
                    stress = 1,
                    mood = 5,
                    status = WellnessStatus.HEALTHY,
                ),
            ),
        )
        val beatUp = RecoveryEngine.compute(
            baseInput.copy(
                wellness = DailyWellness(
                    day = baseDay,
                    soreness = 5,
                    fatigue = 1,
                    stress = 5,
                    mood = 1,
                    status = WellnessStatus.HEALTHY,
                ),
            ),
        )
        assertThat(fresh.score!!).isGreaterThan(beatUp.score!!)
    }

    // ---- Task 5.2: Disruptions, Overrides & Roadmap ---------------------------------------------

    @Test
    fun suggestions_sick_override_produces_rest_and_gentle_ramp_back() {
        val engine = SuggestionEngine(fixedClock)
        val sickOverride = TrainingOverride(
            id = 1L,
            startDay = baseDay,
            endDay = baseDay + 2,
            kind = OverrideKind.SICK,
        )
        val recentLoad = (1L..28L).map { healthyLoad(baseDay - it) }
        val input = SuggestionInput(
            today = LocalDate.fromEpochDays(baseDay),
            horizonDays = 7,
            profile = testProfile(),
            recentLoad = recentLoad,
            overrides = listOf(sickOverride),
        )
        val result = engine.generate(input)
        // Days 0..2 (sick): zero sessions (no runs, no strength, no mobility).
        val sickDaySessions = result.sessions.filter { it.day in baseDay..(baseDay + 2) }
        assertThat(sickDaySessions).isEmpty()
        // Days 3..5 (3-day ramp-back): no HIGH or MAX intensity sessions.
        val rampSessions = result.sessions.filter { it.day in (baseDay + 3)..(baseDay + 5) }
        assertThat(rampSessions.none { it.intensity.ordinal >= Intensity.HIGH.ordinal }).isTrue()
    }

    @Test
    fun suggestions_hamstring_injury_blocks_running_and_lower_body_while_allowing_upper_body() {
        val engine = SuggestionEngine(fixedClock)
        val injury = TrainingOverride(
            id = 2L,
            startDay = baseDay,
            endDay = baseDay + 6,
            kind = OverrideKind.INJURED,
            blockedSports = listOf(SportGroup.RUN),
            blockedMuscles = listOf(MuscleGroup.HAMSTRINGS),
        )
        val recentLoad = (1L..28L).map { healthyLoad(baseDay - it) }
        val input = SuggestionInput(
            today = LocalDate.fromEpochDays(baseDay),
            horizonDays = 7,
            profile = testProfile(),
            recentLoad = recentLoad,
            overrides = listOf(injury),
        )
        val result = engine.generate(input)
        assertThat(result.sessions.none { it.sportType.group == SportGroup.RUN }).isTrue()
        assertThat(result.sessions.none { it.sessionType == SessionType.STRENGTH_LOWER }).isTrue()
        assertThat(result.sessions.none { it.sessionType == SessionType.STRENGTH_FULL }).isTrue()
        assertThat(result.sessions.any { it.sessionType == SessionType.STRENGTH_UPPER }).isTrue()
    }

    @Test
    fun wellness_hamstring_injury_derives_override_blocking_runs_and_legs() {
        val wellness = DailyWellness(
            day = baseDay,
            status = WellnessStatus.INJURED,
            affectedMuscles = listOf(MuscleGroup.HAMSTRINGS),
        )
        val derived = DisruptionRules.fromWellness(wellness)!!
        assertThat(derived.kind).isEqualTo(OverrideKind.INJURED)
        assertThat(derived.blockedSports).contains(SportGroup.RUN)
        assertThat(derived.blockedMuscles).contains(MuscleGroup.HAMSTRINGS)
    }

    @Test
    fun manual_deload_override_forces_recovery_week_with_user_requested_reason() {
        val deload = TrainingOverride(
            id = 3L,
            startDay = baseDay,
            endDay = baseDay + 6,
            kind = OverrideKind.MANUAL_DELOAD,
        )
        val input = SuggestionInput(
            today = LocalDate.fromEpochDays(baseDay),
            horizonDays = 7,
            profile = testProfile(),
            recentLoad = (1L..28L).map { healthyLoad(baseDay - it) },
            overrides = listOf(deload),
        )
        val p = Periodization.compute(input)
        assertThat(p.phase).isEqualTo(TrainingPhase.RECOVERY_WEEK)
        assertThat(p.downWeekReason).isEqualTo(DownWeekReason.USER_REQUESTED)
        // Hash changes when override is added.
        val hashWithout = SuggestionInputsHash.of(input.copy(overrides = emptyList()))
        val hashWith = SuggestionInputsHash.of(input)
        assertThat(hashWith).isNotEqualTo(hashWithout)
    }

    @Test
    fun macrocycle_roadmap_projects_phases_until_race_date() {
        val raceDay = baseDay + 70L // 10 weeks out
        val goal = Goal(
            id = 1L,
            type = GoalType.RACE_TIME,
            title = "Autumn Half",
            targetDay = raceDay,
            targetDistanceMeters = 21097.5,
            targetTimeSec = 5400,
            targetWeightKg = null,
            targetValue = null,
            priority = 1,
            status = GoalStatus.ACTIVE,
            linkedEventId = null,
            notes = null,
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
            isRace = true,
        )
        val weeks = MacrocyclePlanner.build(
            todayDay = baseDay,
            currentCtl = 45.0,
            goals = listOf(goal),
            events = emptyList(),
            overrides = emptyList(),
        )
        assertThat(weeks.size).isAtLeast(10)
        assertThat(weeks.last().phase).isEqualTo(TrainingPhase.RACE_WEEK)
        assertThat(weeks.any { it.isPlannedDeload }).isTrue()
    }

    // ---- Task 5.3: Activity Editing Preservation & Search/Rollup --------------------------------

    @Test
    fun merger_preserves_user_edited_metrics_and_gear_on_reingest() {
        val existing = ActivitySession(
            id = 7L,
            startAtMillis = 1_000_000L,
            endAtMillis = 4_600_000L,
            day = baseDay,
            sportType = SportType.SOCCER_MATCH,
            sportGroup = SportGroup.SOCCER,
            title = "League match",
            durationSec = 5400,
            elapsedSec = 5400,
            distanceMeters = 9500.0,
            activeEnergyKcal = 820.0,
            totalEnergyKcal = 920.0,
            avgHr = 152,
            maxHr = 181,
            avgSpeedMps = 1.76,
            maxSpeedMps = null,
            avgCadenceSpm = null,
            elevationGainM = 25.0,
            trimp = 140.0,
            loadMethod = null,
            rpe = 8,
            note = "Good game",
            primarySource = ActivitySource.HEALTH_CONNECT,
            mergedSources = listOf(ActivitySource.HEALTH_CONNECT),
            dedupeBucket = "SOCCER|3",
            userEditedFields = listOf(
                ActivityFields.SPORT_TYPE,
                ActivityFields.DURATION_SEC,
                ActivityFields.DISTANCE_METERS,
                ActivityFields.ELEVATION_GAIN_M,
                ActivityFields.ACTIVE_ENERGY_KCAL,
                ActivityFields.GEAR_ID,
                ActivityFields.SPORT_STATS_JSON,
            ),
            hasStreams = false,
            streams = null,
            laps = emptyList(),
            createdAtMillis = 1_000L,
            updatedAtMillis = 2_000L,
            sportStatsJson = """{"goals":2,"assists":1}""",
            gearId = 42L,
        )
        val incomingFit = existing.copy(
            id = 0L,
            sportType = SportType.RUN_OUTDOOR,
            sportGroup = SportGroup.RUN,
            durationSec = 3600,
            distanceMeters = 7000.0,
            elevationGainM = 5.0,
            activeEnergyKcal = 500.0,
            primarySource = ActivitySource.FIT_IMPORT,
            mergedSources = listOf(ActivitySource.FIT_IMPORT),
            userEditedFields = emptyList(),
            sportStatsJson = null,
            gearId = null,
        )
        val merged = ActivityMerger.merge(listOf(incomingFit), existing, nowMillis = 9_999L)
        assertThat(merged.sportType).isEqualTo(SportType.SOCCER_MATCH)
        assertThat(merged.durationSec).isEqualTo(5400)
        assertThat(merged.distanceMeters).isEqualTo(9500.0)
        assertThat(merged.elevationGainM).isEqualTo(25.0)
        assertThat(merged.activeEnergyKcal).isEqualTo(820.0)
        assertThat(merged.gearId).isEqualTo(42L)
        assertThat(merged.sportStatsJson).isEqualTo("""{"goals":2,"assists":1}""")
    }

    @Test
    fun activities_filter_and_monthly_volume_rollup_sum_accurately() {
        fun summary(id: Long, day: Long, type: SportType, dur: Int, dist: Double?, elev: Double?, trimp: Double?, title: String) =
            ActivitySummary(
                id = id,
                startAtMillis = day * 86_400_000L,
                endAtMillis = day * 86_400_000L + dur * 1000L,
                day = day,
                sportType = type,
                sportGroup = type.group,
                title = title,
                durationSec = dur,
                elapsedSec = dur,
                distanceMeters = dist,
                activeEnergyKcal = null,
                totalEnergyKcal = null,
                avgHr = null,
                maxHr = null,
                avgSpeedMps = null,
                maxSpeedMps = null,
                avgCadenceSpm = null,
                elevationGainM = elev,
                trimp = trimp,
                loadMethod = null,
                rpe = null,
                note = null,
                primarySource = ActivitySource.MANUAL,
                mergedSources = listOf(ActivitySource.MANUAL),
                hasStreams = false,
            )

        val list = listOf(
            summary(1, baseDay, SportType.RUN_TRAIL, 3600, 10_000.0, 250.0, 95.0, "Forest trail"),
            summary(2, baseDay - 2, SportType.RUN_OUTDOOR, 1800, 5_000.0, 30.0, 45.0, "Easy park"),
            summary(3, baseDay - 40, SportType.SOCCER_MATCH, 5400, 8_000.0, 0.0, 140.0, "Cup match"),
        )
        val runs = filterActivities(
            all = list,
            selectedGroups = setOf(SportGroup.RUN),
            selectedSubSport = null,
            query = "",
            dateRange = ActivityDateRange.D30,
            todayDay = baseDay,
        )
        assertThat(runs.map { it.id }).containsExactly(1L, 2L)
        val rollup = VolumeRollup.of(runs)
        assertThat(rollup.sessionCount).isEqualTo(2)
        assertThat(rollup.totalDurationSec).isEqualTo(5400)
        assertThat(rollup.totalDistanceMeters).isWithin(0.1).of(15_000.0)
        assertThat(rollup.totalElevationM).isWithin(0.1).of(280.0)
        assertThat(rollup.totalTrimp).isWithin(0.1).of(140.0)

        val trailOnly = filterActivities(
            all = list,
            selectedGroups = setOf(SportGroup.RUN),
            selectedSubSport = SportType.RUN_TRAIL,
            query = "forest",
            dateRange = ActivityDateRange.ALL,
            todayDay = baseDay,
        )
        assertThat(trailOnly.map { it.id }).containsExactly(1L)
        assertThat(runs.groupByMonth().single().rollup.totalDistanceMeters).isWithin(0.1).of(15_000.0)
    }

    // ---- Task 5.4: Route Projection, GPX, Soccer Stats & Gear Mileage ---------------------------

    @Test
    fun route_projection_normalizes_coordinates_and_exports_gpx() {
        val track = listOf(
            GeoPoint(latE7 = 525_200_000, lngE7 = 134_050_000),
            GeoPoint(latE7 = 525_250_000, lngE7 = 134_100_000),
            GeoPoint(latE7 = 525_300_000, lngE7 = 134_150_000),
        )
        val dist = doubleArrayOf(0.0, 600.0, 1200.0)
        val projected = RouteProjection.project(track, distanceMeters = dist)
        assertThat(projected).isNotNull()
        assertThat(projected!!.points).hasSize(3)
        projected.points.forEach { pt ->
            assertThat(pt.x).isIn(com.google.common.collect.Range.closed(0f, 1f))
            assertThat(pt.y).isIn(com.google.common.collect.Range.closed(0f, 1f))
        }
        // North (higher lat) should map to smaller Canvas y.
        assertThat(projected.points.last().y).isLessThan(projected.points.first().y)
        assertThat(projected.splits.map { it.km }).containsExactly(1)

        val session = ActivitySession(
            id = 1L,
            startAtMillis = 1_760_000_000_000L,
            endAtMillis = 1_760_000_600_000L,
            day = baseDay,
            sportType = SportType.RUN_OUTDOOR,
            sportGroup = SportGroup.RUN,
            title = "Berlin Run",
            durationSec = 600,
            elapsedSec = 600,
            distanceMeters = 1200.0,
            activeEnergyKcal = null,
            totalEnergyKcal = null,
            avgHr = null,
            maxHr = null,
            avgSpeedMps = null,
            maxSpeedMps = null,
            avgCadenceSpm = null,
            elevationGainM = null,
            trimp = null,
            loadMethod = null,
            rpe = null,
            note = null,
            primarySource = ActivitySource.FIT_IMPORT,
            mergedSources = listOf(ActivitySource.FIT_IMPORT),
            dedupeBucket = "RUN|1",
            userEditedFields = emptyList(),
            hasStreams = true,
            streams = ActivityStreams(
                sampleOffsetsSec = intArrayOf(0, 300, 600),
                hr = listOf(140, 145, 150),
                distanceMeters = dist,
                altitudeM = doubleArrayOf(35.0, 38.0, 40.0),
                latLngE7 = track,
                sampleCount = 3,
                medianIntervalSec = 300.0,
            ),
            laps = emptyList(),
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
        )
        val gpx = RouteProjection.toGpxXml(session)!!
        assertThat(gpx).contains("<gpx version=\"1.1\"")
        assertThat(gpx).contains("Berlin Run")
        assertThat(gpx).contains("<trkpt lat=\"52.520000\" lon=\"13.405000\">")
    }

    @Test
    fun gear_usage_retirement_warnings_and_soccer_stats_codec() {
        val shoe = GearItem(
            id = 1L,
            name = "Pegasus 41",
            brand = "Nike",
            sportGroup = SportGroup.RUN,
            maxDistanceMeters = 700_000.0,
            isDefault = true,
            retired = false,
        )
        val fresh = GearUsage(shoe, totalDistanceMeters = 300_000.0, activityCount = 30)
        assertThat(fresh.isApproachingRetirement).isFalse()
        assertThat(fresh.isOverRetirement).isFalse()

        val approaching = GearUsage(shoe, totalDistanceMeters = 620_000.0, activityCount = 62)
        assertThat(approaching.isApproachingRetirement).isTrue()
        assertThat(approaching.isOverRetirement).isFalse()

        val over = GearUsage(shoe, totalDistanceMeters = 710_000.0, activityCount = 71)
        assertThat(over.isOverRetirement).isTrue()

        val retired = GearUsage(shoe.copy(retired = true), totalDistanceMeters = 750_000.0, activityCount = 75)
        assertThat(retired.isApproachingRetirement).isFalse()

        val stats = SoccerMatchStats(minutesPlayed = 90, position = "CM", surface = "GRASS", scoreline = "3-1", goals = 1, assists = 2)
        val encoded = SoccerMatchStatsCodec.encode(stats)
        assertThat(SoccerMatchStatsCodec.decode(encoded)).isEqualTo(stats)
        assertThat(SoccerMatchStatsCodec.encode(SoccerMatchStats())).isNull()
    }

    // ---- Task 5.5: Auto-Tracked Strength & Soccer Goals + Projections ---------------------------

    @Test
    fun goal_progress_tracks_strength_lift_and_soccer_availability_and_projects_weight_date() {
        val today = LocalDate.fromEpochDays(baseDay)
        val strengthGoal = Goal(
            id = 10L,
            type = GoalType.STRENGTH_LIFT,
            title = "120 kg Squat 1RM",
            targetDay = baseDay + 60,
            targetDistanceMeters = null,
            targetTimeSec = null,
            targetWeightKg = null,
            targetValue = 120.0,
            priority = 1,
            status = GoalStatus.ACTIVE,
            linkedEventId = null,
            notes = null,
            createdAtMillis = 0L,
            updatedAtMillis = 0L,
            linkedExerciseId = "BARBELL_BACK_SQUAT",
        )
        val setLogs = listOf(
            // Warm-up set ignored even if bogus
            StrengthSetLog(
                id = 1L, day = baseDay - 21, plannedSessionId = 1L, activityId = null, exerciseId = "BARBELL_BACK_SQUAT",
                setIndex = 0, reps = 5, seconds = null, loadKg = 150.0, rpe = null,
                completedAtMillis = (baseDay - 21) * 86_400_000L, isWarmup = true,
            ),
            StrengthSetLog(
                id = 2L, day = baseDay - 21, plannedSessionId = 1L, activityId = null, exerciseId = "BARBELL_BACK_SQUAT",
                setIndex = 1, reps = 5, seconds = null, loadKg = 90.0, rpe = 8,
                completedAtMillis = (baseDay - 21) * 86_400_000L, isWarmup = false,
            ),
            StrengthSetLog(
                id = 3L, day = baseDay, plannedSessionId = 2L, activityId = null, exerciseId = "BARBELL_BACK_SQUAT",
                setIndex = 1, reps = 5, seconds = null, loadKg = 96.0, rpe = 8,
                completedAtMillis = baseDay * 86_400_000L, isWarmup = false,
            ),
        )
        val strengthProgress = GoalProgress.compute(
            goal = strengthGoal,
            bests = emptyList(),
            weights = emptyList(),
            today = today,
            setLogs = setLogs,
        )
        // 96 * (1 + 5/30) = 112.0 kg → 112/120 = 93.3% → onTrack = true, non-manual, projected date computed!
        assertThat(strengthProgress.isManual).isFalse()
        assertThat(strengthProgress.percent).isWithin(0.01).of(112.0 / 120.0)
        assertThat(strengthProgress.onTrack).isTrue()
        assertThat(strengthProgress.projectedCompletionDay).isNotNull()

        val soccerGoal = Goal(
            id = 11L,
            type = GoalType.SOCCER_AVAILABILITY,
            title = "Play 85% of matches",
            targetDay = baseDay + 90,
            targetDistanceMeters = null,
            targetTimeSec = null,
            targetWeightKg = null,
            targetValue = 85.0,
            priority = 2,
            status = GoalStatus.ACTIVE,
            linkedEventId = null,
            notes = null,
            createdAtMillis = (baseDay - 30) * 86_400_000L,
            updatedAtMillis = 0L,
        )
        val scheduled = (1..4).map { i ->
            EventOccurrence(
                eventId = i.toLong(),
                occurrenceDay = baseDay - i * 7L,
                type = EventType.SOCCER_MATCH,
                effectiveTitle = "Match $i",
                effectiveStartMinuteOfDay = 15 * 60,
                effectiveDurationMin = 90,
                isOverride = false,
                linkedActivityId = null,
                sportType = SportType.SOCCER_MATCH,
                targetDistanceMeters = null,
                isKeyEvent = true,
            )
        }
        val played = (1..4).map { i ->
            ActivitySummary(
                id = i.toLong(),
                startAtMillis = (baseDay - i * 7L) * 86_400_000L,
                endAtMillis = (baseDay - i * 7L) * 86_400_000L + 5400_000L,
                day = baseDay - i * 7L,
                sportType = SportType.SOCCER_MATCH,
                sportGroup = SportGroup.SOCCER,
                title = "Match $i",
                durationSec = 5400,
                elapsedSec = 5400,
                distanceMeters = null,
                activeEnergyKcal = null,
                totalEnergyKcal = null,
                avgHr = null,
                maxHr = null,
                avgSpeedMps = null,
                maxSpeedMps = null,
                avgCadenceSpm = null,
                elevationGainM = null,
                trimp = null,
                loadMethod = null,
                rpe = 8,
                note = null,
                primarySource = ActivitySource.MANUAL,
                mergedSources = listOf(ActivitySource.MANUAL),
                hasStreams = false,
            )
        }
        val soccerProgress = GoalProgress.compute(
            goal = soccerGoal,
            bests = emptyList(),
            weights = emptyList(),
            today = today,
            activities = played,
            events = scheduled,
        )
        assertThat(soccerProgress.isManual).isFalse()
        assertThat(soccerProgress.onTrack).isTrue()
        assertThat(soccerProgress.statusText).contains("4 of 4 matches played")

        val weightGoal = Goal(
            id = 12L,
            type = GoalType.BODY_WEIGHT,
            title = "Cut to 76 kg",
            targetDay = baseDay + 42,
            targetDistanceMeters = null,
            targetTimeSec = null,
            targetWeightKg = 76.0,
            targetValue = null,
            priority = 2,
            status = GoalStatus.ACTIVE,
            linkedEventId = null,
            notes = null,
            createdAtMillis = (baseDay - 14) * 86_400_000L,
            updatedAtMillis = 0L,
        )
        val weights = listOf(
            BodyMeasurement(0L, (baseDay - 14) * 86_400_000L, baseDay - 14, 80.0, null, null, null, null, ActivitySource.MANUAL),
            BodyMeasurement(0L, baseDay * 86_400_000L, baseDay, 79.0, null, null, null, null, ActivitySource.MANUAL),
        )
        val weightProgress = GoalProgress.compute(weightGoal, emptyList(), weights, today)
        assertThat(weightProgress.projectedCompletionDay).isEqualTo(baseDay + 42L)
        assertThat(weightProgress.requiredWeeklyRateText).contains("-0.5 kg/wk needed")
    }
}
