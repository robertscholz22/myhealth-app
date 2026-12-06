package com.myhealth.domain.model

import kotlinx.serialization.Serializable

/** Tape measurements for body recomposition tracking (Plan 06, Task 6.2; `body_circumference`, DB v19). */
data class BodyCircumference(
    val id: Long = 0L,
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
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

/** Daily menstrual flow intensity (Plan 06, Task 6.3). */
@Serializable
enum class FlowLevel {
    NONE,
    SPOTTING,
    LIGHT,
    MEDIUM,
    HEAVY,
}

/** Daily cycle symptom tags (Plan 06, Task 6.3). */
@Serializable
enum class CycleSymptom {
    HEADACHE,
    BLOATING,
    BACK_PAIN,
    POOR_SLEEP,
    HIGH_ENERGY,
    CRAVINGS,
    BREAST_TENDERNESS,
}

/** Daily menstrual symptom & flow log (Plan 06, Task 6.3; `cycle_daily_log`, DB v19). */
data class CycleDailyLog(
    val day: Long,
    val flow: FlowLevel? = null,
    /** 0 = none .. 3 = severe. */
    val cramps: Int? = null,
    /** 1 = low .. 5 = high. */
    val energy: Int? = null,
    val mood: String? = null,
    val symptoms: Set<CycleSymptom> = emptySet(),
    val bbtCelsius: Double? = null,
    val note: String? = null,
    val updatedAtMillis: Long = 0L,
)
