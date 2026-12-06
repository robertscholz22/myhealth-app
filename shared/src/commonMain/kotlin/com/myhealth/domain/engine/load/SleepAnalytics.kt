package com.myhealth.domain.engine.load

import com.myhealth.domain.model.SleepRecord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Stage percentage breakdown for a night or window of nights (0.0..1.0). */
data class SleepStageShares(
    val deepShare: Double?,
    val remShare: Double?,
    val lightShare: Double?,
    val awakeShare: Double?,
)

/** Window summary for [SleepScreen] (Plan 06, Task 6.1). */
data class SleepSummary(
    val nightCount: Int,
    val averageHours: Double?,
    /** Cumulative sleep debt over the last 7 nights (minutes; positive = deficit). */
    val debt7dMin: Int,
    /** Cumulative sleep debt over the last 14 nights (minutes; positive = deficit). */
    val debt14dMin: Int,
    /** Circular median bedtime as minute-of-day (0..1439). */
    val medianBedtimeMin: Int?,
    /** Mean absolute circular deviation from median bedtime, in minutes. */
    val bedtimeDeviationMin: Int?,
    /** Circular median wake time as minute-of-day (0..1439). */
    val medianWakeMin: Int?,
    /** Average sleep efficiency (`totalSleepMin / timeInBedMin`, 0..1). */
    val avgEfficiency: Double?,
    val avgStageShares: SleepStageShares,
)

/**
 * Pure KMP sleep analytics (Plan 06, Task 6.1): cumulative sleep debt, circular-midnight bedtime
 * & wake-time consistency, sleep efficiency, and stage percentages.
 */
object SleepAnalytics {

    private const val MINUTES_PER_DAY = 1440.0

    /**
     * Cumulative sleep debt in minutes across [nights]: `Σ (targetMin - actualMin)`.
     * Positive means behind target; negative means surplus.
     */
    fun cumulativeSleepDebtMin(nights: List<SleepRecord>, targetHours: Double): Int {
        if (nights.isEmpty()) return 0
        val targetMin = (targetHours * 60.0).roundToInt()
        return nights.sumOf { targetMin - it.totalSleepMin }
    }

    /** Circular distance between two minute-of-day values in `[0..720]`. */
    fun circularDiffMin(aMin: Double, bMin: Double): Double {
        val raw = abs(aMin - bMin) % MINUTES_PER_DAY
        return minOf(raw, MINUTES_PER_DAY - raw)
    }

    /**
     * Circular mean minute-of-day in `[0..1439]` handling midnight wrap-around cleanly
     * (e.g., `23:50` (1430) and `00:10` (10) → `00:00` (0), never `12:00`!).
     */
    fun circularCenterMinuteOfDay(minutes: List<Int>): Int? {
        if (minutes.isEmpty()) return null
        var sumSin = 0.0
        var sumCos = 0.0
        for (m in minutes) {
            val rad = (m.toDouble() / MINUTES_PER_DAY) * 2.0 * PI
            sumSin += sin(rad)
            sumCos += cos(rad)
        }
        val avgSin = sumSin / minutes.size
        val avgCos = sumCos / minutes.size
        if (abs(avgSin) < 1e-9 && abs(avgCos) < 1e-9) return minutes.first().mod(1440)
        var angle = atan2(avgSin, avgCos)
        if (angle < 0.0) angle += 2.0 * PI
        return ((angle / (2.0 * PI)) * MINUTES_PER_DAY).roundToInt().mod(1440)
    }

    /** Mean absolute circular deviation in minutes from the circular center. */
    fun circularDeviationMin(minutes: List<Int>): Int? {
        val center = circularCenterMinuteOfDay(minutes) ?: return null
        if (minutes.size < 2) return 0
        val mad = minutes.map { circularDiffMin(it.toDouble(), center.toDouble()) }.average()
        return mad.roundToInt()
    }

    /** `totalSleepMin / timeInBedMin` in `[0, 1]`, or `null` if timestamps are invalid. */
    fun sleepEfficiency(record: SleepRecord): Double? {
        val inBedMin = ((record.endAtMillis - record.startAtMillis) / 60_000.0)
        if (inBedMin <= 0.0 || record.totalSleepMin <= 0) return null
        return (record.totalSleepMin / inBedMin).coerceIn(0.0, 1.0)
    }

    /** Stage shares for one night against total staged minutes (or `totalSleepMin + awakeMin`). */
    fun stageShares(record: SleepRecord): SleepStageShares {
        val deep = record.deepMin
        val rem = record.remMin
        val light = record.lightMin
        val awake = record.awakeMin
        val sleepTotal = record.totalSleepMin.takeIf { it > 0 }?.toDouble()
            ?: return SleepStageShares(null, null, null, null)
        val allTotal = (sleepTotal + (awake ?: 0)).coerceAtLeast(sleepTotal)
        return SleepStageShares(
            deepShare = deep?.let { (it / sleepTotal).coerceIn(0.0, 1.0) },
            remShare = rem?.let { (it / sleepTotal).coerceIn(0.0, 1.0) },
            lightShare = light?.let { (it / sleepTotal).coerceIn(0.0, 1.0) },
            awakeShare = awake?.let { (it / allTotal).coerceIn(0.0, 1.0) },
        )
    }

    fun summarize(
        nights: List<SleepRecord>,
        today: Long,
        targetHours: Double,
        zone: TimeZone,
    ): SleepSummary {
        if (nights.isEmpty()) {
            return SleepSummary(
                nightCount = 0,
                averageHours = null,
                debt7dMin = 0,
                debt14dMin = 0,
                medianBedtimeMin = null,
                bedtimeDeviationMin = null,
                medianWakeMin = null,
                avgEfficiency = null,
                avgStageShares = SleepStageShares(null, null, null, null),
            )
        }
        val avgHours = nights.map { it.totalSleepMin / 60.0 }.average()
        val last7 = nights.filter { it.night in (today - 6L)..today }
        val last14 = nights.filter { it.night in (today - 13L)..today }
        val bedtimes = nights.map { localMinuteOfDay(it.startAtMillis, zone) }
        val wakes = nights.map { localMinuteOfDay(it.endAtMillis, zone) }
        val effs = nights.mapNotNull { sleepEfficiency(it) }
        val shares = nights.map { stageShares(it) }
        val avgDeep = shares.mapNotNull { it.deepShare }.takeIf { it.isNotEmpty() }?.average()
        val avgRem = shares.mapNotNull { it.remShare }.takeIf { it.isNotEmpty() }?.average()
        val avgLight = shares.mapNotNull { it.lightShare }.takeIf { it.isNotEmpty() }?.average()
        val avgAwake = shares.mapNotNull { it.awakeShare }.takeIf { it.isNotEmpty() }?.average()
        return SleepSummary(
            nightCount = nights.size,
            averageHours = avgHours,
            debt7dMin = cumulativeSleepDebtMin(last7, targetHours),
            debt14dMin = cumulativeSleepDebtMin(last14, targetHours),
            medianBedtimeMin = circularCenterMinuteOfDay(bedtimes),
            bedtimeDeviationMin = circularDeviationMin(bedtimes),
            medianWakeMin = circularCenterMinuteOfDay(wakes),
            avgEfficiency = effs.takeIf { it.isNotEmpty() }?.average(),
            avgStageShares = SleepStageShares(avgDeep, avgRem, avgLight, avgAwake),
        )
    }

    private fun localMinuteOfDay(epochMillis: Long, zone: TimeZone): Int {
        val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
        return local.hour * 60 + local.minute
    }
}
