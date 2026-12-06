package com.myhealth.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Encodes/decodes per-session adapted exercise rows for `planned_session.sessionRowsJson`
 * (Plan 04 Tasks 4.1 & 4.2: non-destructive mid-session edits and freestyle workouts).
 */
object SessionRowsCodec {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class RowDto(
        val exerciseId: String,
        val sets: Int,
        val reps: Int? = null,
        val seconds: Int? = null,
        val loadKg: Double? = null,
        val isBodyweight: Boolean = false,
        val restSec: Int? = null,
        val note: String? = null,
        val isWarmup: Boolean = false,
        val supersetGroup: String? = null,
        val repMin: Int? = null,
        val repMax: Int? = null,
    )

    fun encode(rows: List<StrengthWorkoutExercise>): String = json.encodeToString(
        rows.map { r ->
            RowDto(
                exerciseId = r.exerciseId,
                sets = r.sets,
                reps = r.reps,
                seconds = r.seconds,
                loadKg = r.loadKg,
                isBodyweight = r.isBodyweight,
                restSec = r.restSec,
                note = r.note,
                isWarmup = r.isWarmup,
                supersetGroup = r.supersetGroup,
                repMin = r.repMin,
                repMax = r.repMax,
            )
        },
    )

    /** Returns `null` when [raw] is null or blank; empty list for `"[]"` (fresh freestyle session). */
    fun decode(raw: String?, workoutId: Long = 0L): List<StrengthWorkoutExercise>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString<List<RowDto>>(raw).mapIndexed { index, dto ->
                StrengthWorkoutExercise(
                    id = 0L,
                    workoutId = workoutId,
                    orderIndex = index,
                    exerciseId = dto.exerciseId,
                    sets = dto.sets.coerceAtLeast(1),
                    reps = dto.reps,
                    seconds = dto.seconds,
                    loadKg = dto.loadKg,
                    isBodyweight = dto.isBodyweight,
                    restSec = dto.restSec,
                    note = dto.note,
                    isWarmup = dto.isWarmup,
                    supersetGroup = dto.supersetGroup,
                    repMin = dto.repMin,
                    repMax = dto.repMax,
                )
            }
        }.getOrNull()
    }
}
