package com.giathinh.canlua.ui.viewmodel

import com.giathinh.canlua.data.model.RicePrice
import java.text.Normalizer
import java.util.Locale

private const val PRICE_TIER_LOW = 7_000.0
private const val PRICE_TIER_MID = 8_500.0
private const val PRICE_TIER_HIGH = 10_000.0
private const val MAX_QUICK_VARIETIES = 10
private val COMBINING_DIACRITICAL_REGEX = "\\p{InCombiningDiacriticalMarks}+".toRegex()

enum class MarketPriceRange {
    ALL,
    UNDER_7000,
    FROM_7000_TO_8500,
    FROM_8500_TO_10000,
    OVER_10000;

    fun matches(price: RicePrice): Boolean {
        if (this == ALL) return true
        val refPrice = when {
            price.priceMin > 0.0 && price.priceMax > 0.0 -> (price.priceMin + price.priceMax) / 2.0
            price.priceMax > 0.0 -> price.priceMax
            else -> price.priceMin
        }
        return when (this) {
            ALL -> true
            UNDER_7000 -> refPrice < PRICE_TIER_LOW
            FROM_7000_TO_8500 -> refPrice in PRICE_TIER_LOW..PRICE_TIER_MID
            FROM_8500_TO_10000 -> refPrice > PRICE_TIER_MID && refPrice <= PRICE_TIER_HIGH
            OVER_10000 -> refPrice > PRICE_TIER_HIGH
        }
    }
}

enum class MarketPriceSort {
    DEFAULT,
    PRICE_DESC,
    PRICE_ASC
}

data class MarketFilter(
    val variety: String? = null,
    val region: String? = null,
    val trend: String? = null,
    val riceType: String? = null,
    val priceRange: MarketPriceRange = MarketPriceRange.ALL,
    val sort: MarketPriceSort = MarketPriceSort.DEFAULT
) {
    val sheetActiveCount: Int
        get() = (if (riceType != null) 1 else 0) +
            (if (region != null) 1 else 0) +
            (if (trend != null) 1 else 0) +
            (if (priceRange != MarketPriceRange.ALL) 1 else 0) +
            (if (sort != MarketPriceSort.DEFAULT) 1 else 0)

    val hasActiveFilters: Boolean
        get() = !variety.isNullOrBlank() || sheetActiveCount > 0
}

data class MarketFilterOptions(
    val riceTypes: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val quickVarieties: List<String> = emptyList(),
    val priceRangeCounts: Map<MarketPriceRange, Int> = emptyMap()
)

internal fun normalizeVietnameseQuery(input: String): String {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return ""
    val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
    return COMBINING_DIACRITICAL_REGEX
        .replace(decomposed, "")
        .replace('đ', 'd')
        .replace('Đ', 'd')
        .lowercase(Locale.ROOT)
}

internal fun applyMarketFilter(
    all: List<RicePrice>,
    filter: MarketFilter
): List<RicePrice> {
    val normalizedQuery = normalizeVietnameseQuery(filter.variety.orEmpty())
    val filtered = all.filter { price ->
        val matchesQuery = normalizedQuery.isEmpty() ||
            normalizeVietnameseQuery(price.variety).contains(normalizedQuery) ||
            normalizeVietnameseQuery(price.riceType).contains(normalizedQuery) ||
            normalizeVietnameseQuery(price.region).contains(normalizedQuery)
        val matchesRegion = filter.region == null ||
            price.region.equals(filter.region, ignoreCase = true)
        val matchesRiceType = filter.riceType == null ||
            price.riceType.equals(filter.riceType, ignoreCase = true)
        val matchesTrend = filter.trend == null || price.trend == filter.trend
        matchesQuery &&
            matchesRegion &&
            matchesRiceType &&
            matchesTrend &&
            filter.priceRange.matches(price)
    }
    return when (filter.sort) {
        MarketPriceSort.DEFAULT -> filtered
        MarketPriceSort.PRICE_DESC -> filtered.sortedByDescending { it.priceMax }
        MarketPriceSort.PRICE_ASC -> filtered.sortedBy { it.priceMin }
    }
}

internal fun computeDependentFilterOptions(
    all: List<RicePrice>,
    filter: MarketFilter
): MarketFilterOptions {
    val forRiceTypes = applyMarketFilter(
        all = all,
        filter = filter.copy(riceType = null, sort = MarketPriceSort.DEFAULT)
    )
    val riceTypes = forRiceTypes
        .map { it.riceType.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()

    val forRegions = applyMarketFilter(
        all = all,
        filter = filter.copy(region = null, sort = MarketPriceSort.DEFAULT)
    )
    val regions = forRegions
        .map { it.region.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()

    val forVarieties = applyMarketFilter(
        all = all,
        filter = filter.copy(variety = null, sort = MarketPriceSort.DEFAULT)
    )
    val quickVarieties = forVarieties
        .map { it.variety.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_QUICK_VARIETIES)

    val priceRangeCounts = MarketPriceRange.entries.associateWith { range ->
        applyMarketFilter(
            all = all,
            filter = filter.copy(priceRange = range, sort = MarketPriceSort.DEFAULT)
        ).size
    }

    return MarketFilterOptions(
        riceTypes = riceTypes,
        regions = regions,
        quickVarieties = quickVarieties,
        priceRangeCounts = priceRangeCounts
    )
}
