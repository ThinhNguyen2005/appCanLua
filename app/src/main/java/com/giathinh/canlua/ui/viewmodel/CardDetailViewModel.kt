package com.giathinh.canlua.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giathinh.canlua.data.location.LocationProvider
import com.giathinh.canlua.data.model.Card
import com.giathinh.canlua.data.model.WeightEntry
import com.giathinh.canlua.domain.CardError
import com.giathinh.canlua.domain.CardMutationResult
import com.giathinh.canlua.repository.SyncableCardRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface CardDetailUiEvent {
    data object CardSaved : CardDetailUiEvent
    data class PaymentAdded(val amount: Double) : CardDetailUiEvent
    data class LockChanged(val cardId: Long, val isLocked: Boolean) : CardDetailUiEvent
    data class BagUpdated(val bagIndex: Int, val weight: Double) : CardDetailUiEvent
    data class BagDeleted(val entry: WeightEntry, val bagIndex: Int) : CardDetailUiEvent
    data object BagRestored : CardDetailUiEvent
    data object LocationUpdated : CardDetailUiEvent
    data object LocationFailed : CardDetailUiEvent
    data class MutationFailed(val error: CardError?) : CardDetailUiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CardDetailViewModel @Inject constructor(
    private val repository: SyncableCardRepository,
    private val locationProvider: LocationProvider
) : ViewModel() {

    private val _cardId = MutableStateFlow<Long?>(null)

    val currentCard: StateFlow<Card?> = _cardId
        .flatMapLatest { id ->
            if (id == null || id <= 0L) flowOf(null)
            else repository.getCardByIdFlow(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _events = MutableSharedFlow<CardDetailUiEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    val weightEntries: StateFlow<List<WeightEntry>> = _cardId
        .flatMapLatest { id ->
            if (id == null || id <= 0L) flowOf(emptyList())
            else repository.getWeightEntriesByCardId(id)
        }
        .onEach { _isLoading.value = false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun loadCardById(cardId: Long) {
        if (_cardId.value != cardId) {
            _isLoading.value = true
            _cardId.value = cardId
        } else {
            _isLoading.value = false
        }
    }

    suspend fun refreshCard(cardId: Long) {
        if (_cardId.value != cardId) {
            _isLoading.value = true
            _cardId.value = cardId
        }
        try {
            repository.getCardById(cardId)
        } finally {
            _isLoading.value = false
        }
    }

    private fun updateCardField(cardId: Long, recalculate: Boolean = true, transform: (Card) -> Card) {
        viewModelScope.launch {
            val result = repository.patchCard(cardId, recalculate = recalculate, transform = transform)
            if (result is CardMutationResult.Failure) {
                _events.emit(CardDetailUiEvent.MutationFailed(result.error))
            }
        }
    }

    fun updateCard(card: Card) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                // Atomic: field nghiệp vụ + ledger delta (cọc/đã trả) + recalc trong 1 transaction.
                when (val result = repository.editCardFinancials(card, java.util.UUID.randomUUID().toString())) {
                    is CardMutationResult.Success -> _events.emit(CardDetailUiEvent.CardSaved)
                    is CardMutationResult.Failure -> _events.emit(CardDetailUiEvent.MutationFailed(result.error))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun deleteCard(card: Card, onDeleted: () -> Unit = {}) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                repository.deleteCard(card)
                withContext(Dispatchers.Main.immediate) {
                    onDeleted()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun updateCardName(cardId: Long, name: String) {
        if (name.isBlank()) return
        updateCardField(cardId, recalculate = false) { it.copy(name = name.trim()) }
    }

    fun updateCardBagWeight(cardId: Long, bagWeight: Double) =
        updateCardField(cardId) { it.copy(bagWeight = bagWeight) }

    fun updateCardImpurityWeight(cardId: Long, impurityWeight: Double) =
        updateCardField(cardId) { it.copy(impurityWeight = impurityWeight) }

    fun updateCardPricePerKg(cardId: Long, pricePerKg: Double) =
        updateCardField(cardId) { it.copy(pricePerKg = pricePerKg) }

    fun updateCardMoisture(cardId: Long, moisturePercent: Double) =
        updateCardField(cardId) { it.copy(moisturePercent = moisturePercent) }

    fun updateCardRiceVariety(cardId: Long, variety: String) =
        updateCardField(cardId, recalculate = false) { it.copy(riceVariety = variety) }

    fun updateCardSeasonLabel(cardId: Long, seasonLabel: String) =
        updateCardField(cardId, recalculate = false) { it.copy(seasonLabel = seasonLabel) }

    fun updateCardTraderPhone(cardId: Long, phone: String) =
        updateCardField(cardId, recalculate = false) { it.copy(traderPhone = phone.trim()) }

    fun updateCardFieldAddress(cardId: Long, address: String) =
        updateCardField(cardId, recalculate = false) { it.copy(fieldAddress = address.trim()) }

    fun refreshFieldLocation(cardId: Long) {
        viewModelScope.launch {
            try {
                val geo = locationProvider.getCurrentLocation(forceFresh = true)
                if (geo == null) {
                    _events.emit(CardDetailUiEvent.LocationFailed)
                    return@launch
                }
                val address = runCatching { locationProvider.reverseGeocode(geo.lat, geo.lon) }.getOrNull().orEmpty()
                val card = repository.getCardById(cardId)
                if (card == null) {
                    _events.emit(CardDetailUiEvent.MutationFailed(CardError.NotFound))
                    return@launch
                }
                repository.updateCard(
                    card.copy(
                        latitude = geo.lat,
                        longitude = geo.lon,
                        fieldAddress = address.ifBlank { card.fieldAddress }
                    )
                )
                _events.emit(CardDetailUiEvent.LocationUpdated)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.LocationFailed)
            }
        }
    }

    fun addPayment(cardId: Long, amount: Double, description: String? = null) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                // Atomic + idempotent: ledger + recalc + revision trong 1 transaction.
                when (
                    val result = repository.addPayment(
                        cardId,
                        amount,
                        description,
                        java.util.UUID.randomUUID().toString()
                    )
                ) {
                    is CardMutationResult.Success -> _events.emit(CardDetailUiEvent.PaymentAdded(amount))
                    is CardMutationResult.Failure -> _events.emit(CardDetailUiEvent.MutationFailed(result.error))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun toggleCardLock(cardId: Long) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val card = repository.getCardById(cardId)
                if (card == null) {
                    _events.emit(CardDetailUiEvent.MutationFailed(CardError.NotFound))
                    return@launch
                }
                val targetLocked = !card.isLocked
                when (val result = repository.setCardLocked(cardId, card.revision, targetLocked)) {
                    is CardMutationResult.Success ->
                        _events.emit(CardDetailUiEvent.LockChanged(cardId, result.card.isLocked))
                    is CardMutationResult.Failure ->
                        _events.emit(CardDetailUiEvent.MutationFailed(result.error))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun updateCardWeighOptions(
        cardId: Long,
        impurityIsPercent: Boolean,
        bagMethodIsSampling: Boolean,
        bagSampleCount: Int,
        bagSampleTotalWeight: Double,
        weightInputMode: String
    ) = updateCardField(cardId) {
        val rule = com.giathinh.canlua.domain.WeighDefaultsResolver.normalizeBagRule(
            isSampling = bagMethodIsSampling,
            sampleCount = bagSampleCount,
            sampleTotalWeight = bagSampleTotalWeight,
            fallbackBagWeight = it.bagWeight
        )
        it.copy(
            impurityIsPercent = impurityIsPercent,
            bagWeight = rule.bagWeight,
            bagMethodIsSampling = rule.isSampling,
            bagSampleCount = rule.sampleCount,
            bagSampleTotalWeight = rule.sampleTotalWeight,
            weightInputMode = weightInputMode
        )
    }

    fun updateWeightEntry(entry: WeightEntry, bagIndex: Int = 0) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                repository.updateWeightEntry(entry)
                repository.updateCardCalculations(entry.cardId)
                _events.emit(CardDetailUiEvent.BagUpdated(bagIndex, entry.weight))
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun deleteWeightEntry(entry: WeightEntry, bagIndex: Int = 0) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                repository.deleteWeightEntry(entry)
                repository.updateCardCalculations(entry.cardId)
                _events.emit(CardDetailUiEvent.BagDeleted(entry, bagIndex))
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun restoreWeightEntry(entry: WeightEntry) {
        if (!_isMutating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val restoredCount = repository.addWeightEntryAndRecalc(entry.cardId, entry.weight)
                if (restoredCount != null) {
                    _events.emit(CardDetailUiEvent.BagRestored)
                } else {
                    _events.emit(CardDetailUiEvent.MutationFailed(CardError.NotFound))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.emit(CardDetailUiEvent.MutationFailed(null))
            } finally {
                _isMutating.value = false
            }
        }
    }
}
