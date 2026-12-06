package com.myhealth.data.mapper

import com.myhealth.data.db.entity.DailyWellnessEntity
import com.myhealth.data.db.entity.GearItemEntity
import com.myhealth.data.db.entity.TrainingOverrideEntity
import com.myhealth.domain.engine.strength.EquipmentSetCodec
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.GearItem
import com.myhealth.domain.model.MuscleGroup
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.TrainingOverride
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val wellnessJson = Json { ignoreUnknownKeys = true }

private fun List<MuscleGroup>.encodeMuscles(): String? =
    if (isEmpty()) null else wellnessJson.encodeToString(map { it.name })

private fun String?.decodeMuscles(): List<MuscleGroup> =
    this?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching {
            wellnessJson.decodeFromString<List<String>>(raw)
                .mapNotNull { name -> MuscleGroup.entries.firstOrNull { it.name == name } }
        }.getOrDefault(emptyList())
    }.orEmpty()

private fun List<SportGroup>.encodeSports(): String? =
    if (isEmpty()) null else wellnessJson.encodeToString(map { it.name })

private fun String?.decodeSports(): List<SportGroup> =
    this?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching {
            wellnessJson.decodeFromString<List<String>>(raw)
                .mapNotNull { name -> SportGroup.entries.firstOrNull { it.name == name } }
        }.getOrDefault(emptyList())
    }.orEmpty()

fun DailyWellnessEntity.toDomain(): DailyWellness = DailyWellness(
    day = day,
    soreness = soreness,
    fatigue = fatigue,
    stress = stress,
    mood = mood,
    status = status,
    affectedMuscles = affectedMusclesJson.decodeMuscles(),
    note = note,
    updatedAtMillis = updatedAtMillis,
)

fun DailyWellness.toEntity(): DailyWellnessEntity = DailyWellnessEntity(
    day = day,
    soreness = soreness,
    fatigue = fatigue,
    stress = stress,
    mood = mood,
    status = status,
    affectedMusclesJson = affectedMuscles.encodeMuscles(),
    note = note,
    updatedAtMillis = updatedAtMillis,
)

fun TrainingOverrideEntity.toDomain(): TrainingOverride = TrainingOverride(
    id = id,
    startDay = startDay,
    endDay = endDay,
    kind = kind,
    blockedSports = blockedSportsJson.decodeSports(),
    blockedMuscles = blockedMusclesJson.decodeMuscles(),
    equipmentOverride = equipmentOverrideJson?.let { EquipmentSetCodec.decode(it) },
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

fun TrainingOverride.toEntity(): TrainingOverrideEntity = TrainingOverrideEntity(
    id = id,
    startDay = startDay,
    endDay = endDay,
    kind = kind,
    blockedSportsJson = blockedSports.encodeSports(),
    blockedMusclesJson = blockedMuscles.encodeMuscles(),
    equipmentOverrideJson = equipmentOverride?.let { EquipmentSetCodec.encode(it) },
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

fun GearItemEntity.toDomain(): GearItem = GearItem(
    id = id,
    name = name,
    brand = brand,
    sportGroup = sportGroup,
    purchaseDay = purchaseDay,
    maxDistanceMeters = maxDistanceMeters,
    isDefault = isDefault,
    retired = retired,
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

fun GearItem.toEntity(): GearItemEntity = GearItemEntity(
    id = id,
    name = name,
    brand = brand,
    sportGroup = sportGroup,
    purchaseDay = purchaseDay,
    maxDistanceMeters = maxDistanceMeters,
    isDefault = isDefault,
    retired = retired,
    note = note,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)
