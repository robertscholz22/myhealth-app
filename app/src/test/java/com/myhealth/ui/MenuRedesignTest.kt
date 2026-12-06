package com.myhealth.ui

import com.google.common.truth.Truth.assertThat
import com.myhealth.ui.health.HealthHubTab
import com.myhealth.ui.nav.ActivitiesRoute
import com.myhealth.ui.nav.BodyRoute
import com.myhealth.ui.nav.BottomDestination
import com.myhealth.ui.nav.IngredientsRoute
import com.myhealth.ui.nav.LoadRoute
import com.myhealth.ui.nav.MealTemplatesRoute
import com.myhealth.ui.nav.SleepRoute
import com.myhealth.ui.nav.WorkoutsRoute
import com.myhealth.ui.settings.SettingsSectionFilter
import com.myhealth.ui.settings.settingsHubSections
import org.junit.Test

/** Unit tests for the 5-tab + Settings Hub navigation redesign. */
class MenuRedesignTest {

    @Test
    fun bottomBar_hasFiveCoreDomainTabs_withoutMore() {
        assertThat(BottomDestination.entries).containsExactly(
            BottomDestination.TODAY,
            BottomDestination.NUTRITION,
            BottomDestination.TRAINING,
            BottomDestination.HEALTH,
            BottomDestination.CALENDAR,
        ).inOrder()
    }

    @Test
    fun settingsHub_hasFourSectionsAndTenPureSetupEntries() {
        val androidSections = settingsHubSections(isApple = false)
        val iosSections = settingsHubSections(isApple = true)

        assertThat(androidSections).hasSize(4)
        assertThat(iosSections).hasSize(4)

        val entries = androidSections.flatMap { it.entries }
        assertThat(entries).hasSize(10)
        assertThat(entries.map { it.route }.distinct()).hasSize(entries.size)

        // Daily trackers & libraries must NOT live in Settings Hub anymore.
        val routes = entries.map { it.route }.toSet()
        assertThat(routes).doesNotContain(ActivitiesRoute)
        assertThat(routes).doesNotContain(WorkoutsRoute)
        assertThat(routes).doesNotContain(BodyRoute)
        assertThat(routes).doesNotContain(SleepRoute)
        assertThat(routes).doesNotContain(LoadRoute)
        assertThat(routes).doesNotContain(IngredientsRoute)
        assertThat(routes).doesNotContain(MealTemplatesRoute)
    }

    @Test
    fun settingsSectionFilter_parsesKnownSectionsAndDefaultsToAll() {
        assertThat(SettingsSectionFilter.fromNameOrAll("PROFILE")).isEqualTo(SettingsSectionFilter.PROFILE)
        assertThat(SettingsSectionFilter.fromNameOrAll("equipment")).isEqualTo(SettingsSectionFilter.EQUIPMENT)
        assertThat(SettingsSectionFilter.fromNameOrAll("PREFERENCES")).isEqualTo(SettingsSectionFilter.PREFERENCES)
        assertThat(SettingsSectionFilter.fromNameOrAll("ADVANCED")).isEqualTo(SettingsSectionFilter.ADVANCED)
        assertThat(SettingsSectionFilter.fromNameOrAll("unknown")).isEqualTo(SettingsSectionFilter.ALL)
        assertThat(SettingsSectionFilter.fromNameOrAll(null)).isEqualTo(SettingsSectionFilter.ALL)
    }

    @Test
    fun healthHubTabs_coverAllFiveHealthViewsInOrder() {
        assertThat(HealthHubTab.entries).containsExactly(
            HealthHubTab.RECOVERY,
            HealthHubTab.SLEEP,
            HealthHubTab.BODY,
            HealthHubTab.INSIGHTS,
            HealthHubTab.CYCLE,
        ).inOrder()
    }
}
