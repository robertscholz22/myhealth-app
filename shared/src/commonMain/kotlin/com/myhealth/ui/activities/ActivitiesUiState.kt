package com.myhealth.ui.activities

import com.myhealth.domain.model.ActivitySummary
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import com.myhealth.domain.util.epochDayDate
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.fmtKm
import com.myhealth.ui.common.usText
import com.myhealth.ui.common.zeroPad
import kotlin.math.roundToInt
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** Date window quick filter on [ActivitiesScreen] (Plan 05, Task 5.3). */
enum class ActivityDateRange(val days: Long?) {
    ALL(null),
    D30(30L),
    D90(90L),
    YEAR(365L),
}

/** Aggregated volume stats for a month or the entire active filter (Plan 05, Task 5.3). */
data class VolumeRollup(
    val sessionCount: Int,
    val totalDurationSec: Int,
    val totalDistanceMeters: Double,
    val totalElevationM: Double,
    val totalTrimp: Double,
) {
    companion object {
        val ZERO = VolumeRollup(0, 0, 0.0, 0.0, 0.0)

        fun of(items: List<ActivitySummary>): VolumeRollup = VolumeRollup(
            sessionCount = items.size,
            totalDurationSec = items.sumOf { it.durationSec },
            totalDistanceMeters = items.sumOf { it.distanceMeters ?: 0.0 },
            totalElevationM = items.sumOf { it.elevationGainM ?: 0.0 },
            totalTrimp = items.sumOf { it.trimp ?: 0.0 },
        )
    }
}

/** One month header + the activities that fall in it, in the order they arrived (§4.2 Activities). */
data class MonthGroup(
    val label: String,
    val items: List<ActivitySummary>,
    val rollup: VolumeRollup = VolumeRollup.of(items),
)

/** ViewModel state for [ActivitiesScreen] (PLAN §4.2 Activities, P2.9 + Plan 05 Task 5.3). */
data class ActivitiesUiState(
    val isLoading: Boolean = true,
    val filter: SportGroup? = null,
    val selectedGroups: Set<SportGroup> = if (filter != null) setOf(filter) else emptySet(),
    val selectedSubSport: SportType? = null,
    val searchQuery: String = "",
    val dateRange: ActivityDateRange = ActivityDateRange.ALL,
    val groups: List<MonthGroup> = emptyList(),
    val overallRollup: VolumeRollup = VolumeRollup.ZERO,
    /** Distinct sport groups present in the user's history, sorted by frequency (most done first). */
    val availableGroups: List<SportGroup> = emptyList(),
    /** Distinct sub-sports for the single selected group, present in history and sorted by frequency. */
    val availableSubSports: List<SportType> = emptyList(),
    val todayDay: Long = 0L,
    val showManualDialog: Boolean = false,
    /** P8.6: drives the pull-to-refresh spinner — the same "Sync now" work the empty state runs. */
    val isSyncing: Boolean = false,
    /** P8.6: the last sync failure, shown as a retryable error banner above the list. */
    val syncError: String? = null,
) {
    val isEmpty: Boolean get() = !isLoading && groups.all { it.items.isEmpty() }
}

/**
 * Returns only the [SportGroup]s the user actually has activities for, sorted by frequency
 * descending (ties broken by most-recent activity, then enum order).
 */
fun availableSportGroupsByFrequency(all: List<ActivitySummary>): List<SportGroup> =
    all.groupBy { it.sportGroup }
        .entries
        .sortedWith(
            compareByDescending<Map.Entry<SportGroup, List<ActivitySummary>>> { it.value.size }
                .thenByDescending { entry -> entry.value.maxOf { it.startAtMillis } }
                .thenBy { it.key.ordinal },
        )
        .map { it.key }

/**
 * Returns only the [SportType]s within [group] that the user actually has activities for, sorted
 * by frequency descending (ties broken by most-recent activity, then enum order).
 */
fun availableSubSportsByFrequency(
    all: List<ActivitySummary>,
    group: SportGroup,
): List<SportType> =
    all.filter { it.sportGroup == group && it.sportType != SportType.UNKNOWN }
        .groupBy { it.sportType }
        .entries
        .sortedWith(
            compareByDescending<Map.Entry<SportType, List<ActivitySummary>>> { it.value.size }
                .thenByDescending { entry -> entry.value.maxOf { it.startAtMillis } }
                .thenBy { it.key.ordinal },
        )
        .map { it.key }

