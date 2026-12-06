package com.myhealth.data.repository

import com.myhealth.data.db.dao.BodyCircumferenceDao
import com.myhealth.data.db.dao.CycleDailyLogDao
import com.myhealth.data.mapper.toDomain
import com.myhealth.data.mapper.toEntity
import com.myhealth.data.time.PlatformClock
import com.myhealth.domain.model.BodyCircumference
import com.myhealth.domain.model.CycleDailyLog
import com.myhealth.domain.repository.BodyCircumferenceRepository
import com.myhealth.domain.repository.CycleDailyLogRepository
import com.myhealth.domain.util.Outcome
import com.myhealth.domain.util.runCatchingApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class RoomBodyCircumferenceRepository(
    private val dao: BodyCircumferenceDao,
    private val clock: PlatformClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BodyCircumferenceRepository {

    override fun observeRange(fromDay: Long, toDay: Long): Flow<List<BodyCircumference>> =
        dao.observeRange(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override fun observeAll(): Flow<List<BodyCircumference>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(item: BodyCircumference): Outcome<Long> = withContext(ioDispatcher) {
        runCatchingApp {
            val now = clock.millis()
            val entity = item.copy(
                createdAtMillis = if (item.id == 0L) now else item.createdAtMillis,
                updatedAtMillis = now,
            ).toEntity()
            val newId = dao.upsert(entity)
            if (entity.id != 0L) entity.id else newId
        }
    }

    override suspend fun delete(id: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { dao.deleteById(id) }
    }
}

class RoomCycleDailyLogRepository(
    private val dao: CycleDailyLogDao,
    private val clock: PlatformClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : CycleDailyLogRepository {

    override fun observeByDay(day: Long): Flow<CycleDailyLog?> =
        dao.observeByDay(day).map { it?.toDomain() }

    override fun observeAll(): Flow<List<CycleDailyLog>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeRange(fromDay: Long, toDay: Long): Flow<List<CycleDailyLog>> =
        dao.observeRange(fromDay, toDay).map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(log: CycleDailyLog): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp {
            dao.upsert(log.copy(updatedAtMillis = clock.millis()).toEntity())
        }
    }

    override suspend fun deleteByDay(day: Long): Outcome<Unit> = withContext(ioDispatcher) {
        runCatchingApp { dao.deleteByDay(day) }
    }
}
