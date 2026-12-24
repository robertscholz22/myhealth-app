package com.myhealth.data.backup

import com.myhealth.data.db.entity.ActivityLapEntity
import com.myhealth.data.db.entity.ActivitySessionEntity
import com.myhealth.data.db.entity.ActivitySourceRecordEntity
import com.myhealth.data.db.entity.ActivityStreamEntity
import com.myhealth.data.db.entity.BodyMeasurementEntity
import com.myhealth.data.db.entity.CalendarEventEntity
import com.myhealth.data.db.entity.CycleEntryEntity
import com.myhealth.data.db.entity.DailyHealthSummaryEntity
import com.myhealth.data.db.entity.DailyLoadEntity
import com.myhealth.data.db.entity.EventOverrideEntity
import com.myhealth.data.db.entity.ExerciseProgressEntity
import com.myhealth.data.db.entity.ExerciseAliasEntity
import com.myhealth.data.db.entity.UserExerciseEntity
import com.myhealth.data.db.entity.AiChangeEntity
import com.myhealth.data.db.entity.AiConfigEntity
import com.myhealth.data.db.entity.AiLinkEntity
import com.myhealth.data.db.entity.BodyCircumferenceEntity
import com.myhealth.data.db.entity.CycleDailyLogEntity
import com.myhealth.data.db.entity.DailyWellnessEntity
import com.myhealth.data.db.entity.GearItemEntity
import com.myhealth.data.db.entity.TrainingOverrideEntity
import com.myhealth.data.db.entity.ShareConfigEntity
import com.myhealth.data.db.entity.ShareLinkEntity
import com.myhealth.data.db.entity.GoalEntity
import com.myhealth.data.db.entity.ImportRecordEntity
import com.myhealth.data.db.entity.IngredientEntity
import com.myhealth.data.db.entity.MealLogEntity
import com.myhealth.data.db.entity.MealLogItemEntity
import com.myhealth.data.db.entity.MealTemplateEntity
import com.myhealth.data.db.entity.MealTemplateItemEntity
import com.myhealth.data.db.entity.NutritionTargetSnapshotEntity
import com.myhealth.data.db.entity.PlannedSessionEntity
import com.myhealth.data.db.entity.ProfileEntity
import com.myhealth.data.db.entity.RideBestEntity
import com.myhealth.data.db.entity.RunningBestEntity
import com.myhealth.data.db.entity.SleepSessionEntity
import com.myhealth.data.db.entity.StrengthSetLogEntity
import com.myhealth.data.db.entity.StrengthWorkoutEntity
import com.myhealth.data.db.entity.StrengthWorkoutExerciseEntity
import com.myhealth.data.db.entity.SuggestedSessionEntity
import com.myhealth.data.db.entity.SuggestionBatchEntity
import com.myhealth.data.db.entity.SyncStateEntity
import com.myhealth.data.db.entity.TrainingPlanEntity
import com.myhealth.data.db.entity.WaterLogEntity
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.PeriodSessionKind
import com.myhealth.domain.model.ThemeMode
import com.myhealth.domain.engine.activity.DedupeKey
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.SportType
import kotlinx.serialization.Serializable

/** Non-secret [AppSettings] included in a backup so device migrations keep preferences intact. */
@Serializable
data class AppSettingsBackup(
    val sleepTargetHours: Double = 8.0,
    val includeTreadmillInPrs: Boolean = false,
    val mobilityOnRestDays: Boolean = true,
    val syncIntervalHours: Int = 6,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorScheme: AppColorScheme = AppColorScheme.FOREST_SAGE,
    val useDynamicColor: Boolean = false,
    val suggestionHorizonDays: Int = 7,
    val offUserAgentContact: String = "",
    val cycleTrackingEnabled: Boolean = false,
    val calendarImportJson: String = "",
    val periodSessionKinds: Set<PeriodSessionKind> = PeriodSessionKind.ALL,
    val restTimerEnabled: Boolean = true,
    val restTimerVibrates: Boolean = true,
    val restTimerSound: Boolean = false,
    val defaultRestSec: Int = 90,
    val restStepSec: Int = 15,
) {
    fun applyTo(current: AppSettings): AppSettings = current.copy(
        sleepTargetHours = sleepTargetHours,
        includeTreadmillInPrs = includeTreadmillInPrs,
        mobilityOnRestDays = mobilityOnRestDays,
        syncIntervalHours = syncIntervalHours,
        themeMode = themeMode,
        colorScheme = colorScheme,
        useDynamicColor = useDynamicColor,
        suggestionHorizonDays = suggestionHorizonDays,
        offUserAgentContact = offUserAgentContact,
        cycleTrackingEnabled = cycleTrackingEnabled,
        calendarImportJson = calendarImportJson,
        periodSessionKinds = periodSessionKinds,
        restTimerEnabled = restTimerEnabled,
        restTimerVibrates = restTimerVibrates,
        restTimerSound = restTimerSound,
        defaultRestSec = defaultRestSec,
        restStepSec = restStepSec,
    )

    companion object {
        fun from(settings: AppSettings): AppSettingsBackup = AppSettingsBackup(
            sleepTargetHours = settings.sleepTargetHours,
            includeTreadmillInPrs = settings.includeTreadmillInPrs,
            mobilityOnRestDays = settings.mobilityOnRestDays,
            syncIntervalHours = settings.syncIntervalHours,
            themeMode = settings.themeMode,
            colorScheme = settings.colorScheme,
            useDynamicColor = settings.useDynamicColor,
            suggestionHorizonDays = settings.suggestionHorizonDays,
            offUserAgentContact = settings.offUserAgentContact,
            cycleTrackingEnabled = settings.cycleTrackingEnabled,
            calendarImportJson = settings.calendarImportJson,
            periodSessionKinds = settings.periodSessionKinds,
            restTimerEnabled = settings.restTimerEnabled,
            restTimerVibrates = settings.restTimerVibrates,
            restTimerSound = settings.restTimerSound,
            defaultRestSec = settings.defaultRestSec,
            restStepSec = settings.restStepSec,
        )
    }
}

