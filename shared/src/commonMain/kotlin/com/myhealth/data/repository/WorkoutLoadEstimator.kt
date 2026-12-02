package com.myhealth.data.repository

import com.myhealth.domain.engine.load.StrengthLoad
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.SportType
import com.myhealth.domain.repository.PlannedLoadEstimator
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.UserExerciseRepository

/**
 * P31: a strength session's planned AU from its workout's sets ([StrengthLoad.plannedFor]); every
 * other session keeps its duration-based estimate.
 */
class WorkoutLoadEstimator(
    private val strengthRepo: StrengthRepository,
    private val exerciseRepo: UserExerciseRepository,
) : PlannedLoadEstimator {

    override suspend fun estimate(session: PlannedSession): Double? {
        val workoutId = session.workoutId ?: return null
        if (session.sportType != SportType.STRENGTH) return null
        val workout = strengthRepo.getById(workoutId) ?: return null
        val library = exerciseRepo.getLibrary()
        return StrengthLoad.plannedFor(session.sportType, session.sessionType, session.intensity, workout, library::byId)
    }
}
