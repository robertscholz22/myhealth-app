package com.myhealth.platform

import com.myhealth.domain.notifications.ScheduledReminder
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

/**
 * Local notification wrapper over `UNUserNotificationCenter` (Plan 08, Task 8.2).
 * Only asks authorization when the user opts into reminders in Settings.
 */
object IosNotifications {

    suspend fun requestAuthorization(): Boolean = suspendCancellableCoroutine { cont ->
        UNUserNotificationCenter.currentNotificationCenter()
            .requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ ->
                if (cont.isActive) cont.resume(granted)
            }
    }

    fun schedule(reminder: ScheduledReminder, nowMillis: Long) {
        val delaySec = ((reminder.triggerAtMillis - nowMillis) / 1000.0).coerceAtLeast(1.0)
        val content = UNMutableNotificationContent().apply {
            setTitle(reminder.title)
            setBody(reminder.body)
            setSound(UNNotificationSound.defaultSound)
        }
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(delaySec, repeats = false)
        val req = UNNotificationRequest.requestWithIdentifier("myhealth.${reminder.kind.name}", content, trigger)
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(req, withCompletionHandler = null)
    }

    fun cancelAll() {
        UNUserNotificationCenter.currentNotificationCenter().removeAllPendingNotificationRequests()
    }
}
