package com.myhealth.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.nutrition.GoalNutrition
import com.myhealth.domain.engine.nutrition.GoalNutritionInput
import com.myhealth.domain.engine.nutrition.GoalNutritionResolver
import com.myhealth.domain.engine.nutrition.NutritionDefaults
import com.myhealth.domain.engine.nutrition.WeightGoalPace
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.util.NumberFormat
import com.myhealth.resources.*
import com.myhealth.ui.common.NumberField
import kotlin.math.abs
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** P33: what the weight goal in the form would do to today's calories. */
data class WeightGoalPreview(
    val plan: WeightGoalPace.Plan,
    /** kcal per day after the other goals had their say (muscle limits, a race pauses it). */
    val kcalPerDay: Int,
    val paceKgPerWeek: Double,
    val details: List<String>,
    /** Another active weight goal comes first, so this one changes nothing. */
    val otherGoalWins: Boolean,
)

/** `null` while the draft has no target weight or no current weight is known. */
fun weightGoalPreview(
    draft: Goal,
    otherGoals: List<Goal>,
    currentKg: Double?,
    heightCm: Double,
    today: Long,
): WeightGoalPreview? {
    val target = draft.targetWeightKg?.takeIf { it > 0.0 && draft.type == GoalType.BODY_WEIGHT } ?: return null
    if (currentKg == null) return null
    val goals = otherGoals.filter { it.id != draft.id } + draft
    val effect: GoalNutrition = GoalNutritionResolver.resolve(
        GoalNutritionInput(today, goals, currentKg, trainsStrength = true, hasLongSession = false),
        weightKg = currentKg,
        heightCm = heightCm,
    )
    val wins = GoalNutritionResolver.weightGoal(goals)
    return WeightGoalPreview(
        plan = WeightGoalPace.plan(currentKg, target, heightCm, today, draft.targetDay, draft.weeklyPaceKg),
        kcalPerDay = NutritionDefaults.roundTo(effect.deltaKcal, NutritionDefaults.TARGET_STEP_KCAL).toInt(),
        paceKgPerWeek = effect.paceKgPerWeek,
        details = effect.details,
        otherGoalWins = wins != null && wins !== draft,
    )
}

/** The weight goal's own fields: by date or by pace, the calorie switch, and the preview. */
@Composable
internal fun WeightGoalNutritionFields(
    draft: GoalDraft,
    preview: WeightGoalPreview?,
    hasCurrentWeight: Boolean,
    paceError: String?,
    onChange: ((GoalDraft) -> GoalDraft) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !draft.usesPace,
            onClick = { onChange { it.copy(usesPace = false) } },
            label = { Text(stringResource(Res.string.goal_edit_weight_by_date)) },
        )
        FilterChip(
            selected = draft.usesPace,
            onClick = { onChange { it.copy(usesPace = true) } },
            label = { Text(stringResource(Res.string.goal_edit_weight_by_pace)) },
        )
    }
    if (draft.usesPace) {
        NumberField(
            label = stringResource(Res.string.goal_edit_weekly_pace_label),
            value = draft.weeklyPaceKg,
            onValueChange = { v -> onChange { it.copy(weeklyPaceKg = v) } },
            suffix = stringResource(Res.string.settings_unit_kg_per_week),
            decimals = 2,
            isError = paceError != null,
            supportingText = paceError,
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.goal_edit_adjust_calories_label))
            Hint(
                stringResource(
                    if (draft.adjustsNutrition) {
                        Res.string.goal_nutrition_weight_on
                    } else {
                        Res.string.goal_nutrition_weight_off
                    },
                ),
            )
        }
        Switch(
            checked = draft.adjustsNutrition,
            onCheckedChange = { value -> onChange { it.copy(adjustsNutrition = value) } },
            modifier = Modifier.testTag("goal-adjusts-nutrition"),
        )
    }
    if (!draft.adjustsNutrition) return
    if (!hasCurrentWeight) {
        Hint(stringResource(Res.string.goal_preview_no_weight))
        return
    }
    if (preview == null) return
    if (preview.otherGoalWins) {
        Hint(stringResource(Res.string.goal_preview_other_goal))
        return
    }
    when (preview.plan.status) {
        WeightGoalPace.Status.NO_PACE -> Hint(
            stringResource(if (draft.usesPace) Res.string.goal_preview_zero_pace else Res.string.goal_preview_set_date),
        )
        WeightGoalPace.Status.AT_GOAL -> Hint(stringResource(Res.string.goal_preview_at_goal))
        WeightGoalPace.Status.ACTIVE -> {
            if (preview.kcalPerDay != 0) {
                Text(
                    text = stringResource(
                        if (preview.kcalPerDay < 0) Res.string.goal_preview_less else Res.string.goal_preview_more,
                        NumberFormat.fixed(preview.paceKgPerWeek, 2),
                        abs(preview.kcalPerDay).toString(),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag("goal-weight-preview"),
                )
            }
            if (preview.kcalPerDay < 0) Hint(stringResource(Res.string.goal_preview_floor))
            val reached = preview.plan.reachedDay?.let { LocalDate.fromEpochDays(it) }
            if (reached != null && preview.plan.limited && !draft.usesPace) {
                Hint(stringResource(Res.string.goal_preview_date_too_soon, reached.toString()))
                TextButton(onClick = { onChange { it.copy(targetDay = reached) } }) {
                    Text(stringResource(Res.string.goal_preview_use_date, reached.toString()))
                }
            } else if (reached != null && draft.usesPace) {
                Hint(stringResource(Res.string.goal_preview_reached, reached.toString()))
            }
        }
        // The details below say why nothing is cut.
        WeightGoalPace.Status.DATE_PASSED, WeightGoalPace.Status.UNDERWEIGHT_TARGET -> Unit
    }
    preview.details.forEach { Hint(it) }
}

/** What a goal does to nutrition, for the goal form and the goal's page; `null` = nothing. */
@Composable
internal fun goalNutritionText(type: GoalType, isRace: Boolean, adjustsNutrition: Boolean): String? = when (type) {
    GoalType.BODY_WEIGHT -> stringResource(
        if (adjustsNutrition) Res.string.goal_nutrition_weight_on else Res.string.goal_nutrition_weight_off,
    )
    GoalType.BUILD_MUSCLE -> stringResource(Res.string.goal_nutrition_muscle)
    GoalType.STRENGTH_LIFT -> stringResource(Res.string.goal_nutrition_lift)
    GoalType.RACE_TIME, GoalType.BIKE_EVENT -> stringResource(
        if (isRace) Res.string.goal_nutrition_race else Res.string.goal_nutrition_deadline,
    )
    GoalType.CONSISTENCY, GoalType.SOCCER_AVAILABILITY, GoalType.BIKE_FTP, GoalType.BIKE_VOLUME -> null
}

@Composable
internal fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
