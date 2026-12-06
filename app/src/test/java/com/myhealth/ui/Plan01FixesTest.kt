package com.myhealth.ui

import com.google.common.truth.Truth.assertThat
import com.myhealth.data.backup.AppSettingsBackup
import com.myhealth.data.ocr.OcrErrorCodes
import com.myhealth.di.ScanMessages
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.DayType
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.NutritionTarget
import com.myhealth.domain.model.ThemeMode
import com.myhealth.domain.util.AppError
import com.myhealth.ui.calendar.secondaryNutrientRows
import com.myhealth.ui.nutrition.isOverEnergyTarget
import com.myhealth.ui.nutrition.quantityDecimals
import com.myhealth.ui.today.lastSyncedLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Unit tests for Plan 01 (P0 trust, bug fixes & surfacing built capabilities). */
class Plan01FixesTest {

    private val originalLocale: Locale = Locale.getDefault()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun p01_lastSyncedLabel_shows_yesterday_and_older_dates() {
        val zone = TimeZone.UTC
        val sep12 = LocalDate(2026, 9, 12).toEpochDays()
        val sameDay = LocalDateTime.of(2026, 9, 12, 14, 5).toInstant(ZoneOffset.UTC).toEpochMilli()
        val yesterday = LocalDateTime.of(2026, 9, 11, 9, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val older = LocalDateTime.of(2026, 9, 8, 18, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        assertThat(lastSyncedLabel(sameDay, zone, sep12)).isEqualTo("Last synced 14:05")
        assertThat(lastSyncedLabel(yesterday, zone, sep12)).isEqualTo("Last synced yesterday 09:30")
        assertThat(lastSyncedLabel(older, zone, sep12)).isEqualTo("Last synced 8 Sep, 18:00")
    }

    @Test
    fun p01_quantityDecimals_preserves_fractional_quantities() {
        assertThat(quantityDecimals(null)).isEqualTo(0)
        assertThat(quantityDecimals(100.0)).isEqualTo(0)
        assertThat(quantityDecimals(0.5)).isEqualTo(1)
        assertThat(quantityDecimals(1.5)).isEqualTo(1)
        assertThat(quantityDecimals(1.25)).isEqualTo(2)
    }

    @Test
    fun p01_secondaryNutrientRows_computes_caps_and_exceeded_flags() {
        val target = NutritionTarget(
            day = 20_000L,
            kcal = 2200,
            proteinG = 150,
            carbsG = 250,
            fatG = 70,
            fiberG = 30,
            sugarCapG = 50,
            satFatCapG = 20,
            saltG = 5.0,
            waterMl = 2800,
            bmrKcal = 1700,
            tdeeKcal = 2400,
            dayType = DayType.TRAINING,
            explanation = "",
            warnings = emptyList(),
            inputsHash = "",
            computedAtMillis = 0L,
        )
        val intake = MacroTotals(
            kcal = 2350.0,
            proteinG = 140.0,
            carbsG = 260.0,
            fatG = 75.0,
            fiberG = 34.0,
            sugarG = 62.0,
            satFatG = 18.0,
            saltG = 6.2,
        )

        assertThat(isOverEnergyTarget(target, intake)).isTrue()
        val rows = secondaryNutrientRows(target, intake)
        assertThat(rows.map { it.label }).containsExactly("Fiber", "Sugar", "Sat. fat", "Salt").inOrder()
        assertThat(rows[0].exceeded).isFalse() // Fiber is a minimum target, not a cap
        assertThat(rows[1].exceeded).isTrue() // Sugar 62 > 50
        assertThat(rows[2].exceeded).isFalse() // Sat fat 18 <= 20
        assertThat(rows[3].exceeded).isTrue() // Salt 6.2 > 5.0
        assertThat(rows[3].valueLabel).isEqualTo("6.2 / 5.0 g")
    }

    @Test
    fun p01_scanMessages_distinguishes_barcode_vs_text_model_downloading() {
        val err = AppError.Network(code = OcrErrorCodes.MODEL_NOT_READY, cause = null)
        assertThat(ScanMessages.of(err, isBarcode = false)).contains("Text recognition")
        assertThat(ScanMessages.of(err, isBarcode = true)).contains("Barcode scanner")
    }

    @Test
    fun p01_appSettingsBackup_roundTrips_preferences_without_clobbering_internal_flags() {
        val original = AppSettings(
            themeMode = ThemeMode.DARK,
            useDynamicColor = true,
            syncIntervalHours = 3,
            cycleTrackingEnabled = true,
            restTimerEnabled = false,
            restTimerVibrates = false,
            hasCompletedOnboarding = true,
            suggestionsStale = true,
            settledLinkKeys = setOf("1|2|3"),
        )
        val backup = AppSettingsBackup.from(original)
        val restored = backup.applyTo(AppSettings(hasCompletedOnboarding = false, settledLinkKeys = setOf("keep")))

        assertThat(restored.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(restored.useDynamicColor).isTrue()
        assertThat(restored.syncIntervalHours).isEqualTo(3)
        assertThat(restored.cycleTrackingEnabled).isTrue()
        assertThat(restored.restTimerEnabled).isFalse()
        assertThat(restored.settledLinkKeys).containsExactly("keep")
    }
}
