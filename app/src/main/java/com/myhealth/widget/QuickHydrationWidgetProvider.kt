package com.myhealth.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.myhealth.MainActivity
import com.myhealth.R

/**
 * 2×2 compact Quick Hydration & Calories home-screen widget (Plan 08, Task 8.1).
 */
class QuickHydrationWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val snap = WidgetSnapshotStore.read(context)
            val openAppIntent = PendingIntent.getActivity(
                context,
                10,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val addWaterIntent = PendingIntent.getBroadcast(
                context,
                11,
                Intent(context, TodaySummaryWidgetProvider::class.java).apply {
                    action = TodaySummaryWidgetProvider.ACTION_ADD_WATER_250
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_quick_hydration)
                if (snap != null) {
                    views.setTextViewText(R.id.widget_kcal, snap.remainingKcalLabel())
                    views.setTextViewText(R.id.widget_water, snap.waterProgressLabel())
                }
                views.setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                views.setOnClickPendingIntent(R.id.widget_add_water, addWaterIntent)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
