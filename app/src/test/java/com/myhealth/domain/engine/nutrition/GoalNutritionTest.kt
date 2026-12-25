package com.myhealth.domain.engine.nutrition

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.engine.nutrition.NutritionFixtures.TODAY
import com.myhealth.domain.engine.suggest.SuggestFixtures
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.Goal
import com.myhealth.domain.model.GoalStatus
import com.myhealth.domain.model.GoalType
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.Sex
import com.myhealth.domain.model.SportType
import org.junit.Test

/** P33: goals steer nutrition. The athlete is 80 kg / 180 cm, TDEE 2225 on a rest day. */
class GoalNutritionTest {

    private val day = TODAY.toEpochDays()

    private fun weightGoal(kg: Double, pace: Double? = null, inDays: Long? = null, priority: Int = 1) =
        SuggestFixtures.goal(
            id = 1L, type = GoalType.BODY_WEIGHT, targetWeightKg = kg,
            targetDay = inDays?.let { day + it }, priority = priority,
        ).copy(adjustsNutrition = true, weeklyPaceKg = pace)

    private val muscle = SuggestFixtures.goal(id = 2L, type = GoalType.BUILD_MUSCLE, targetValue = 2.0)
    private val lift = SuggestFixtures.goal(id = 3L, type = GoalType.STRENGTH_LIFT, targetValue = 100.0)
    private fun race(inDays: Long, isRace: Boolean = true) = SuggestFixtures.goal(
        id = 4L, targetDay = day + inDays, targetDistanceMeters = 10_000.0, targetTimeSec = 3000,
    ).copy(isRace = isRace)

    private fun goals(vararg goals: Goal, trains: Boolean = true, long: Boolean = false, average: Double? = 80.0) =
        GoalNutritionInput(day, goals.toList(), average, trains, long)

    private fun resolve(input: GoalNutritionInput) = GoalNutritionResolver.resolve(input, 80.0, 180.0)

    private fun target(
        goals: GoalNutritionInput?,
        dayType: DayType = DayType.REST,
        bodyFat: Double? = null,
        completed: Boolean = false,
    ): NutritionTarget = NutritionFixtures.engine().compute(
        NutritionFixtures.input(
            // Nothing in the profile, so every change below comes from the goals.
            profile = NutritionFixtures.profile(goalWeightKg = null),
            latestBodyFat = bodyFat?.let { NutritionFixtures.weight(bodyFatPercent = it) },
            dayType = dayType,
            goals = goals,
            completed = if (completed) listOf(NutritionFixtures.activity(durationMin = 60, activeEnergyKcal = 700.0)) else emptyList(),
        ),
    )

    // ---- pace ------------------------------------------------------------------------------------

    private fun plan(target: Double, inDays: Long? = null, pace: Double? = null, current: Double = 80.0) =
        WeightGoalPace.plan(current, target, 180.0, day, inDays?.let { day + it }, pace)

    @Test
    fun a_date_becomes_a_weekly_pace() {
        val p = plan(76.0, inDays = 70)
        assertThat(p.signedPaceKg).isWithin(1e-6).of(-0.4)
        assertThat(p.kcalPerDay).isWithin(0.5).of(-440.0)
        assertThat(p.limited).isFalse()
        assertThat(p.reachedDay).isEqualTo(day + 70)
    }

    @Test
    fun loss_is_limited_to_a_share_of_body_weight_and_gain_to_half_a_kilo() {
        val loss = plan(70.0, inDays = 14)
        assertThat(loss.signedPaceKg).isWithin(1e-6).of(-0.56)
        assertThat(loss.limited).isTrue()
        val gain = plan(85.0, pace = 0.9)
        assertThat(gain.signedPaceKg).isEqualTo(0.5)
        assertThat(gain.limited).isTrue()
    }

    @Test
    fun the_earliest_sensible_date_is_accepted_when_it_is_picked() {
        val earliest = plan(75.0, inDays = 7).reachedDay!! - day
        assertThat(plan(75.0, inDays = earliest).limited).isFalse()
    }

    @Test
    fun the_pace_wins_over_the_date_and_a_reached_or_passed_goal_holds() {
        assertThat(plan(76.0, inDays = 70, pace = 0.2).signedPaceKg).isEqualTo(-0.2)
        assertThat(plan(79.6, pace = 0.4).status).isEqualTo(WeightGoalPace.Status.AT_GOAL)
        assertThat(plan(75.0, inDays = -1).status).isEqualTo(WeightGoalPace.Status.DATE_PASSED)
        assertThat(plan(75.0).status).isEqualTo(WeightGoalPace.Status.NO_PACE)
        assertThat(plan(75.0, pace = 0.0).kcalPerDay).isEqualTo(0.0)
    }

