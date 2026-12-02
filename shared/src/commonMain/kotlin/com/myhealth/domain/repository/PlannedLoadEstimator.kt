package com.myhealth.domain.repository

import com.myhealth.domain.model.PlannedSession

/**
 * P31: the planned AU of a session from what it runs — for a strength session with a workout, the
 * workout's sets (`StrengthLoad.plannedFor`). `null` keeps the estimate the session already carries
 * (the duration-based catalog estimate of every other session).
 */
fun interface PlannedLoadEstimator {
    suspend fun estimate(session: PlannedSession): Double?
}
