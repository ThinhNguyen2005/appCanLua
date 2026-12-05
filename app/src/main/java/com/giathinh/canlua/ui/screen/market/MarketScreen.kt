package com.giathinh.canlua.ui.screen.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.PriceChange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.giathinh.canlua.R
import com.giathinh.canlua.util.HapticUtil
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.giathinh.canlua.data.firestore.FirestoreRicePrice
import com.giathinh.canlua.ui.component.market.MarketSkeleton
import com.giathinh.canlua.ui.component.market.BidEditorSheet
import com.giathinh.canlua.ui.component.market.MarketSkeletonList
import com.giathinh.canlua.ads.AdPlacementPolicy
import com.giathinh.canlua.ads.InterstitialTrigger
import com.giathinh.canlua.ads.LocalInterstitialAdManager
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.ui.component.market.MarketPriceFilterBar
import com.giathinh.canlua.ui.component.market.MarketPriceFilterSheet
import com.giathinh.canlua.ui.component.market.NativeAdCard
import com.giathinh.canlua.ui.component.market.NativeAdStyle
import com.giathinh.canlua.ui.component.market.NewsSection
import com.giathinh.canlua.ui.component.market.RicePriceCard
import com.giathinh.canlua.ui.feedback.LocalAppToast
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.BottomBarVisibility
import com.giathinh.canlua.ui.util.isScrollingUp
import com.giathinh.canlua.ui.viewmodel.MarketPriceRange
import com.giathinh.canlua.ui.viewmodel.MarketPriceSort
import com.giathinh.canlua.ui.viewmodel.MarketViewModel
import com.giathinh.canlua.ui.viewmodel.NewsViewModel
import com.giathinh.canlua.ui.viewmodel.ProfileViewModel
import com.giathinh.canlua.ui.viewmodel.TraderBidsViewModel
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.util.TrackScreenRender
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MarketScreen(
    onUpgradeClick: () -> Unit = {}
) {
    TrackScreenRender("market")
    val viewModel: MarketViewModel = hiltViewModel()
    val newsViewModel: NewsViewModel = hiltViewModel()
    val profileViewModel: ProfileViewModel = hiltViewModel()
    val bidsViewModel: TraderBidsViewModel = hiltViewModel()

    LaunchedEffect(Unit) {
        newsViewModel.loadData()
    }

    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val prices by viewModel.prices.collectAsStateWithLifecycle()
    val newsArticles by newsViewModel.articles.collectAsStateWithLifecycle()
    val showSkeleton = isLoading && prices.isEmpty() && newsArticles.isEmpty()

    Crossfade(
        targetState = showSkeleton,
        label = "market_crossfade"
    ) { isSkeleton ->
        if (isSkeleton) {
            MarketSkeleton()
        } else {
            MarketScreenContent(
                viewModel = viewModel,
                newsViewModel = newsViewModel,
                profileViewModel = profileViewModel,
                bidsViewModel = bidsViewModel,
                onUpgradeClick = onUpgradeClick
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MarketScreenContent(
    viewModel: MarketViewModel,
    newsViewModel: NewsViewModel,
    profileViewModel: ProfileViewModel,
    bidsViewModel: TraderBidsViewModel,
    onUpgradeClick: () -> Unit = {}
) {
    val prices by viewModel.prices.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val refreshError by viewModel.refreshError.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val filterOptions by viewModel.filterOptions.collectAsStateWithLifecycle()
    
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val activePage by remember { derivedStateOf { pagerState.currentPage } }
    val isNewsActive = activePage == 0

    LaunchedEffect(isNewsActive) {
        if (isNewsActive) {
            newsViewModel.loadData()
        }
    }

    val newsArticles by newsViewModel.articles.collectAsStateWithLifecycle()
    val newsTopic by newsViewModel.selectedTopic.collectAsStateWithLifecycle()
    val newsUi by newsViewModel.ui.collectAsStateWithLifecycle()
    val profile by profileViewModel.profile.collectAsStateWithLifecycle(initialValue = null)
    val isTrader = profile?.role == "TRADER"
    val isPremium by PremiumState.isPremium.collectAsStateWithLifecycle()
    val nativeAdState by viewModel.nativeAdState.collectAsStateWithLifecycle()
    val pricesNativeAdState by viewModel.pricesNativeAdState.collectAsStateWithLifecycle()
    val myBids by bidsViewModel.myBids.collectAsStateWithLifecycle()
    val bidUiState by bidsViewModel.uiState.collectAsStateWithLifecycle()
    val screenContext = LocalContext.current
    val appToast = LocalAppToast.current
    val interstitialAdManager = LocalInterstitialAdManager.current

    val editorSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val priceFilterSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var showPriceFilterSheet by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val newsListState = rememberLazyListState()
    val pricesListState = rememberLazyListState()

    val newsScrollingUp = newsListState.isScrollingUp()
    val pricesScrollingUp = pricesListState.isScrollingUp()
    val scrollingUp = if (pagerState.currentPage == 0) newsScrollingUp else pricesScrollingUp

    LaunchedEffect(scrollingUp) {
        com.giathinh.canlua.ui.util.BottomBarVisibility.set(scrollingUp)
    }

    DisposableEffect(Unit) {
        onDispose {
            com.giathinh.canlua.ui.util.BottomBarVisibility.reset()
        }
    }

    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomContentPadding = remember(navBarPadding) { 96.dp + navBarPadding }
    val bottomFabPadding = remember(navBarPadding) { 80.dp + navBarPadding }

    val fabVisible = scrollingUp || prices.isEmpty()
    val fabExpanded = pricesScrollingUp || myBids.isEmpty()

    var showEditor by remember { mutableStateOf(false) }
    var editingBid by remember { mutableStateOf<FirestoreRicePrice?>(null) }
    var deletingBidId by remember { mutableStateOf<String?>(null) }

    val onSubmitBid = remember(bidsViewModel) {
        { variety: String, pMin: Double, pMax: Double, region: String, trend: String, note: String, riceType: String, existingId: String? ->
            bidsViewModel.submitBid(variety, pMin, pMax, region, trend, note, riceType, existingId)
        }
    }
    val onDismissEditor = remember {
        {
            showEditor = false
            editingBid = null
        }
    }

    LaunchedEffect(bidUiState.successMessage, bidUiState.errorMessage) {
        bidUiState.successMessage?.let { msg ->
            bidsViewModel.clearMessage()
            showEditor = false
            editingBid = null
            appToast.success(msg)
            interstitialAdManager?.recordMeaningfulTaskCompleted(
                taskKey = "bid_published:${System.nanoTime()}",
                role = "TRADER",
                taskType = "bid_published",
            )
            interstitialAdManager?.maybeShow(
                context = screenContext,
                trigger = InterstitialTrigger.TRADER_BID_PUBLISHED,
                isTrader = true,
                route = "market",
            )
        }
        bidUiState.errorMessage?.let { err ->
            bidsViewModel.clearMessage()
            appToast.error(err)
        }
    }

    LaunchedEffect(refreshError) {
        refreshError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearRefreshError()
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = bottomFabPadding)
            )
        },
        floatingActionButton = {
            if (isTrader && pagerState.currentPage == 1) {
                val context = LocalContext.current
                AnimatedVisibility(
                    visible = fabVisible,
                    enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                            slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 2 },
                    exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) +
                            slideOutVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 2 }
                ) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            HapticUtil.tick(context)
                            editingBid = null
                            showEditor = true
                        },
                        expanded = fabExpanded,
                        icon = {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.market_post_bid_fab))
                        },
                        text = { Text(stringResource(R.string.market_post_bid_fab), fontWeight = FontWeight.SemiBold) },
                        containerColor = AppColors.GreenPrimary,
                        contentColor = AppColors.CardBg,
                        modifier = Modifier.padding(bottom = bottomFabPadding),
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            MarketTabRow(
                selectedTab = pagerState.currentPage,
                onSelect = { tab ->
                    scope.launch { pagerState.animateScrollToPage(tab) }
                }
            )

            val onNewsRefresh = remember {
                {
                    newsViewModel.refresh()
                    viewModel.loadNativeAd(forceReload = true)
                }
            }
            val onRefreshNewsPage = remember {
                {
                    newsViewModel.refresh()
                    viewModel.loadNativeAd(forceReload = true)
                }
            }
            val onSelectTopic = remember { newsViewModel::selectTopic }
            val onDismissError = remember { newsViewModel::clearError }
            val onRefreshPrices = remember {
                {
                    viewModel.refreshFromSupabase()
                    viewModel.loadPricesNativeAd(forceReload = true)
                }
            }
            val onSelectTrend = remember { viewModel::setTrendFilter }
            val onFilterVariety = remember { viewModel::setVarietyFilter }
            val onClearFilters = remember { viewModel::clearFilters }
            val onEditBid = remember {
                { bid: FirestoreRicePrice ->
                    editingBid = bid
                    showEditor = true
                }
            }
            val onDeleteBid = remember { { id: String -> deletingBidId = id } }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 0
            ) { page ->
                when (page) {
                    0 -> NewsPage(
                        listState = newsListState,
                        articles = newsArticles,
                        selectedTopic = newsTopic,
                        isRefreshing = newsUi.isRefreshing,
                        errorMessage = newsUi.errorMessage,
                        isPremium = isPremium,
                        nativeAdState = nativeAdState,
                        bottomPadding = bottomContentPadding,
                        onSelectTopic = onSelectTopic,
                        onRefresh = onRefreshNewsPage,
                        onNewsRefresh = onNewsRefresh,
                        onDismissError = onDismissError
                    )
                    else -> PricesPage(
                        listState = pricesListState,
                        prices = prices,
                        isLoading = isLoading,
                        filter = filter,
                        filterOptions = filterOptions,
                        isTrader = isTrader,
                        isPremium = isPremium,
                        pricesNativeAdState = pricesNativeAdState,
                        myBids = myBids,
                        bottomPadding = bottomContentPadding,
                        onRefresh = onRefreshPrices,
                        onSelectTrend = onSelectTrend,
                        onFilterVariety = onFilterVariety,
                        onOpenFilterSheet = { showPriceFilterSheet = true },
                        onClearPriceRange = { viewModel.setPriceRangeFilter(MarketPriceRange.ALL) },
                        onClearSort = { viewModel.setPriceSort(MarketPriceSort.DEFAULT) },
                        onClearRiceType = { viewModel.setRiceTypeFilter(null) },
                        onClearRegion = { viewModel.setRegionFilter(null) },
                        onClearFilters = onClearFilters,
                        onEditBid = onEditBid,
                        onDeleteBid = onDeleteBid,
                        onOpenBidEditor = {
                            editingBid = null
                            showEditor = true
                        },
                        onUpgrade = onUpgradeClick
                    )
                }
            }
        }
    }

    if (showPriceFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPriceFilterSheet = false },
            sheetState = priceFilterSheetState,
            containerColor = AppColors.Surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            MarketPriceFilterSheet(
                filter = filter,
                filterOptions = filterOptions,
                resultCount = prices.size,
                onSelectSort = viewModel::setPriceSort,
                onSelectPriceRange = viewModel::setPriceRangeFilter,
                onSelectRiceType = viewModel::setRiceTypeFilter,
                onSelectRegion = viewModel::setRegionFilter,
                onSelectTrend = viewModel::setTrendFilter,
                onClearAll = viewModel::clearFilters,
                onDismiss = { showPriceFilterSheet = false }
            )
        }
    }

    if (showEditor && isTrader) {
        ModalBottomSheet(
            onDismissRequest = onDismissEditor,
            sheetState = editorSheetState,
            containerColor = AppColors.Surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            BidEditorSheet(
                existing = editingBid,
                isSaving = bidUiState.isSaving,
                onSubmit = onSubmitBid,
                onDismiss = onDismissEditor
            )
        }
    }

    deletingBidId?.let { targetId ->
        val targetBid = myBids.firstOrNull { it.id == targetId }
        val bidNumberFormat = remember {
            java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("vi-VN"))
        }
        AlertDialog(
            onDismissRequest = { deletingBidId = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        tint = AppColors.Error,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.market_bid_delete_action),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = targetBid?.let { bid ->
                {
                    val variety = bid.variety.ifBlank { stringResource(R.string.market_bid_unknown_variety) }
                    val priceRange = "${bidNumberFormat.format(bid.priceMin.toLong())} – ${bidNumberFormat.format(bid.priceMax.toLong())} ${stringResource(R.string.market_price_unit)}"
                    Text(
                        text = "$variety · $priceRange",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextPrimary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingBidId = null
                        bidsViewModel.deleteBid(targetId)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = AppColors.Error)
                ) {
                    Text(
                        text = stringResource(R.string.card_detail_delete_confirm),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBidId = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = AppColors.TextSecondary
                    )
                }
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = AppColors.Surface
        )
    }
}

