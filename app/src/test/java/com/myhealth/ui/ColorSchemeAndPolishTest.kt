package com.myhealth.ui

import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import com.myhealth.data.backup.AppSettingsBackup
import com.myhealth.data.prefs.SettingsKeys
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.ThemeMode
import com.myhealth.ui.settings.labelRes
import com.myhealth.ui.theme.colorSchemeFor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

/** Unit tests for the 8 curated colour schemes, persistence keys, and backup round-trip. */
class ColorSchemeAndPolishTest {

    @Test
    fun allEightColorSchemes_produceDistinctLightAndDarkPalettes() {
        assertThat(AppColorScheme.entries).hasSize(8)

        val lightPrimaries = AppColorScheme.entries.map { colorSchemeFor(it, darkTheme = false).primary }
        val darkPrimaries = AppColorScheme.entries.map { colorSchemeFor(it, darkTheme = true).primary }
        assertThat(lightPrimaries.distinct()).hasSize(8)
        assertThat(darkPrimaries.distinct()).hasSize(8)

        AppColorScheme.entries.forEach { scheme ->
            val light = colorSchemeFor(scheme, darkTheme = false)
            val dark = colorSchemeFor(scheme, darkTheme = true)
            assertThat(light.background.luminance()).isGreaterThan(0.8f)
            assertThat(dark.background.luminance()).isLessThan(0.05f)
            assertThat(scheme.labelRes()).isNotNull()
        }
    }

    @Test
    fun settingsKeys_colorSchemeOf_parsesKnownAndFallsBackOnUnknown() {
        AppColorScheme.entries.forEach { scheme ->
            assertThat(SettingsKeys.colorSchemeOf(scheme.name)).isEqualTo(scheme)
        }
        assertThat(SettingsKeys.colorSchemeOf(null)).isEqualTo(AppColorScheme.FOREST_SAGE)
        assertThat(SettingsKeys.colorSchemeOf("UNKNOWN_SCHEME")).isEqualTo(AppColorScheme.FOREST_SAGE)
    }

    @Test
    fun backupSettings_roundTripsColorScheme_andDefaultsLegacyJson() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = AppSettings(
            themeMode = ThemeMode.DARK,
            colorScheme = AppColorScheme.VELVET_LAVENDER,
            useDynamicColor = false,
        )
        val encoded = json.encodeToString(AppSettingsBackup.from(original))
        val decoded = json.decodeFromString<AppSettingsBackup>(encoded)
        val restored = decoded.applyTo(AppSettings())

        assertThat(restored.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(restored.colorScheme).isEqualTo(AppColorScheme.VELVET_LAVENDER)

        // Legacy backup JSON without `colorScheme` must default safely to FOREST_SAGE.
        val legacy = json.decodeFromString<AppSettingsBackup>("""{"themeMode":"LIGHT"}""")
        assertThat(legacy.colorScheme).isEqualTo(AppColorScheme.FOREST_SAGE)
    }
}
