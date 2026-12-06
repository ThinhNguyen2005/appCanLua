package com.giathinh.canlua.ui.screen

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.giathinh.canlua.R
import com.giathinh.canlua.ads.AdPlacementPolicy
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.data.model.Card
import com.giathinh.canlua.repository.SyncStatus
import com.giathinh.canlua.ui.component.CardItem
import com.giathinh.canlua.ui.component.market.NativeAdCard
import com.giathinh.canlua.ui.component.market.NativeAdStyle
import com.giathinh.canlua.ui.component.cardlist.CardListEmptyState
import com.giathinh.canlua.ui.component.cardlist.CardListFilterBar
import com.giathinh.canlua.ui.component.cardlist.CardListFilterSheet
import com.giathinh.canlua.ui.component.cardlist.CardListSkeleton
import com.giathinh.canlua.ui.component.cardlist.CardListSummaryCard
import com.giathinh.canlua.ui.component.cardlist.DeleteCardConfirmDialog
import com.giathinh.canlua.ui.feedback.LocalAppToast
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.motion.rememberDelayedLoading
import com.giathinh.canlua.ui.navigation.navigateSingleTop
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.theme.AppDimensions
import com.giathinh.canlua.ui.util.BottomBarVisibility
import com.giathinh.canlua.ui.viewmodel.CardListViewModel
import com.giathinh.canlua.ui.viewmodel.CardQuickFilter
import com.giathinh.canlua.ui.viewmodel.DeleteCardEvent
import com.giathinh.canlua.ui.viewmodel.ProfileViewModel
import com.giathinh.canlua.ui.viewmodel.SyncViewModel
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.util.TrackScreenRender
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd

