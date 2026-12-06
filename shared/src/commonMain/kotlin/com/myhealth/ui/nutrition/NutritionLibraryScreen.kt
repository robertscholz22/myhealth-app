package com.myhealth.ui.nutrition

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myhealth.resources.*
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.ingredients.IngredientsScreen
import com.myhealth.ui.meals.MealTemplatesScreen

/**
 * 2nd-level Nutrition Library (Menu Redesign): houses Meal Templates, Ingredients, Shopping List,
 * and Barcode/Label Scan right inside the Nutrition domain instead of a global More menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionLibraryScreen(
    initialTab: Int = 0,
    onBack: () -> Unit,
    onEditTemplate: (Long) -> Unit,
    onNewTemplate: () -> Unit,
    onOpenIngredient: (Long) -> Unit,
    onNewIngredient: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var shoppingTrigger by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.nutrition_library_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        selectedTab = 0
                        shoppingTrigger++
                    }) {
                        Icon(
                            Icons.Filled.ShoppingCart,
                            contentDescription = stringResource(Res.string.nutrition_library_shopping_list),
                        )
                    }
                    IconButton(onClick = onScan) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = stringResource(Res.string.nutrition_library_scan_cd),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SCREEN_PADDING, vertical = 8.dp),
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(Res.string.nutrition_library_tab_templates)) }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(Res.string.nutrition_library_tab_ingredients)) }
            }
            if (selectedTab == 0) {
                MealTemplatesScreen(
                    onBack = onBack,
                    onEditTemplate = onEditTemplate,
                    onNewTemplate = onNewTemplate,
                    showTopBar = false,
                    shoppingTrigger = shoppingTrigger,
                    modifier = Modifier.weight(1f),
                )
            } else {
                IngredientsScreen(
                    onOpenIngredient = onOpenIngredient,
                    onNewIngredient = onNewIngredient,
                    showTopBar = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
