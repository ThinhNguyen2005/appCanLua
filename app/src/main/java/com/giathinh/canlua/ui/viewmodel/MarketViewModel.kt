package com.giathinh.canlua.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giathinh.canlua.R
import com.giathinh.canlua.data.model.PricePoint
import com.giathinh.canlua.data.model.RicePrice
import com.giathinh.canlua.repository.MarketRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

import com.giathinh.canlua.ads.AdConsentManager
import com.giathinh.canlua.ads.MobileAdsSdkState
import com.giathinh.canlua.ads.NativeAdLoaderManager
import com.giathinh.canlua.ads.NativeAdPlacement
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.util.PremiumState

/** Điều kiện hiển thị ad tổng hợp từ Premium/Consent/SDK state. */
data class AdsEligibility(
    val eligible: Boolean,
    val adRemoved: Boolean
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MarketViewModel @Inject constructor(
    private val marketRepository: MarketRepository,
    private val nativeAdLoaderManager: NativeAdLoaderManager,
    private val adConsentManager: AdConsentManager,
    @param:ApplicationContext private val context: Context
) : ViewModel() {

    val nativeAdState: StateFlow<NativeAdUiState> =
        nativeAdLoaderManager.adStateFor(NativeAdPlacement.MARKET)

    val pricesNativeAdState: StateFlow<NativeAdUiState> =
        nativeAdLoaderManager.adStateFor(NativeAdPlacement.MARKET_PRICES)

    private val _selectedVariety = MutableStateFlow<String?>(null)
    private val _timeRangeDays = MutableStateFlow(7)
    private val _isLoading = MutableStateFlow(true)
    private val _filter = MutableStateFlow(MarketFilter())
    private val _refreshError = MutableStateFlow<String?>(null)
    val refreshError: StateFlow<String?> = _refreshError.asStateFlow()

    /** Tất cả prices từ Room (đã merge mock + Firestore) */
    private val allPrices: StateFlow<List<RicePrice>> = marketRepository.getAllPrices()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    /** Sau khi apply filter */
    val prices: StateFlow<List<RicePrice>> = combine(allPrices, _filter) { all, filter ->
        applyMarketFilter(all, filter)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val filterOptions: StateFlow<MarketFilterOptions> = combine(allPrices, _filter) { all, filter ->
        computeDependentFilterOptions(all, filter)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MarketFilterOptions()
    )

    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    val selectedVariety: StateFlow<String?> = _selectedVariety.asStateFlow()
    val timeRangeDays: StateFlow<Int> = _timeRangeDays.asStateFlow()
    val filter: StateFlow<MarketFilter> = _filter.asStateFlow()

    // H-05: combine để history tự động cập nhật khi đổi cả variety lẵn timeRange
    // thay vì hack `_selectedVariety.value = _selectedVariety.value` trong setTimeRange.
    val history: StateFlow<List<PricePoint>> = combine(_selectedVariety, _timeRangeDays) { variety, days ->
        variety to days
    }.flatMapLatest { (variety, days) ->
        if (variety == null) flowOf(emptyList())
        else marketRepository.getHistory(variety, days)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private var seedJob: kotlinx.coroutines.Job? = null

    init {
        seedIfNeededDeferred()
        observeAdRequirements()
    }

    private fun observeAdRequirements() {
        // Tự động quản lý tải/hủy quảng cáo khi trạng thái Premium, UMP Consent
        // hoặc trạng thái khởi tạo SDK thay đổi.
        viewModelScope.launch {
            combine(
                PremiumState.isPremium,
                adConsentManager.canRequestAds,
                adConsentManager.sdkState
            ) { isPremium, canRequest, sdkState ->
                AdsEligibility(
                    eligible = !isPremium && canRequest && sdkState is MobileAdsSdkState.Ready,
                    adRemoved = isPremium || !canRequest
                )
            }
                .distinctUntilChanged()
                .collect { eligibility ->
                if (eligibility.adRemoved) {
                    // Mất consent hoặc nâng Premium giữa phiên: hủy toàn bộ ad đang hiển thị
                    // và vô hiệu hóa callback của request đang chạy.
                    nativeAdLoaderManager.destroyAllAds()
                }
                if (eligibility.eligible) {
                    nativeAdLoaderManager.loadAd(NativeAdPlacement.MARKET)
                    nativeAdLoaderManager.loadAd(NativeAdPlacement.MARKET_PRICES)
                }
            }
        }
    }

    fun seedIfNeededDeferred() {
        if (seedJob == null || seedJob?.isActive == false) {
            seedJob = viewModelScope.launch {
                try {
                    marketRepository.seedMockDataIfEmpty()
                    // Auto-fetch from Supabase on startup
                    refreshFromSupabase()
                } finally {
                    _isLoading.value = false
                }
            }
        }
    }

    /**
     * One-shot refresh from Supabase — call when user opens Market tab or pull-to-refresh.
     */
    fun refreshFromSupabase() {
        viewModelScope.launch {
            _isLoading.value = true
            _refreshError.value = null

            val result = marketRepository.refreshFromSupabase(forceRefresh = true)
            result.fold(
                onSuccess = {
                    android.util.Log.d("MarketVM", "Loaded prices from Supabase")
                },
                onFailure = { error ->
                    android.util.Log.e("MarketVM", "Supabase fetch error: ${error.message}", error)
                    val fallback = context.getString(R.string.market_connection_error)
                    _refreshError.value = context.getString(
                        R.string.market_refresh_error,
                        error.message ?: fallback
                    )
                }
            )
            _isLoading.value = false
        }
    }

    fun clearRefreshError() {
        _refreshError.value = null
    }

    fun selectVariety(variety: String?) {
        _selectedVariety.value = variety
    }

    fun setTimeRange(days: Int) {
        _timeRangeDays.value = days
        // combine(_selectedVariety, _timeRangeDays) tự động phát lại history — không cần hack nữa.
    }

    fun setTrendFilter(trend: String?) {
        _filter.value = pruneStaleDependentFilters(_filter.value.copy(trend = trend))
    }

    fun setVarietyFilter(variety: String?) {
        _filter.value = _filter.value.copy(variety = variety?.takeIf { it.isNotBlank() })
    }

    fun setRegionFilter(region: String?) {
        _filter.value = pruneStaleDependentFilters(_filter.value.copy(region = region))
    }

    fun setRiceTypeFilter(riceType: String?) {
        _filter.value = pruneStaleDependentFilters(_filter.value.copy(riceType = riceType))
    }

    fun setPriceRangeFilter(range: MarketPriceRange) {
        _filter.value = pruneStaleDependentFilters(_filter.value.copy(priceRange = range))
    }

    fun setPriceSort(sort: MarketPriceSort) {
        _filter.value = _filter.value.copy(sort = sort)
    }

    private fun pruneStaleDependentFilters(candidate: MarketFilter): MarketFilter {
        val currentAll = allPrices.value
        if (currentAll.isEmpty()) return candidate

        var adjusted = candidate
        if (adjusted.region != null) {
            val availableRegions = applyMarketFilter(
                all = currentAll,
                filter = adjusted.copy(region = null, variety = null)
            )
            if (availableRegions.none { it.region.equals(adjusted.region, ignoreCase = true) }) {
                adjusted = adjusted.copy(region = null)
            }
        }
        if (adjusted.riceType != null) {
            val availableTypes = applyMarketFilter(
                all = currentAll,
                filter = adjusted.copy(riceType = null, variety = null)
            )
            if (availableTypes.none { it.riceType.equals(adjusted.riceType, ignoreCase = true) }) {
                adjusted = adjusted.copy(riceType = null)
            }
        }
        return adjusted
    }

    fun clearFilters() {
        _filter.value = MarketFilter()
    }

    fun loadNativeAd(forceReload: Boolean = false) {
        nativeAdLoaderManager.loadAd(NativeAdPlacement.MARKET, forceReload)
    }

    fun loadPricesNativeAd(forceReload: Boolean = false) {
        nativeAdLoaderManager.loadAd(NativeAdPlacement.MARKET_PRICES, forceReload)
    }

    override fun onCleared() {
        nativeAdLoaderManager.destroyAd(NativeAdPlacement.MARKET)
        nativeAdLoaderManager.destroyAd(NativeAdPlacement.MARKET_PRICES)
    }
}
