package com.giathinh.canlua.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giathinh.canlua.data.model.Card
import com.giathinh.canlua.domain.CardError
import com.giathinh.canlua.domain.CardMutationResult
import com.giathinh.canlua.repository.SyncableCardRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.giathinh.canlua.ads.AdConsentManager
import com.giathinh.canlua.ads.MobileAdsSdkState
import com.giathinh.canlua.ads.NativeAdLoaderManager
import com.giathinh.canlua.ads.NativeAdPlacement
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.data.location.LocationProvider
import com.giathinh.canlua.repository.SettingsRepository
import com.giathinh.canlua.util.PremiumState
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Date

enum class CardQuickFilter {
    ALL,
    UNLOCKED,
    UNPRICED,
    UNPAID
}

@OptIn(FlowPreview::class)
@HiltViewModel
class CardListViewModel @Inject constructor(
    private val repository: SyncableCardRepository,
    private val settingsRepository: SettingsRepository,
    private val locationProvider: LocationProvider,
    private val nativeAdLoaderManager: NativeAdLoaderManager,
    private val adConsentManager: AdConsentManager
) : ViewModel() {

    val nativeAdState: StateFlow<NativeAdUiState> =
        nativeAdLoaderManager.adStateFor(NativeAdPlacement.CARD_LIST)

    init {
        observeAdRequirements()
    }

    private fun observeAdRequirements() {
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
                        nativeAdLoaderManager.destroyAllAds()
                    }
                    if (eligibility.eligible) {
                        nativeAdLoaderManager.loadAd(NativeAdPlacement.CARD_LIST)
                    }
                }
        }
    }

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _deleteEvents = MutableSharedFlow<DeleteCardEvent>()
    val deleteEvents = _deleteEvents.asSharedFlow()

    private val _isCreatingCard = MutableStateFlow(false)
    val isCreatingCard: StateFlow<Boolean> = _isCreatingCard.asStateFlow()

    private val _createCardEvents = MutableSharedFlow<CreateCardEvent>(extraBufferCapacity = 4)
    val createCardEvents = _createCardEvents.asSharedFlow()

    private val _selectedVarietyFilter = MutableStateFlow<String?>(null)
    val selectedVarietyFilter: StateFlow<String?> = _selectedVarietyFilter.asStateFlow()

    private val _selectedSeasonFilter = MutableStateFlow<String?>(null)
    val selectedSeasonFilter: StateFlow<String?> = _selectedSeasonFilter.asStateFlow()

    private val _quickFilter = MutableStateFlow(CardQuickFilter.ALL)
    val quickFilter: StateFlow<CardQuickFilter> = _quickFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val debouncedSearchQuery = _searchQuery
        .debounce { query -> if (query.isBlank()) 0L else 150L }

    val cards: StateFlow<List<Card>> = combine(
        repository.getAllCards(),
        _selectedVarietyFilter,
        _selectedSeasonFilter,
        _quickFilter,
        debouncedSearchQuery
    ) { all, variety, season, quick, query ->
        val normalizedQuery = query.trim()
        all.filter { card ->
            val matchesVariety = variety == null || card.riceVariety == variety
            val matchesSeason = season == null || card.seasonLabel == season
            val matchesQuick = when (quick) {
                CardQuickFilter.ALL -> true
                CardQuickFilter.UNLOCKED -> !card.isLocked
                CardQuickFilter.UNPRICED -> card.pricePerKg <= 0.0
                CardQuickFilter.UNPAID -> !card.isPaid && (card.remainingAmount > 0.0 || card.totalAmount > 0.0)
            }
            val matchesQuery = normalizedQuery.isBlank() ||
                card.name.contains(normalizedQuery, ignoreCase = true) ||
                card.traderName.contains(normalizedQuery, ignoreCase = true) ||
                card.riceVariety.contains(normalizedQuery, ignoreCase = true)
            matchesVariety && matchesSeason && matchesQuick && matchesQuery
        }
    }.onEach { _isLoading.value = false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val availableVarieties: StateFlow<List<String>> = repository.getDistinctRiceVarieties()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suggestedRiceVarieties: StateFlow<List<String>> = repository.getSuggestedRiceVarieties()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val availableSeasons: StateFlow<List<String>> = repository.getDistinctSeasons()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun refreshCards() {
        _isLoading.value = false
    }

    fun setVarietyFilter(variety: String?) {
        _selectedVarietyFilter.value = variety
    }

    fun setSeasonFilter(season: String?) {
        _selectedSeasonFilter.value = season
    }

    fun setQuickFilter(filter: CardQuickFilter) {
        _quickFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearFilters() {
        _selectedVarietyFilter.value = null
        _selectedSeasonFilter.value = null
        _quickFilter.value = CardQuickFilter.ALL
        _searchQuery.value = ""
    }

    @Suppress("LongParameterList")
    fun createNewCard(
        name: String,
        cccd: String?,
        traderName: String,
        pricePerKg: Double,
        depositAmount: Double = 0.0,
        riceVariety: String = "",
        moisturePercent: Double = 0.0,
        seasonLabel: String = "",
        traderPhone: String = "",
        impurityWeight: Double = 0.0,
        recordLocation: Boolean = false
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) return
        if (!_isCreatingCard.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                val geo = if (recordLocation) {
                    runCatching { locationProvider.getCurrentLocation(forceFresh = true) }.getOrNull()
                } else null
                val address = geo?.let {
                    runCatching { locationProvider.reverseGeocode(it.lat, it.lon) }.getOrNull()
                }.orEmpty()

                val defaults = settingsRepository.getWeighDefaults()
                val computedBagWeight = com.giathinh.canlua.domain.WeighDefaultsResolver.normalizeBagRule(
                    isSampling = defaults.bagMethodIsSampling,
                    sampleCount = defaults.bagSampleCount,
                    sampleTotalWeight = defaults.bagSampleTotalWeight,
                    fallbackBagWeight = 1.0 / 8.0
                ).bagWeight

                val newCard = Card(
                    name = trimmedName,
                    cccd = cccd,
                    traderName = traderName.trim(),
                    date = Date(),
                    pricePerKg = pricePerKg,
                    depositAmount = depositAmount,
                    riceVariety = riceVariety,
                    moisturePercent = moisturePercent,
                    seasonLabel = seasonLabel,
                    latitude = geo?.lat,
                    longitude = geo?.lon,
                    traderPhone = traderPhone.trim(),
                    fieldAddress = address,
                    bagWeight = computedBagWeight,
                    impurityWeight = impurityWeight,
                    impurityIsPercent = defaults.impurityIsPercent,
                    bagMethodIsSampling = defaults.bagMethodIsSampling,
                    bagSampleCount = defaults.bagSampleCount,
                    bagSampleTotalWeight = defaults.bagSampleTotalWeight,
                    weightInputMode = defaults.weightInputMode
                )
                // Tạo phiếu + cọc trong MỘT transaction (idempotent theo operationId).
                val result = repository.createCardWithDeposit(
                    newCard,
                    depositAmount,
                    java.util.UUID.randomUUID().toString()
                )
                when (result) {
                    is CardMutationResult.Success -> _createCardEvents.emit(CreateCardEvent.Success(result.card.id))
                    is CardMutationResult.Failure -> _createCardEvents.emit(CreateCardEvent.Error(result.error))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _createCardEvents.emit(CreateCardEvent.Error(null))
            } finally {
                _isCreatingCard.value = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        nativeAdLoaderManager.destroyAd(NativeAdPlacement.CARD_LIST)
    }

    fun deleteCard(card: Card) {
        viewModelScope.launch {
            val event = runCatching {
                repository.deleteCard(card)
            }.fold(
                onSuccess = { DeleteCardEvent.Success(card.name) },
                onFailure = { DeleteCardEvent.Error }
            )
            _deleteEvents.emit(event)
        }
    }
}

sealed interface CreateCardEvent {
    data class Success(val cardId: Long) : CreateCardEvent
    data class Error(val error: CardError?) : CreateCardEvent
}

sealed interface DeleteCardEvent {
    data class Success(val cardName: String) : DeleteCardEvent
    data object Error : DeleteCardEvent
}
