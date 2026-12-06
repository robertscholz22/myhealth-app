package com.myhealth.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.myhealth.domain.model.FlowLevel
import kotlinx.serialization.Serializable

/** `body_circumference` (Plan 06, Task 6.2; DB v19) — body tape measurements. */
@Serializable
@Entity(
    tableName = "body_circumference",
    indices = [Index(value = ["day"], name = "idx_body_circ_day")],
)
data class BodyCircumferenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val day: Long,
    val waistCm: Double? = null,
    val hipsCm: Double? = null,
    val chestCm: Double? = null,
    val neckCm: Double? = null,
    val leftArmCm: Double? = null,
    val rightArmCm: Double? = null,
    val leftThighCm: Double? = null,
    val rightThighCm: Double? = null,
    val note: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** `cycle_daily_log` (Plan 06, Task 6.3; DB v19) — one daily cycle symptoms/flow log per epoch day. */
@Serializable
@Entity(tableName = "cycle_daily_log")
data class CycleDailyLogEntity(
    @PrimaryKey val day: Long,
    val flow: FlowLevel? = null,
    val cramps: Int? = null,
    val energy: Int? = null,
    val mood: String? = null,
    val symptomsCsv: String = "",
    val bbtCelsius: Double? = null,
    val note: String? = null,
    val updatedAtMillis: Long,
)
