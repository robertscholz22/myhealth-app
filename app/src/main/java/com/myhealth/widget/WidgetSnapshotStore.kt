package com.myhealth.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.myhealth.data.time.todayEpochDay
import com.myhealth.di.CoreGraph
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.widget.TodayWidgetSnapshot
import com.myhealth.domain.widget.TodayWidgetSnapshotBuilder
import kotlinx.coroutines.flow.first

/**
 * Caches [TodayWidgetSnapshot] JSON in SharedPreferences and broadcasts updates to both Android
 * home-screen widgets (Plan 08, Task 8.1).
 */
object WidgetSnapshotStore {

    private const val PREFS_NAME = "myhealth_widget_snapshot"
    private const val KEY_JSON = "today_snapshot_json"

    fun read(context: Context): TodayWidgetSnapshot? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_JSON, null)
        return TodayWidgetSnapshot.fromJson(raw)
    }

    fun write(context: Context, snapshot: TodayWidgetSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, snapshot.toJson())
            .apply()
        notifyWidgets(context)
    }

    suspend fun refreshFromGraph(context: Context, graph: CoreGraph): TodayWidgetSnapshot {
        val today = graph.clock.todayEpochDay()
        val target = graph.nutritionRepo.observeTarget(today).first()
        val meals = graph.mealRepo.observeRange(today, today).first()
        val intake = meals.fold(MacroTotals.ZERO) { acc, m -> acc + m.totals }
        val waterMl = graph.nutritionRepo.observeWaterTotalMl(today).first()
        val planned = graph.planRepo.getSessions(today, today)
        val events = graph.calendarRepo.observeOccurrences(today, today).first()
        val snap = TodayWidgetSnapshotBuilder.build(
            day = today,
            target = target,
            intake = intake,
            waterMl = waterMl,
            plannedToday = planned,
            eventsToday = events,
            nowMillis = graph.clock.millis(),
        )
        write(context, snap)
        return snap
    }

    fun notifyWidgets(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val summaryIds = manager.getAppWidgetIds(ComponentName(context, TodaySummaryWidgetProvider::class.java))
        if (summaryIds.isNotEmpty()) {
            TodaySummaryWidgetProvider.updateWidgets(context, manager, summaryIds)
        }
        val compactIds = manager.getAppWidgetIds(ComponentName(context, QuickHydrationWidgetProvider::class.java))
        if (compactIds.isNotEmpty()) {
            QuickHydrationWidgetProvider.updateWidgets(context, manager, compactIds)
        }
    }
}
