package com.myhealth.domain

import com.myhealth.data.applehealth.AppleDailyAssembler
import com.myhealth.data.applehealth.AppleDailyMetric
import com.myhealth.data.applehealth.AppleHealthExtras
import com.myhealth.domain.backup.AutoBackupRetention
import com.myhealth.domain.backup.BackupFileEntry
import com.myhealth.domain.health.HealthWriteBackCategory
import com.myhealth.domain.health.HealthWriteBackConfig
import com.myhealth.domain.health.HealthWriteBackPolicy
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.EventType
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.notifications.ReminderConfig
import com.myhealth.domain.notifications.ReminderDayContext
import com.myhealth.domain.notifications.ReminderKind
import com.myhealth.domain.notifications.ReminderPlanner
import com.myhealth.domain.util.UnitFormatter
import com.myhealth.domain.util.UnitSystem
import com.myhealth.domain.widget.TodayWidgetSnapshot
import com.myhealth.domain.widget.TodayWidgetSnapshotBuilder
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Plan08PlatformTest {

    @Test
    fun widgetSnapshot_buildsRemainingOverTargetAndJsonRoundTrip() {
        val target = NutritionTarget(
            day = 20_100L,
            kcal = 2400,
            proteinG = 160,
            carbsG = 280,
            fatG = 70,
            fiberG = 35,
            sugarCapG = 50,
            satFatCapG = 25,
            saltG = 5.0,
            waterMl = 2800,
            bmrKcal = 1750,
            tdeeKcal = 2500,
            dayType = DayType.TRAINING,
            explanation = "test",
            warnings = emptyList(),
            inputsHash = "hash",
            computedAtMillis = 1_000L,
        )
        val session = PlannedSession(
            id = 1L,
            planId = null,
            day = 20_100L,
            startMinuteOfDay = 18 * 60 + 30,
            sportType = SportType.RUN_OUTDOOR,
            sessionType = SessionType.TEMPO_RUN,
            intensity = Intensity.HIGH,
            targetDurationMin = 50,
            targetDistanceMeters = null,
            targetPaceSecPerKm = null,
            estimatedTrimp = null,
            description = null,
            rationale = null,
            status = PlannedStatus.PLANNED,
            locked = false,
            linkedActivityId = null,
            sourceSuggestionId = null,
            createdAtMillis = 1_000L,
            updatedAtMillis = 1_000L,
        )
        val event = EventOccurrence(
            eventId = 2L,
            occurrenceDay = 20_100L,
            type = EventType.SOCCER_MATCH,
            effectiveTitle = "League Match",
            effectiveStartMinuteOfDay = 15 * 60,
            effectiveDurationMin = 90,
            isOverride = false,
            linkedActivityId = null,
            sportType = SportType.SOCCER_MATCH,
            targetDistanceMeters = null,
            isKeyEvent = true,
        )

        val snap = TodayWidgetSnapshotBuilder.build(
            day = 20_100L,
            target = target,
            intake = MacroTotals(
                kcal = 1800.0,
                proteinG = 120.0,
                carbsG = 200.0,
                fatG = 55.0,
                fiberG = 20.0,
                sugarG = 30.0,
                satFatG = 12.0,
                saltG = 3.0,
            ),
            waterMl = 1500,
            plannedToday = listOf(session),
            eventsToday = listOf(event),
            nowMillis = 5_000L,
        )
        assertEquals(600, snap.remainingKcal)
        assertEquals("600 kcal left", snap.remainingKcalLabel())
        assertEquals("P 120/160g · C 200g · F 55g", snap.macroSummaryLabel())
        assertEquals("1500 / 2800 ml", snap.waterProgressLabel())
        assertEquals("Tempo run", snap.nextItemTitle)
        assertEquals("18:30 · 50 min", snap.nextItemSubtitle)

        val decoded = TodayWidgetSnapshot.fromJson(snap.toJson())
        assertEquals(snap, decoded)

        val overSnap = snap.copy(kcalEaten = 2650)
        assertEquals(-250, overSnap.remainingKcal)
        assertEquals("250 kcal over", overSnap.remainingKcalLabel())

        val emptySnap = TodayWidgetSnapshotBuilder.build(
            day = 20_100L,
            target = null,
            intake = MacroTotals.ZERO,
            waterMl = 0,
            plannedToday = emptyList(),
            eventsToday = listOf(event),
            nowMillis = 5_000L,
        )
        assertNull(emptySnap.remainingKcal)
        assertEquals("0 kcal eaten", emptySnap.remainingKcalLabel())
        assertEquals("League Match", emptySnap.nextItemTitle)
        assertEquals("15:00 · 90 min", emptySnap.nextItemSubtitle)
    }

    @Test
    fun reminderPlanner_masterOffProducesNothing() {
        val day = LocalDate(2026, 12, 6).toEpochDays()
        val morningMillis = LocalDateTime(2026, 12, 6, 7, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()
        val planned = ReminderPlanner.plan(
            config = ReminderConfig(
                enabled = false,
                mealReminderEnabled = true,
                weighInReminderEnabled = true,
                hydrationReminderEnabled = true,
                keyEventReminderEnabled = true,
                periodReminderEnabled = true,
                backupReminderEnabled = true,
            ),
            ctx = ReminderDayContext(
                todayDay = day,
                nowMillis = morningMillis,
                keyEventTomorrowTitle = "Cup Match",
                cycleTrackingEnabled = true,
                nextPredictedPeriodDay = day + 2,
                lastBackupAtMillis = null,
            ),
            zone = TimeZone.UTC,
        )
        assertTrue(planned.isEmpty())
    }

    @Test
    fun reminderPlanner_smartSuppressionAndFiringRules() {
        val day = LocalDate(2026, 12, 6).toEpochDays()
        val morningMillis = LocalDateTime(2026, 12, 6, 7, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()
        val allOn = ReminderConfig(
            enabled = true,
            mealReminderEnabled = true,
            weighInReminderEnabled = true,
            hydrationReminderEnabled = true,
            keyEventReminderEnabled = true,
            periodReminderEnabled = true,
            backupReminderEnabled = true,
        )

        val allFired = ReminderPlanner.plan(
            config = allOn,
            ctx = ReminderDayContext(
                todayDay = day,
                nowMillis = morningMillis,
                dinnerLoggedToday = false,
                weightLoggedToday = false,
                waterMlToday = 500,
                waterTargetMl = 2500,
                keyEventTomorrowTitle = "10K Race",
                cycleTrackingEnabled = true,
                nextPredictedPeriodDay = day + 2,
                lastBackupAtMillis = null,
            ),
            zone = TimeZone.UTC,
        )
        assertEquals(6, allFired.size)
        assertEquals(
            setOf(
                ReminderKind.WEIGH_IN_MORNING,
                ReminderKind.PERIOD_FORECAST,
                ReminderKind.HYDRATION_AFTERNOON,
                ReminderKind.UPCOMING_KEY_EVENT,
                ReminderKind.MEAL_EVENING,
                ReminderKind.BACKUP_OVERDUE,
            ),
            allFired.map { it.kind }.toSet(),
        )

        val suppressed = ReminderPlanner.plan(
            config = allOn,
            ctx = ReminderDayContext(
                todayDay = day,
                nowMillis = morningMillis,
                dinnerLoggedToday = true,
                weightLoggedToday = true,
                waterMlToday = 2000,
                waterTargetMl = 2500,
                keyEventTomorrowTitle = null,
                cycleTrackingEnabled = true,
                nextPredictedPeriodDay = day + 5,
                lastBackupAtMillis = morningMillis - 5L * 86_400_000L,
            ),
            zone = TimeZone.UTC,
        )
        assertTrue(suppressed.isEmpty())
    }

    @Test
    fun autoBackupRetention_prunesOldestAutoFilesOnlyAndChecksOverdue() {
        val files = listOf(
            BackupFileEntry("myhealth-auto-2026-10-01.json", 1_000L),
            BackupFileEntry("myhealth-auto-2026-10-08.json", 2_000L),
            BackupFileEntry("myhealth-auto-2026-10-15.json", 3_000L),
            BackupFileEntry("myhealth-auto-2026-10-22.json", 4_000L),
            BackupFileEntry("myhealth-auto-2026-10-29.json", 5_000L),
            BackupFileEntry("myhealth-auto-2026-11-05.json", 6_000L),
            BackupFileEntry("myhealth-backup-2026-09-01.json", 500L),
            BackupFileEntry("family-notes.txt", 100L),
        )
        val toDelete = AutoBackupRetention.filesToPrune(files, keepCount = 4)
        assertEquals(
            listOf("myhealth-auto-2026-10-01.json", "myhealth-auto-2026-10-08.json"),
            toDelete.map { it.name },
        )

        val now = 100L * 86_400_000L
        assertTrue(AutoBackupRetention.isBackupOverdue(null, now))
        assertTrue(AutoBackupRetention.isBackupOverdue(now - 31L * 86_400_000L, now))
        assertFalse(AutoBackupRetention.isBackupOverdue(now - 10L * 86_400_000L, now))
    }

    @Test
    fun healthWriteBackPolicy_protectsAgainstEchoLoopsAndNonManualWrites() {
        val enabled = HealthWriteBackConfig(
            nutrition = true,
            hydration = true,
            manualWeight = true,
            manualStrength = true,
        )
        assertEquals("myhealth:hydration:42", HealthWriteBackPolicy.clientRecordId(HealthWriteBackCategory.HYDRATION, 42L))

        assertTrue(HealthWriteBackPolicy.shouldWriteWeight(ActivitySource.MANUAL, enabled))
        assertFalse(HealthWriteBackPolicy.shouldWriteWeight(ActivitySource.HEALTH_CONNECT, enabled))
        assertFalse(HealthWriteBackPolicy.shouldWriteWeight(ActivitySource.MANUAL, HealthWriteBackConfig()))

        assertTrue(HealthWriteBackPolicy.shouldWriteStrength(ActivitySource.MANUAL, linkedActivityId = null, enabled))
        assertFalse(HealthWriteBackPolicy.shouldWriteStrength(ActivitySource.MANUAL, linkedActivityId = 99L, enabled))
        assertFalse(HealthWriteBackPolicy.shouldWriteStrength(ActivitySource.FIT_IMPORT, linkedActivityId = null, enabled))

        assertTrue(HealthWriteBackPolicy.isOwnEcho("com.myhealth"))
        assertTrue(HealthWriteBackPolicy.isOwnEcho("io.github.robertscholz22.myhealth"))
        assertFalse(HealthWriteBackPolicy.isOwnEcho("com.garmin.android.apps.connectmobile"))
        assertFalse(HealthWriteBackPolicy.isOwnEcho(null))
    }

    @Test
    fun appleHealthMapping_hrvSdnnAndExtras() {
        val summaries = AppleDailyAssembler.assemble(
            mapOf(
                AppleDailyMetric.RESTING_HR to mapOf(20_100L to 52.0),
                AppleDailyMetric.HRV_SDNN_MS to mapOf(20_100L to 68.4),
            ),
        )
        assertEquals(1, summaries.size)
        assertEquals(52, summaries.first().restingHr)
        assertEquals(68.4, summaries.first().hrvRmssdMs!!, 1e-6)

        assertEquals("Morning Trail", AppleHealthExtras.extractWorkoutTitle("Garmin", " Morning Trail "))
        assertEquals("Peloton Ride", AppleHealthExtras.extractWorkoutTitle("Peloton Ride", "  "))
        assertNull(AppleHealthExtras.extractWorkoutTitle(" ", null))

        assertEquals(175.0, AppleHealthExtras.runningCadenceSpm(1750.0, 600.0)!!, 1e-6)
        assertNull(AppleHealthExtras.runningCadenceSpm(10.0, 600.0))
        assertNull(AppleHealthExtras.runningCadenceSpm(5000.0, 600.0))
    }

    @Test
    fun unitFormatter_metricAndImperialConversions() {
        assertEquals(75.0, UnitFormatter.weightValue(75.0, UnitSystem.METRIC), 1e-6)
        assertEquals("kg", UnitFormatter.weightUnit(UnitSystem.METRIC))
        assertEquals(165.3467, UnitFormatter.weightValue(75.0, UnitSystem.IMPERIAL), 1e-3)
        assertEquals("lb", UnitFormatter.weightUnit(UnitSystem.IMPERIAL))

        assertEquals(6.2137, UnitFormatter.distanceValue(10.0, UnitSystem.IMPERIAL), 1e-3)
        assertEquals("mi", UnitFormatter.distanceUnit(UnitSystem.IMPERIAL))
        assertEquals(39.3701, UnitFormatter.lengthValue(100.0, UnitSystem.IMPERIAL), 1e-3)
        assertEquals("in", UnitFormatter.lengthUnit(UnitSystem.IMPERIAL))

        assertEquals("500 ml", UnitFormatter.waterLabel(500, UnitSystem.METRIC))
        assertEquals("17 fl oz", UnitFormatter.waterLabel(500, UnitSystem.IMPERIAL))
    }
}