/** Pure filter helper for [ActivitiesViewModel] — unit-tested in `Plan05Test`. */
fun filterActivities(
    all: List<ActivitySummary>,
    selectedGroups: Set<SportGroup>,
    selectedSubSport: SportType?,
    query: String,
    dateRange: ActivityDateRange,
    todayDay: Long,
): List<ActivitySummary> {
    val q = query.trim().lowercase()
    val minDay = dateRange.days?.let { todayDay - it + 1 }
    return all.filter { a ->
        (selectedGroups.isEmpty() || a.sportGroup in selectedGroups) &&
            (selectedSubSport == null || a.sportType == selectedSubSport) &&
            (minDay == null || a.day >= minDay) &&
            (q.isEmpty() ||
                (a.title?.lowercase()?.contains(q) == true) ||
                (a.note?.lowercase()?.contains(q) == true) ||
                a.sportType.name.lowercase().replace('_', ' ').contains(q))
    }
}

/** Formats a [VolumeRollup] for a month header or overall summary bar. */
fun formatRollupLine(rollup: VolumeRollup): String {
    val dur = formatDuration(rollup.totalDurationSec)
    val au = "${rollup.totalTrimp.roundToInt()} AU"
    val sessions = if (rollup.sessionCount == 1) "1 session" else "${rollup.sessionCount} sessions"
    return buildList {
        add(sessions)
        add(dur)
        if (rollup.totalDistanceMeters >= 100.0) {
            add("${fmtDecimal(rollup.totalDistanceMeters / 1000.0, 1)} km")
        }
        if (rollup.totalElevationM >= 10.0) {
            add("${rollup.totalElevationM.roundToInt()} m")
        }
        if (rollup.totalTrimp >= 1.0) add(au)
    }.joinToString(" · ")
}

private const val MONTH_LABEL_FORMAT = "MMMM yyyy"

/**
 * Groups activities into calendar-month buckets, preserving the incoming order within and across
 * groups (the caller sorts reverse-chronologically first, so months come out most-recent-first
 * too). Pure — unit-tested in `ActivitiesUiStateTest`.
 */
fun List<ActivitySummary>.groupByMonth(): List<MonthGroup> {
    val byMonth = LinkedHashMap<YearMonth, MutableList<ActivitySummary>>()
    for (item in this) {
        val month = item.day.epochDayDate().yearMonth
        byMonth.getOrPut(month) { mutableListOf() }.add(item)
    }
    return byMonth.map { (month, items) -> MonthGroup(month.firstDay.usText(MONTH_LABEL_FORMAT), items) }
}

/**
 * `m:ss /km` pace from a speed in m/s (used for runs); `null` when there is no speed to convert
 * (e.g. a strength session, or a zero/negative reading). Pure — unit-tested.
 */
fun formatPaceMinPerKm(avgSpeedMps: Double?): String? {
    if (avgSpeedMps == null || avgSpeedMps <= 0.0) return null
    val secPerKm = (1000.0 / avgSpeedMps).roundToInt()
    val min = secPerKm / 60
    val sec = secPerKm % 60
    return "$min:${sec.zeroPad(2)} /km"
}

/** `m:ss /500 m` — the split a rowing machine shows; `null` without a usable speed. */
fun formatPacePer500m(avgSpeedMps: Double?): String? {
    if (avgSpeedMps == null || avgSpeedMps <= 0.0) return null
    val sec = (500.0 / avgSpeedMps).roundToInt()
    return "${sec / 60}:${(sec % 60).zeroPad(2)} /500 m"
}

/** The pace of a sport that is read as one: per km for runs, per 500 m for rowing, else `null`. */
fun formatSportPace(group: SportGroup, speedMps: Double?): String? = when (group) {
    SportGroup.RUN -> formatPaceMinPerKm(speedMps)
    SportGroup.ROW -> formatPacePer500m(speedMps)
    else -> null
}

/** Distance in km, 2 decimals (§4.2 Activities row spec); `null` when the activity has no distance. */
fun formatDistanceKm(distanceMeters: Double?): String? =
    distanceMeters?.let { fmtKm(it / 1000.0) }

/** `"1h 05m"` / `"45 min"` — used on both the list row and the detail header. */
fun formatDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return if (h > 0) "${h}h ${m.zeroPad(2)}m" else "$m min"
}
