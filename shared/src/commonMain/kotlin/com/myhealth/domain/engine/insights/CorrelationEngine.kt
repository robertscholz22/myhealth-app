package com.myhealth.domain.engine.insights

import kotlin.math.sqrt

/** Result of correlating two daily metric series over overlapping epoch days (Plan 06, Task 6.4). */
data class CorrelationResult(
    val sampleCount: Int,
    /** Pearson `r` in `[-1, 1]`, or `null` when `sampleCount < MIN_CORRELATION_SAMPLES` or variance is 0. */
    val pearsonR: Double?,
    /** Threshold splitting [highBucketAvgY] (`x >= splitThreshold`) from [lowBucketAvgY] (`x < splitThreshold`). */
    val splitThreshold: Double?,
    val highBucketCount: Int,
    val highBucketAvgY: Double?,
    val lowBucketCount: Int,
    val lowBucketAvgY: Double?,
) {
    val hasReliableCorrelation: Boolean get() = sampleCount >= CorrelationEngine.MIN_CORRELATION_SAMPLES && pearsonR != null
}

/**
 * Pure KMP cross-metric correlation & bucketed comparison engine (Plan 06, Task 6.4).
 *
 * Aligns two daily series `(day -> value)` by epoch day (with optional [yLagDays] shift, e.g.,
 * `yLagDays = 0` for same-day comparison or `1` for next-day recovery after sleep/load), guards
 * Pearson `r` behind `n >= 14`, and computes a plain-English-ready bucketed average comparison.
 */
object CorrelationEngine {

    const val MIN_CORRELATION_SAMPLES: Int = 14

    fun compute(
        seriesX: Map<Long, Double>,
        seriesY: Map<Long, Double>,
        splitThreshold: Double? = null,
        yLagDays: Long = 0L,
    ): CorrelationResult {
        val pairs = seriesX.entries
            .mapNotNull { (day, x) ->
                val y = seriesY[day + yLagDays]
                if (y != null && x.isFinite() && y.isFinite()) x to y else null
            }
        val n = pairs.size
        if (n == 0) {
            return CorrelationResult(
                sampleCount = 0,
                pearsonR = null,
                splitThreshold = splitThreshold,
                highBucketCount = 0,
                highBucketAvgY = null,
                lowBucketCount = 0,
                lowBucketAvgY = null,
            )
        }
        val threshold = splitThreshold ?: medianOf(pairs.map { it.first })
        val high = pairs.filter { it.first >= threshold }
        val low = pairs.filter { it.first < threshold }
        val r = if (n >= MIN_CORRELATION_SAMPLES) pearson(pairs) else null
        return CorrelationResult(
            sampleCount = n,
            pearsonR = r,
            splitThreshold = threshold,
            highBucketCount = high.size,
            highBucketAvgY = high.takeIf { it.isNotEmpty() }?.map { it.second }?.average(),
            lowBucketCount = low.size,
            lowBucketAvgY = low.takeIf { it.isNotEmpty() }?.map { it.second }?.average(),
        )
    }

    private fun pearson(pairs: List<Pair<Double, Double>>): Double? {
        val n = pairs.size.toDouble()
        val meanX = pairs.sumOf { it.first } / n
        val meanY = pairs.sumOf { it.second } / n
        var cov = 0.0
        var varX = 0.0
        var varY = 0.0
        for ((x, y) in pairs) {
            val dx = x - meanX
            val dy = y - meanY
            cov += dx * dy
            varX += dx * dx
            varY += dy * dy
        }
        val denom = sqrt(varX * varY)
        if (denom <= 1e-12) return null
        return (cov / denom).coerceIn(-1.0, 1.0)
    }

    private fun medianOf(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }
}
