package com.myhealth.ui.ingredients

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.myhealth.resources.*
import com.myhealth.ui.common.CARD_CORNER_RADIUS
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.StatusPill
import com.myhealth.ui.common.cardBorderStroke
import com.myhealth.ui.common.cardSurfaceColor
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealth.di.rememberVm
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.ui.common.EmptyState
import com.myhealth.ui.theme.MyHealthTheme
import kotlin.math.roundToInt

/** Searchable ingredient list (PLAN §4.2 Ingredients, P4.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IngredientsScreen(
    onOpenIngredient: (Long) -> Unit,
    onNewIngredient: () -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
) {
    val vm = rememberVm { graph -> IngredientsViewModel(graph.ingredientRepo) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        topBar = {
            if (showTopBar) {
                TopAppBar(title = { Text(stringResource(Res.string.ingredients_title)) })
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewIngredient,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(Res.string.ingredients_new_content_description),
                    )
                },
                text = { Text(stringResource(Res.string.ingredients_add_fab)) },
            )
        },
    ) { innerPadding ->
        IngredientsContent(
            state = state,
            onQueryChange = vm::setQuery,
            onShowArchivedChange = vm::setShowArchived,
            onToggleFavorite = vm::toggleFavorite,
            onOpenIngredient = onOpenIngredient,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }
}

@Composable
private fun IngredientsContent(
    state: IngredientsUiState,
    onQueryChange: (String) -> Unit,
    onShowArchivedChange: (Boolean) -> Unit,
    onToggleFavorite: (Long, Boolean) -> Unit,
    onOpenIngredient: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    val visibleItems = if (favoritesOnly) state.items.filter { it.isFavorite } else state.items

    Column(modifier = modifier) {
        Column(
            modifier = Modifier.padding(horizontal = SCREEN_PADDING, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(Res.string.ingredients_search_label)) },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = cardSurfaceColor(),
                    unfocusedContainerColor = cardSurfaceColor(),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chipColors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                FilterChip(
                    selected = !favoritesOnly && !state.showArchived,
                    onClick = {
                        favoritesOnly = false
                        if (state.showArchived) onShowArchivedChange(false)
                    },
                    shape = CircleShape,
                    colors = chipColors,
                    label = { Text(stringResource(Res.string.ingredients_filter_all)) },
                )
                FilterChip(
                    selected = favoritesOnly,
                    onClick = { favoritesOnly = !favoritesOnly },
                    shape = CircleShape,
                    colors = chipColors,
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(stringResource(Res.string.ingredients_filter_favorites)) },
                )
                FilterChip(
                    selected = state.showArchived,
                    onClick = { onShowArchivedChange(!state.showArchived) },
                    shape = CircleShape,
                    colors = chipColors,
                    label = { Text(stringResource(Res.string.ingredients_filter_archived)) },
                )
            }
        }
        if (visibleItems.isEmpty()) {
            EmptyState(
                title = stringResource(
                    when {
                        state.query.isNotBlank() -> Res.string.ingredients_empty_search_title
                        state.showArchived -> Res.string.ingredients_empty_archived_title
                        else -> Res.string.ingredients_empty_title
                    },
                ),
                message = stringResource(
                    if (state.query.isNotBlank()) Res.string.ingredients_empty_search_message else Res.string.ingredients_empty_message,
                ),
                modifier = Modifier.padding(16.dp),
            )
        } else {
            val badges = com.myhealth.ui.share.shareBadges(com.myhealth.domain.share.ShareKind.INGREDIENT)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = SCREEN_PADDING, end = SCREEN_PADDING, top = 4.dp, bottom = 92.dp),
            ) {
                item(key = "ingredients_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(CARD_CORNER_RADIUS),
                        colors = CardDefaults.cardColors(containerColor = cardSurfaceColor()),
                        border = cardBorderStroke(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            visibleItems.forEachIndexed { index, ingredient ->
                                IngredientRow(
                                    ingredient = ingredient,
                                    badge = badges[ingredient.id.toString()],
                                    onToggleFavorite = { fav -> onToggleFavorite(ingredient.id, fav) },
                                    onClick = { onOpenIngredient(ingredient.id) },
                                )
                                if (index < visibleItems.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IngredientRow(ingredient: Ingredient, onToggleFavorite: (Boolean) -> Unit, onClick: () -> Unit, badge: String? = null) {
    val brand = ingredient.brand
    val basisLabel = ingredient.basisLabel()
    val subtitle = (if (brand.isNullOrBlank()) basisLabel else stringResource(Res.string.ingredients_brand_basis, brand, basisLabel)) +
        (badge?.let { " · $it" } ?: "")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = ingredient.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val macroPills = listOfNotNull(
                ingredient.proteinG?.let { "P ${it.roundToInt()}g" },
                ingredient.carbsG?.let { "C ${it.roundToInt()}g" },
                ingredient.fatG?.let { "F ${it.roundToInt()}g" },
            )
            if (macroPills.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    macroPills.forEach { MacroMiniPill(it) }
                }
            }
        }
        StatusPill(
            text = stringResource(Res.string.ingredients_kcal_suffix, ingredient.kcal.roundToInt()),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        IconButton(onClick = { onToggleFavorite(!ingredient.isFavorite) }) {
            if (ingredient.isFavorite) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = stringResource(Res.string.ingredients_unfavorite_content_description),
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    Icons.Outlined.StarBorder,
                    contentDescription = stringResource(Res.string.ingredients_favorite_content_description),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MacroMiniPill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true, widthDp = 380, heightDp = 700)
@Composable
private fun IngredientsContentPreview() {
    val sample = listOf(
        previewIngredient(1, "Rolled oats", "Bob's Red Mill", MeasureBasis.PER_100G, 370.0, isFavorite = true),
        previewIngredient(2, "Egg", null, MeasureBasis.PER_PIECE, 78.0, pieceGrams = 50.0),
        previewIngredient(3, "Whole milk", "Alpro", MeasureBasis.PER_100ML, 64.0),
    )
    MyHealthTheme(dynamicColor = false) {
        IngredientsContent(
            state = IngredientsUiState(isLoading = false, items = sample),
            onQueryChange = {},
            onShowArchivedChange = {},
            onToggleFavorite = { _, _ -> },
            onOpenIngredient = {},
        )
    }
}

private fun previewIngredient(
    id: Long,
    name: String,
    brand: String?,
    basis: MeasureBasis,
    kcal: Double,
    pieceGrams: Double? = null,
    isFavorite: Boolean = false,
) = Ingredient(
    id = id,
    name = name,
    brand = brand,
    barcode = null,
    basis = basis,
    pieceGrams = pieceGrams,
    servingGrams = null,
    servingLabel = null,
    kcal = kcal,
    proteinG = null,
    carbsG = null,
    sugarG = null,
    fatG = null,
    satFatG = null,
    fiberG = null,
    saltG = null,
    sodiumG = null,
    isFavorite = isFavorite,
    source = "MANUAL",
    offProductJson = null,
    lastUsedAtMillis = null,
    useCount = 0,
    archived = false,
    createdAtMillis = 0L,
    updatedAtMillis = 0L,
)