/**
 * Phục vụ xử lý khi tin tức bị thiếu ảnh đại diện.
 * Biểu tượng được vẽ thủ công theo phong cách tối giản & thanh lịch của Google News.
 */
@Composable
fun GoogleNewsPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFF1F3F4), Color(0xFFE8EAED))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(12.dp)
        ) {
            // Biểu tượng tờ báo giả lập
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Khối màu xanh làm điểm nhấn thương hiệu giống Google News
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF4285F4))
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(modifier = Modifier.size(width = 32.dp, height = 4.dp).background(Color(0xFF5F6368)))
                    Box(modifier = Modifier.size(width = 20.dp, height = 4.dp).background(Color(0xFF5F6368)))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Các đường line giả văn bản bên dưới tờ báo
            Box(modifier = Modifier.size(width = 56.dp, height = 4.dp).background(Color(0xFF9AA0A6)))
            Spacer(modifier = Modifier.height(4.dp))
            Box(modifier = Modifier.size(width = 44.dp, height = 4.dp).background(Color(0xFFBDC1C6)))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsPage(
    listState: LazyListState,
    articles: List<com.giathinh.canlua.data.model.NewsArticle>,
    selectedTopic: com.giathinh.canlua.data.model.NewsTopic?,
    isRefreshing: Boolean,
    errorMessage: String?,
    isPremium: Boolean,
    nativeAdState: NativeAdUiState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelectTopic: (com.giathinh.canlua.data.model.NewsTopic?) -> Unit,
    onRefresh: () -> Unit,
    onNewsRefresh: () -> Unit,
    onDismissError: () -> Unit
) {
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        modifier = Modifier.fillMaxSize(),
        state = pullState,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 0.dp,
                end = 0.dp,
                top = 12.dp,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isPremium && nativeAdState is NativeAdUiState.Success) {
                item(key = "native_ad") {
                    NativeAdCard(
                        nativeAd = nativeAdState.nativeAd,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        style = NativeAdStyle.NOTIFICATION_STRIP
                    )
                }
            }

            item {
                NewsSection(
                    articles = articles,
                    selectedTopic = selectedTopic,
                    isRefreshing = isRefreshing,
                    errorMessage = errorMessage,
                    onSelectTopic = onSelectTopic,
                    onRefresh = onNewsRefresh,
                    onDismissError = onDismissError
                )
            }

            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PricesPage(
    listState: LazyListState,
    prices: List<com.giathinh.canlua.data.model.RicePrice>,
    isLoading: Boolean,
    filter: com.giathinh.canlua.ui.viewmodel.MarketFilter,
    filterOptions: com.giathinh.canlua.ui.viewmodel.MarketFilterOptions,
    isTrader: Boolean,
    isPremium: Boolean,
    pricesNativeAdState: NativeAdUiState,
    myBids: List<FirestoreRicePrice>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRefresh: () -> Unit,
    onSelectTrend: (String?) -> Unit,
    onFilterVariety: (String?) -> Unit = {},
    onOpenFilterSheet: () -> Unit = {},
    onClearPriceRange: () -> Unit = {},
    onClearSort: () -> Unit = {},
    onClearRiceType: () -> Unit = {},
    onClearRegion: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onEditBid: (FirestoreRicePrice) -> Unit,
    onDeleteBid: (String) -> Unit,
    onOpenBidEditor: () -> Unit = {},
    onUpgrade: () -> Unit = {}
) {
    var noticeDismissed by remember { mutableStateOf(false) }
    val loadedPriceAd = (pricesNativeAdState as? NativeAdUiState.Success)?.nativeAd
    val priceAdAnchorIndex = remember(prices.size, isPremium, isTrader, loadedPriceAd) {
        AdPlacementPolicy.computePricesAdAnchorIndex(
            priceCount = prices.size,
            isPremium = isPremium,
            isTrader = isTrader,
            hasLoadedAd = loadedPriceAd != null
        )
    }
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        modifier = Modifier.fillMaxSize(),
        state = pullState,
        isRefreshing = isLoading && prices.isNotEmpty(),
        onRefresh = onRefresh
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!noticeDismissed) {
                roleMarketNoticeItem(
                    isTrader = isTrader,
                    isPremium = isPremium,
                    hasBids = myBids.isNotEmpty(),
                    risingCount = prices.count { it.trend == "UP" },
                    onAction = if (isTrader && myBids.isEmpty()) onOpenBidEditor else onUpgrade,
                    onDismiss = { noticeDismissed = true }
                )
            }

            if (isTrader && myBids.isNotEmpty()) {
                val isOffline = myBids.any { it.isFromCache }
                item {
                    SectionTitle(
                        title = if (isOffline) stringResource(R.string.market_prices_my_bids_offline_title) else stringResource(R.string.market_prices_my_bids_title),
                        subtitle = stringResource(R.string.market_prices_my_bids_subtitle, myBids.size)
                    )
                }
                items(myBids, key = { "mine_${it.id}" }) { bid ->
                    MyBidCard(
                        bid = bid,
                        onEdit = { onEditBid(bid) },
                        onDelete = { onDeleteBid(bid.id) },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            item(key = "market_price_filter_bar") {
                MarketPriceFilterBar(
                    filter = filter,
                    quickVarieties = filterOptions.quickVarieties,
                    onSearchQueryChange = onFilterVariety,
                    onSelectQuickVariety = { variety ->
                        val next = if (filter.variety.equals(variety, ignoreCase = true)) {
                            null
                        } else {
                            variety
                        }
                        onFilterVariety(next)
                    },
                    onOpenFilterSheet = onOpenFilterSheet,
                    onClearPriceRange = onClearPriceRange,
                    onClearSort = onClearSort,
                    onClearRiceType = onClearRiceType,
                    onClearRegion = onClearRegion,
                    onClearAll = onClearFilters
                )
            }

            item(key = "market_trend_chips") {
                FilterChipsRow(
                    selectedTrend = filter.trend,
                    onSelectTrend = onSelectTrend,
                    hasActiveFilter = filter.hasActiveFilters,
                    onClearFilters = onClearFilters
                )
            }

            item {
                SectionTitle(
                    title = stringResource(R.string.market_prices_national_title),
                    subtitle = stringResource(R.string.market_prices_national_subtitle, prices.size)
                )
            }

            if (isLoading && prices.isEmpty()) {
                item { MarketSkeletonList(items = 4) }
            } else if (prices.isEmpty()) {
                item {
                    MarketPricesEmptyState(
                        isFiltered = filter.hasActiveFilters,
                        onClearFilters = onClearFilters,
                        onRefresh = onRefresh
                    )
                }
            } else {
                ricePriceCardsWithOptionalAd(
                    prices = prices,
                    adAnchorIndex = priceAdAnchorIndex,
                    loadedPriceAd = loadedPriceAd
                )
            }

            item {
                FooterNote()
                Spacer(Modifier.height(80.dp))
            }
        }
    }
}

