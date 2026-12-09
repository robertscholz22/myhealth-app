package com.myhealth.ui.nav

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.myhealth.resources.*
import com.myhealth.ui.common.cardSurfaceColor
import com.myhealth.ui.common.stringResource
import org.jetbrains.compose.resources.StringResource
import kotlin.reflect.KClass

/**
 * The five core bottom-navigation destinations (Menu Redesign):
 * Today · Nutrition · Training · Health · Calendar — no "More" dumping ground.
 */
enum class BottomDestination(
    val route: Any,
    val routeClass: KClass<*>,
    val labelRes: StringResource,
    val icon: ImageVector,
    val outlinedIcon: ImageVector,
) {
    TODAY(TodayRoute, TodayRoute::class, Res.string.nav_today, Icons.Filled.Today, Icons.Outlined.Today),
    NUTRITION(NutritionRoute, NutritionRoute::class, Res.string.nav_nutrition, Icons.Filled.Restaurant, Icons.Outlined.Restaurant),
    TRAINING(TrainingRoute, TrainingRoute::class, Res.string.nav_training, Icons.Filled.FitnessCenter, Icons.Outlined.FitnessCenter),
    HEALTH(HealthHubRoute(), HealthHubRoute::class, Res.string.nav_health, Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    CALENDAR(CalendarRoute, CalendarRoute::class, Res.string.nav_calendar, Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
}

@Composable
fun MyHealthBottomBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current: NavDestination? = backStackEntry?.destination
    Column {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        )
        NavigationBar(
            containerColor = cardSurfaceColor(),
            tonalElevation = 0.dp,
        ) {
            BottomDestination.entries.forEach { destination ->
                val selected = current.isOn(destination)
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        if (selected) {
                            navController.popToBottomRoot(destination)
                        } else {
                            navController.navigateToBottomDestination(destination)
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = if (selected) destination.icon else destination.outlinedIcon,
                            contentDescription = null,
                        )
                    },
                    // POLISH-61: at a large font scale a label broke in the middle of the word.
                    label = {
                        Text(
                            text = stringResource(destination.labelRes),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

private fun NavDestination?.isOn(destination: BottomDestination): Boolean =
    this?.hierarchyContains(destination.routeClass) == true

private fun NavDestination.hierarchyContains(routeClass: KClass<*>): Boolean {
    var node: NavDestination? = this
    while (node != null) {
        if (node.hasRoute(routeClass)) return true
        node = node.parent
    }
    return false
}

/**
 * Bottom-nav behaviour (§4.1): single top, popped to Today, with the leaving tab's stack saved.
 *
 * The Today tab deliberately does **not** restore its own saved stack (POLISH-6): "Today" is the
 * dashboard, and a user who left it on Load & Recovery (opened from a Today card) expects the tab
 * to take them back to the dashboard, not to the detail screen they walked away from. The other
 * four tabs keep full save/restore semantics.
 */
fun NavHostController.navigateToBottomDestination(destination: BottomDestination) {
    val isHome = destination == BottomDestination.TODAY
    navigate(destination.route) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = !isHome
    }
}

/** Re-selecting the current tab pops it back to its own root (POLISH-6). */
fun NavHostController.popToBottomRoot(destination: BottomDestination) {
    popBackStack(destination.route, inclusive = false)
}
