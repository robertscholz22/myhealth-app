package com.myhealth.ui.nav

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes (§4.1). Every destination of the finished app is declared here
 * from P0 on; screens that do not exist yet render a "Coming soon" placeholder.
 */

@Serializable data object TodayRoute
@Serializable data object CalendarRoute
@Serializable data class DayDetailRoute(val epochDay: Long)
@Serializable data object TrainingRoute
@Serializable data object SuggestionReviewRoute
@Serializable data class PlannedSessionEditRoute(val id: Long = -1, val epochDay: Long = -1)
/** P30: one planned session — its details, and its sets to tick off. [finish] opens Finish at once. */
@Serializable data class PlannedSessionRoute(val id: Long, val finish: Boolean = false)
@Serializable data object ActivitiesRoute
@Serializable data class ActivityDetailRoute(val id: Long)
@Serializable data object GearRoute
@Serializable data object NutritionRoute
@Serializable data object NutritionTrendsRoute
@Serializable data class NutritionLibraryRoute(val initialTab: Int = 0)
@Serializable data class NutritionDayRoute(val epochDay: Long)
@Serializable data class AddFoodRoute(val epochDay: Long, val slot: String)
@Serializable data object IngredientsRoute
@Serializable data class IngredientEditRoute(
    val id: Long = -1,
    val barcode: String? = null,
    val prefillName: String = "",
    val returnResult: Boolean = false,
)
@Serializable data class ScanRoute(val returnResult: Boolean = false)
@Serializable data class OcrReviewRoute(val returnResult: Boolean = false)
const val CREATED_INGREDIENT_KEY: String = "created_ingredient_id"
@Serializable data object MealTemplatesRoute
@Serializable data class MealTemplateEditRoute(val id: Long = -1, val returnResult: Boolean = false)
const val CREATED_TEMPLATE_KEY: String = "created_template_id"
@Serializable data class EventEditRoute(val id: Long = -1, val epochDay: Long = -1)
@Serializable data object BodyRoute
@Serializable data object SleepRoute
@Serializable data object LoadRoute
@Serializable data object InsightsRoute
@Serializable data object RunningPrsRoute
@Serializable data object GoalsRoute
@Serializable data class GoalDetailRoute(val id: Long)
@Serializable data class GoalEditRoute(val id: Long = -1, val type: String = "")
@Serializable data object SettingsRoute
@Serializable data object SettingsHubRoute
@Serializable data class SettingsSectionRoute(val section: String)
@Serializable data class HealthHubRoute(val initialTab: Int = 0)
@Serializable data object IntegrationsRoute
@Serializable data object CalendarImportRoute
@Serializable data object ShareLibraryRoute
@Serializable data object AiPlanningRoute

/** P29: Settings › My weights. */
@Serializable data object MyWeightsRoute
@Serializable data object ImportRoute
@Serializable data object BackupRoute
@Serializable data object OnboardingRoute
@Serializable data object GarminDirectRoute
@Serializable data object MoreRoute
@Serializable data object CycleRoute
@Serializable data object BikeRoute
@Serializable data object ZonesRoute
@Serializable data object WorkoutsRoute
@Serializable data class WorkoutEditRoute(val id: Long = -1, val returnResult: Boolean = false)
const val CREATED_WORKOUT_KEY: String = "created_workout_id"
@Serializable data object ExercisesRoute
@Serializable data class ExerciseDetailRoute(val exerciseId: String)

/** P26.2: own exercise editor; `id = ""` is a new one. With [returnResult] the saved id goes back
 * to the previous entry under [CREATED_EXERCISE_KEY] instead of opening its detail screen. */
@Serializable data class ExerciseEditRoute(
    val id: String = "",
    val prefillName: String = "",
    val returnResult: Boolean = false,
)

const val CREATED_EXERCISE_KEY: String = "createdExerciseId"

/** P26.4: new video workout (optionally from a share), or `workoutId` to check its exercises again. */
@Serializable data class VideoImportRoute(
    val workoutId: Long = -1,
    val url: String = "",
    val title: String = "",
)