private fun LazyListScope.roleMarketNoticeItem(
    isTrader: Boolean,
    isPremium: Boolean,
    hasBids: Boolean,
    risingCount: Int,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    val shouldShowBanner = !isTrader || !hasBids || !isPremium
    if (!shouldShowBanner) return
    item(key = "role_market_notice") {
        RoleMarketNoticeBanner(
            isTrader = isTrader,
            isPremium = isPremium,
            hasBids = hasBids,
            risingCount = risingCount,
            onAction = onAction,
            onDismiss = onDismiss
        )
    }
}

private fun LazyListScope.ricePriceCardsWithOptionalAd(
    prices: List<com.giathinh.canlua.data.model.RicePrice>,
    adAnchorIndex: Int?,
    loadedPriceAd: NativeAd?
) {
    val priceSlices = if (adAnchorIndex != null) {
        listOf(
            prices.subList(0, adAnchorIndex + 1),
            prices.subList(adAnchorIndex + 1, prices.size)
        )
    } else {
        listOf(prices)
    }
    priceSlices.forEachIndexed { sliceIndex, slice ->
        if (slice.isNotEmpty()) {
            items(slice, key = { it.id }) { price ->
                RicePriceCard(
                    price = price,
                    modifier = Modifier.animateItem()
                )
            }
        }
        if (sliceIndex == 0 && adAnchorIndex != null && loadedPriceAd != null) {
            item(key = "prices_notification_ad") {
                NativeAdCard(
                    nativeAd = loadedPriceAd,
                    modifier = Modifier.animateItem(),
                    style = NativeAdStyle.NOTIFICATION_STRIP
                )
            }
        }
    }
}

