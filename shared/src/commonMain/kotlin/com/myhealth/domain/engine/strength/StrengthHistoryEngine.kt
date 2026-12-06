package com.myhealth.domain.engine.strength

import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthSetLog
import kotlin.math.abs
import kotlin.math.round

/** Kinds of personal record tracked per exercise (Plan 04 Task 4.5). */
enum class StrengthPrKind {
    HEAVIEST_LOAD,
    ESTIMATED_1RM,
    SESSION_VOLUME,
    HOLD_SECONDS,
}

/** A personal record beaten during a newly completed session. */
data class StrengthPr(
    val exerciseId: String,
    val kind: StrengthPrKind,
    val value: Double,
)

/** One chronological session's working-set summary for a single exercise. */
data class ExerciseSessionPoint(
    val day: Long,
    val plannedSessionId: Long?,
    val sets: List<StrengthSetLog>,
    val maxLoadKg: Double?,
    val maxEst1RmKg: Double?,
    val totalVolumeKg: Double?,
    val bestHoldSec: Int?,
    val feedback: Feedback?,
)

/** Per-exercise PRs, chronological trend series, and last-session breakdown (Plan 04 Task 4.5). */
data class ExerciseHistoryStats(
    val exerciseId: String,
    /** Chronological (oldest → newest) sessions, excluding warm-ups. */
    val sessions: List<ExerciseSessionPoint>,
    val lastSession: ExerciseSessionPoint?,
    val heaviestLoadKg: Double?,
    val bestRepsAtHeaviest: Int?,
    val bestEst1RmKg: Double?,
    val bestSessionVolumeKg: Double?,
    val bestHoldSec: Int?,
)

/**
 * Pure Kotlin strength history & PR engine (Plan 04 Task 4.5):
 * - Excludes warm-up sets (`isWarmup == true`).
 * - Computes Epley estimated 1RM (`load * (1 + reps / 30)`) capped at 1..12 reps for accuracy.
 * - Aggregates per-session tonnage (`Σ reps × load`), best hold, and compact/multi-set summaries.
 */
object StrengthHistoryEngine {

    const val EPLEY_MAX_REPS = 12

    /** Epley estimated 1RM for [loadKg] × [reps], or `null` when out of valid range (1..12 reps). */
    fun epley1Rm(loadKg: Double?, reps: Int?): Double? {
        if (loadKg == null || loadKg <= 0.0 || reps == null || reps !in 1..EPLEY_MAX_REPS) return null
        if (reps == 1) return loadKg
        return loadKg * (1.0 + reps / 30.0)
    }

