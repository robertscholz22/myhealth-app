package com.myhealth.domain.model

import com.myhealth.domain.util.epochDayDate
import com.myhealth.domain.util.yearsBetween
import com.myhealth.domain.util.UnitSystem
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong

/**
 * Mirrors the single-row `profile` table (PLAN §2.2.1), plus the computed helpers from §2.3.
 */
data class Profile(
    val id: Long = 1L,
    val displayName: String,
    val sex: Sex,
    val birthDay: Long,
    val heightCm: Double,
    val neatLevel: NeatLevel = NeatLevel.LIGHT_ACTIVE,
    val goalWeightKg: Double? = null,
    val goalPaceKgPerWeek: Double = 0.0,
    val restingHrManual: Int? = null,
    val maxHrManual: Int? = null,
    val fallbackWeightKg: Double? = null,
    val sleepTargetHours: Double = 8.0,
    val preferredSportsJson: String = "{}",
    val mobilityOnRestDays: Boolean = true,
    /** Manual FTP override in watts (P12); wins over every estimate when set. */
    val ftpWattsManual: Int? = null,
    /** The owner has an indoor trainer, so the planner may offer indoor rides (P12). */
    val indoorTrainerAvailable: Boolean = false,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /**
     * Manual heart-rate zone override (P14, DB v6): a JSON array of **four ascending bpm**
     * `[z2Start,z3Start,z4Start,z5Start]`. Null means the zones are derived (§3.9); an
     * implausible blob is ignored with `IMPLAUSIBLE_VALUE`, never rejected.
     */
    val hrZoneBoundsJson: String? = null,
    /** Anchors the Friel zone scheme when no manual bounds exist (P14, DB v6; §3.9). */
    val lactateThresholdHrManual: Int? = null,
    /**
     * "My equipment" (P16.1, DB v7): a JSON array of [Equipment] names, e.g.
     * `["BODYWEIGHT","DUMBBELL"]`. **`null` means everything** — the owner has not restricted
     * anything and every template stays byte-identical. Decoded with
     * `com.myhealth.domain.engine.strength.EquipmentSetCodec`, which ignores an unknown name
     * rather than rejecting the blob.
     */
    val availableEquipmentJson: String? = null,
    /**
     * "My weights" (P29, DB v15): the plates, bars, dumbbells and kettlebells per place, decoded
     * with `com.myhealth.domain.engine.strength.EquipmentWeightsCodec`. `null` = nothing entered,
     * every load keeps the fixed step.
     */
    val equipmentWeightsJson: String? = null,
    /**
     * P33 (DB v21): the day [goalWeightKg] and [goalPaceKgPerWeek] moved into a weight goal. Days
     * before it keep using the two fields, later days only the goals. `null` = not moved yet.
     */
    val weightGoalMovedDay: Long? = null,
) {
    /** Whole years of age on [on], from [birthDay] (epoch day). */
    fun ageYears(on: LocalDate): Int = yearsBetween(birthDay.epochDayDate(), on)

    /**
     * Tanaka estimate `208 - 0.7*age`, overridden by [maxHrManual] when the user supplied one.
     * The load engine (§3.2.1) additionally considers an observed max HR from recent activities —
     * that blending happens there, not here, since it needs activity history.
     */
    fun estimatedMaxHr(ageYears: Int): Int =
        maxHrManual ?: (208.0 - 0.7 * ageYears).roundToLong().toInt()

    /** Weight resolution ladder (§3.1.1), minus the fail-safe 75.0 kg and warnings — see the engine. */
    fun effectiveWeightKg(latest: BodyMeasurement?): Double =
        latest?.weightKg ?: fallbackWeightKg ?: goalWeightKg ?: 75.0
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Curated built-in Material 3 colour palettes users can pick in Settings (Light + Dark each). */
enum class AppColorScheme {
    FOREST_SAGE,
    NORDIC_OCEAN,
    WARM_TERRACOTTA,
    MIDNIGHT_INDIGO,
    COASTAL_MINT,
    GRAPHITE_MINIMAL,
    VELVET_LAVENDER,
    DUSTY_ROSE,
}

/** Domain projection of the DataStore-backed settings (P1.8); not a Room table. */
data class AppSettings(
    val sleepTargetHours: Double = 8.0,
    val includeTreadmillInPrs: Boolean = false,
    val mobilityOnRestDays: Boolean = true,
    val syncIntervalHours: Int = 6,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Selected built-in Material 3 colour palette (used when [useDynamicColor] is false). */
    val colorScheme: AppColorScheme = AppColorScheme.FOREST_SAGE,
    /**
     * Wallpaper-derived Material You colours instead of the app's own colour scheme (P8.6a).
     * Off by default so the chosen [colorScheme] applies consistently; dynamic colour is opt-in.
     */
    val useDynamicColor: Boolean = false,
    val allowDestructiveMigration: Boolean = false,
    val suggestionHorizonDays: Int = 7,
    val offUserAgentContact: String = "",
    /** P9 direct Garmin client toggle; false until that phase ships. */
    val garminDirectEnabled: Boolean = false,
    /** Drives the start destination (Onboarding vs Today) — see P1.9/P1.10. */
    val hasCompletedOnboarding: Boolean = false,
    /**
     * The menstrual-cycle tracker (P11.1). `false` by default because `AppSettings` knows nothing
     * about the profile: onboarding turns it on when `sex == FEMALE` is saved, and
     * `CycleRepository.isTrackingEnabled` ors it with `profile.sex == FEMALE` anyway, so a FEMALE
     * profile is tracked even if this flag was never written. `MALE`/`OTHER` opt in from Settings.
     */
    val cycleTrackingEnabled: Boolean = false,
    /**
     * Set when the calendar changes underneath an open `PROPOSED` suggestion batch (POLISH-8).
     * Training and the Today card then show a "Calendar changed — regenerate" hint. It lives here
     * rather than in `suggestion_batch.status` so the fix needs no schema migration.
     */
    val suggestionsStale: Boolean = false,
    /** The calendar import's `CalendarImportConfig` as JSON; empty until calendars are chosen. */
    val calendarImportJson: String = "",
    /**
     * Event ↔ activity link suggestions that are settled (POLISH-48, POLISH-25): dismissed by the
     * user or linked automatically once. Keys are `eventId|occurrenceDay|activityId`; a settled
     * suggestion is neither shown nor auto-linked again, also after an app restart.
     */
    val settledLinkKeys: Set<String> = emptySet(),
    /**
     * 0.10.3: which kinds of session the suggester may propose on period days ("During my period,
     * suggest" on the Cycle screen). Stored as the *excluded* kinds, so a kind added later is on.
     */
    val periodSessionKinds: Set<PeriodSessionKind> = PeriodSessionKind.ALL,
    /** P30: ticking a set on the session screen starts the rest countdown (Settings › Workout sessions). */
    val restTimerEnabled: Boolean = true,
    /** P30: the phone vibrates when that rest is over; only matters while [restTimerEnabled]. */
    val restTimerVibrates: Boolean = true,
    /** Plan 04: plays a short chime when a rest or hold timer ends. */
    val restTimerSound: Boolean = false,
    /** Plan 04: default rest between sets in seconds when a workout row does not specify one. */
    val defaultRestSec: Int = 90,
    /** Plan 04: increment in seconds for the "+15 s" rest button on SessionScreen. */
    val restStepSec: Int = 15,
    /** Plan 07: automatically upload edits to items the user shared with the family library. */
    val autoUploadSharedEdits: Boolean = false,
    /** Plan 08 Task 8.2: opt-in local notifications & smart reminders (all OFF by default). */
    val notificationsEnabled: Boolean = false,
    val mealReminderEnabled: Boolean = false,
    val mealReminderMinute: Int = 19 * 60 + 30,
    val weighInReminderEnabled: Boolean = false,
    val hydrationReminderEnabled: Boolean = false,
    val keyEventReminderEnabled: Boolean = false,
    val backupReminderEnabled: Boolean = false,
    /** Plan 08 Task 8.3: automatic backup schedule & last export timestamp. */
    val lastBackupAtMillis: Long? = null,
    /** 0 = Off, 7 = Weekly, 30 = Monthly. */
    val autoBackupIntervalDays: Int = 0,
    val autoBackupKeepCount: Int = 4,
    /** Plan 08 Task 8.4: opt-in Health Connect / Apple Health write-back (all OFF by default). */
    val writeBackNutrition: Boolean = false,
    val writeBackHydration: Boolean = false,
    val writeBackWeight: Boolean = false,
    val writeBackStrength: Boolean = false,
    /** Plan 08 Task 8.6: display-layer unit system (DB remains strictly SI/metric). */
    val unitSystem: UnitSystem = UnitSystem.METRIC,
)