@Composable
private fun RoleMarketNoticeBanner(
    isTrader: Boolean,
    isPremium: Boolean,
    hasBids: Boolean,
    risingCount: Int,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    val containerColor = if (isTrader) AppColors.WeightSurface else AppColors.GreenSurface
    val borderColor = if (isTrader) AppColors.GoldAccent.copy(alpha = 0.45f) else AppColors.GreenPrimary.copy(alpha = 0.25f)
    val accentColor = if (isTrader) AppColors.GoldDark else AppColors.GreenPrimary
    val titleText = when {
        isTrader && !hasBids -> stringResource(R.string.market_notice_trader_post_bid_title)
        isTrader -> stringResource(R.string.market_notice_trader_bids_active)
        risingCount > 0 -> stringResource(R.string.market_notice_farmer_rising, risingCount)
        else -> stringResource(R.string.market_notice_farmer_tip)
    }
    val descText = if (isTrader && !hasBids) stringResource(R.string.market_notice_trader_post_bid_desc) else null
    val ctaLabel = when {
        isTrader && !hasBids -> stringResource(R.string.market_notice_trader_post_bid_cta)
        !isPremium -> stringResource(R.string.market_notice_premium_cta)
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.PriceChange,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (descText != null) {
                    Text(
                        text = descText,
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (ctaLabel != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor,
                    modifier = Modifier.clickable(onClick = onAction)
                ) {
                    Text(
                        text = ctaLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isTrader) Color.White else AppColors.OnGreenPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.market_notice_dismiss),
                    tint = AppColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * UI TabRow được tái cấu trúc theo style Modern Pill Indicator.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarketTabRow(
    selectedTab: Int,
    onSelect: (Int) -> Unit
) {
    val context = LocalContext.current
    PrimaryTabRow(
        selectedTabIndex = selectedTab,
        containerColor = AppColors.Surface,
        contentColor = AppColors.GreenPrimary,
        modifier = Modifier.fillMaxWidth(),
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                modifier = Modifier.tabIndicatorOffset(selectedTab),
                width = 48.dp,
                color = AppColors.GreenPrimary,
                shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
            )
        }
    ) {
        Tab(
            selected = selectedTab == 0,
            onClick = {
                HapticUtil.tick(context)
                onSelect(0)
            },
            selectedContentColor = AppColors.GreenPrimary,
            unselectedContentColor = AppColors.TextSecondary
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Article,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.market_tab_news),
                    fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Medium,
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
        Tab(
            selected = selectedTab == 1,
            onClick = {
                HapticUtil.tick(context)
                onSelect(1)
            },
            selectedContentColor = AppColors.GreenPrimary,
            unselectedContentColor = AppColors.TextSecondary
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.PriceChange,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.market_tab_prices),
                    fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Medium,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(vertical = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = AppColors.TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextHint
        )
    }
}

@Composable
private fun FooterNote() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.SurfaceContainer)
            .padding(12.dp)
    ) {
        Text(
            text = "💡 " + stringResource(R.string.market_prices_footer_note),
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextHint
        )
    }
}