    @Test
    fun no_deficit_towards_an_underweight_target_but_gaining_towards_one_is_fine() {
        assertThat(plan(59.0, pace = 0.4).status).isEqualTo(WeightGoalPace.Status.UNDERWEIGHT_TARGET)
        assertThat(plan(59.0, pace = 0.4, current = 55.0).signedPaceKg).isEqualTo(0.4)
    }

    // ---- which goal decides what -------------------------------------------------------------------

    @Test
    fun a_goal_that_only_tracks_changes_nothing() {
        val r = resolve(goals(weightGoal(75.0, pace = 0.4).copy(adjustsNutrition = false)))
        assertThat(r.deltaKcal).isEqualTo(0.0)
        assertThat(r.targetWeightKg).isNull()
        assertThat(r.note).isNull()
    }

    @Test
    fun the_primary_weight_goal_decides() {
        val r = resolve(goals(weightGoal(75.0, pace = 0.4, priority = 2), weightGoal(84.0, pace = 0.2, priority = 1)))
        assertThat(r.targetWeightKg).isEqualTo(84.0)
        assertThat(r.deltaKcal).isGreaterThan(0.0)
    }

    @Test
    fun the_average_weight_sets_the_pace_not_one_reading() {
        assertThat(resolve(goals(weightGoal(80.0, pace = 0.4), average = 82.0)).deltaKcal).isLessThan(0.0)
        assertThat(resolve(goals(weightGoal(80.0, pace = 0.4), average = 80.2)).deltaKcal).isEqualTo(0.0)
    }

    @Test
    fun build_muscle_adds_calories_only_with_strength_training() {
        val on = resolve(goals(muscle))
        assertThat(on.deltaKcal).isEqualTo(200.0)
        assertThat(on.proteinMinGPerKg).isEqualTo(1.8)
        val off = resolve(goals(muscle, trains = false))
        assertThat(off.deltaKcal).isEqualTo(0.0)
        assertThat(off.proteinMinGPerKg).isEqualTo(1.8)
        assertThat(off.note).contains("plan 2 strength sessions")
    }

    @Test
    fun losing_weight_while_building_muscle_is_a_small_deficit_with_more_protein() {
        val r = resolve(goals(weightGoal(75.0, pace = 0.5), muscle))
        assertThat(r.deltaKcal).isEqualTo(-300.0)
        assertThat(r.proteinMinGPerKg).isEqualTo(2.0)
        assertThat(resolve(goals(weightGoal(75.0, pace = 0.2), muscle)).deltaKcal).isWithin(0.5).of(-220.0)
    }

    @Test
    fun a_lift_goal_only_raises_the_protein() {
        val r = resolve(goals(lift))
        assertThat(r.deltaKcal).isEqualTo(0.0)
        assertThat(r.proteinMinGPerKg).isEqualTo(1.8)
    }

    @Test
    fun a_race_pauses_the_deficit_for_two_weeks_but_a_deadline_does_not() {
        val lose = weightGoal(75.0, pace = 0.4)
        assertThat(resolve(goals(lose, race(14))).deltaKcal).isEqualTo(0.0)
        assertThat(resolve(goals(lose, race(15))).deltaKcal).isLessThan(0.0)
        assertThat(resolve(goals(lose, race(10, isRace = false))).deltaKcal).isLessThan(0.0)
        assertThat(resolve(goals(lose, race(-1))).deltaKcal).isLessThan(0.0)
        assertThat(resolve(goals(weightGoal(84.0, pace = 0.2), race(10))).deltaKcal).isGreaterThan(0.0)
    }

