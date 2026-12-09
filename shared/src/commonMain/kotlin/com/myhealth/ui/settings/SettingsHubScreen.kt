package com.myhealth.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.HealthPlatform
import com.myhealth.di.rememberVm
import com.myhealth.resources.*
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.SquircleIconBadge
import com.myhealth.ui.common.formatDeviceDateTime
import com.myhealth.ui.common.platformHealth
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.more.MoreUiState
import com.myhealth.ui.more.MoreViewModel
import com.myhealth.ui.nav.AiPlanningRoute
import com.myhealth.ui.nav.BackupRoute
import com.myhealth.ui.nav.CalendarImportRoute
import com.myhealth.ui.nav.ImportRoute
import com.myhealth.ui.nav.IntegrationsRoute
import com.myhealth.ui.nav.SettingsSectionRoute
import com.myhealth.ui.nav.ShareLibraryRoute
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.StringResource

/** One entry in [SettingsHubScreen]. */
data class SettingsHubEntry(
    val titleRes: StringResource,
    val defaultSubtitleRes: StringResource?,
    val route: Any,
    val icon: ImageVector,
)

/** Grouped setup section in [SettingsHubScreen] (Menu Redesign). */
data class SettingsHubSection(
    val titleRes: StringResource,
    val entries: List<SettingsHubEntry>,
)

/**
 * The 10 clean setup/system rows in 4 sections (Menu Redesign): zero daily trackers or food/workout
 * libraries mixed in.
 */
fun settingsHubSections(isApple: Boolean = false): List<SettingsHubSection> = listOf(
    SettingsHubSection(
        titleRes = Res.string.settings_hub_section_profile,
        entries = listOf(
            SettingsHubEntry(
                titleRes = Res.string.settings_hub_profile_title,
                defaultSubtitleRes = Res.string.settings_hub_profile_sub,
                route = SettingsSectionRoute(SettingsSectionFilter.PROFILE.name),
                icon = Icons.Filled.Person,
            ),
            SettingsHubEntry(
                titleRes = Res.string.settings_hub_equipment_title,
                defaultSubtitleRes = Res.string.settings_hub_equipment_sub,
                route = SettingsSectionRoute(SettingsSectionFilter.EQUIPMENT.name),
                icon = Icons.Filled.FitnessCenter,
            ),
        ),
    ),
    SettingsHubSection(
        titleRes = Res.string.settings_hub_section_connected,
        entries = listOf(
            SettingsHubEntry(
                titleRes = if (isApple) Res.string.integrations_apple_health_title else Res.string.integrations_health_connect_title,
                defaultSubtitleRes = null,
                route = IntegrationsRoute,
                icon = Icons.Filled.Sync,
            ),
            SettingsHubEntry(
                titleRes = Res.string.ai_title,
                defaultSubtitleRes = null,
                route = AiPlanningRoute,
                icon = Icons.Filled.AutoAwesome,
            ),
            SettingsHubEntry(
                titleRes = Res.string.share_title,
                defaultSubtitleRes = null,
                route = ShareLibraryRoute,
                icon = Icons.Filled.Groups,
            ),
            SettingsHubEntry(
                titleRes = Res.string.calendar_import_title,
                defaultSubtitleRes = null,
                route = CalendarImportRoute,
                icon = Icons.AutoMirrored.Filled.EventNote,
            ),
        ),
    ),
    SettingsHubSection(
        titleRes = Res.string.settings_hub_section_data,
        entries = listOf(
            SettingsHubEntry(
                titleRes = Res.string.more_entry_backup,
                defaultSubtitleRes = null,
                route = BackupRoute,
                icon = Icons.Filled.Backup,
            ),
            SettingsHubEntry(
                titleRes = Res.string.more_entry_import,
                defaultSubtitleRes = Res.string.settings_hub_import_sub,
                route = ImportRoute,
                icon = Icons.Filled.UploadFile,
            ),
        ),
    ),
    SettingsHubSection(
        titleRes = Res.string.settings_hub_section_app,
        entries = listOf(
            SettingsHubEntry(
                titleRes = Res.string.settings_hub_prefs_title,
                defaultSubtitleRes = Res.string.settings_hub_prefs_sub,
                route = SettingsSectionRoute(SettingsSectionFilter.PREFERENCES.name),
                icon = Icons.Filled.Notifications,
            ),
            SettingsHubEntry(
                titleRes = Res.string.settings_hub_advanced_title,
                defaultSubtitleRes = Res.string.settings_hub_advanced_sub,
                route = SettingsSectionRoute(SettingsSectionFilter.ADVANCED.name),
                icon = Icons.Filled.Info,
            ),
        ),
    ),
)

