package com.myhealth.platform

import com.myhealth.data.time.todayEpochDay
import com.myhealth.di.CoreGraph
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.widget.TodayWidgetSnapshot
import com.myhealth.domain.widget.TodayWidgetSnapshotBuilder
import kotlinx.coroutines.flow.first
import platform.Foundation.NSUserDefaults

/**
 * Writes [TodayWidgetSnapshot] JSON into the shared App Group container so `iosApp/MyHealthWidget`
 * renders current kcal, macros, water and next session (Plan 08, Task 8.1).
 */
object IosWidgetSnapshotStore {

    private const val APP_GROUP = "group.io.github.robertscholz22.myhealth"
    private const val KEY_JSON = "todayWidgetSnapshot"

    fun write(snapshot: TodayWidgetSnapshot) {
        val defaults = NSUserDefaults(suiteName = APP_GROUP)
        defaults.setObject(snapshot.toJson(), forKey = KEY_JSON)
    }

    suspend fun refreshFromGraph(graph: CoreGraph): TodayWidgetSnapshot {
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
        write(snap)
        return snap
    }
}
