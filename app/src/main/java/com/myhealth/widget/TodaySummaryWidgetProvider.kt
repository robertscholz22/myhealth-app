package com.myhealth.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.myhealth.MainActivity
import com.myhealth.MyHealthApp
import com.myhealth.R
import com.myhealth.data.time.minuteOfDay
import com.myhealth.data.time.timeZone
import com.myhealth.data.time.todayEpochDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 4×2 Today Summary home-screen widget (Plan 08, Task 8.1): remaining calories, macro summary,
 * hydration progress with interactive `+250 ml` button, and next planned session/event.
 */
class TodaySummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_ADD_WATER_250) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val app = context.applicationContext as? MyHealthApp ?: return@launch
                    val today = app.graph.clock.todayEpochDay()
                    val nowMinute = minuteOfDay(app.graph.clock.millis(), app.graph.clock.timeZone)
                    app.graph.nutritionRepo.addWater(today, 250, nowMinute)
                    WidgetSnapshotStore.refreshFromGraph(context, app.graph)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_ADD_WATER_250 = "com.myhealth.widget.ACTION_ADD_WATER_250"

        fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val snap = WidgetSnapshotStore.read(context)
            val openAppIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val addWaterIntent = PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, TodaySummaryWidgetProvider::class.java).apply { action = ACTION_ADD_WATER_250 },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_today_summary)
                if (snap != null) {
                    views.setTextViewText(R.id.widget_kcal, snap.remainingKcalLabel())
                    views.setTextViewText(R.id.widget_macros, snap.macroSummaryLabel())
                    views.setTextViewText(R.id.widget_water, snap.waterProgressLabel())
                    val nextLine = listOfNotNull(snap.nextItemTitle, snap.nextItemSubtitle).joinToString(" · ")
                    views.setTextViewText(
                        R.id.widget_next,
                        nextLine.ifBlank { context.getString(R.string.widget_placeholder_next) },
                    )
                }
                views.setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                views.setOnClickPendingIntent(R.id.widget_add_water, addWaterIntent)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