/**
 * The whole database as one JSON document (PLAN P8.4).
 *
 * [schemaVersion] is the **Room database version** the export was taken from, not a format
 * version of its own: a backup can only be restored by an app whose schema is at least as new,
 * because an older app has no migration that could bring the rows forward. A *newer* backup is
 * therefore rejected outright ([BackupSerializer.decode]); an older one is accepted and Room's
 * own migrations do the rest once the rows are in.
 *
 * Every table of §2.2 has one list here, carrying the Room entity itself — one representation,
 * no DTO layer to drift out of step with the schema. `ingredient_fts` is deliberately absent: it
 * is an index over `ingredient`, rebuilt by the migration and kept by the content-sync triggers.
 *
 * What is **never** in a backup: the DataStore settings and anything in `EncryptedSharedPreferences`
 * (Garmin credentials, tokens). A backup file is plain text the owner may e-mail to themselves.
 */
@Serializable
data class BackupFile(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = 0L,
    val appVersion: String = "",
    // §2.2.1 profile & body
    val profile: List<ProfileEntity> = emptyList(),
    val bodyMeasurement: List<BodyMeasurementEntity> = emptyList(),
    // §2.2.2 activities
    val activitySession: List<ActivitySessionEntity> = emptyList(),
    val activitySourceRecord: List<ActivitySourceRecordEntity> = emptyList(),
    val activityStream: List<ActivityStreamEntity> = emptyList(),
    val activityLap: List<ActivityLapEntity> = emptyList(),
    // §2.2.3 daily health
    val dailyHealthSummary: List<DailyHealthSummaryEntity> = emptyList(),
    val sleepSession: List<SleepSessionEntity> = emptyList(),
    val syncState: List<SyncStateEntity> = emptyList(),
    // §2.2.4 calendar & plan
    val calendarEvent: List<CalendarEventEntity> = emptyList(),
    val eventOverride: List<EventOverrideEntity> = emptyList(),
    val trainingPlan: List<TrainingPlanEntity> = emptyList(),
    val plannedSession: List<PlannedSessionEntity> = emptyList(),
    val suggestionBatch: List<SuggestionBatchEntity> = emptyList(),
    val suggestedSession: List<SuggestedSessionEntity> = emptyList(),
    val goal: List<GoalEntity> = emptyList(),
    // §2.2.5 nutrition
    val ingredient: List<IngredientEntity> = emptyList(),
    val mealTemplate: List<MealTemplateEntity> = emptyList(),
    val mealTemplateItem: List<MealTemplateItemEntity> = emptyList(),
    val mealLog: List<MealLogEntity> = emptyList(),
    val mealLogItem: List<MealLogItemEntity> = emptyList(),
    val nutritionTargetSnapshot: List<NutritionTargetSnapshotEntity> = emptyList(),
    val waterLog: List<WaterLogEntity> = emptyList(),
    // §2.2.6 derived / cache
    val dailyLoad: List<DailyLoadEntity> = emptyList(),
    val runningBest: List<RunningBestEntity> = emptyList(),
    val rideBest: List<RideBestEntity> = emptyList(),
    val importRecord: List<ImportRecordEntity> = emptyList(),
    // §5 P11.1 cycle
    val cycleEntry: List<CycleEntryEntity> = emptyList(),
    // §2.2.7 strength (P14)
    val strengthWorkout: List<StrengthWorkoutEntity> = emptyList(),
    val strengthWorkoutExercise: List<StrengthWorkoutExerciseEntity> = emptyList(),
    val strengthSetLog: List<StrengthSetLogEntity> = emptyList(),
    // §P16 P16.1 load progression
    val exerciseProgress: List<ExerciseProgressEntity> = emptyList(),
    // §P26 own exercises and learned names
    val userExercise: List<UserExerciseEntity> = emptyList(),
    val exerciseAlias: List<ExerciseAliasEntity> = emptyList(),
    // §P27 family sharing
    val shareLink: List<ShareLinkEntity> = emptyList(),
    val shareConfig: List<ShareConfigEntity> = emptyList(),
    // §P28 AI planning
    val aiConfig: List<AiConfigEntity> = emptyList(),
    val aiLink: List<AiLinkEntity> = emptyList(),
    val aiChange: List<AiChangeEntity> = emptyList(),
    // Plan 05 (DB v18): daily wellness, training overrides, gear
    val dailyWellness: List<DailyWellnessEntity> = emptyList(),
    val trainingOverride: List<TrainingOverrideEntity> = emptyList(),
    val gearItem: List<GearItemEntity> = emptyList(),
    // Plan 06 (DB v19): body circumferences & daily cycle symptom logs
    val bodyCircumference: List<BodyCircumferenceEntity> = emptyList(),
    val cycleDailyLog: List<CycleDailyLogEntity> = emptyList(),
    /** Non-secret DataStore preferences (Plan 01); nullable for backwards compatibility with older backups. */
    val settings: AppSettingsBackup? = null,
) {

    /** Rows per SQLite table name, empty tables omitted — what the screen reports after a run. */
    fun rowsPerTable(): Map<String, Int> = mapOf(
        "profile" to profile.size,
        "body_measurement" to bodyMeasurement.size,
        "activity_session" to activitySession.size,
        "activity_source_record" to activitySourceRecord.size,
        "activity_stream" to activityStream.size,
        "activity_lap" to activityLap.size,
        "daily_health_summary" to dailyHealthSummary.size,
        "sleep_session" to sleepSession.size,
        "sync_state" to syncState.size,
        "calendar_event" to calendarEvent.size,
        "event_override" to eventOverride.size,
        "training_plan" to trainingPlan.size,
        "planned_session" to plannedSession.size,
        "suggestion_batch" to suggestionBatch.size,
        "suggested_session" to suggestedSession.size,
        "goal" to goal.size,
        "ingredient" to ingredient.size,
        "meal_template" to mealTemplate.size,
        "meal_template_item" to mealTemplateItem.size,
        "meal_log" to mealLog.size,
        "meal_log_item" to mealLogItem.size,
        "nutrition_target_snapshot" to nutritionTargetSnapshot.size,
        "water_log" to waterLog.size,
        "daily_load" to dailyLoad.size,
        "running_best" to runningBest.size,
        "ride_best" to rideBest.size,
        "import_record" to importRecord.size,
        "cycle_entry" to cycleEntry.size,
        "strength_workout" to strengthWorkout.size,
        "strength_workout_exercise" to strengthWorkoutExercise.size,
        "strength_set_log" to strengthSetLog.size,
        "exercise_progress" to exerciseProgress.size,
        "user_exercise" to userExercise.size,
        "exercise_alias" to exerciseAlias.size,
        "share_link" to shareLink.size,
        "share_config" to shareConfig.size,
        "ai_config" to aiConfig.size,
        "ai_link" to aiLink.size,
        "ai_change" to aiChange.size,
        "daily_wellness" to dailyWellness.size,
        "training_override" to trainingOverride.size,
        "gear_item" to gearItem.size,
        "body_circumference" to bodyCircumference.size,
        "cycle_daily_log" to cycleDailyLog.size,
    ).filterValues { it > 0 }

    val totalRows: Int get() = rowsPerTable().values.sum()

    companion object {
        /**
         * Must track `@Database(version = …)` of `MyHealthDatabase`. It stood at 3 while the
         * database moved to 4 (the "undo import" column) — a pre-existing drift corrected with
         * the P12 bump to 5. P14.1 raises it to **6** (zones + the three strength tables), so a
         * 0.4.0 export declares 6 and an older app refuses it, which is exactly the guarantee the
         * field exists for. P16.1 raises it to **7** ("my equipment", the set-log feedback and
         * `exercise_progress`). P24 raises it to **9** (`meal_template.servings`; an older file
         * decodes with the entity's default of one serving).
         * P26 raises it to **12** (`user_exercise`, `exercise_alias`, the video columns of
         * `strength_workout` and `strength_workout_exercise`; an older file has none of them).
         * P27 raises it to **13** (`share_link`, `share_config`; an older file has neither).
         * P28 raises it to **14** (`ai_config`, `ai_link`, `ai_change`; an older file has none).
         * P29 raises it to **15** (`profile.equipmentWeightsJson`, `strength_workout.place`; an
         * older file decodes with no weights and every workout at the gym).
         * P32 raises it to **20** (no new table; an older file's rowing activities move from the
         * `OTHER` group to `ROW` on import, see [withRowingGroup]).
         */
        const val CURRENT_SCHEMA_VERSION: Int = 20
    }
}

/**
 * P32: a backup from before the `ROW` group stores rowing activities under `OTHER`. Their group and
 * dedupe bucket are derived from the sport again, as migration 19 → 20 does for the live database.
 */
internal fun BackupFile.withRowingGroup(): BackupFile = copy(
    activitySession = activitySession.map { row ->
        if (row.sportType != SportType.ROWING || row.sportGroup == SportGroup.ROW) {
            row
        } else {
            row.copy(
                sportGroup = SportGroup.ROW,
                dedupeBucket = DedupeKey.of(SportGroup.ROW, row.startAtMillis),
            )
        }
    },
)
