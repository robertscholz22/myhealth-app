package com.myhealth.platform

import com.myhealth.domain.device.DeviceCalendarReader
import com.myhealth.domain.model.DeviceCalendar
import com.myhealth.domain.model.DeviceCalendarEntry
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.EventKit.EKAuthorizationStatusAuthorized
import platform.EventKit.EKAuthorizationStatusFullAccess
import platform.EventKit.EKCalendar
import platform.EventKit.EKEntityType
import platform.EventKit.EKEvent
import platform.EventKit.EKEventStatusCanceled
import platform.EventKit.EKEventStore
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/**
 * Read-only EventKit implementation of [DeviceCalendarReader] for iOS parity (Plan 08, Task 8.5).
 * Maps each `EKCalendar.calendarIdentifier` deterministically to a positive `Long` id so the shared
 * `CalendarImportConfig` works identically across Android and iOS.
 */
@OptIn(ExperimentalForeignApi::class)
class IosDeviceCalendarReader(
    private val store: EKEventStore = EKEventStore(),
) : DeviceCalendarReader {

    override val supported: Boolean = true

    override fun hasAccess(): Boolean {
        val status = EKEventStore.authorizationStatusForEntityType(EKEntityType.EKEntityTypeEvent)
        return status == EKAuthorizationStatusFullAccess || status == EKAuthorizationStatusAuthorized
    }

    suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { cont ->
        store.requestFullAccessToEventsWithCompletion { granted, _ ->
            if (cont.isActive) cont.resume(granted)
        }
    }

    override suspend fun calendars(): List<DeviceCalendar> {
        if (!hasAccess()) return emptyList()
        return store.calendarsForEntityType(EKEntityType.EKEntityTypeEvent)
            .filterIsInstance<EKCalendar>()
            .map { cal ->
                DeviceCalendar(
                    id = stableId(cal.calendarIdentifier),
                    displayName = cal.title,
                    accountName = cal.source?.title.orEmpty(),
                    colorArgb = null,
                )
            }
            .sortedBy { it.displayName.lowercase() }
    }

    override suspend fun entries(
        calendarIds: Set<Long>,
        fromMillis: Long,
        toMillis: Long,
    ): List<DeviceCalendarEntry> {
        if (!hasAccess() || calendarIds.isEmpty()) return emptyList()
        val chosen = store.calendarsForEntityType(EKEntityType.EKEntityTypeEvent)
            .filterIsInstance<EKCalendar>()
            .filter { stableId(it.calendarIdentifier) in calendarIds }
        if (chosen.isEmpty()) return emptyList()

        val startDate = NSDate.dateWithTimeIntervalSince1970(fromMillis / 1000.0)
        val endDate = NSDate.dateWithTimeIntervalSince1970(toMillis / 1000.0)
        val predicate = store.predicateForEventsWithStartDate(startDate, endDate, calendars = chosen)
        return store.eventsMatchingPredicate(predicate)
            .filterIsInstance<EKEvent>()
            .filter { it.status != EKEventStatusCanceled }
            .mapNotNull { ev ->
                val start = ev.startDate ?: return@mapNotNull null
                val end = ev.endDate ?: start
                val startMs = (start.timeIntervalSince1970 * 1000.0).roundToLong()
                val endMs = (end.timeIntervalSince1970 * 1000.0).roundToLong()
                val calId = stableId(ev.calendar.calendarIdentifier)
                val extId = ev.eventIdentifier ?: "${calId}_$startMs"
                DeviceCalendarEntry(
                    calendarId = calId,
                    externalId = "$extId:$startMs",
                    title = ev.title.orEmpty(),
                    startMillis = startMs,
                    endMillis = endMs,
                    allDay = ev.allDay,
                    location = ev.location?.takeIf { it.isNotBlank() },
                    notes = ev.notes?.takeIf { it.isNotBlank() },
                )
            }
    }

    private fun stableId(identifier: String): Long {
        var h = 1125899906842597L
        for (ch in identifier) {
            h = 31L * h + ch.code
        }
        return (h and Long.MAX_VALUE).coerceAtLeast(1L)
    }
}
