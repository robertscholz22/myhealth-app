package com.myhealth.domain.health

import com.myhealth.domain.model.ActivitySource

/** Opt-in categories for Health Connect / Apple Health write-back (Plan 08, Task 8.4; all OFF by default). */
enum class HealthWriteBackCategory {
    NUTRITION,
    HYDRATION,
    MANUAL_WEIGHT,
    MANUAL_STRENGTH,
}

data class HealthWriteBackConfig(
    val nutrition: Boolean = false,
    val hydration: Boolean = false,
    val manualWeight: Boolean = false,
    val manualStrength: Boolean = false,
) {
    val anyEnabled: Boolean get() = nutrition || hydration || manualWeight || manualStrength
}

/**
 * Pure KMP write-back & echo-loop protection rules (Plan 08, Task 8.4).
 *
 * Guarantees:
 * - Stable, idempotent `clientRecordId = "myhealth:<category>:<id>"`.
 * - Non-manual weights and watch-linked sessions are NEVER written back.
 * - Records originating from MyHealth's own Android package or iOS bundle ID are ignored on read.
 */
object HealthWriteBackPolicy {

    val OWN_ORIGINS: Set<String> = setOf(
        "com.myhealth",
        "io.github.robertscholz22.myhealth",
    )

    fun clientRecordId(category: HealthWriteBackCategory, localId: Long): String =
        "myhealth:${category.name.lowercase()}:$localId"

    fun shouldWriteWeight(source: ActivitySource, config: HealthWriteBackConfig): Boolean =
        config.manualWeight && source == ActivitySource.MANUAL

    fun shouldWriteStrength(
        source: ActivitySource,
        linkedActivityId: Long?,
        config: HealthWriteBackConfig,
    ): Boolean = config.manualStrength && source == ActivitySource.MANUAL && linkedActivityId == null

    fun isOwnEcho(originPackageOrBundle: String?, ownOrigins: Set<String> = OWN_ORIGINS): Boolean {
        val origin = originPackageOrBundle?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return ownOrigins.any { it.lowercase() == origin }
    }
}
