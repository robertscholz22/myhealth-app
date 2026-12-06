package com.myhealth.domain.notifications

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

enum class ReminderKind {
    MEAL_EVENING,
    WEIGH_IN_MORNING,
    HYDRATION_AFTERNOON,
    UPCOMING_KEY_EVENT,
    PERIOD_FORECAST,
    BACKUP_OVERDUE,
}

/** User reminder preferences (all OFF by default per Plan 08, Task 8.2). */
data class ReminderConfig(
    val enabled: Boolean = false,
    val mealReminderEnabled: Boolean = false,
    val mealReminderMinuteOfDay: Int = 19 * 60 + 30,
    val weighInReminderEnabled: Boolean = false,
    val weighInReminderMinuteOfDay: Int = 8 * 60,
    val hydrationReminderEnabled: Boolean = false,
    val hydrationReminderMinuteOfDay: Int = 15 * 60,
    val keyEventReminderEnabled: Boolean = false,
    val periodReminderEnabled: Boolean = false,
    val backupReminderEnabled: Boolean = false,
)

/** Current day signals used for smart reminder suppression (Plan 08, Task 8.2). */
data class ReminderDayContext(
    val todayDay: Long,
    val nowMillis: Long,
    val dinnerLoggedToday: Boolean = false,
    val weightLoggedToday: Boolean = false,
    val waterMlToday: Int = 0,
    val waterTargetMl: Int = 2500,
    val keyEventTomorrowTitle: String? = null,
    val cycleTrackingEnabled: Boolean = false,
    val nextPredictedPeriodDay: Long? = null,
    val lastBackupAtMillis: Long? = null,
)

data class ScheduledReminder(
    val kind: ReminderKind,
    val triggerAtMillis: Long,
    val title: String,
    val body: String,
)

/**
 * Pure KMP local reminder planner with smart suppression (Plan 08, Task 8.2):
 * - Skips evening meal reminder when dinner is already logged.
 * - Skips weigh-in reminder when weight is already logged today.
 * - Skips hydration reminder when water is already >= 80% of target.
 * - Fires key-event prep reminder on the evening before a match/race.
 * - Fires period forecast reminder 2 days before predicted start (when cycle tracking is on).
 * - Fires backup reminder when last backup is missing or > 30 days old.
 */
object ReminderPlanner {

    private const val THIRTY_DAYS_MILLIS: Long = 30L * 86_400_000L

    fun plan(
        config: ReminderConfig,
        ctx: ReminderDayContext,
        zone: TimeZone = TimeZone.UTC,
    ): List<ScheduledReminder> {
        if (!config.enabled) return emptyList()
        val out = mutableListOf<ScheduledReminder>()
        val todayDate = LocalDate.fromEpochDays(ctx.todayDay.toInt())

        fun atMinute(minuteOfDay: Int): Long {
            val h = (minuteOfDay / 60).coerceIn(0, 23)
            val m = (minuteOfDay % 60).coerceIn(0, 59)
            return LocalDateTime(todayDate.year, todayDate.month, todayDate.day, h, m, 0)
                .toInstant(zone)
                .toEpochMilliseconds()
        }

        if (config.mealReminderEnabled && !ctx.dinnerLoggedToday) {
            val trigger = atMinute(config.mealReminderMinuteOfDay)
            if (trigger >= ctx.nowMillis) {
                out += ScheduledReminder(
                    kind = ReminderKind.MEAL_EVENING,
                    triggerAtMillis = trigger,
                    title = "Log dinner?",
                    body = "Finish logging today's meals to keep your daily nutrition summary complete.",
                )
            }
        }

        if (config.weighInReminderEnabled && !ctx.weightLoggedToday) {
            val trigger = atMinute(config.weighInReminderMinuteOfDay)
            if (trigger >= ctx.nowMillis) {
                out += ScheduledReminder(
                    kind = ReminderKind.WEIGH_IN_MORNING,
                    triggerAtMillis = trigger,
                    title = "Morning weigh-in",
                    body = "Log your weight to keep your 7-day trend and energy targets calibrated.",
                )
            }
        }

        if (config.hydrationReminderEnabled) {
            val target = ctx.waterTargetMl.coerceAtLeast(1)
            val ratio = ctx.waterMlToday.toDouble() / target.toDouble()
            if (ratio < 0.80) {
                val trigger = atMinute(config.hydrationReminderMinuteOfDay)
                if (trigger >= ctx.nowMillis) {
                    out += ScheduledReminder(
                        kind = ReminderKind.HYDRATION_AFTERNOON,
                        triggerAtMillis = trigger,
                        title = "Hydration check",
                        body = "You're at ${ctx.waterMlToday} / ${ctx.waterTargetMl} ml today.",
                    )
                }
            }
        }

        if (config.keyEventReminderEnabled && !ctx.keyEventTomorrowTitle.isNullOrBlank()) {
            val trigger = atMinute(18 * 60)
            if (trigger >= ctx.nowMillis) {
                out += ScheduledReminder(
                    kind = ReminderKind.UPCOMING_KEY_EVENT,
                    triggerAtMillis = trigger,
                    title = "Key event tomorrow",
                    body = "${ctx.keyEventTomorrowTitle} is tomorrow — pre-event fueling and rest ready.",
                )
            }
        }

        if (config.periodReminderEnabled && ctx.cycleTrackingEnabled && ctx.nextPredictedPeriodDay != null) {
            if (ctx.nextPredictedPeriodDay - ctx.todayDay == 2L) {
                val trigger = atMinute(9 * 60)
                if (trigger >= ctx.nowMillis) {
                    out += ScheduledReminder(
                        kind = ReminderKind.PERIOD_FORECAST,
                        triggerAtMillis = trigger,
                        title = "Period forecast",
                        body = "Your next period is predicted in 2 days.",
                    )
                }
            }
        }

        if (config.backupReminderEnabled) {
            val last = ctx.lastBackupAtMillis
            if (last == null || ctx.nowMillis - last > THIRTY_DAYS_MILLIS) {
                val trigger = atMinute(20 * 60)
                if (trigger >= ctx.nowMillis) {
                    out += ScheduledReminder(
                        kind = ReminderKind.BACKUP_OVERDUE,
                        triggerAtMillis = trigger,
                        title = "Backup reminder",
                        body = "It's been over 30 days since your last MyHealth backup export.",
                    )
                }
            }
        }

        return out.sortedBy { it.triggerAtMillis }
    }
}
