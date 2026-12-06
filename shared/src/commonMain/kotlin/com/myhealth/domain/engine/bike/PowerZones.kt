package com.myhealth.domain.engine.bike

import kotlin.math.roundToInt

/** One Coggan cycling power zone (Z1–Z7) computed from FTP (Plan 06, Task 6.4). */
data class PowerZone(
    val index: Int,
    val name: String,
    val minPct: Int,
    val maxPct: Int?,
    val minWatts: Int,
    val maxWatts: Int?,
)

/**
 * Pure KMP Coggan 7-zone cycling power model & W/kg math (Plan 06, Task 6.4).
 */
object PowerZones {

    fun zonesForFtp(ftpWatts: Int): List<PowerZone> {
        if (ftpWatts <= 0) return emptyList()
        fun pct(p: Int): Int = (ftpWatts * p / 100.0).roundToInt()
        return listOf(
            PowerZone(1, "Active Recovery", 0, 55, 0, pct(55)),
            PowerZone(2, "Endurance", 56, 75, pct(55) + 1, pct(75)),
            PowerZone(3, "Tempo", 76, 90, pct(75) + 1, pct(90)),
            PowerZone(4, "Lactate Threshold", 91, 105, pct(90) + 1, pct(105)),
            PowerZone(5, "VO2 Max", 106, 120, pct(105) + 1, pct(120)),
            PowerZone(6, "Anaerobic Capacity", 121, 150, pct(120) + 1, pct(150)),
            PowerZone(7, "Neuromuscular", 151, null, pct(150) + 1, null),
        )
    }

    /** Watts per kilogram (`FTP / weightKg`), or `null` when either input is missing or ≤ 0. */
    fun wattsPerKg(ftpWatts: Int?, weightKg: Double?): Double? {
        if (ftpWatts == null || ftpWatts <= 0 || weightKg == null || weightKg <= 0.0) return null
        return ftpWatts.toDouble() / weightKg
    }
}
