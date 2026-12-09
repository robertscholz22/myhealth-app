package com.myhealth.ui.health

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myhealth.ui.common.SCREEN_PADDING
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.appGraph
import com.myhealth.resources.*
import com.myhealth.ui.body.BodyScreen
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.cycle.CycleScreen
import com.myhealth.ui.insights.InsightsScreen
import com.myhealth.ui.load.LoadScreen
import com.myhealth.ui.sleep.SleepScreen
import org.jetbrains.compose.resources.StringResource

/** Tab indices for [HealthHubScreen]. */
enum class HealthHubTab(val labelRes: StringResource) {
    RECOVERY(Res.string.health_tab_recovery),
    SLEEP(Res.string.health_tab_sleep),
    BODY(Res.string.health_tab_body),
    INSIGHTS(Res.string.health_tab_insights),
    CYCLE(Res.string.health_tab_cycle),
}

/**
 * Dedicated 4th bottom-bar destination (Menu Redesign): unifies Load & Recovery, Sleep, Body,
 * Health Insights, and (when enabled) Cycle into a single 1–2 tap hub.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthHubScreen(
    initialTab: Int = 0,
    onOpenActivity: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val graph = appGraph()
    val cycleEnabled by remember(graph) { graph.cycleRepo.isTrackingEnabled() }
        .collectAsStateWithLifecycle(initialValue = false)

    val tabs = remember(cycleEnabled) {
        if (cycleEnabled) HealthHubTab.entries else HealthHubTab.entries.filter { it != HealthHubTab.CYCLE }
    }
    var selectedIndex by rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }
    val safeIndex = selectedIndex.coerceIn(0, tabs.lastIndex)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text(stringResource(Res.string.nav_health)) })
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = SCREEN_PADDING, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(tabs) { index, tab ->
                    val selected = index == safeIndex
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(role = Role.Tab) { selectedIndex = index },
                        shape = CircleShape,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ) {
                        Text(
                            text = stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            when (tabs[safeIndex]) {
                HealthHubTab.RECOVERY -> LoadScreen(
                    onOpenInsights = {
                        val idx = tabs.indexOf(HealthHubTab.INSIGHTS)
                        if (idx >= 0) selectedIndex = idx
                    },
                    onOpenActivity = onOpenActivity,
                    modifier = Modifier.weight(1f),
                )
                HealthHubTab.SLEEP -> SleepScreen(modifier = Modifier.weight(1f))
                HealthHubTab.BODY -> BodyScreen(modifier = Modifier.weight(1f))
                HealthHubTab.INSIGHTS -> InsightsScreen(
                    onBack = {},
                    showTopBar = false,
                    modifier = Modifier.weight(1f),
                )
                HealthHubTab.CYCLE -> CycleScreen(
                    onBack = {},
                    showTopBar = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
