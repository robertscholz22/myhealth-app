package com.myhealth.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.PeriodSessionKind
import com.myhealth.domain.model.ThemeMode
import com.myhealth.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * [SettingsRepository] backed by `androidx.datastore.preferences` (PLAN P1.8).
 *
 * [settings] never fails: DataStore's own `Flow` already recovers from a corrupt file to
 * [emptyPreferences] (which this class then reads back as [SettingsKeys.Defaults]), so no
 * `catch`/fallback is needed here.
 *
 * P20.2: shared code; each platform hands in its DataStore (Android keeps the `settings` file of
 * `preferencesDataStore`, iOS one in the app's documents).
 */
class DataStoreSettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsRepository {
    private val defaults = SettingsKeys.Defaults

    override val settings: Flow<AppSettings> = dataStore.data.map { prefs -> prefs.toAppSettings() }

    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        sleepTargetHours = this[SettingsKeys.SLEEP_TARGET_HOURS] ?: defaults.sleepTargetHours,
        includeTreadmillInPrs = this[SettingsKeys.INCLUDE_TREADMILL_IN_PRS] ?: defaults.includeTreadmillInPrs,
        mobilityOnRestDays = this[SettingsKeys.MOBILITY_ON_REST_DAYS] ?: defaults.mobilityOnRestDays,
        syncIntervalHours = this[SettingsKeys.SYNC_INTERVAL_HOURS] ?: defaults.syncIntervalHours,
        themeMode = SettingsKeys.themeModeOf(this[SettingsKeys.THEME_MODE]),
        colorScheme = SettingsKeys.colorSchemeOf(this[SettingsKeys.COLOR_SCHEME]),
        useDynamicColor = this[SettingsKeys.USE_DYNAMIC_COLOR] ?: defaults.useDynamicColor,
        allowDestructiveMigration = this[SettingsKeys.ALLOW_DESTRUCTIVE_MIGRATION]
            ?: defaults.allowDestructiveMigration,
        suggestionHorizonDays = this[SettingsKeys.SUGGESTION_HORIZON_DAYS] ?: defaults.suggestionHorizonDays,
        offUserAgentContact = this[SettingsKeys.OFF_USER_AGENT_CONTACT] ?: defaults.offUserAgentContact,
        garminDirectEnabled = this[SettingsKeys.GARMIN_DIRECT_ENABLED] ?: defaults.garminDirectEnabled,
        hasCompletedOnboarding = this[SettingsKeys.HAS_COMPLETED_ONBOARDING] ?: defaults.hasCompletedOnboarding,
        suggestionsStale = this[SettingsKeys.SUGGESTIONS_STALE] ?: defaults.suggestionsStale,
        cycleTrackingEnabled = this[SettingsKeys.CYCLE_TRACKING_ENABLED] ?: defaults.cycleTrackingEnabled,
        settledLinkKeys = this[SettingsKeys.SETTLED_LINK_KEYS].orEmpty(),
        calendarImportJson = this[SettingsKeys.CALENDAR_IMPORT] ?: defaults.calendarImportJson,
        periodSessionKinds = this[SettingsKeys.PERIOD_EXCLUDED_KINDS].orEmpty().let { off ->
            PeriodSessionKind.ALL.filterTo(mutableSetOf()) { it.name !in off }
        },
        restTimerEnabled = this[SettingsKeys.REST_TIMER_ENABLED] ?: defaults.restTimerEnabled,
        restTimerVibrates = this[SettingsKeys.REST_TIMER_VIBRATES] ?: defaults.restTimerVibrates,
        restTimerSound = this[SettingsKeys.REST_TIMER_SOUND] ?: defaults.restTimerSound,
        defaultRestSec = this[SettingsKeys.DEFAULT_REST_SEC] ?: defaults.defaultRestSec,
        restStepSec = this[SettingsKeys.REST_STEP_SEC] ?: defaults.restStepSec,
        autoUploadSharedEdits = this[SettingsKeys.AUTO_UPLOAD_SHARED_EDITS] ?: defaults.autoUploadSharedEdits,
        notificationsEnabled = this[SettingsKeys.NOTIFICATIONS_ENABLED] ?: defaults.notificationsEnabled,
        mealReminderEnabled = this[SettingsKeys.MEAL_REMINDER_ENABLED] ?: defaults.mealReminderEnabled,
        mealReminderMinute = this[SettingsKeys.MEAL_REMINDER_MINUTE] ?: defaults.mealReminderMinute,
        weighInReminderEnabled = this[SettingsKeys.WEIGH_IN_REMINDER_ENABLED] ?: defaults.weighInReminderEnabled,
        hydrationReminderEnabled = this[SettingsKeys.HYDRATION_REMINDER_ENABLED] ?: defaults.hydrationReminderEnabled,
        keyEventReminderEnabled = this[SettingsKeys.KEY_EVENT_REMINDER_ENABLED] ?: defaults.keyEventReminderEnabled,
        backupReminderEnabled = this[SettingsKeys.BACKUP_REMINDER_ENABLED] ?: defaults.backupReminderEnabled,
        lastBackupAtMillis = this[SettingsKeys.LAST_BACKUP_AT_MILLIS],
        autoBackupIntervalDays = this[SettingsKeys.AUTO_BACKUP_INTERVAL_DAYS] ?: defaults.autoBackupIntervalDays,
        autoBackupKeepCount = this[SettingsKeys.AUTO_BACKUP_KEEP_COUNT] ?: defaults.autoBackupKeepCount,
        writeBackNutrition = this[SettingsKeys.WRITE_BACK_NUTRITION] ?: defaults.writeBackNutrition,
        writeBackHydration = this[SettingsKeys.WRITE_BACK_HYDRATION] ?: defaults.writeBackHydration,
        writeBackWeight = this[SettingsKeys.WRITE_BACK_WEIGHT] ?: defaults.writeBackWeight,
        writeBackStrength = this[SettingsKeys.WRITE_BACK_STRENGTH] ?: defaults.writeBackStrength,
        unitSystem = SettingsKeys.unitSystemOf(this[SettingsKeys.UNIT_SYSTEM]),
    )

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val next = transform(prefs.toAppSettings())
            prefs[SettingsKeys.SLEEP_TARGET_HOURS] = next.sleepTargetHours
            prefs[SettingsKeys.INCLUDE_TREADMILL_IN_PRS] = next.includeTreadmillInPrs
            prefs[SettingsKeys.MOBILITY_ON_REST_DAYS] = next.mobilityOnRestDays
            prefs[SettingsKeys.SYNC_INTERVAL_HOURS] = next.syncIntervalHours
            prefs[SettingsKeys.THEME_MODE] = next.themeMode.name
            prefs[SettingsKeys.COLOR_SCHEME] = next.colorScheme.name
            prefs[SettingsKeys.USE_DYNAMIC_COLOR] = next.useDynamicColor
            prefs[SettingsKeys.ALLOW_DESTRUCTIVE_MIGRATION] = next.allowDestructiveMigration
            prefs[SettingsKeys.SUGGESTION_HORIZON_DAYS] = next.suggestionHorizonDays
            prefs[SettingsKeys.OFF_USER_AGENT_CONTACT] = next.offUserAgentContact
            prefs[SettingsKeys.GARMIN_DIRECT_ENABLED] = next.garminDirectEnabled
            prefs[SettingsKeys.HAS_COMPLETED_ONBOARDING] = next.hasCompletedOnboarding
            prefs[SettingsKeys.SUGGESTIONS_STALE] = next.suggestionsStale
            prefs[SettingsKeys.CYCLE_TRACKING_ENABLED] = next.cycleTrackingEnabled
            prefs[SettingsKeys.SETTLED_LINK_KEYS] = next.settledLinkKeys
            prefs[SettingsKeys.CALENDAR_IMPORT] = next.calendarImportJson
            prefs[SettingsKeys.PERIOD_EXCLUDED_KINDS] =
                (PeriodSessionKind.ALL - next.periodSessionKinds).mapTo(mutableSetOf()) { it.name }
            prefs[SettingsKeys.REST_TIMER_ENABLED] = next.restTimerEnabled
            prefs[SettingsKeys.REST_TIMER_VIBRATES] = next.restTimerVibrates
            prefs[SettingsKeys.REST_TIMER_SOUND] = next.restTimerSound
            prefs[SettingsKeys.DEFAULT_REST_SEC] = next.defaultRestSec
            prefs[SettingsKeys.REST_STEP_SEC] = next.restStepSec
            prefs[SettingsKeys.AUTO_UPLOAD_SHARED_EDITS] = next.autoUploadSharedEdits
            prefs[SettingsKeys.NOTIFICATIONS_ENABLED] = next.notificationsEnabled
            prefs[SettingsKeys.MEAL_REMINDER_ENABLED] = next.mealReminderEnabled
            prefs[SettingsKeys.MEAL_REMINDER_MINUTE] = next.mealReminderMinute
            prefs[SettingsKeys.WEIGH_IN_REMINDER_ENABLED] = next.weighInReminderEnabled
            prefs[SettingsKeys.HYDRATION_REMINDER_ENABLED] = next.hydrationReminderEnabled
            prefs[SettingsKeys.KEY_EVENT_REMINDER_ENABLED] = next.keyEventReminderEnabled
            prefs[SettingsKeys.BACKUP_REMINDER_ENABLED] = next.backupReminderEnabled
            if (next.lastBackupAtMillis != null) {
                prefs[SettingsKeys.LAST_BACKUP_AT_MILLIS] = next.lastBackupAtMillis
            } else {
                prefs.remove(SettingsKeys.LAST_BACKUP_AT_MILLIS)
            }
            prefs[SettingsKeys.AUTO_BACKUP_INTERVAL_DAYS] = next.autoBackupIntervalDays
            prefs[SettingsKeys.AUTO_BACKUP_KEEP_COUNT] = next.autoBackupKeepCount
            prefs[SettingsKeys.WRITE_BACK_NUTRITION] = next.writeBackNutrition
            prefs[SettingsKeys.WRITE_BACK_HYDRATION] = next.writeBackHydration
            prefs[SettingsKeys.WRITE_BACK_WEIGHT] = next.writeBackWeight
            prefs[SettingsKeys.WRITE_BACK_STRENGTH] = next.writeBackStrength
            prefs[SettingsKeys.UNIT_SYSTEM] = next.unitSystem.name
        }
    }

    override suspend fun setSleepTargetHours(hours: Double) = update { it.copy(sleepTargetHours = hours) }

    override suspend fun setIncludeTreadmillInPrs(value: Boolean) =
        update { it.copy(includeTreadmillInPrs = value) }

    override suspend fun setMobilityOnRestDays(value: Boolean) = update { it.copy(mobilityOnRestDays = value) }

    override suspend fun setSyncIntervalHours(hours: Int) = update { it.copy(syncIntervalHours = hours) }

    override suspend fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    override suspend fun setColorScheme(scheme: AppColorScheme) = update { it.copy(colorScheme = scheme) }

    override suspend fun setUseDynamicColor(value: Boolean) = update { it.copy(useDynamicColor = value) }

    override suspend fun setAllowDestructiveMigration(value: Boolean) =
        update { it.copy(allowDestructiveMigration = value) }

    override suspend fun setSuggestionHorizonDays(days: Int) = update { it.copy(suggestionHorizonDays = days) }

    override suspend fun setOffUserAgentContact(contact: String) =
        update { it.copy(offUserAgentContact = contact) }

    override suspend fun setGarminDirectEnabled(value: Boolean) = update { it.copy(garminDirectEnabled = value) }

    override suspend fun setHasCompletedOnboarding(value: Boolean) =
        update { it.copy(hasCompletedOnboarding = value) }

    override suspend fun setCycleTrackingEnabled(value: Boolean) =
        update { it.copy(cycleTrackingEnabled = value) }
}
