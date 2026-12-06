package com.myhealth.data.mapper

import com.myhealth.data.db.entity.BodyCircumferenceEntity
import com.myhealth.data.db.entity.CycleDailyLogEntity
import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.model.CycleSymptom

fun BodyCircumferenceEntity.toDomain(): BodyCircumference = BodyCircumference(
    id = id,
    day = day,
    waistCm = waistCm,
    hipsCm = hipsCm,
    chestCm = chestCm,
    neckCm = neckCm,
    leftArmCm = leftArmCm,
    rightArmCm = rightArmCm,
    leftThighCm = leftThighCm,
    rightThighCm = rightThighCm,
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

fun BodyCircumference.toEntity(): BodyCircumferenceEntity = BodyCircumferenceEntity(
    id = id,
    day = day,
    waistCm = waistCm,
    hipsCm = hipsCm,
    chestCm = chestCm,
    neckCm = neckCm,
    leftArmCm = leftArmCm,
    rightArmCm = rightArmCm,
    leftThighCm = leftThighCm,
    rightThighCm = rightThighCm,
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

fun CycleDailyLogEntity.toDomain(): CycleDailyLog = CycleDailyLog(
    day = day,
    flow = flow,
    cramps = cramps,
    energy = energy,
    mood = mood,
    symptoms = if (symptomsCsv.isBlank()) {
        emptySet()
    } else {
        symptomsCsv.split(",")
            .mapNotNull { token -> CycleSymptom.entries.firstOrNull { it.name == token.trim() } }
            .toSet()
    },
    bbtCelsius = bbtCelsius,
    note = note,
    updatedAtMillis = updatedAtMillis,
)

fun CycleDailyLog.toEntity(): CycleDailyLogEntity = CycleDailyLogEntity(
    day = day,
    flow = flow,
    cramps = cramps,
    energy = energy,
    mood = mood,
    symptomsCsv = symptoms.sortedBy { it.ordinal }.joinToString(",") { it.name },
    bbtCelsius = bbtCelsius,
    note = note,
    updatedAtMillis = updatedAtMillis,
)