/**
 * Clean Settings & Setup Hub opened via the top-right gear icon on Today (Menu Redesign).
 */
@Composable
fun SettingsHubScreen(
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = rememberVm { graph ->
        MoreViewModel(
            cycleRepo = graph.cycleRepo,
            syncStateRepo = graph.syncStateRepo,
            aiPlanning = graph.aiPlanning,
            shareRepo = graph.shareRepo,
            settingsRepo = graph.settings,
            clock = graph.clock,
            gearRepo = graph.gearRepo,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val sections = settingsHubSections(isApple = platformHealth == HealthPlatform.APPLE_HEALTH)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        sections.forEach { section ->
            item(key = "hub_section_${section.titleRes}") {
                SectionCard(title = stringResource(section.titleRes)) {
                    section.entries.forEachIndexed { index, entry ->
                        val (subtitle, isError) = liveSubtitleFor(entry, state)
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                SquircleIconBadge(
                                    icon = entry.icon,
                                    contentDescription = null,
                                    containerColor = if (isError) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else if (index % 2 == 0) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    contentColor = if (isError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else if (index % 2 == 0) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = stringResource(entry.titleRes),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            },
                            supportingContent = subtitle?.let { text ->
                                {
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            modifier = Modifier.clickable { onNavigate(entry.route) },
                        )
                        if (index < section.entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 60.dp, end = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun liveSubtitleFor(entry: SettingsHubEntry, state: MoreUiState): Pair<String?, Boolean> = when (entry.route) {
    IntegrationsRoute -> when {
        state.healthSyncNeedsPermission -> stringResource(Res.string.more_status_needs_permission) to true
        state.healthSyncSubtitle != null -> state.healthSyncSubtitle to false
        else -> null to false
    }
    AiPlanningRoute -> stringResource(
        if (state.aiConnected) Res.string.more_status_connected else Res.string.more_status_not_connected,
    ) to false
    ShareLibraryRoute -> when {
        !state.shareConnected -> stringResource(Res.string.more_status_not_connected) to false
        state.shareUpdatableCount == 1 -> stringResource(Res.string.share_status_updates_one) to false
        state.shareUpdatableCount > 1 -> stringResource(Res.string.share_status_updates_many, state.shareUpdatableCount) to false
        else -> stringResource(Res.string.more_status_connected) to false
    }
    CalendarImportRoute -> when (state.activeCalendarsCount) {
        0 -> null to false
        1 -> stringResource(Res.string.more_status_calendar_one_active) to false
        else -> stringResource(Res.string.more_status_calendars_active, state.activeCalendarsCount) to false
    }
    BackupRoute -> {
        val last = state.lastBackupAtMillis
        if (last == null || last <= 0L) {
            stringResource(Res.string.settings_hub_backup_never) to false
        } else {
            val stamp = formatDeviceDateTime(last, TimeZone.currentSystemDefault(), "d MMM yyyy")
            stringResource(Res.string.settings_hub_backup_last, stamp) to false
        }
    }
    else -> entry.defaultSubtitleRes?.let { stringResource(it) to false } ?: (null to false)
}
