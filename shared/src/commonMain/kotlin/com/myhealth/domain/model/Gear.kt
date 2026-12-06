package com.myhealth.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Running shoe, bicycle or other piece of sport gear tracked for mileage (Plan 05, Task 5.4;
 * `gear_item`, DB v18).
 */
data class GearItem(
    val id: Long = 0L,
    val name: String,
    val brand: String? = null,
    val sportGroup: SportGroup,
    val purchaseDay: Long? = null,
    /** Optional retirement mileage threshold in meters (e.g., 700_000.0 for 700 km). */
    val maxDistanceMeters: Double? = null,
    /** Auto-assigned to newly ingested/logged activities of [sportGroup] when not retired. */
    val isDefault: Boolean = false,
    val retired: Boolean = false,
    val note: String? = null,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

/** Gear paired with its cumulative logged usage across activities. */
data class GearUsage(
    val gear: GearItem,
    val totalDistanceMeters: Double,
    val activityCount: Int,
) {
    val totalDistanceKm: Double get() = totalDistanceMeters / 1000.0

    val fractionOfMax: Double?
        get() = gear.maxDistanceMeters?.takeIf { it > 0.0 }?.let { totalDistanceMeters / it }

    val isApproachingRetirement: Boolean
        get() = !gear.retired && (fractionOfMax ?: 0.0) >= RETIREMENT_WARNING_FRACTION

    val isOverRetirement: Boolean
        get() = !gear.retired && (fractionOfMax ?: 0.0) >= 1.0

    companion object {
        const val RETIREMENT_WARNING_FRACTION: Double = 0.85
    }
}

/**
 * Optional soccer-specific metadata stored in `activity_session.sportStatsJson` (Plan 05, Task 5.4).
 */
@Serializable
data class SoccerMatchStats(
    val minutesPlayed: Int? = null,
    val position: String? = null,
    /** e.g. `GRASS`, `TURF`, `INDOOR`. */
    val surface: String? = null,
    val scoreline: String? = null,
    val goals: Int? = null,
    val assists: Int? = null,
) {
    val isEmpty: Boolean
        get() = minutesPlayed == null &&
            position.isNullOrBlank() &&
            surface.isNullOrBlank() &&
            scoreline.isNullOrBlank() &&
            goals == null &&
            assists == null
}

object SoccerMatchStatsCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encode(stats: SoccerMatchStats?): String? =
        if (stats == null || stats.isEmpty) null else json.encodeToString(stats)

    fun decode(raw: String?): SoccerMatchStats? =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString<SoccerMatchStats>(it) }.getOrNull()
        }
}
