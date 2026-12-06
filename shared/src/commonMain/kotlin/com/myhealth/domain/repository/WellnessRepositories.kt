package com.myhealth.domain.repository

import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.GearItem
import com.myhealth.domain.model.GearUsage
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.Flow

interface WellnessRepository {
    fun observeByDay(day: Long): Flow<DailyWellness?>
    fun observeRange(fromDay: Long, toDay: Long): Flow<List<DailyWellness>>
    suspend fun getByDay(day: Long): DailyWellness?
    suspend fun getRange(fromDay: Long, toDay: Long): List<DailyWellness>
    suspend fun upsert(wellness: DailyWellness): Outcome<Unit>
    suspend fun deleteByDay(day: Long): Outcome<Unit>
}

interface TrainingOverrideRepository {
    fun observeAll(): Flow<List<TrainingOverride>>
    fun observeOverlapping(fromDay: Long, toDay: Long): Flow<List<TrainingOverride>>
    suspend fun getOverlapping(fromDay: Long, toDay: Long): List<TrainingOverride>
    suspend fun upsert(override: TrainingOverride): Outcome<Long>
    suspend fun delete(id: Long): Outcome<Unit>
}

interface GearRepository {
    fun observeAll(): Flow<List<GearItem>>
    fun observeAllWithUsage(): Flow<List<GearUsage>>
    suspend fun getAll(): List<GearItem>
    suspend fun getById(id: Long): GearItem?
    suspend fun getDefaultForSport(sportGroup: SportGroup): GearItem?
    suspend fun upsert(gear: GearItem): Outcome<Long>
    suspend fun delete(id: Long): Outcome<Unit>
}