/**
 * Filter chips chuẩn Material 3 cho xu hướng giá và nút xóa bộ lọc.
 */
@Composable
private fun FilterChipsRow(
    selectedTrend: String?,
    onSelectTrend: (String?) -> Unit,
    hasActiveFilter: Boolean = false,
    onClearFilters: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val options = listOf(
        Triple(null, stringResource(R.string.market_filter_all), AppColors.GreenPrimary),
        Triple("UP", stringResource(R.string.market_bid_trend_up), AppColors.Success),
        Triple("STABLE", stringResource(R.string.market_bid_trend_stable), AppColors.Info),
        Triple("DOWN", stringResource(R.string.market_bid_trend_down), AppColors.Error)
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 4.dp)
    ) {
        if (hasActiveFilter && onClearFilters != null) {
            item {
                AssistChip(
                    onClick = {
                        HapticUtil.tick(context)
                        onClearFilters()
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.action_clear_filter),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(AssistChipDefaults.IconSize)
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = AppColors.Error.copy(alpha = 0.12f),
                        labelColor = AppColors.Error,
                        leadingIconContentColor = AppColors.Error
                    ),
                    border = AssistChipDefaults.assistChipBorder(
                        enabled = true,
                        borderColor = AppColors.Error
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        items(options) { (key, label, color) ->
            val selected = selectedTrend == key
            FilterChip(
                selected = selected,
                onClick = {
                    HapticUtil.tick(context)
                    onSelectTrend(key)
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                leadingIcon = if (selected) {
                    {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                    }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = AppColors.TextSecondary,
                    selectedContainerColor = color.copy(alpha = 0.12f),
                    selectedLabelColor = color
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = AppColors.Divider,
                    selectedBorderColor = color
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
}

/**
 * Card giá cá nhân của Trader, nâng cấp bo góc và hiển thị thông tin rõ ràng.
 */
@Composable
private fun MyBidCard(
    bid: FirestoreRicePrice,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val numberFormat = remember { java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("vi-VN")) }
    val trendColor = when (bid.trend) {
        "UP" -> AppColors.Success
        "DOWN" -> AppColors.Error
        else -> AppColors.Info
    }
    val trendLabel = when (bid.trend) {
        "UP" -> stringResource(R.string.market_bid_trend_up)
        "DOWN" -> stringResource(R.string.market_bid_trend_down)
        else -> stringResource(R.string.market_bid_trend_stable)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.GreenSurface)
            .clickable {
                HapticUtil.tick(context)
                onEdit()
            }
            .padding(16.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = bid.variety.ifBlank { stringResource(R.string.market_bid_unknown_variety) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(trendColor.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = trendLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = trendColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${numberFormat.format(bid.priceMin.toLong())} – ${numberFormat.format(bid.priceMax.toLong())} " + stringResource(R.string.market_price_unit),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = AppColors.GreenPrimary
            )
            Spacer(Modifier.height(4.dp))
            if (bid.region.isNotBlank()) {
                Text(
                    text = stringResource(R.string.market_bid_region_prefix, bid.region),
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            if (bid.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = bid.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextHint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
            ) {
                androidx.compose.material3.TextButton(
                    onClick = {
                        HapticUtil.tick(context)
                        onDelete()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(stringResource(R.string.market_bid_delete_action), color = AppColors.Error, fontWeight = FontWeight.Medium)
                }
                androidx.compose.material3.Button(
                    onClick = {
                        HapticUtil.tick(context)
                        onEdit()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = AppColors.GreenPrimary.copy(alpha = 0.1f),
                        contentColor = AppColors.GreenPrimary
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(R.string.market_bid_edit_action), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MarketPricesEmptyState(
    isFiltered: Boolean = false,
    onClearFilters: (() -> Unit)? = null,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.PriceChange,
            contentDescription = null,
            tint = AppColors.TextHint,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (isFiltered) {
                stringResource(R.string.market_prices_filtered_empty_title)
            } else {
                stringResource(R.string.market_prices_empty_title)
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (isFiltered) {
                stringResource(R.string.market_prices_filtered_empty_subtitle)
            } else {
                stringResource(R.string.market_prices_empty_subtitle)
            },
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        if (isFiltered && onClearFilters != null) {
            androidx.compose.material3.Button(
                onClick = {
                    HapticUtil.tick(context)
                    onClearFilters()
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.action_clear_filter),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            androidx.compose.material3.Button(
                onClick = {
                    HapticUtil.tick(context)
                    onRefresh()
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.market_prices_empty_refresh_action),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
