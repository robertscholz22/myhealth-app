package com.myhealth.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.myhealth.R

/**
 * Android local notification channels & safe posting helper (Plan 08, Task 8.2).
 * Never requests `POST_NOTIFICATIONS` automatically on launch — only posts when the user has
 * enabled notifications and granted permission.
 */
object NotificationHelper {

    const val CHANNEL_REST_TIMER = "rest_timer"
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_SYNC_UPDATES = "sync_updates"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REST_TIMER, "Rest timer", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerts when a workout rest countdown finishes in the background."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, "Daily reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Opt-in meal, hydration, weigh-in, key event and backup reminders."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SYNC_UPDATES, "Sync & AI updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Alerts when AI coach changes are applied in the background."
            },
        )
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context, channelId: String, notificationId: Int, title: String, body: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and post.
        }
    }
}
