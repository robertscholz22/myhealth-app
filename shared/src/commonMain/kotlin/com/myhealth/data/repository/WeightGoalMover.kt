package com.myhealth.data.repository

import com.myhealth.data.time.PlatformClock
import com.myhealth.data.time.todayEpochDay
import com.myhealth.domain.engine.nutrition.GoalNutritionResolver
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.Profile
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.util.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * P33: moves the profile's goal weight and pace into a weight goal, once. It runs from
 * [RoomNutritionRepository.ensureTarget], so an updated app, a finished onboarding and a restored
 * old backup are all covered without a hook of their own.
 */
class WeightGoalMover(
    private val profileRepo: ProfileRepository,
    private val goalRepo: GoalRepository,
    private val clock: PlatformClock,
) {
    private val mutex = Mutex()

    /** Returns the profile to go on with: stamped when the move happened, [profile] otherwise. */
    suspend fun moveIfNeeded(profile: Profile): Profile {
        if (!needsMove(profile)) return profile
        return mutex.withLock {
            // Two screens ask for targets at the same time on start: the second finds it done.
            val current = profileRepo.getProfile() ?: return@withLock profile
            if (!needsMove(current)) return@withLock current
            val written = moveGoal(current)
            if (written is Outcome.Err) return@withLock current
            val stamped = current.copy(weightGoalMovedDay = clock.todayEpochDay())
            if (profileRepo.upsert(stamped) is Outcome.Ok) stamped else current
        }
    }

    private fun needsMove(profile: Profile) = profile.goalWeightKg != null && profile.weightGoalMovedDay == null

    private suspend fun moveGoal(profile: Profile): Outcome<*> {
        val active = goalRepo.observeByStatus(GoalStatus.ACTIVE).first()
            .filter { it.type == GoalType.BODY_WEIGHT }
        val pace = kotlin.math.abs(profile.goalPaceKgPerWeek)
        if (GoalNutritionResolver.weightGoal(active) != null) return Outcome.Ok(Unit)
        val existing = active.minByOrNull { it.priority }
        return when {
            existing == null -> goalRepo.upsert(newGoal(profile.goalWeightKg!!, pace))
            // The goal only tracked and the profile changed no calories: leave it like that.
            pace == 0.0 -> Outcome.Ok(Unit)
            else -> goalRepo.upsert(existing.copy(adjustsNutrition = true, weeklyPaceKg = pace))
        }
    }

    private fun newGoal(weightKg: Double, pace: Double) = Goal(
        id = 0L,
        type = GoalType.BODY_WEIGHT,
        title = "Goal weight",
        targetDay = null,
        targetDistanceMeters = null,
        targetTimeSec = null,
        targetWeightKg = weightKg,
        targetValue = null,
        priority = 2,
        status = GoalStatus.ACTIVE,
        linkedEventId = null,
        notes = null,
        createdAtMillis = clock.millis(),
        updatedAtMillis = clock.millis(),
        adjustsNutrition = true,
        weeklyPaceKg = pace,
    )
}
