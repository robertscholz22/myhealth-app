package com.myhealth.ui

import com.google.common.truth.Truth.assertThat
import com.myhealth.domain.model.ActivitySource
import com.myhealth.domain.model.DailyHealthSummary
import com.myhealth.domain.model.MealSlot
import com.myhealth.ui.more.moreEntries
import com.myhealth.ui.more.moreSections
import com.myhealth.ui.nav.CycleRoute
import com.myhealth.ui.today.TodayUiState
import com.myhealth.ui.today.defaultSlotForMinuteOfDay
import org.junit.Test

/** Unit tests for Plan 02 (Today Command Center & Grouped Navigation). */
class Plan02TodayMoreTest {

    @Test
    fun p02_defaultSlotForMinuteOfDay_picks_natural_meal_slot() {
        assertThat(defaultSlotForMinuteOfDay(7 * 60 + 30)).isEqualTo(MealSlot.BREAKFAST)
        assertThat(defaultSlotForMinuteOfDay(12 * 60)).isEqualTo(MealSlot.LUNCH)
        assertThat(defaultSlotForMinuteOfDay(15 * 60 + 45)).isEqualTo(MealSlot.AFTERNOON_SNACK)
        assertThat(defaultSlotForMinuteOfDay(19 * 60)).isEqualTo(MealSlot.DINNER)
        assertThat(defaultSlotForMinuteOfDay(22 * 60)).isEqualTo(MealSlot.EVENING_SNACK)
    }

    @Test
    fun p02_todayUiState_hasVitals_activates_for_steps_or_water() {
        assertThat(TodayUiState().hasVitals).isFalse()
        assertThat(TodayUiState(waterMl = 250).hasVitals).isTrue()
        assertThat(
            TodayUiState(
                healthSummary = DailyHealthSummary(
                    day = 20_000L,
                    steps = 8_500,
                    activeEnergyKcal = null,
                    totalEnergyKcal = null,
                    distanceMeters = null,
                    floors = null,
                    restingHr = null,
                    hrvRmssdMs = null,
                    avgSpo2Percent = null,
                    avgRespiratoryRate = null,
                    vo2Max = null,
                    bodyBattery = null,
                    stressAvg = null,
                    trainingReadiness = null,
                    source = ActivitySource.HEALTH_CONNECT,
                    updatedAtMillis = 0L,
                ),
            ).hasVitals,
        ).isTrue()
    }

    @Test
    fun p02_moreSections_cover_every_destination_without_duplicates() {
        val withCycle = moreEntries(cycleTrackingEnabled = true)
        val withoutCycle = moreEntries(cycleTrackingEnabled = false)

        assertThat(moreSections(true)).hasSize(5)
        assertThat(withCycle.map { it.route }.distinct()).hasSize(withCycle.size)
        assertThat(withCycle.map { it.route }).contains(CycleRoute)
        assertThat(withoutCycle.map { it.route }).doesNotContain(CycleRoute)
        assertThat(withCycle.size).isEqualTo(withoutCycle.size + 1)
    }
}
