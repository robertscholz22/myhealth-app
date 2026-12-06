package com.myhealth.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.myhealth.data.db.entity.BodyCircumferenceEntity
import com.myhealth.data.db.entity.CycleDailyLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BodyCircumferenceDao {
    @Upsert
    suspend fun upsert(entity: BodyCircumferenceEntity): Long

    @Query("SELECT * FROM body_circumference WHERE day BETWEEN :fromDay AND :toDay ORDER BY day DESC, id DESC")
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<BodyCircumferenceEntity>>

    @Query("SELECT * FROM body_circumference ORDER BY day DESC, id DESC")
    fun observeAll(): Flow<List<BodyCircumferenceEntity>>

    @Query("DELETE FROM body_circumference WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CycleDailyLogDao {
    @Upsert
    suspend fun upsert(entity: CycleDailyLogEntity)

    @Query("SELECT * FROM cycle_daily_log WHERE day = :day")
    fun observeByDay(day: Long): Flow<CycleDailyLogEntity?>

    @Query("SELECT * FROM cycle_daily_log ORDER BY day DESC")
    fun observeAll(): Flow<List<CycleDailyLogEntity>>

    @Query("SELECT * FROM cycle_daily_log WHERE day BETWEEN :fromDay AND :toDay ORDER BY day ASC")
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<CycleDailyLogEntity>>

    @Query("DELETE FROM cycle_daily_log WHERE day = :day")
    suspend fun deleteByDay(day: Long)
}
