package com.myhealth.domain

import com.myhealth.domain.engine.bike.PowerZones
import com.myhealth.domain.engine.cycle.CycleStatsEngine
import com.myhealth.domain.engine.insights.CorrelationEngine
import com.myhealth.domain.engine.load.SleepAnalytics
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.BodyMeasurement
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleEntry
import com.myhealth.domain.model.CyclePhase
import com.myhealth.domain.model.CycleSymptom
import com.myhealth.domain.model.DailyHealthSummary
import com.myhealth.domain.model.FlowLevel
import com.myhealth.domain.model.SleepRecord
import com.myhealth.ui.body.BodyUiState
import com.myhealth.ui.body.fatMassKg
import com.myhealth.ui.body.leanBodyMassKg
import com.myhealth.ui.body.waistPoints
import kotlin.math.abs
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Plan06InsightsTest {

    // ── Task 6.1: SleepAnalytics ─────────────────────────────────────────────────────────────

    @Test
    fun sleepAnalytics_circularMidnightBedtimeAndDeviation() {
        // 23:50 (1430) and 00:10 (10) are 20 min apart across midnight, centered at 00:00 (0), MAD = 10 min.
        val bedtimes = listOf(23 * 60 + 50, 10)
        val center = SleepAnalytics.circularCenterMinuteOfDay(bedtimes)
        val dev = SleepAnalytics.circularDeviationMin(bedtimes)
        assertEquals(0, center)
        assertEquals(10, dev)
        assertEquals(20.0, SleepAnalytics.circularDiffMin(1430.0, 10.0), 0.01)
    }

    @Test
    fun sleepAnalytics_debtEfficiencyAndStageShares() {
        val base = 1_700_000_000_000L
        val night1 = SleepRecord(
            id = 1L,
            startAtMillis = base,
            endAtMillis = base + 8 * 3_600_000L, // 480 min in bed
            night = 20_000L,
            totalSleepMin = 420, // 7h actual -> 60 min debt vs 8h target; eff = 420/480 = 0.875
            lightMin = 210,
            deepMin = 105,
            remMin = 105,
            awakeMin = 60,
            stages = null,
            source = ActivitySource.MANUAL,
            externalId = null,
            sleepScore = 82,
        )
        val night2 = night1.copy(
            id = 2L,
            night = 20_001L,
            totalSleepMin = 450, // 7h30m -> 30 min debt vs 8h
        )
        assertEquals(90, SleepAnalytics.cumulativeSleepDebtMin(listOf(night1, night2), targetHours = 8.0))
        assertEquals(0.875, SleepAnalytics.sleepEfficiency(night1)!!, 0.001)

        val shares = SleepAnalytics.stageShares(night1)
        assertEquals(0.25, shares.deepShare!!, 0.001)
        assertEquals(0.25, shares.remShare!!, 0.001)
        assertEquals(0.50, shares.lightShare!!, 0.001)
        assertEquals(60.0 / 480.0, shares.awakeShare!!, 0.001)

        val summary = SleepAnalytics.summarize(listOf(night1, night2), today = 20_001L, targetHours = 8.0, zone = TimeZone.UTC)
        assertEquals(2, summary.nightCount)
        assertEquals(90, summary.debt7dMin)
        assertEquals(7.25, summary.averageHours!!, 0.001)
    }

    // ── Task 6.2: BodyCharts & conditional vitals visibility ─────────────────────────────────

    @Test
    fun bodyCharts_lbmFatMassAndConditionalVitals() {
        assertEquals(64.0, leanBodyMassKg(80.0, 20.0)!!, 0.01)
        assertEquals(16.0, fatMassKg(80.0, 20.0)!!, 0.01)
        assertNull(leanBodyMassKg(80.0, null))

        val singleHealth = listOf(
            DailyHealthSummary(
                day = 20_000L,
                steps = 9500,
                totalEnergyKcal = null,
                activeEnergyKcal = null,
                restingHr = 52,
                distanceMeters = null,
                floors = null,
                avgSpo2Percent = 98.0,
                avgRespiratoryRate = null,
                hrvRmssdMs = 62.0,
                vo2Max = 54.0,
                bodyBattery = null,
                stressAvg = null,
                trainingReadiness = null,
                source = ActivitySource.HEALTH_CONNECT,
                updatedAtMillis = 0L,
            ),
        )
        val sparseState = BodyUiState(health = singleHealth, today = 20_001L)
        assertFalse(sparseState.hasHrvData)
        assertFalse(sparseState.hasStepsData)
        assertFalse(sparseState.hasVo2MaxData)
        assertFalse(sparseState.hasAnyVitalsData)

        val richState = BodyUiState(
            health = singleHealth + singleHealth.first().copy(day = 20_001L, steps = 11_200, hrvRmssdMs = 68.0, vo2Max = 54.5),
            measurements = listOf(
                BodyMeasurement(1L, 0L, 20_000L, 80.0, 20.0, null, null, null, ActivitySource.MANUAL),
                BodyMeasurement(2L, 0L, 20_001L, 79.5, 19.5, null, null, null, ActivitySource.MANUAL),
            ),
            circumferences = listOf(
                BodyCircumference(id = 1L, day = 20_000L, waistCm = 84.0),
                BodyCircumference(id = 2L, day = 20_002L, waistCm = 83.2),
            ),
            today = 20_002L,
        )
        assertTrue(richState.hasLbmData)
        assertTrue(richState.hasHrvData)
        assertTrue(richState.hasStepsData)
        assertTrue(richState.hasVo2MaxData)
        assertTrue(richState.hasAnyVitalsData)
        assertTrue(richState.hasWaistChart)

        val waist = waistPoints(richState.circumferences, 20_000L, 20_002L)
        assertEquals(3, waist.size)
        assertEquals(84.0, waist[0].y!!, 0.01)
        assertNull(waist[1].y)
        assertEquals(83.2, waist[2].y!!, 0.01)
    }

    // ── Task 6.3: CycleStatsEngine ───────────────────────────────────────────────────────────

    @Test
    fun cycleStats_averagesPatternsAndEditValidation() {
        val entries = listOf(
            CycleEntry(id = 1L, periodStartDay = 100L, periodEndDay = 104L, createdAtMillis = 0L, updatedAtMillis = 0L),
            CycleEntry(id = 2L, periodStartDay = 128L, periodEndDay = 132L, createdAtMillis = 0L, updatedAtMillis = 0L),
            CycleEntry(id = 3L, periodStartDay = 158L, periodEndDay = 161L, createdAtMillis = 0L, updatedAtMillis = 0L),
        )
        val logs = listOf(
            CycleDailyLog(day = 100L, flow = FlowLevel.HEAVY, cramps = 2, symptoms = setOf(CycleSymptom.HEADACHE)),
            CycleDailyLog(day = 128L, flow = FlowLevel.MEDIUM, cramps = 2, symptoms = setOf(CycleSymptom.HEADACHE)),
            CycleDailyLog(day = 158L, flow = FlowLevel.LIGHT, cramps = 1, symptoms = setOf(CycleSymptom.BLOATING)),
        )
        val stats = CycleStatsEngine.summarize(entries, logs)
        assertEquals(2, stats.completedCycles)
        assertEquals(29.0, stats.avgCycleLengthDays!!, 0.01) // (28 + 30) / 2
        assertEquals(28, stats.minCycleLengthDays)
        assertEquals(30, stats.maxCycleLengthDays)
        assertEquals((5 + 5 + 4) / 3.0, stats.avgPeriodLengthDays!!, 0.01)
        val crampsPattern = stats.patterns.firstOrNull { it.label == "Cramps" && it.phase == CyclePhase.MENSTRUAL }
        assertNotNull(crampsPattern)
        assertEquals(3, crampsPattern!!.cyclesWithSymptom)

        // Validation: end before start -> error
        assertNotNull(CycleStatsEngine.validateEdit(entries[1].copy(periodEndDay = 127L), entries))
        // Validation: overlapping entry 1 -> error
        assertNotNull(CycleStatsEngine.validateEdit(entries[1].copy(periodStartDay = 103L, periodEndDay = 106L), entries))
        // Validation: clean non-overlapping edit -> null (valid)
        assertNull(CycleStatsEngine.validateEdit(entries[1].copy(periodStartDay = 127L, periodEndDay = 131L, note = "Adjusted"), entries))
    }

    // ── Task 6.4: CorrelationEngine & PowerZones ─────────────────────────────────────────────

    @Test
    fun correlationEngine_sampleGuardBucketsAndPearson() {
        // Fewer than 14 paired days: buckets computed, Pearson r stays null.
        val smallX = (1L..10L).associateWith { it.toDouble() }
        val smallY = (1L..10L).associateWith { (it * 2).toDouble() }
        val smallRes = CorrelationEngine.compute(smallX, smallY, splitThreshold = 6.0)
        assertEquals(10, smallRes.sampleCount)
        assertNull(smallRes.pearsonR)
        assertEquals(16.0, smallRes.highBucketAvgY!!, 0.01) // 12,14,16,18,20 -> avg 16
        assertEquals(6.0, smallRes.lowBucketAvgY!!, 0.01)   // 2,4,6,8,10 -> avg 6

        // 16 paired days with perfect positive correlation + 1-day lag
        val x = (1L..16L).associateWith { it.toDouble() }
        val yLagged = (2L..17L).associateWith { ((it - 1) * 3.0 + 10.0) }
        val fullRes = CorrelationEngine.compute(x, yLagged, yLagDays = 1L)
        assertEquals(16, fullRes.sampleCount)
        assertTrue(fullRes.hasReliableCorrelation)
        assertTrue(abs(fullRes.pearsonR!! - 1.0) < 1e-6)
    }

    @Test
    fun powerZones_cogganBoundsAndWattsPerKg() {
        val zones = PowerZones.zonesForFtp(250)
        assertEquals(7, zones.size)
        assertEquals(0, zones[0].minWatts)
        assertEquals(138, zones[0].maxWatts) // 55% of 250 = 137.5 -> 138
        assertEquals(139, zones[1].minWatts)
        assertEquals(188, zones[1].maxWatts) // 75% of 250 = 187.5 -> 188
        assertEquals(376, zones[6].minWatts) // > 150% of 250 (375)
        assertNull(zones[6].maxWatts)

        assertEquals(4.0, PowerZones.wattsPerKg(280, 70.0)!!, 0.001)
        assertNull(PowerZones.wattsPerKg(null, 70.0))
        assertNull(PowerZones.wattsPerKg(280, 0.0))
    }
}