    /** Builds history stats for [exerciseId] from [logs], optionally excluding an in-progress session. */
    fun summarize(
        exerciseId: String,
        logs: List<StrengthSetLog>,
        excludeSessionId: Long? = null,
    ): ExerciseHistoryStats {
        val working = logs.filter {
            it.exerciseId == exerciseId &&
                !it.isWarmup &&
                (excludeSessionId == null || it.plannedSessionId != excludeSessionId)
        }
        if (working.isEmpty()) {
            return ExerciseHistoryStats(
                exerciseId = exerciseId,
                sessions = emptyList(),
                lastSession = null,
                heaviestLoadKg = null,
                bestRepsAtHeaviest = null,
                bestEst1RmKg = null,
                bestSessionVolumeKg = null,
                bestHoldSec = null,
            )
        }

        val grouped = working
            .groupBy { it.day to it.plannedSessionId }
            .entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second ?: Long.MIN_VALUE }))

        val points = grouped.map { (key, rawSets) ->
            val ordered = rawSets.sortedWith(compareBy({ it.setIndex }, { it.id }))
            val maxLoad = ordered.mapNotNull { it.loadKg?.takeIf { kg -> kg > 0.0 } }.maxOrNull()
            val max1Rm = ordered.mapNotNull { epley1Rm(it.loadKg, it.reps) }.maxOrNull()
            val volPairs = ordered.mapNotNull { s ->
                val kg = s.loadKg?.takeIf { it > 0.0 }
                val r = s.reps?.takeIf { it > 0 }
                if (kg != null && r != null) kg * r else null
            }
            val totalVol = if (volPairs.isNotEmpty()) volPairs.sum() else null
            val bestHold = ordered.mapNotNull { it.seconds?.takeIf { sec -> sec > 0 } }.maxOrNull()
            val fb = ordered.firstNotNullOfOrNull { it.feedback }
            ExerciseSessionPoint(
                day = key.first,
                plannedSessionId = key.second,
                sets = ordered,
                maxLoadKg = maxLoad,
                maxEst1RmKg = max1Rm,
                totalVolumeKg = totalVol,
                bestHoldSec = bestHold,
                feedback = fb,
            )
        }

        val heaviest = working.mapNotNull { it.loadKg?.takeIf { kg -> kg > 0.0 } }.maxOrNull()
        val bestRepsAtHeaviest = if (heaviest != null) {
            working.filter { it.loadKg != null && abs(it.loadKg - heaviest) < 1e-3 }
                .mapNotNull { it.reps }
                .maxOrNull()
        } else {
            null
        }

        return ExerciseHistoryStats(
            exerciseId = exerciseId,
            sessions = points,
            lastSession = points.lastOrNull(),
            heaviestLoadKg = heaviest,
            bestRepsAtHeaviest = bestRepsAtHeaviest,
            bestEst1RmKg = points.mapNotNull { it.maxEst1RmKg }.maxOrNull(),
            bestSessionVolumeKg = points.mapNotNull { it.totalVolumeKg }.maxOrNull(),
            bestHoldSec = points.mapNotNull { it.bestHoldSec }.maxOrNull(),
        )
    }

    /**
     * Detects new personal records achieved in [sessionLogs] compared against [priorLogs].
     * Requires at least one prior working set so the very first time an exercise is ever logged
     * doesn't spam PR notifications.
     */
    fun detectNewPrs(
        exerciseId: String,
        sessionLogs: List<StrengthSetLog>,
        priorLogs: List<StrengthSetLog>,
    ): List<StrengthPr> {
        val prior = summarize(exerciseId, priorLogs)
        if (prior.sessions.isEmpty()) return emptyList()
        val current = summarize(exerciseId, sessionLogs)
        val point = current.lastSession ?: return emptyList()

        val prs = mutableListOf<StrengthPr>()
        val prevLoad = prior.heaviestLoadKg
        if (point.maxLoadKg != null && prevLoad != null && point.maxLoadKg > prevLoad + 0.05) {
            prs += StrengthPr(exerciseId, StrengthPrKind.HEAVIEST_LOAD, point.maxLoadKg)
        }
        val prev1Rm = prior.bestEst1RmKg
        if (point.maxEst1RmKg != null && prev1Rm != null && point.maxEst1RmKg > prev1Rm + 0.25) {
            prs += StrengthPr(exerciseId, StrengthPrKind.ESTIMATED_1RM, point.maxEst1RmKg)
        }
        val prevVol = prior.bestSessionVolumeKg
        if (point.totalVolumeKg != null && prevVol != null && point.totalVolumeKg > prevVol + 1.0) {
            prs += StrengthPr(exerciseId, StrengthPrKind.SESSION_VOLUME, point.totalVolumeKg)
        }
        val prevHold = prior.bestHoldSec
        if (point.bestHoldSec != null && prevHold != null && point.bestHoldSec > prevHold) {
            prs += StrengthPr(exerciseId, StrengthPrKind.HOLD_SECONDS, point.bestHoldSec.toDouble())
        }
        return prs
    }

    /**
     * Formats one session's working sets compactly:
     * - Uniform sets: `"3×8 @ 60 kg"` / `"3×45 s"` / `"3×12"`
     * - Varied/pyramid sets: `"8×60, 8×60, 7×60 kg"` / `"45s, 45s, 40s"`
     */
    fun formatSessionSets(sets: List<StrengthSetLog>, perHand: Boolean = false): String {
        if (sets.isEmpty()) return ""
        val first = sets.first()
        val allSame = sets.all {
            it.reps == first.reps && it.seconds == first.seconds &&
                ((it.loadKg == null && first.loadKg == null) ||
                    (it.loadKg != null && first.loadKg != null && abs(it.loadKg - first.loadKg) < 1e-3))
        }
        val handPrefix = if (perHand) "2×" else ""
        if (allSame) {
            val base = when {
                first.reps != null -> "${sets.size}×${first.reps}"
                first.seconds != null -> "${sets.size}×${first.seconds} s"
                else -> "${sets.size} sets"
            }
            val load = first.loadKg?.takeIf { it > 0.0 }?.let { " @ $handPrefix${fmtKg(it)} kg" }.orEmpty()
            return base + load
        }
        // Varied sets: list each set concisely
        val allSameLoad = first.loadKg != null && sets.all {
            it.loadKg != null && abs(it.loadKg - first.loadKg) < 1e-3
        }
        return when {
            allSameLoad && sets.all { it.reps != null } -> {
                val repsList = sets.joinToString("/") { it.reps.toString() }
                "$repsList @ $handPrefix${fmtKg(first.loadKg!!)} kg"
            }
            sets.all { it.reps != null } -> sets.joinToString(", ") { s ->
                val kg = s.loadKg?.takeIf { it > 0.0 }?.let { "×$handPrefix${fmtKg(it)}kg" }.orEmpty()
                "${s.reps}$kg"
            }
            sets.all { it.seconds != null } -> sets.joinToString(", ") { "${it.seconds}s" }
            else -> "${sets.size} sets"
        }
    }

    private fun fmtKg(kg: Double): String {
        val rounded = round(kg * 10.0) / 10.0
        return if (abs(rounded - rounded.toLong().toDouble()) < 1e-6) {
            rounded.toLong().toString()
        } else {
            rounded.toString()
        }
    }
}
