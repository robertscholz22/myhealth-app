package com.myhealth.di

import com.myhealth.data.repository.StrengthWorkoutSeeder
import com.myhealth.data.time.PlatformClock
import com.myhealth.domain.repository.ActivityImporter
import com.myhealth.domain.repository.ActivityRepository
import com.myhealth.domain.repository.BackupRepository
import com.myhealth.domain.repository.BodyCircumferenceRepository
import com.myhealth.domain.repository.BodyRepository
import com.myhealth.domain.repository.CalendarRepository
import com.myhealth.domain.repository.CycleDailyLogRepository
import com.myhealth.domain.repository.CycleRepository
import com.myhealth.domain.repository.GoalRepository
import com.myhealth.domain.repository.GearRepository
import com.myhealth.domain.repository.HealthRepository
import com.myhealth.domain.repository.ImportRepository
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.LoadRepository
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.repository.PlanRepository
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.domain.repository.RideBestRepository
import com.myhealth.domain.repository.RunningBestRepository
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.repository.StrengthRepository
import com.myhealth.domain.repository.SuggestionRepository
import com.myhealth.domain.repository.SyncStateRepository
import com.myhealth.domain.repository.TrainingOverrideRepository
import com.myhealth.domain.repository.WellnessRepository
import com.myhealth.sync.SyncScheduler
import com.myhealth.ui.camera.DraftStore
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Everything the screens take from the object graph (P20.3): the common UI only sees this
 * interface; `AppGraph` implements it on Android (and the iOS graph will in P22). Platform-only
 * members — the camera's ML Kit sources, `cacheDir` — stay on the platform graph.
 */
interface UiGraph {
    val clock: PlatformClock
    val settings: SettingsRepository
    val profileRepo: ProfileRepository
    val bodyRepo: BodyRepository
    val syncStateRepo: SyncStateRepository
    val healthRepo: HealthRepository
    val ingredientRepo: IngredientRepository
    val mealRepo: MealRepository
    val cycleRepo: CycleRepository
    val nutritionRepo: NutritionRepository
    val activityRepo: ActivityRepository
    val runningBestRepo: RunningBestRepository
    val rideBestRepo: RideBestRepository
    val currentBodyWeightKg: suspend () -> Double
    val strengthRepo: StrengthRepository

    /** P26: the owner's own exercises and learned names. */
    val userExerciseRepo: com.myhealth.domain.repository.UserExerciseRepository

    /** P27: the family library (share own content). */
    val shareRepo: com.myhealth.domain.repository.ShareRepository

    /** P28: AI planning through the relay (opt-in). */
    val aiPlanning: com.myhealth.domain.repository.AiPlanningRepository

    /** P26.4: one oEmbed title lookup per video link. */
    val videoTitleSource: com.myhealth.domain.repository.VideoTitleSource

    /** P26.5: done / undone without a watch recording, "Which workout was this?". */
    val videoSessions: com.myhealth.domain.repository.VideoSessions

    /** P26.7: a link shared into the app ("Share → MyHealth"), consumed by the nav host. */
    val pendingVideoLink: kotlinx.coroutines.flow.MutableStateFlow<com.myhealth.domain.engine.strength.video.VideoLink.Shared?>
    val strengthWorkoutSeeder: StrengthWorkoutSeeder
    val loadRepo: LoadRepository
    val goalRepo: GoalRepository
    val planRepo: PlanRepository
    val calendarRepo: CalendarRepository
    val suggestionRepo: SuggestionRepository
    val importRepo: ImportRepository
    val importService: ActivityImporter

    /** A file shared or opened into the app, waiting for the Import screen (P7.6). */
    val pendingImportUri: MutableStateFlow<String?>
    val backupRepo: BackupRepository
    val hcIntegration: HcIntegration

    /** Appointments from the device's calendars (v10). */
    val calendarImport: CalendarImport
    val draftStore: DraftStore
    val offLookup: OffLookup
    val syncScheduler: SyncScheduler
    /** Plan 05: daily subjective wellness check-ins, training overrides, and gear mileage. */
    val wellnessRepo: WellnessRepository
    val overrideRepo: TrainingOverrideRepository
    val gearRepo: GearRepository
    /** Plan 06: body circumferences & daily cycle symptom logs. */
    val bodyCircumferenceRepo: BodyCircumferenceRepository
    val cycleDailyLogRepo: CycleDailyLogRepository
    /** Plan 08: app version name shown in Settings › About & diagnostics. */
    val appVersion: String
}
