package com.myhealth.ui.strength

import com.myhealth.domain.engine.strength.ExerciseHistoryStats
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.engine.strength.StrengthHistoryEngine
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.ui.common.usText
import kotlinx.datetime.LocalDate

/**
 * [ExerciseDetailScreen]'s Progression card (PLAN §P16 "Where it shows", P16.2, Plan 04 Task 4.5):
 * today's prescription, PR tiles, 1RM & tonnage trend data, and full multi-set session history.
 */
data class ProgressionCardState(
    val prescription: ExercisePrescription? = null,
    /** Epoch day of `exercise_progress.updatedDay` — `null` until any feedback has been given. */
    val updatedDay: Long? = null,
    /** Up to 10 sessions, most recent first, showing full multi-set performance. */
    val sessions: List<String> = emptyList(),
    /** Plan 04 Task 4.5: PRs & chronological series for charting. */
    val history: ExerciseHistoryStats? = null,
)

/**
 * [logs] grouped into up to [maxSessions] sessions — one line per distinct day, showing full
 * multi-set breakdown (uniform sets as "3×8 @ 60 kg", varied/pyramid sets as "8/8/7 @ 60 kg").
 */
fun recentSessionLines(logs: List<StrengthSetLog>, maxSessions: Int = 10): List<String> =
    logs.filterNot { it.isWarmup }
        .groupBy { it.day }
        .entries
        .sortedByDescending { it.key }
        .take(maxSessions)
        .map { (day, sets) ->
            val ordered = sets.sortedWith(compareBy({ it.setIndex }, { it.id }))
            val perHand = ProgressionDefaults.isPerHand(ordered.first().exerciseId)
            val detail = StrengthHistoryEngine.formatSessionSets(ordered, perHand)
            "${formatSessionDay(day)} · $detail"
        }

/** "12 Sep" from an epoch day (mirrors `SettingsScreen.formatFtpBasisDate`'s pattern/locale). */
private fun formatSessionDay(epochDay: Long): String =
    LocalDate.fromEpochDays(epochDay).usText(DAY_FORMAT)

private const val DAY_FORMAT = "d MMM"
