package com.myhealth.ui.sleep

import com.myhealth.domain.engine.load.SleepSummary
import com.myhealth.domain.model.SleepRecord
import com.myhealth.resources.*
import com.myhealth.ui.body.SLEEP_BAR_NIGHTS
import com.myhealth.ui.common.zeroPad
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource

/** History window choices for [SleepScreen] (Plan 06, Task 6.1). */
enum class SleepRange(val days: Int, val labelRes: StringResource) {
    D14(14, Res.string.sleep_range_14d),
    D30(30, Res.string.sleep_range_30d),
    D90(90, Res.string.sleep_range_90d),
}

/**
 * State of [SleepScreen] (0.10.3 + Plan 06 Task 6.1): range selector (14/30/90d), sleep analytics
 * summary (debt, bedtime consistency, efficiency, stage shares), target-line bar chart, expandable
 * Canvas stage hypnogram, and manual sleep entry/edit.
 */
data class SleepUiState(
    val isLoading: Boolean = true,
    val today: Long = 0L,
    val range: SleepRange = SleepRange.D14,
    /** The nights of the window, any order; see [nightsNewestFirst]. */
    val nights: List<SleepRecord> = emptyList(),
    val targetHours: Double = 8.0,
    val summary: SleepSummary? = null,
    val expandedNight: Long? = null,
    val showLogDialog: Boolean = false,
    val editingRecord: SleepRecord? = null,
) {
    val fromNight: Long get() = today - range.days + 1

    /** One row per night (the day the user woke up), newest first. */
    val nightsNewestFirst: List<SleepRecord> get() = nights.sortedByDescending { it.night }

    /** The newest night of the window, whatever its date; see [isLastNight] for its label. */
    val latest: SleepRecord? get() = nightsNewestFirst.firstOrNull()

    /** Mean sleep over the nights that have a record, in hours; `null` without any. */
    val averageHours: Double? get() = averageSleepHours(nights)
}

fun formatMinuteOfDay(min: Int): String {
    val normalized = min.mod(1440)
    return "${(normalized / 60).zeroPad(2)}:${(normalized % 60).zeroPad(2)}"
}

fun formatSleepDebt(debtMin: Int): String {
    if (debtMin == 0) return "0m"
    val sign = if (debtMin > 0) "-" else "+"
    val absMin = kotlin.math.abs(debtMin)
    val h = absMin / 60
    val m = absMin % 60
    return if (h > 0) "$sign${h}h ${m.zeroPad(2)}m" else "$sign${m}m"
}

/** Mean of [SleepRecord.totalSleepMin] in hours over the records given; `null` when empty. */
fun averageSleepHours(nights: List<SleepRecord>): Double? =
    nights.takeIf { it.isNotEmpty() }?.let { list -> list.sumOf { it.totalSleepMin } / 60.0 / list.size }

/** "23:12 – 06:48" in [zone]. */
fun bedtimeLabel(record: SleepRecord, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    fun hm(millis: Long): String {
        val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)
        return "${t.hour.zeroPad(2)}:${t.minute.zeroPad(2)}"
    }
    return "${hm(record.startAtMillis)} – ${hm(record.endAtMillis)}"
}

/**
 * True when [night] (the day the user woke up) counts as "last night" on [today]: this morning, or
 * yesterday's when the app is opened before a new night has synced. Older nights are shown with
 * their date instead, on the Today tile and on the Sleep screen alike.
 */
fun isLastNight(night: Long, today: Long): Boolean = night >= today - 1
