package com.myhealth.data.repository

import com.myhealth.data.db.dao.GearDao
import com.myhealth.data.db.dao.TrainingOverrideDao
import com.myhealth.data.db.dao.WellnessDao
import com.myhealth.data.mapper.toDomain
import com.myhealth.data.mapper.toEntity
import com.myhealth.data.time.PlatformClock
import com.myhealth.domain.model.DailyWellness
import com.myhealth.domain.model.GearItem
import com.myhealth.domain.model.GearUsage
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.TrainingOverride
import com.myhealth.domain.repository.GearRepository
import com.myhealth.domain.repository.TrainingOverrideRepository
import com.myhealth.domain.repository.WellnessRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.domain.util.runCatchingApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomWellnessRepository(
    private val dao: WellnessDao,
    private val clock: PlatformClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WellnessRepository {

    override fun observeByDay(day: Long): Flow<DailyWellness?> =
        dao.observeByDay(day).map { it?.toDomain() }

    override fun observeRange(fromDay: Long, toDay: Long): Flow<List<DailyWellness>> =
        dao.observeRange(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getByDay(day: Long): DailyWellness? =
        withContext(ioDispatcher) { dao.getByDay(day)?.toDomain() }

    override suspend fun getRange(fromDay: Long, toDay: Long): List<DailyWellness> =
        withContext(ioDispatcher) { dao.getRange(fromDay, toDay).map { it.toDomain() } }

    override suspend fun upsert(wellness: DailyWellness): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp {
            dao.upsert(wellness.copy(updatedAtMillis = clock.millis()).toEntity())
        }
    }

    override suspend fun deleteByDay(day: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { dao.deleteByDay(day) }
    }
}

class RoomTrainingOverrideRepository(
    private val dao: TrainingOverrideDao,
    private val clock: PlatformClock,
    private val onChanged: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TrainingOverrideRepository {

    override fun observeAll(): Flow<List<TrainingOverride>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeOverlapping(fromDay: Long, toDay: Long): Flow<List<TrainingOverride>> =
        dao.observeOverlapping(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getOverlapping(fromDay: Long, toDay: Long): List<TrainingOverride> =
        withContext(ioDispatcher) { dao.getOverlapping(fromDay, toDay).map { it.toDomain() } }

    override suspend fun upsert(override: TrainingOverride): Outcome<Long> = withContext(ioDispatcher) {
        runCatchingApp {
            val now = clock.millis()
            val entity = override.copy(
                createdAtMillis = if (override.id == 0L) now else override.createdAtMillis,
                updatedAtMillis = now,
            ).toEntity()
            val newId = dao.upsert(entity)
            val id = if (entity.id != 0L) entity.id else newId
            onChanged()
            id
        }
    }

    override suspend fun delete(id: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp {
            dao.deleteById(id)
            onChanged()
        }
    }
}

class RoomGearRepository(
    private val dao: GearDao,
    private val clock: PlatformClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : GearRepository {

    override fun observeAll(): Flow<List<GearItem>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeAllWithUsage(): Flow<List<GearUsage>> =
        combine(dao.observeAll(), dao.observeGearDistances()) { items, distances ->
            val byId = distances.associateBy { it.gearId }
            items.map { entity ->
                val row = byId[entity.id]
                GearUsage(
                    gear = entity.toDomain(),
                    totalDistanceMeters = row?.totalDistanceMeters ?: 0.0,
                    activityCount = row?.activityCount ?: 0,
                )
            }
        }

    override suspend fun getAll(): List<GearItem> =
        withContext(ioDispatcher) { dao.getAll().map { it.toDomain() } }

    override suspend fun getById(id: Long): GearItem? =
        withContext(ioDispatcher) { dao.getById(id)?.toDomain() }

    override suspend fun getDefaultForSport(sportGroup: SportGroup): GearItem? =
        withContext(ioDispatcher) { dao.getDefaultForSport(sportGroup)?.toDomain() }

    override suspend fun upsert(gear: GearItem): Outcome<Long> = withContext(ioDispatcher) {
        runCatchingApp {
            val now = clock.millis()
            val normalized = gear.copy(
                isDefault = gear.isDefault && !gear.retired,
                createdAtMillis = if (gear.id == 0L) now else gear.createdAtMillis,
                updatedAtMillis = now,
            )
            val newId = dao.upsert(normalized.toEntity())
            val id = if (normalized.id != 0L) normalized.id else newId
            if (normalized.isDefault) {
                dao.clearDefaultForSport(normalized.sportGroup, exceptId = id)
            }
            id
        }
    }

    override suspend fun delete(id: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { dao.deleteById(id) }
    }
}
