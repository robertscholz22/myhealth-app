package com.myhealth.domain.repository

import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.Flow

interface BodyCircumferenceRepository {
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<BodyCircumference>>
    fun observeAll(): Flow<List<BodyCircumference>>
    suspend fun upsert(item: BodyCircumference): Outcome<Long>
    suspend fun delete(id: Long): Outcome<Unit>
}

interface CycleDailyLogRepository {
    fun observeByDay(day: Long): Flow<CycleDailyLog?>
    fun observeAll(): Flow<List<CycleDailyLog>>
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<CycleDailyLog>>
    suspend fun upsert(log: CycleDailyLog): Outcome<Unit>
    suspend fun deleteByDay(day: Long): Outcome<Unit>
}