private const val SCREEN_NAME_SCALE = "scale"
private const val ROLE_TRADER = "TRADER"
private const val KEY_SUMMARY_HEADER = "summary_header"
private const val KEY_FILTER_BAR = "filter_bar"
private const val KEY_EMPTY = "empty"
private const val KEY_CARD_LIST_FEED_AD = "card_list_feed_ad"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CardListScreen(
    navController: NavController,
    onOpenCreateCard: () -> Unit = {}
) {
    TrackScreenRender(SCREEN_NAME_SCALE)
    val viewModel: CardListViewModel = hiltViewModel()
    val profileViewModel: ProfileViewModel = hiltViewModel()
    val syncViewModel: SyncViewModel = hiltViewModel()

    CardListScreenContent(
        navController = navController,
        viewModel = viewModel,
        profileViewModel = profileViewModel,
        syncViewModel = syncViewModel,
        onOpenCreateCard = onOpenCreateCard
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CardListScreenContent(
    navController: NavController,
    viewModel: CardListViewModel,
    profileViewModel: ProfileViewModel,
    syncViewModel: SyncViewModel,
    onOpenCreateCard: () -> Unit = {}
) {
    val cards by viewModel.cards.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val showSkeleton = rememberDelayedLoading(isLoading && cards.isEmpty())
    val selectedFilter by viewModel.selectedVarietyFilter.collectAsStateWithLifecycle()
    val availableVarieties by viewModel.availableVarieties.collectAsStateWithLifecycle()
    val selectedSeason by viewModel.selectedSeasonFilter.collectAsStateWithLifecycle()
    val availableSeasons by viewModel.availableSeasons.collectAsStateWithLifecycle()
    val quickFilter by viewModel.quickFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val profileState by profileViewModel.profile.collectAsStateWithLifecycle(initialValue = null)
    val syncStatus by syncViewModel.syncStatus.collectAsStateWithLifecycle()
    val lastSyncTime by syncViewModel.lastSyncTime.collectAsStateWithLifecycle()
    val isPremium by PremiumState.isPremium.collectAsStateWithLifecycle()
    val nativeAdState by viewModel.nativeAdState.collectAsStateWithLifecycle()

    val appToast = LocalAppToast.current

    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var cardToDelete by remember { mutableStateOf<Card?>(null) }
    var manualRefreshing by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        BottomBarVisibility.reset()
    }

    LaunchedEffect(manualRefreshing, syncStatus) {
        if (manualRefreshing && syncStatus !is SyncStatus.Syncing) {
            delay(150.milliseconds)
            manualRefreshing = false
        }
    }

    val deleteErrorMsg = stringResource(R.string.card_list_delete_error_toast)
    val deleteSuccessTemplate = stringResource(R.string.card_list_delete_success_toast)
    val undoTrashLabel = stringResource(R.string.action_undo_trash)
    LaunchedEffect(viewModel, deleteSuccessTemplate, deleteErrorMsg, undoTrashLabel) {
        viewModel.deleteEvents.collect { event ->
            when (event) {
                is DeleteCardEvent.Success -> {
                    appToast.undo(
                        text = deleteSuccessTemplate.format(event.cardName),
                        actionLabel = undoTrashLabel,
                        onAction = { navController.navigateSingleTop("deleted_cards") }
                    )
                }
                DeleteCardEvent.Error -> appToast.error(deleteErrorMsg)
            }
        }
    }

    val isTrader = profileState?.role == ROLE_TRADER

    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")) }
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }
    val todayDateStr = remember(cards) { dateFormat.format(Calendar.getInstance().time) }
    val yesterdayDateStr = remember(cards) {
        Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.let { dateFormat.format(it.time) }
    }

    val groupedCards = remember(cards) {
        cards.groupBy { card -> dateFormat.format(card.date) }
    }
    val loadedFeedAd = (nativeAdState as? NativeAdUiState.Success)?.nativeAd
    val feedAdSlot = remember(groupedCards, isPremium, isTrader, loadedFeedAd) {
        val ad = loadedFeedAd ?: return@remember null
        val orderedIds = groupedCards.values.flatten().map { it.id }
        val anchorId = AdPlacementPolicy.computeCardListAdAnchorCardId(
            orderedCardIds = orderedIds,
            isPremium = isPremium,
            isTrader = isTrader,
            hasLoadedAd = true
        )
        anchorId?.let { it to ad }
    }
    val todayCards = remember(groupedCards, todayDateStr) {
        groupedCards[todayDateStr].orEmpty()
    }
    val latestDateEntry = remember(groupedCards) {
        groupedCards.entries.firstOrNull()
    }
    val hasTodayCards = todayCards.isNotEmpty()
    val summaryCards = if (hasTodayCards) todayCards else (latestDateEntry?.value.orEmpty())
    val isLatestFallback = !hasTodayCards && summaryCards.isNotEmpty()

    val summaryTitlePrefix = when {
        hasTodayCards -> stringResource(R.string.card_list_today_prefix)
        isLatestFallback -> stringResource(R.string.card_list_latest_date_prefix, latestDateEntry?.key.orEmpty())
        else -> stringResource(R.string.card_list_today_prefix)
    }
    val summaryTotalKg = remember(summaryCards) { summaryCards.sumOf { it.totalWeight } }
    val summaryTotalAmount = remember(summaryCards) { summaryCards.sumOf { it.totalAmount } }
    val summaryAvgPricePerKg = remember(summaryCards) {
        val pricedCards = summaryCards.filter { it.pricePerKg > 0 }
        if (pricedCards.isEmpty()) null else pricedCards.map { it.pricePerKg }.average()
    }
    val summaryBagCount = remember(summaryCards) {
        val total = summaryCards.sumOf { it.bagCount }
        if (total <= 0) null else total
    }

    val onCardClick = remember(navController) {
        { id: Long -> navController.navigateSingleTop("card_detail/$id") }
    }
    val onContinueWeigh = remember(navController) {
        { id: Long -> navController.navigateSingleTop("weight_input/$id") }
    }
    val onCardDelete: (Card) -> Unit = remember {
        { card ->
            cardToDelete = card
            showDeleteConfirmDialog = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            val pullState = rememberPullToRefreshState()
            Crossfade(
                targetState = showSkeleton,
                label = "card_list_crossfade"
            ) { isSkeleton ->
                if (isSkeleton) {
                    CardListSkeleton(count = 3, listState = listState)
                } else {
                    PullToRefreshBox(
                        isRefreshing = manualRefreshing,
                        onRefresh = {
                            manualRefreshing = true
                            viewModel.refreshCards()
                            syncViewModel.syncAll()
                        },
                        state = pullState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            PullToRefreshDefaults.Indicator(
                                state = pullState,
                                isRefreshing = manualRefreshing,
                                color = AppColors.GreenPrimary,
                                containerColor = AppColors.GreenSurface,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .graphicsLayer {
                                        val p = pullState.distanceFraction.coerceIn(0f, 1f)
                                        scaleX = p
                                        scaleY = p
                                        alpha = p
                                    }
                            )
                        }
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = AppDimensions.SpacingMd,
                                end = AppDimensions.SpacingMd,
                                top = AppDimensions.SpacingXs,
                                bottom = AppDimensions.BottomBarHeight + AppDimensions.SpacingMd
                            ),
                            verticalArrangement = Arrangement.spacedBy(AppDimensions.SpacingXs)
                        ) {
                            item(key = KEY_SUMMARY_HEADER) {
                                val reducedMotion = LocalReducedMotion.current
                                var hasPlayedEntrance by rememberSaveable { mutableStateOf(false) }
                                val entryProgress = remember {
                                    Animatable(if (hasPlayedEntrance || reducedMotion) 1f else 0f)
                                }
                                val shiftPx = with(LocalDensity.current) { 8.dp.toPx() }
                                LaunchedEffect(reducedMotion) {
                                    if (!hasPlayedEntrance && !reducedMotion) {
                                        entryProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(
                                                durationMillis = AppMotion.DURATION_SHORT_MS,
                                                easing = AppMotion.EasingEmphasizedDecelerate
                                            )
                                        )
                                    } else {
                                        entryProgress.snapTo(1f)
                                    }
                                    hasPlayedEntrance = true
                                }
                                CardListSummaryCard(
                                    cardCount = summaryCards.size,
                                    totalKg = summaryTotalKg,
                                    totalAmount = summaryTotalAmount,
                                    syncStatus = syncStatus,
                                    showSyncStatus = false,
                                    avgPricePerKg = summaryAvgPricePerKg,
                                    bagCount = summaryBagCount,
                                    titlePrefix = summaryTitlePrefix,
                                    modifier = Modifier
                                        .animateItem()
                                        .graphicsLayer {
                                            alpha = entryProgress.value
                                            translationY = (1f - entryProgress.value) * shiftPx
                                        }
                                )
                            }

                            val showFilterBar = cards.isNotEmpty() ||
                                availableSeasons.isNotEmpty() ||
                                availableVarieties.isNotEmpty() ||
                                quickFilter != CardQuickFilter.ALL ||
                                searchQuery.isNotBlank() ||
                                selectedFilter != null ||
                                selectedSeason != null
                            if (showFilterBar) {
                                item(key = KEY_FILTER_BAR) {
                                    CardListFilterBar(
                                        selectedSeason = selectedSeason,
                                        selectedVariety = selectedFilter,
                                        onOpenFilter = { showFilterSheet = true },
                                        onClearSeason = { viewModel.setSeasonFilter(null) },
                                        onClearVariety = { viewModel.setVarietyFilter(null) },
                                        quickFilter = quickFilter,
                                        onQuickFilterChange = viewModel::setQuickFilter,
                                        searchQuery = searchQuery,
                                        onSearchQueryChange = viewModel::setSearchQuery,
                                        onClearAll = viewModel::clearFilters,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .animateItem()
                                    )
                                }
                            }

                            if (cards.isEmpty()) {
                                val isFiltered = selectedFilter != null ||
                                    selectedSeason != null ||
                                    quickFilter != CardQuickFilter.ALL ||
                                    searchQuery.isNotBlank()
                                item(key = KEY_EMPTY) {
                                    if (isFiltered) {
                                        CardListEmptyState(
                                            icon = Icons.Default.Info,
                                            title = stringResource(R.string.card_list_empty_filter_title),
                                            subtitle = stringResource(R.string.card_list_empty_filter_subtitle),
                                            onSyncClick = null,
                                            actionButtonText = stringResource(R.string.card_list_clear_filter_action),
                                            onActionClick = viewModel::clearFilters,
                                            modifier = Modifier.animateItem()
                                        )
                                    } else {
                                        CardListEmptyState(
                                            onSyncClick = if (syncViewModel.isUserSignedIn && lastSyncTime == null) {
                                                { syncViewModel.syncAll() }
                                            } else {
                                                null
                                            },
                                            syncing = syncStatus is SyncStatus.Syncing,
                                            actionButtonText = stringResource(R.string.card_list_create_card_action),
                                            onActionClick = onOpenCreateCard,
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            } else {
                                groupedCards.forEach { (date, cardsInDay) ->
                                    stickyHeader(key = "header_$date") {
                                        val friendlyDateLabel = when (date) {
                                            todayDateStr -> stringResource(R.string.card_list_date_today_prefix, date)
                                            yesterdayDateStr -> stringResource(R.string.card_list_date_yesterday_prefix, date)
                                            else -> date
                                        }
                                        val dayTotalKg = remember(cardsInDay) { cardsInDay.sumOf { it.totalWeight } }
                                        val formattedDayKg = remember(dayTotalKg) { numberFormat.format(dayTotalKg) }

                                        // Phân cấp rõ tiêu đề nhóm ngày + số lượng phiếu + tổng kg + hỗ trợ TalkBack heading
                                        // Surface với background opaque để khi cuộn không bị card bên dưới lọt qua chữ
                                        Surface(
                                            color = AppColors.Surface,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(
                                                        top = AppDimensions.SpacingSm,
                                                        bottom = AppDimensions.SpacingXxs
                                                    )
                                                    .semantics { heading() },
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = friendlyDateLabel,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = AppColors.TextPrimary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(AppDimensions.CornerRadiusSm),
                                                    color = AppColors.SurfaceContainer
                                                ) {
                                                    Text(
                                                        text = stringResource(
                                                            R.string.card_list_day_summary_yield,
                                                            cardsInDay.size,
                                                            formattedDayKg
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = AppColors.TextSecondary,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(
                                                            horizontal = AppDimensions.SpacingXs,
                                                            vertical = 2.dp
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    dayCardsWithOptionalAd(
                                        cardsInDay = cardsInDay,
                                        feedAdSlot = feedAdSlot,
                                        onCardClick = onCardClick,
                                        onCardDelete = onCardDelete,
                                        onContinueWeigh = onContinueWeigh
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirmDialog && cardToDelete != null) {
        val targetCard = cardToDelete ?: return
        DeleteCardConfirmDialog(
            card = targetCard,
            onConfirm = {
                viewModel.deleteCard(targetCard)
                showDeleteConfirmDialog = false
                cardToDelete = null
            },
            onDismiss = {
                showDeleteConfirmDialog = false
                cardToDelete = null
            }
        )
    }

    if (showFilterSheet) {
        CardListFilterSheet(
            availableSeasons = availableSeasons,
            availableVarieties = availableVarieties,
            selectedSeason = selectedSeason,
            selectedVariety = selectedFilter,
            onSelectSeason = viewModel::setSeasonFilter,
            onSelectVariety = viewModel::setVarietyFilter,
            onClearFilters = viewModel::clearFilters,
            onDismiss = { showFilterSheet = false },
            selectedQuickFilter = quickFilter,
            onSelectQuickFilter = viewModel::setQuickFilter
        )
    }
}

private fun LazyListScope.dayCardsWithOptionalAd(
    cardsInDay: List<Card>,
    feedAdSlot: Pair<Long, NativeAd>?,
    onCardClick: (Long) -> Unit,
    onCardDelete: (Card) -> Unit,
    onContinueWeigh: (Long) -> Unit
) {
    val anchorId = feedAdSlot?.first
    val splitIndex = if (anchorId != null) cardsInDay.indexOfFirst { it.id == anchorId } else -1
    val slices = if (splitIndex >= 0) {
        listOf(
            cardsInDay.subList(0, splitIndex + 1),
            cardsInDay.subList(splitIndex + 1, cardsInDay.size)
        )
    } else {
        listOf(cardsInDay)
    }
    slices.forEachIndexed { sliceIndex, slice ->
        if (slice.isNotEmpty()) {
            items(items = slice, key = { it.id }) { card ->
                CardItem(
                    card = card,
                    onClick = onCardClick,
                    onDelete = onCardDelete,
                    modifier = Modifier.animateItem(),
                    onContinueWeigh = onContinueWeigh
                )
            }
        }
        if (sliceIndex == 0 && splitIndex >= 0 && feedAdSlot != null) {
            item(key = KEY_CARD_LIST_FEED_AD) {
                NativeAdCard(
                    nativeAd = feedAdSlot.second,
                    modifier = Modifier
                        .padding(vertical = AppDimensions.SpacingXxs)
                        .animateItem(),
                    style = NativeAdStyle.FEED_INLINE
                )
            }
        }
    }
}