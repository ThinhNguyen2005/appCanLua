package com.giathinh.canlua.ui.component.market

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.viewmodel.MarketFilter
import com.giathinh.canlua.ui.viewmodel.MarketPriceRange
import com.giathinh.canlua.ui.viewmodel.MarketPriceSort
import com.giathinh.canlua.util.HapticUtil

@StringRes
internal fun priceRangeLabel(range: MarketPriceRange): Int = when (range) {
    MarketPriceRange.ALL -> R.string.market_filter_price_all
    MarketPriceRange.UNDER_7000 -> R.string.market_filter_price_under_7000
    MarketPriceRange.FROM_7000_TO_8500 -> R.string.market_filter_price_7000_8500
    MarketPriceRange.FROM_8500_TO_10000 -> R.string.market_filter_price_8500_10000
    MarketPriceRange.OVER_10000 -> R.string.market_filter_price_over_10000
}

@StringRes
internal fun priceSortLabel(sort: MarketPriceSort): Int = when (sort) {
    MarketPriceSort.DEFAULT -> R.string.market_filter_sort_default
    MarketPriceSort.PRICE_DESC -> R.string.market_filter_sort_price_desc
    MarketPriceSort.PRICE_ASC -> R.string.market_filter_sort_price_asc
}

@Composable
fun MarketPriceFilterBar(
    filter: MarketFilter,
    quickVarieties: List<String>,
    onSearchQueryChange: (String) -> Unit,
    onSelectQuickVariety: (String) -> Unit,
    onOpenFilterSheet: () -> Unit,
    onClearPriceRange: () -> Unit,
    onClearSort: () -> Unit,
    onClearRiceType: () -> Unit,
    onClearRegion: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MarketVarietySearchField(
                query = filter.variety.orEmpty(),
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.weight(1f)
            )
            MarketFilterSheetTrigger(
                activeCount = filter.sheetActiveCount,
                onClick = {
                    HapticUtil.tick(context)
                    onOpenFilterSheet()
                }
            )
        }

        if (quickVarieties.isNotEmpty()) {
            QuickVarietyRow(
                varieties = quickVarieties,
                selectedQuery = filter.variety,
                onSelect = { variety ->
                    HapticUtil.tick(context)
                    onSelectQuickVariety(variety)
                }
            )
        }

        val activeSheetPills = filter.sheetActiveCount - (if (filter.trend != null) 1 else 0)
        if (activeSheetPills > 0) {
            ActiveMarketSheetPills(
                filter = filter,
                onClearPriceRange = onClearPriceRange,
                onClearSort = onClearSort,
                onClearRiceType = onClearRiceType,
                onClearRegion = onClearRegion,
                onClearAll = onClearAll
            )
        }
    }
}

@Composable
private fun MarketVarietySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = {
            Text(
                text = stringResource(R.string.market_search_variety_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextHint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = AppColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = if (query.isNotBlank()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.market_search_clear),
                        tint = AppColors.TextSecondary
                    )
                }
            }
        } else {
            null
        },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AppColors.GreenPrimary,
            unfocusedBorderColor = AppColors.Divider,
            focusedContainerColor = AppColors.CardBg,
            unfocusedContainerColor = AppColors.CardBg
        ),
        modifier = modifier
    )
}

@Composable
private fun MarketFilterSheetTrigger(
    activeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = activeCount > 0
    val contentColor = if (isActive) AppColors.GreenPrimary else AppColors.TextSecondary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) AppColors.GreenSurface else AppColors.CardBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) AppColors.GreenPrimary else AppColors.Divider
        ),
        modifier = modifier.heightIn(min = 52.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.FilterList,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isActive) {
                    stringResource(R.string.market_filter_button_count, activeCount)
                } else {
                    stringResource(R.string.market_filter_button)
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickVarietyRow(
    varieties: List<String>,
    selectedQuery: String?,
    onSelect: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(varieties, key = { "qv_$it" }) { variety ->
            val selected = selectedQuery.equals(variety, ignoreCase = true)
            FilterChip(
                selected = selected,
                onClick = { onSelect(variety) },
                label = {
                    Text(
                        text = variety,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = AppColors.CardBg,
                    labelColor = AppColors.TextSecondary,
                    selectedContainerColor = AppColors.GreenSurface,
                    selectedLabelColor = AppColors.GreenPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = AppColors.Divider,
                    selectedBorderColor = AppColors.GreenPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.heightIn(min = 40.dp)
            )
        }
    }
}

@Composable
private fun ActiveMarketSheetPills(
    filter: MarketFilter,
    onClearPriceRange: () -> Unit,
    onClearSort: () -> Unit,
    onClearRiceType: () -> Unit,
    onClearRegion: () -> Unit,
    onClearAll: () -> Unit
) {
    val activeItems = buildList {
        if (filter.priceRange != MarketPriceRange.ALL) {
            add(stringResource(priceRangeLabel(filter.priceRange)) to onClearPriceRange)
        }
        if (filter.sort != MarketPriceSort.DEFAULT) {
            add(stringResource(priceSortLabel(filter.sort)) to onClearSort)
        }
        filter.riceType?.let { type -> add(type to onClearRiceType) }
        filter.region?.let { region -> add(region to onClearRegion) }
    }
    if (activeItems.isEmpty()) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(activeItems, key = { it.first }) { (label, onClear) ->
            MarketActivePill(label = label, onClear = onClear)
        }
        if (activeItems.size > 1) {
            item(key = "clear_all_market_pills") {
                MarketActivePill(
                    label = stringResource(R.string.action_clear_filter),
                    onClear = onClearAll
                )
            }
        }
    }
}

@Composable
private fun MarketActivePill(
    label: String,
    onClear: () -> Unit
) {
    InputChip(
        selected = true,
        onClick = onClear,
        modifier = Modifier.heightIn(min = 40.dp),
        shape = RoundedCornerShape(16.dp),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        },
        trailingIcon = {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.card_list_clear_named_filter, label),
                modifier = Modifier.size(InputChipDefaults.IconSize)
            )
        },
        colors = InputChipDefaults.inputChipColors(
            selectedContainerColor = AppColors.GreenPrimary,
            selectedLabelColor = AppColors.OnGreenPrimary,
            selectedTrailingIconColor = AppColors.OnGreenPrimary
        ),
        border = InputChipDefaults.inputChipBorder(
            enabled = true,
            selected = true,
            selectedBorderColor = Color.Transparent
        )
    )
}
