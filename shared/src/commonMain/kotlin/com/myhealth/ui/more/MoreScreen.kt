package com.myhealth.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.nav.ActivitiesRoute
import com.myhealth.ui.nav.AiPlanningRoute
import com.myhealth.ui.nav.BackupRoute
import com.myhealth.ui.nav.BikeRoute
import com.myhealth.ui.nav.BodyRoute
import com.myhealth.ui.nav.CalendarImportRoute
import com.myhealth.ui.nav.CycleRoute
import com.myhealth.ui.nav.ExercisesRoute
import com.myhealth.ui.nav.GearRoute
import com.myhealth.ui.nav.GoalsRoute
import com.myhealth.ui.nav.ImportRoute
import com.myhealth.ui.nav.IngredientsRoute
import com.myhealth.ui.nav.InsightsRoute
import com.myhealth.ui.nav.IntegrationsRoute
import com.myhealth.ui.nav.LoadRoute
import com.myhealth.ui.nav.MealTemplatesRoute
import com.myhealth.ui.nav.RunningPrsRoute
import com.myhealth.ui.nav.SettingsRoute
import com.myhealth.ui.nav.ShareLibraryRoute
import com.myhealth.ui.nav.SleepRoute
import com.myhealth.ui.nav.WorkoutsRoute
import com.myhealth.ui.nav.ZonesRoute
import com.myhealth.ui.theme.MyHealthTheme
import org.jetbrains.compose.resources.StringResource

/** Navigation hub (§4.1 / Plan 02): links to every destination that is not on the bottom bar. */
data class MoreEntry(
    val labelRes: StringResource,
    val route: Any,
    val icon: ImageVector = Icons.Filled.Settings,
)

/** Grouped section on [MoreScreen] (Plan 02). */
data class MoreSection(
    val titleRes: StringResource,
    val entries: List<MoreEntry>,
)

/** Grouped sections of the navigation hub; "Cycle" is gated on [cycleTrackingEnabled]. */
fun moreSections(cycleTrackingEnabled: Boolean): List<MoreSection> = listOf(
    MoreSection(
        titleRes = Res.string.more_section_training,
        entries = listOf(
            MoreEntry(Res.string.more_entry_activities, ActivitiesRoute, Icons.AutoMirrored.Filled.DirectionsRun),
            MoreEntry(Res.string.more_entry_goals, GoalsRoute, Icons.Filled.Flag),
            MoreEntry(Res.string.more_entry_workouts, WorkoutsRoute, Icons.Filled.FitnessCenter),
            MoreEntry(Res.string.more_entry_exercises, ExercisesRoute, Icons.Filled.SelfImprovement),
            MoreEntry(Res.string.more_entry_running_prs, RunningPrsRoute, Icons.Filled.Speed),
            MoreEntry(Res.string.more_entry_bike, BikeRoute, Icons.Filled.PedalBike),
            MoreEntry(Res.string.more_entry_zones, ZonesRoute, Icons.Filled.Favorite),
            MoreEntry(Res.string.more_entry_load_recovery, LoadRoute, Icons.Filled.MonitorHeart),
            MoreEntry(Res.string.more_gear_title, GearRoute, Icons.Filled.Inventory2),
        ),
    ),
    MoreSection(
        titleRes = Res.string.more_section_health,
        entries = buildList {
            add(MoreEntry(Res.string.body_title, BodyRoute, Icons.Filled.MonitorWeight))
            add(MoreEntry(Res.string.sleep_title, SleepRoute, Icons.Filled.Bedtime))
            add(MoreEntry(Res.string.insights_title, InsightsRoute, Icons.Filled.Insights))
            if (cycleTrackingEnabled) add(MoreEntry(Res.string.more_entry_cycle, CycleRoute, Icons.Filled.CalendarMonth))
        },
    ),
    MoreSection(
        titleRes = Res.string.more_section_nutrition,
        entries = listOf(
            MoreEntry(Res.string.more_entry_ingredients, IngredientsRoute, Icons.Filled.Inventory2),
            MoreEntry(Res.string.more_entry_meal_templates, MealTemplatesRoute, Icons.AutoMirrored.Filled.MenuBook),
        ),
    ),
    MoreSection(
        titleRes = Res.string.more_section_connected,
        entries = listOf(
            MoreEntry(Res.string.ai_title, AiPlanningRoute, Icons.Filled.AutoAwesome),
            MoreEntry(Res.string.share_title, ShareLibraryRoute, Icons.Filled.Groups),
            MoreEntry(Res.string.calendar_import_title, CalendarImportRoute, Icons.AutoMirrored.Filled.EventNote),
            MoreEntry(Res.string.more_entry_integrations, IntegrationsRoute, Icons.Filled.Sync),
        ),
    ),
    MoreSection(
        titleRes = Res.string.more_section_data,
        entries = listOf(
            MoreEntry(Res.string.more_entry_import, ImportRoute, Icons.Filled.UploadFile),
            MoreEntry(Res.string.more_entry_backup, BackupRoute, Icons.Filled.Backup),
            MoreEntry(Res.string.settings_title, SettingsRoute, Icons.Filled.Settings),
        ),
    ),
)

/** Flat list view preserved for callers/tests inspecting all destinations. */
fun moreEntries(cycleTrackingEnabled: Boolean): List<MoreEntry> =
    moreSections(cycleTrackingEnabled).flatMap { it.entries }

@Composable
fun MoreScreen(onNavigate: (Any) -> Unit, modifier: Modifier = Modifier) {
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
    MoreContent(state = state, onNavigate = onNavigate, modifier = modifier)
}

@Composable
private fun MoreContent(
    state: MoreUiState,
    onNavigate: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = moreSections(state.cycleTrackingEnabled)
    LazyColumn(modifier = modifier.fillMaxSize()) {
        sections.forEach { section ->
            item(key = "section_${section.titleRes}") {
                Text(
                    text = stringResource(section.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(section.entries, key = { it.route::class.qualifiedName ?: it.labelRes.toString() }) { entry ->
                val (subtitle, isError) = statusSubtitleFor(entry.route, state)
                ListItem(
                    leadingContent = {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = null,
                            tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    headlineContent = { Text(stringResource(entry.labelRes)) },
                    supportingContent = subtitle?.let { text ->
                        {
                            Text(
                                text = text,
                                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    modifier = Modifier.clickable { onNavigate(entry.route) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun statusSubtitleFor(route: Any, state: MoreUiState): Pair<String?, Boolean> = when (route) {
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
    GearRoute -> if (state.activeGearCount > 0) {
        stringResource(Res.string.more_gear_subtitle_count, state.activeGearCount) to false
    } else {
        stringResource(Res.string.more_gear_subtitle_empty) to false
    }
    InsightsRoute -> stringResource(Res.string.insights_more_subtitle) to false
    else -> null to false
}

@Preview(showBackground = true)
@Composable
private fun MoreContentPreview() {
    MyHealthTheme(dynamicColor = false) {
        MoreContent(
            state = MoreUiState(
                cycleTrackingEnabled = true,
                healthSyncSubtitle = "Last synced 08:15",
                aiConnected = true,
                shareConnected = false,
                activeCalendarsCount = 2,
            ),
            onNavigate = {},
        )
    }
}
