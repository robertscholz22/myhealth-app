package com.myhealth.domain.engine.cycle

import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleEntry
import com.myhealth.domain.model.CyclePhase
import com.myhealth.domain.model.CycleSymptom
import kotlin.math.roundToInt

/** Recurring symptom pattern observed across logged cycles (Plan 06, Task 6.3). */
data class PhaseSymptomPattern(
    val symptom: CycleSymptom?,
    val label: String,
    val phase: CyclePhase,
    val cyclesWithSymptom: Int,
    val totalCycles: Int,
)

/** Summary statistics across historical [CycleEntry] and [CycleDailyLog] rows. */
data class CycleStats(
    val completedCycles: Int,
    val avgCycleLengthDays: Double?,
    val minCycleLengthDays: Int?,
    val maxCycleLengthDays: Int?,
    val avgPeriodLengthDays: Double?,
    val patterns: List<PhaseSymptomPattern>,
)

/** Pure KMP cycle statistics, phase-symptom frequency analysis, and overlap validation (Plan 06, Task 6.3). */
object CycleStatsEngine {

    /**
     * Validates that an edited [candidate] has `endDay >= startDay` (when ended) and does not
     * collide with or overlap another existing entry. Returns `null` when valid, else a reason.
     */
    fun validateEdit(candidate: CycleEntry, existing: List<CycleEntry>): String? {
        val end = candidate.periodEndDay
        if (end != null && end < candidate.periodStartDay) {
            return "Period end date cannot be before start date."
        }
        val others = existing.filter { it.id != candidate.id }
        if (others.any { it.periodStartDay == candidate.periodStartDay }) {
            return "Another cycle already starts on that date."
        }
        val candEnd = end ?: candidate.periodStartDay
        val overlaps = others.any { other ->
            val otherEnd = other.periodEndDay ?: other.periodStartDay
            candidate.periodStartDay <= otherEnd && candEnd >= other.periodStartDay
        }
        if (overlaps) {
            return "Dates overlap another logged period."
        }
        return null
    }

    private const val MIN_CYCLE_DAYS = 15
    private const val MAX_CYCLE_DAYS = 60

    fun summarize(entries: List<CycleEntry>, dailyLogs: List<CycleDailyLog>): CycleStats {
        val sorted = entries.sortedBy { it.periodStartDay }
        val cycleLengths = sorted.zipWithNext { a, b -> (b.periodStartDay - a.periodStartDay).toInt() }
            .filter { it in MIN_CYCLE_DAYS..MAX_CYCLE_DAYS }
        val periodLengths = sorted.mapNotNull { e ->
            e.periodEndDay?.let { (it - e.periodStartDay + 1).toInt() }?.takeIf { it in 1..15 }
        }
        val patterns = buildPhasePatterns(sorted, dailyLogs)
        return CycleStats(
            completedCycles = cycleLengths.size,
            avgCycleLengthDays = cycleLengths.takeIf { it.isNotEmpty() }?.average(),
            minCycleLengthDays = cycleLengths.minOrNull(),
            maxCycleLengthDays = cycleLengths.maxOrNull(),
            avgPeriodLengthDays = periodLengths.takeIf { it.isNotEmpty() }?.average(),
            patterns = patterns,
        )
    }

    private fun buildPhasePatterns(
        sortedEntries: List<CycleEntry>,
        dailyLogs: List<CycleDailyLog>,
    ): List<PhaseSymptomPattern> {
        if (sortedEntries.isEmpty() || dailyLogs.isEmpty()) return emptyList()
        val recentCycles = sortedEntries.takeLast(5)
        val total = recentCycles.size
        // Map each daily log to the index of the cycle in `recentCycles` it falls inside.
        val byCycleAndPhase = mutableMapOf<Pair<String, CyclePhase>, MutableSet<Int>>()
        val symptomLookup = mutableMapOf<String, CycleSymptom?>()

        for (log in dailyLogs) {
            val cycleIdx = recentCycles.indexOfLast { it.periodStartDay <= log.day }
            if (cycleIdx < 0) continue
            val nextStart = recentCycles.getOrNull(cycleIdx + 1)?.periodStartDay
            if (nextStart != null && log.day >= nextStart) continue
            val status = CycleEngine.statusFor(log.day, sortedEntries) ?: continue
            val phase = status.phase
            if ((log.cramps ?: 0) >= 1) {
                val key = "Cramps" to phase
                byCycleAndPhase.getOrPut(key) { mutableSetOf() }.add(cycleIdx)
                symptomLookup["Cramps"] = null
            }
            for (sym in log.symptoms) {
                val label = sym.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
                val key = label to phase
                byCycleAndPhase.getOrPut(key) { mutableSetOf() }.add(cycleIdx)
                symptomLookup[label] = sym
            }
        }
        return byCycleAndPhase.entries
            .map { (key, cycleIndices) ->
                PhaseSymptomPattern(
                    symptom = symptomLookup[key.first],
                    label = key.first,
                    phase = key.second,
                    cyclesWithSymptom = cycleIndices.size,
                    totalCycles = total,
                )
            }
            .filter { it.cyclesWithSymptom >= 2 || (total == 1 && it.cyclesWithSymptom == 1) }
            .sortedWith(compareByDescending<PhaseSymptomPattern> { it.cyclesWithSymptom }.thenBy { it.label })
            .take(5)
    }

    fun formatAvgDays(value: Double?): String? = value?.let { "${(it * 10.0).roundToInt() / 10.0} d" }
}
