package com.myhealth.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myhealth.domain.model.AppColorScheme
import com.myhealth.domain.model.ThemeMode
import com.myhealth.resources.*
import com.myhealth.ui.common.PillSegmentedControl
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.theme.colorSchemeFor
import com.myhealth.ui.theme.isDarkTheme
import org.jetbrains.compose.resources.StringResource

/** Localized display name for each built-in [AppColorScheme]. */
fun AppColorScheme.labelRes(): StringResource = when (this) {
    AppColorScheme.FOREST_SAGE -> Res.string.color_scheme_forest_sage
    AppColorScheme.NORDIC_OCEAN -> Res.string.color_scheme_nordic_ocean
    AppColorScheme.WARM_TERRACOTTA -> Res.string.color_scheme_warm_terracotta
    AppColorScheme.MIDNIGHT_INDIGO -> Res.string.color_scheme_midnight_indigo
    AppColorScheme.COASTAL_MINT -> Res.string.color_scheme_coastal_mint
    AppColorScheme.GRAPHITE_MINIMAL -> Res.string.color_scheme_graphite_minimal
    AppColorScheme.VELVET_LAVENDER -> Res.string.color_scheme_velvet_lavender
    AppColorScheme.DUSTY_ROSE -> Res.string.color_scheme_dusty_rose
}

/**
 * Interactive Light/Dark/System segmented selector + 2×4 live colour-swatch grid for all 8
 * curated palettes. Tapping a swatch while Android dynamic colour is active switches dynamic
 * colour off and applies the selected palette immediately.
 */
@Composable
internal fun AppearancePicker(
    themeMode: ThemeMode,
    colorScheme: AppColorScheme,
    useDynamicColor: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onColorSchemeSelect: (AppColorScheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewDark = isDarkTheme(themeMode)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.settings_theme_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PillSegmentedControl(
            options = ThemeMode.entries,
            selected = themeMode,
            onSelect = onThemeModeChange,
            label = { mode ->
                when (mode) {
                    ThemeMode.SYSTEM -> stringResource(Res.string.settings_theme_mode_system)
                    ThemeMode.LIGHT -> stringResource(Res.string.settings_theme_mode_light)
                    ThemeMode.DARK -> stringResource(Res.string.settings_theme_mode_dark)
                }
            },
        )
        Text(
            text = stringResource(Res.string.settings_color_scheme_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (useDynamicColor) {
            Text(
                text = stringResource(Res.string.settings_color_scheme_dynamic_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val rows = AppColorScheme.entries.chunked(2)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (useDynamicColor) 0.65f else 1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            rows.forEach { rowSchemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowSchemes.forEach { scheme ->
                        ColorSchemeSwatchCard(
                            scheme = scheme,
                            darkPreview = previewDark,
                            selected = !useDynamicColor && scheme == colorScheme,
                            onClick = { onColorSchemeSelect(scheme) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSchemeSwatchCard(
    scheme: AppColorScheme,
    darkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = colorSchemeFor(scheme, darkPreview)
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    }
    Surface(
        modifier = modifier
            .testTag("color_scheme_${scheme.name.lowercase()}")
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .clip(RoundedCornerShape(7.dp)),
            ) {
                Box(Modifier.weight(1f).fillMaxHeight().background(palette.background))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (darkPreview) palette.surfaceContainer else palette.surfaceContainerLowest),
                )
                Box(Modifier.weight(1f).fillMaxHeight().background(palette.secondaryContainer))
                Box(Modifier.weight(1f).fillMaxHeight().background(palette.primary))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(scheme.labelRes()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
