package com.myhealth.data.applehealth

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.HealthKit.HKAuthorizationRequestStatusUnnecessary
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKObjectType
import platform.Foundation.NSUserDefaults
import kotlin.coroutines.resume

/**
 * Apple Health availability and the read-permission sheet (P22.1). HealthKit hides whether read
 * access was granted — an app only learns whether the sheet still has something to ask
 * ([wasAnswered]). Denied types simply return no data.
 */
@OptIn(ExperimentalForeignApi::class)
class HealthKitAccess(val store: HKHealthStore = HKHealthStore()) {

    val isAvailable: Boolean get() = HKHealthStore.isHealthDataAvailable()

    /** The identifiers the sheet asks for — shown as the "permissions" of the shared screen state. */
    val readIdentifiers: Set<String> by lazy { HealthKitTypes.read.map { it.identifier }.toSet() }

    /** True once the user has answered the sheet for every one of [types]. */
    suspend fun wasAnswered(types: Set<HKObjectType> = HealthKitTypes.read): Boolean {
        if (!isAvailable) return false
        return suspendCancellableCoroutine { cont ->
            store.getRequestStatusForAuthorizationToShareTypes(emptySet<Any>(), types) { status, _ ->
                cont.resume(status == HKAuthorizationRequestStatusUnnecessary)
            }
        }
    }

    /**
     * True once Apple Health was connected: the sheet was answered for workouts, which every
     * version has asked for. A type added in an update (0.17: HRV) leaves the full set unanswered
     * until the sheet is shown again; that must not stop the sync of everything else.
     */
    suspend fun isConnected(): Boolean = wasAnswered(setOf(HealthKitTypes.workout))

    /** The identifiers the sheet has been answered for, one by one. */
    suspend fun answeredIdentifiers(): Set<String> {
        if (!isConnected()) return emptySet()
        if (wasAnswered()) return readIdentifiers
        return HealthKitTypes.read.filter { wasAnswered(setOf(it)) }.map { it.identifier }.toSet()
    }

    /** Shows the sheet (only types not answered yet); true when it completed without an error. */
    suspend fun request(): Boolean {
        if (!isAvailable) return false
        return suspendCancellableCoroutine { cont ->
            store.requestAuthorizationToShareTypes(null, requestedTypes()) { success, _ -> cont.resume(success) }
        }
    }

    /**
     * UI-test hook: the launch argument pair `-healthKitReadWithout <identifier>` leaves one type
     * off the sheet, the way a phone that connected before that type was added answered it.
     */
    private fun requestedTypes(): Set<HKObjectType> {
        val without = NSUserDefaults.standardUserDefaults.stringForKey("healthKitReadWithout")
            ?: return HealthKitTypes.read
        return HealthKitTypes.read.filterNot { it.identifier == without }.toSet()
    }
}
