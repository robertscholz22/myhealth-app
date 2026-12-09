package com.myhealth.data.prefs

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.ThemeMode
import com.myhealth.domain.util.UnitSystem

/**
 * DataStore Preferences keys for [AppSettings] (PLAN P1.8). One key per field; defaults mirror
 * [AppSettings]'s own default constructor so there is a single source of truth for them.
 */
object SettingsKeys {
    val SLEEP_TARGET_HOURS = doublePreferencesKey("sleep_target_hours")
    val INCLUDE_TREADMILL_IN_PRS = booleanPreferencesKey("include_treadmill_in_prs")
    val MOBILITY_ON_REST_DAYS = booleanPreferencesKey("mobility_on_rest_days")
    val SYNC_INTERVAL_HOURS = intPreferencesKey("sync_interval_hours")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val COLOR_SCHEME = stringPreferencesKey("color_scheme")
    val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
    val ALLOW_DESTRUCTIVE_MIGRATION = booleanPreferencesKey("allow_destructive_migration")
    val SUGGESTION_HORIZON_DAYS = intPreferencesKey("suggestion_horizon_days")
    val OFF_USER_AGENT_CONTACT = stringPreferencesKey("off_user_agent_contact")
    val GARMIN_DIRECT_ENABLED = booleanPreferencesKey("garmin_direct_enabled")
    val SETTLED_LINK_KEYS = stringSetPreferencesKey("settled_link_keys")
    val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    val SUGGESTIONS_STALE = booleanPreferencesKey("suggestions_stale")
    val CYCLE_TRACKING_ENABLED = booleanPreferencesKey("cycle_tracking_enabled")
    val CALENDAR_IMPORT = stringPreferencesKey("calendar_import")
    /** The [com.myhealth.domain.model.PeriodSessionKind] names switched **off**; unknown names are ignored. */
    val PERIOD_EXCLUDED_KINDS = stringSetPreferencesKey("period_excluded_kinds")
    val REST_TIMER_ENABLED = booleanPreferencesKey("rest_timer_enabled")
    val REST_TIMER_VIBRATES = booleanPreferencesKey("rest_timer_vibrates")
    val REST_TIMER_SOUND = booleanPreferencesKey("rest_timer_sound")
    val DEFAULT_REST_SEC = intPreferencesKey("default_rest_sec")
    val REST_STEP_SEC = intPreferencesKey("rest_step_sec")
    val AUTO_UPLOAD_SHARED_EDITS = booleanPreferencesKey("auto_upload_shared_edits")
    val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
    val MEAL_REMINDER_ENABLED = booleanPreferencesKey("meal_reminder_enabled")
    val MEAL_REMINDER_MINUTE = intPreferencesKey("meal_reminder_minute")
    val WEIGH_IN_REMINDER_ENABLED = booleanPreferencesKey("weigh_in_reminder_enabled")
    val HYDRATION_REMINDER_ENABLED = booleanPreferencesKey("hydration_reminder_enabled")
    val KEY_EVENT_REMINDER_ENABLED = booleanPreferencesKey("key_event_reminder_enabled")
    val BACKUP_REMINDER_ENABLED = booleanPreferencesKey("backup_reminder_enabled")
    val LAST_BACKUP_AT_MILLIS = longPreferencesKey("last_backup_at_millis")
    val AUTO_BACKUP_INTERVAL_DAYS = intPreferencesKey("auto_backup_interval_days")
    val AUTO_BACKUP_KEEP_COUNT = intPreferencesKey("auto_backup_keep_count")
    val WRITE_BACK_NUTRITION = booleanPreferencesKey("write_back_nutrition")
    val WRITE_BACK_HYDRATION = booleanPreferencesKey("write_back_hydration")
    val WRITE_BACK_WEIGHT = booleanPreferencesKey("write_back_weight")
    val WRITE_BACK_STRENGTH = booleanPreferencesKey("write_back_strength")
    val UNIT_SYSTEM = stringPreferencesKey("unit_system")

    /** Single source of truth for every key's default — reuses [AppSettings]'s own defaults. */
    val Defaults = AppSettings()

    /** [ThemeMode] as read from [THEME_MODE]; unknown/missing values fall back to [Defaults]. */
    fun themeModeOf(raw: String?): ThemeMode =
        raw?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: Defaults.themeMode

    /** [AppColorScheme] as read from [COLOR_SCHEME]; unknown/missing values fall back to [Defaults]. */
    fun colorSchemeOf(raw: String?): AppColorScheme =
        raw?.let { name -> AppColorScheme.entries.firstOrNull { it.name == name } } ?: Defaults.colorScheme

    fun unitSystemOf(raw: String?): UnitSystem =
        raw?.let { name -> UnitSystem.entries.firstOrNull { it.name == name } } ?: Defaults.unitSystem
}
