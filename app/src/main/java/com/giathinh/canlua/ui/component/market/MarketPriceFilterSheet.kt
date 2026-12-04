package com.giathinh.canlua.ui.component.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.theme.AppDimensions
import com.giathinh.canlua.ui.viewmodel.MarketFilter
import com.giathinh.canlua.ui.viewmodel.MarketFilterOptions
import com.giathinh.canlua.ui.viewmodel.MarketPriceRange
import com.giathinh.canlua.ui.viewmodel.MarketPriceSort
import com.giathinh.canlua.util.HapticUtil

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketPriceFilterSheet(
    filter: MarketFilter,
    filterOptions: MarketFilterOptions,
    resultCount: Int,
    onSelectSort: (MarketPriceSort) -> Unit,
    onSelectPriceRange: (MarketPriceRange) -> Unit,
    onSelectRiceType: (String?) -> Unit,
    onSelectRegion: (String?) -> Unit,
    onSelectTrend: (String?) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimensions.SpacingMd)
            .padding(bottom = AppDimensions.SpacingLg)
    ) {
        Text(
            text = stringResource(R.string.market_filter_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = AppColors.TextPrimary
        )
        Spacer(Modifier.height(12.dp))

        FilterSectionHeader(stringResource(R.string.market_filter_section_sort))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MarketPriceSort.entries.forEach { sortOption ->
                SheetOptionChip(
                    label = stringResource(priceSortLabel(sortOption)),
                    selected = filter.sort == sortOption,
                    onClick = {
                        HapticUtil.tick(context)
                        onSelectSort(sortOption)
                    }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        FilterSectionHeader(stringResource(R.string.market_filter_section_price_range))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MarketPriceRange.entries.forEach { rangeOption ->
                val baseLabel = stringResource(priceRangeLabel(rangeOption))
                val count = filterOptions.priceRangeCounts[rangeOption] ?: 0
                val displayLabel = if (rangeOption == MarketPriceRange.ALL || count == 0) {
                    baseLabel
                } else {
                    stringResource(R.string.market_filter_range_with_count, baseLabel, count)
                }
                SheetOptionChip(
                    label = displayLabel,
                    selected = filter.priceRange == rangeOption,
                    enabled = rangeOption == MarketPriceRange.ALL ||
                        filter.priceRange == rangeOption ||
                        count > 0,
                    onClick = {
                        HapticUtil.tick(context)
                        onSelectPriceRange(rangeOption)
                    }
                )
            }
        }

        if (filterOptions.riceTypes.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FilterSectionHeader(stringResource(R.string.market_filter_section_rice_type))
            DependentStringFilterFlow(
                options = filterOptions.riceTypes,
                selectedValue = filter.riceType,
                allLabel = stringResource(R.string.market_filter_all),
                onSelect = { selected ->
                    HapticUtil.tick(context)
                    onSelectRiceType(selected)
                }
            )
        }

        if (filterOptions.regions.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FilterSectionHeader(stringResource(R.string.market_filter_section_region))
            DependentStringFilterFlow(
                options = filterOptions.regions,
                selectedValue = filter.region,
                allLabel = stringResource(R.string.market_filter_all),
                onSelect = { selected ->
                    HapticUtil.tick(context)
                    onSelectRegion(selected)
                }
            )
        }

        Spacer(Modifier.height(16.dp))
        FilterSectionHeader(stringResource(R.string.market_filter_section_trend))
        val trendOptions = listOf(
            null to stringResource(R.string.market_filter_all),
            "UP" to stringResource(R.string.market_bid_trend_up),
            "STABLE" to stringResource(R.string.market_bid_trend_stable),
            "DOWN" to stringResource(R.string.market_bid_trend_down)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            trendOptions.forEach { (trendKey, trendLabel) ->
                SheetOptionChip(
                    label = trendLabel,
                    selected = filter.trend == trendKey,
                    onClick = {
                        HapticUtil.tick(context)
                        onSelectTrend(trendKey)
                    }
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.6f))
        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    HapticUtil.tick(context)
                    onClearAll()
                },
                enabled = filter.hasActiveFilters,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (filter.hasActiveFilters) AppColors.DividerStrong else AppColors.Divider
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.action_clear_filter),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (filter.hasActiveFilters) AppColors.TextPrimary else AppColors.TextHint
                )
            }
            Button(
                onClick = {
                    HapticUtil.tick(context)
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = AppColors.OnGreenPrimary
                ),
                modifier = Modifier
                    .weight(1.4f)
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.market_filter_apply_count, resultCount),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FilterSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.TextSecondary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DependentStringFilterFlow(
    options: List<String>,
    selectedValue: String?,
    allLabel: String,
    onSelect: (String?) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SheetOptionChip(
            label = allLabel,
            selected = selectedValue == null,
            onClick = { onSelect(null) }
        )
        options.forEach { option ->
            val selected = selectedValue.equals(option, ignoreCase = true)
            SheetOptionChip(
                label = option,
                selected = selected,
                onClick = { onSelect(if (selected) null else option) }
            )
        }
    }
}

@Composable
private fun SheetOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = AppColors.CardBg,
            labelColor = AppColors.TextSecondary,
            selectedContainerColor = AppColors.GreenSurface,
            selectedLabelColor = AppColors.GreenPrimary,
            disabledContainerColor = AppColors.SurfaceContainer,
            disabledLabelColor = AppColors.TextHint
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = AppColors.Divider,
            selectedBorderColor = AppColors.GreenPrimary
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.heightIn(min = 42.dp)
    )
}
