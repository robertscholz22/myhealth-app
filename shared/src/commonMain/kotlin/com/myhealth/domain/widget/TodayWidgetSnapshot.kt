package com.myhealth.domain.widget

import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight JSON-serializable snapshot shared by Android AppWidgets and iOS WidgetKit (Plan 08, Task 8.1).
 */
@Serializable
data class TodayWidgetSnapshot(
    val day: Long,
    val kcalEaten: Int = 0,
    val kcalTarget: Int? = null,
    val proteinG: Int = 0,
    val proteinTargetG: Int? = null,
    val carbsG: Int = 0,
    val fatG: Int = 0,
    val waterMl: Int = 0,
    val waterTargetMl: Int = 2500,
    val nextItemTitle: String? = null,
    val nextItemSubtitle: String? = null,
    val updatedAtMillis: Long = 0L,
) {
    /** Remaining kcal (negative = over target), or null when no target is available. */
    val remainingKcal: Int? get() = kcalTarget?.let { it - kcalEaten }

    fun remainingKcalLabel(): String = when (val rem = remainingKcal) {
        null -> "$kcalEaten kcal eaten"
        in 0..Int.MAX_VALUE -> "$rem kcal left"
        else -> "${abs(rem)} kcal over"
    }

    fun macroSummaryLabel(): String {
        val pPart = proteinTargetG?.let { "P $proteinG/${it}g" } ?: "P ${proteinG}g"
        return "$pPart · C ${carbsG}g · F ${fatG}g"
    }

    fun waterProgressLabel(): String = "${waterMl} / ${waterTargetMl} ml"

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromJson(raw: String?): TodayWidgetSnapshot? {
            if (raw.isNullOrBlank()) return null
            return runCatching { JSON.decodeFromString(serializer(), raw) }.getOrNull()
        }
    }
}

object TodayWidgetSnapshotBuilder {

    fun build(
        day: Long,
        target: NutritionTarget?,
        intake: MacroTotals,
        waterMl: Int,
        plannedToday: List<PlannedSession>,
        eventsToday: List<EventOccurrence>,
        nowMillis: Long,
    ): TodayWidgetSnapshot {
        val nextSession = plannedToday
            .filter { it.status == PlannedStatus.PLANNED }
            .minByOrNull { it.startMinuteOfDay ?: Int.MAX_VALUE }
        val nextEvent = eventsToday.minByOrNull { it.effectiveStartMinuteOfDay ?: Int.MAX_VALUE }

        val (title, subtitle) = when {
            nextSession != null -> {
                val label = nextSession.sessionType.name.lowercase().replace('_', ' ')
                    .replaceFirstChar { it.uppercase() }
                val timePart = nextSession.startMinuteOfDay?.let(::hhmm)
                val durPart = nextSession.targetDurationMin?.let { "$it min" }
                label to listOfNotNull(timePart, durPart).joinToString(" · ").ifBlank { null }
            }
            nextEvent != null -> {
                val timePart = nextEvent.effectiveStartMinuteOfDay?.let(::hhmm)
                val durPart = nextEvent.effectiveDurationMin?.let { "$it min" }
                nextEvent.effectiveTitle to listOfNotNull(timePart, durPart).joinToString(" · ").ifBlank { null }
            }
            else -> null to null
        }

        return TodayWidgetSnapshot(
            day = day,
            kcalEaten = intake.kcal.roundToInt(),
            kcalTarget = target?.kcal,
            proteinG = intake.proteinG.roundToInt(),
            proteinTargetG = target?.proteinG,
            carbsG = intake.carbsG.roundToInt(),
            fatG = intake.fatG.roundToInt(),
            waterMl = waterMl.coerceAtLeast(0),
            waterTargetMl = target?.waterMl ?: 2500,
            nextItemTitle = title,
            nextItemSubtitle = subtitle,
            updatedAtMillis = nowMillis,
        )
    }

    private fun hhmm(minuteOfDay: Int): String =
        "${(minuteOfDay / 60).toString().padStart(2, '0')}:${(minuteOfDay % 60).toString().padStart(2, '0')}"
}
