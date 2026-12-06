package com.myhealth.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.myhealth.domain.model.OverrideKind
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.WellnessStatus
import kotlinx.serialization.Serializable

/** `daily_wellness` (Plan 05, Task 5.1; DB v18) — one subjective wellness check-in per epoch day. */
@Serializable
@Entity(tableName = "daily_wellness")
data class DailyWellnessEntity(
    @PrimaryKey val day: Long,
    val soreness: Int? = null,
    val fatigue: Int? = null,
    val stress: Int? = null,
    val mood: Int? = null,
    val status: WellnessStatus = WellnessStatus.HEALTHY,
    val affectedMusclesJson: String? = null,
    val note: String? = null,
    val updatedAtMillis: Long,
)

/** `training_override` (Plan 05, Task 5.2; DB v18) — real-life disruption window for suggestions. */
@Serializable
@Entity(
    tableName = "training_override",
    indices = [Index(value = ["startDay", "endDay"], name = "idx_override_window")],
)
data class TrainingOverrideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startDay: Long,
    val endDay: Long,
    val kind: OverrideKind,
    val blockedSportsJson: String? = null,
    val blockedMusclesJson: String? = null,
    val equipmentOverrideJson: String? = null,
    val note: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** `gear_item` (Plan 05, Task 5.4; DB v18) — running shoes, bicycles, etc. */
@Serializable
@Entity(
    tableName = "gear_item",
    indices = [Index(value = ["sportGroup", "retired"], name = "idx_gear_sport_retired")],
)
data class GearItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val brand: String? = null,
    val sportGroup: SportGroup,
    val purchaseDay: Long? = null,
    val maxDistanceMeters: Double? = null,
    val isDefault: Boolean = false,
    val retired: Boolean = false,
    val note: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)
