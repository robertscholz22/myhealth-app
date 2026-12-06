package com.myhealth.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.myhealth.data.db.entity.DailyWellnessEntity
import com.myhealth.data.db.entity.GearItemEntity
import com.myhealth.data.db.entity.TrainingOverrideEntity
import com.myhealth.domain.model.SportGroup
import kotlinx.coroutines.flow.Flow

@Dao
interface WellnessDao {
    @Upsert
    suspend fun upsert(entity: DailyWellnessEntity)

    @Query("SELECT * FROM daily_wellness WHERE day = :day")
    fun observeByDay(day: Long): Flow<DailyWellnessEntity?>

    @Query("SELECT * FROM daily_wellness WHERE day = :day")
    suspend fun getByDay(day: Long): DailyWellnessEntity?

    @Query("SELECT * FROM daily_wellness WHERE day BETWEEN :fromDay AND :toDay ORDER BY day ASC")
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<DailyWellnessEntity>>

    @Query("SELECT * FROM daily_wellness WHERE day BETWEEN :fromDay AND :toDay ORDER BY day ASC")
    suspend fun getRange(fromDay: Long, toDay: Long): List<DailyWellnessEntity>

    @Query("DELETE FROM daily_wellness WHERE day = :day")
    suspend fun deleteByDay(day: Long)
}

@Dao
interface TrainingOverrideDao {
    @Upsert
    suspend fun upsert(entity: TrainingOverrideEntity): Long

    @Query("SELECT * FROM training_override ORDER BY startDay DESC, id DESC")
    fun observeAll(): Flow<List<TrainingOverrideEntity>>

    @Query(
        "SELECT * FROM training_override WHERE startDay <= :toDay AND endDay >= :fromDay " +
            "ORDER BY startDay ASC, id ASC",
    )
    fun observeOverlapping(fromDay: Long, toDay: Long): Flow<List<TrainingOverrideEntity>>

    @Query(
        "SELECT * FROM training_override WHERE startDay <= :toDay AND endDay >= :fromDay " +
            "ORDER BY startDay ASC, id ASC",
    )
    suspend fun getOverlapping(fromDay: Long, toDay: Long): List<TrainingOverrideEntity>

    @Query("DELETE FROM training_override WHERE id = :id")
    suspend fun deleteById(id: Long)
}

data class GearDistanceRow(
    val gearId: Long,
    val totalDistanceMeters: Double,
    val activityCount: Int,
)

@Dao
interface GearDao {
    @Upsert
    suspend fun upsert(entity: GearItemEntity): Long

    @Query("SELECT * FROM gear_item ORDER BY retired ASC, isDefault DESC, name ASC")
    fun observeAll(): Flow<List<GearItemEntity>>

    @Query("SELECT * FROM gear_item ORDER BY retired ASC, isDefault DESC, name ASC")
    suspend fun getAll(): List<GearItemEntity>

    @Query("SELECT * FROM gear_item WHERE id = :id")
    suspend fun getById(id: Long): GearItemEntity?

    @Query(
        "SELECT * FROM gear_item WHERE sportGroup = :sportGroup AND isDefault = 1 AND retired = 0 " +
            "ORDER BY id ASC LIMIT 1",
    )
    suspend fun getDefaultForSport(sportGroup: SportGroup): GearItemEntity?

    @Query("UPDATE gear_item SET isDefault = 0 WHERE sportGroup = :sportGroup AND id != :exceptId")
    suspend fun clearDefaultForSport(sportGroup: SportGroup, exceptId: Long)

    @Query("DELETE FROM gear_item WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        "SELECT gearId AS gearId, COALESCE(SUM(COALESCE(distanceMeters, 0.0)), 0.0) AS totalDistanceMeters, " +
            "COUNT(*) AS activityCount FROM activity_session WHERE gearId IS NOT NULL GROUP BY gearId",
    )
    fun observeGearDistances(): Flow<List<GearDistanceRow>>
}