    @Test
    fun goals_count_from_their_creation_until_they_end() {
        val dayMs = 86_400_000L
        val toDay = { millis: Long -> millis / dayMs }
        val active = muscle.copy(createdAtMillis = day * dayMs)
        assertThat(GoalNutritionResolver.goalsOn(listOf(active), day - 1, toDay)).isEmpty()
        assertThat(GoalNutritionResolver.goalsOn(listOf(active), day, toDay)).hasSize(1)
        val ended = active.copy(status = GoalStatus.ABANDONED, updatedAtMillis = (day + 3) * dayMs)
        assertThat(GoalNutritionResolver.goalsOn(listOf(ended), day + 2, toDay)).hasSize(1)
        assertThat(GoalNutritionResolver.goalsOn(listOf(ended), day + 3, toDay)).isEmpty()
        val raced = race(3).copy(createdAtMillis = 0L, status = GoalStatus.ACHIEVED, updatedAtMillis = (day + 3) * dayMs)
        assertThat(GoalNutritionResolver.goalsOn(listOf(raced), day + 3, toDay)).hasSize(1)
        assertThat(GoalNutritionResolver.goalsOn(listOf(raced), day + 4, toDay)).isEmpty()
    }

    // ---- the day's target -------------------------------------------------------------------------

    @Test
    fun no_goals_give_the_same_target_as_before() {
        val before = target(null)
        val after = target(goals())
        assertThat(after.copy(explanation = before.explanation)).isEqualTo(before)
        assertThat(after.goalNote).isNull()
    }

    @Test
    fun a_weight_goal_gives_the_same_target_as_the_profile_setting_it_replaces() {
        val old = NutritionFixtures.engine().compute(
            NutritionFixtures.input(profile = NutritionFixtures.profile(goalWeightKg = 75.0, goalPaceKgPerWeek = 0.4)),
        )
        val new = target(goals(weightGoal(75.0, pace = 0.4)))
        assertThat(new.kcal).isEqualTo(old.kcal)
        assertThat(new.proteinG).isEqualTo(old.proteinG)
        // TDEE 2225, 1.2 x BMR = 2136: the floor leaves about 85 of the 440 kcal, and the card says so.
        assertThat(new.goalNote).isEqualTo("Lose weight: -80 kcal (safety floor)")
        val trained = target(goals(weightGoal(75.0, pace = 0.3)), dayType = DayType.TRAINING, completed = true)
        assertThat(trained.goalNote).isEqualTo("Lose weight: -330 kcal")
    }

    @Test
    fun a_match_day_never_diets_and_says_so() {
        val t = target(goals(weightGoal(75.0, pace = 0.4)), dayType = DayType.MATCH_DAY)
        assertThat(t.goalNote).isEqualTo("No deficit today")
        assertThat(t.kcal).isAtLeast(t.tdeeKcal - 10)
    }

    @Test
    fun a_race_goal_raises_the_carbs_on_hard_and_long_days_only() {
        val hard = target(goals(race(60)), dayType = DayType.HARD_TRAINING, completed = true)
        val hardWithout = target(goals(), dayType = DayType.HARD_TRAINING, completed = true)
        assertThat(hard.carbsG).isGreaterThan(hardWithout.carbsG)
        assertThat(target(goals(race(60))).carbsG).isEqualTo(target(goals()).carbsG)
    }

    @Test
    fun a_known_body_fat_lets_a_rest_day_cut_more_than_the_general_floor() {
        // 17.6 % of 80 kg: 65.9 kg fat-free, so 1980 kcal stay; 1.2 x BMR (1794) would keep 2150.
        val known = target(goals(weightGoal(75.0, pace = 0.4)), bodyFat = 17.6)
        assertThat(known.kcal).isEqualTo(1980)
        assertThat(known.goalNote).isEqualTo("Lose weight: -260 kcal (safety floor)")
        // Without one, and without a deficit, the general floor stays.
        assertThat(target(goals(weightGoal(75.0, pace = 0.4))).kcal).isEqualTo(2140)
        // Very high body fat: never below the resting burn.
        val high = target(goals(weightGoal(75.0, pace = 0.56)), bodyFat = 40.0)
        assertThat(high.kcal).isAtLeast(high.bmrKcal - 10)
    }

    @Test
    fun a_deficit_leaves_enough_energy_for_the_body() {
        // 10 % fat of 80 kg = 72 kg fat-free: 2160 kcal has to stay, whatever the pace asks for.
        val lean = target(goals(weightGoal(75.0, pace = 0.56)), bodyFat = 10.0)
        assertThat(lean.kcal).isAtLeast(2160)
        assertThat(lean.kcal).isAtMost(lean.tdeeKcal + 10)
        assertThat(target(goals(weightGoal(75.0, pace = 0.56)), bodyFat = 30.0).kcal).isLessThan(2160)
    }
}
