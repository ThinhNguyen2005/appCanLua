package com.giathinh.canlua.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.giathinh.canlua.util.HapticUtil
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.giathinh.canlua.ads.LocalInterstitialAdManager
import com.giathinh.canlua.ui.component.BottomBarItemSpec
import com.giathinh.canlua.ui.component.CreateCardBottomSheet
import com.giathinh.canlua.ui.component.CreateCardMode
import com.giathinh.canlua.ui.component.ModernBottomBar
import com.giathinh.canlua.ui.component.OfflineStatusBanner
import com.giathinh.canlua.ui.component.cardlist.PremiumQuotaDialog
import com.giathinh.canlua.ui.component.weight.HelpBottomSheet
import com.giathinh.canlua.ui.component.weight.WeighOptionsSheet
import com.giathinh.canlua.ui.feedback.LocalAppToast
import com.giathinh.canlua.ui.navigation.AppNavHost
import com.giathinh.canlua.ui.navigation.BottomNavItem
import com.giathinh.canlua.ui.navigation.navigateSingleTop
import com.giathinh.canlua.ui.navigation.safePopBackStack
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.BottomBarVisibility
import com.giathinh.canlua.ui.viewmodel.CardListViewModel
import com.giathinh.canlua.ui.viewmodel.SettingsViewModel
import com.giathinh.canlua.util.AnalyticsHelper
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.repository.WeighDefaults

/**
 * MainScreen — Shell chính chứa TopBar + BottomNavigationBar + Content.
 * Đây là composable gốc cho user đã đăng nhập.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(deeplinkCardId: String? = null) {
    val navController = rememberNavController()
    var currentDeeplinkCardId by remember(deeplinkCardId) { mutableStateOf(deeplinkCardId) }
    
    // Tự động đo hiệu năng, thời gian tải màn hình, và khung hình cho mọi màn hình chính
    LaunchedEffect(navController) {
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val route = destination.route
            if (route != null) {
                com.giathinh.canlua.util.PerformanceTracker.onScreenChanged(route)
            }
        }
    }

    val navBackStackEntry = navController.currentBackStackEntryAsState()
    val currentRoute by remember {
        derivedStateOf { navBackStackEntry.value?.destination?.route }
    }

    val profileViewModel: com.giathinh.canlua.ui.viewmodel.ProfileViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
    val profile by profileViewModel.profile.collectAsStateWithLifecycle(initialValue = null)
    val isTrader = profile?.role == "TRADER"

    val context = LocalContext.current
    val isOffline by produceState(initialValue = !isNetworkAvailable(context), context) {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val updateOffline: (Boolean) -> Unit = { offline ->
            launch(Dispatchers.Main.immediate) {
                value = offline
            }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                updateOffline(!isNetworkAvailable(context))
            }

            override fun onLost(network: Network) {
                updateOffline(!isNetworkAvailable(context))
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                val hasInternet =
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                val isValidated =
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                updateOffline(!hasInternet || !isValidated)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        connectivityManager.registerNetworkCallback(request, callback)
        value = !isNetworkAvailable(context)

        awaitDispose {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    val feedbackViewModel: com.giathinh.canlua.ui.viewmodel.FeedbackViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
    val unreadFeedbackCount by feedbackViewModel.unreadCount.collectAsStateWithLifecycle(initialValue = 0)
    val hasUnreadFeedback = unreadFeedbackCount > 0
    val showWeighOptionsSheet = remember { mutableStateOf(false) }
    val showHelpSheet = remember { mutableStateOf(false) }
    var showCreateCardSheet by remember { mutableStateOf(false) }
    var showPremiumQuotaDialog by remember { mutableStateOf(false) }
    val isPremium by PremiumState.isPremium.collectAsStateWithLifecycle()
    val cardsToday by PremiumState.dailyCreated.collectAsStateWithLifecycle()
    val onOpenCreateCard: () -> Unit = {
        val latestCardsToday = PremiumState.currentDailyCreatedCount(context)
        if (!isPremium && latestCardsToday >= PremiumState.FREE_CARDS_PER_DAY) {
            showPremiumQuotaDialog = true
            AnalyticsHelper.premiumGateShown(latestCardsToday)
        } else {
            showCreateCardSheet = true
        }
    }
    
    // Determine nav items based on role
    val navItems = if (isTrader) BottomNavItem.traderNavItems else BottomNavItem.farmerNavItems

    val bottomBarItems = remember(navItems) {
        navItems.map { nav ->
            BottomBarItemSpec(
                route = nav.route,
                icon = nav.icon,
                selectedIcon = nav.selectedIcon,
                label = "",
                labelRes = nav.labelRes
            )
        }
    }

    val profileRoutes = remember {
        setOf(BottomNavItem.ACCOUNT.route, BottomNavItem.TRADER_PROFILE.route)
    }
    val isProfileRoute = currentRoute in profileRoutes
    val activeProfileRoute = if (isTrader) {
        BottomNavItem.TRADER_PROFILE.route
    } else {
        BottomNavItem.ACCOUNT.route
    }

    LaunchedEffect(profile?.role, currentRoute) {
        val activeProfile = profile ?: return@LaunchedEffect
        val route = currentRoute ?: return@LaunchedEffect
        val targetRoute = if (activeProfile.role == "TRADER") {
            BottomNavItem.TRADER_PROFILE.route
        } else {
            BottomNavItem.ACCOUNT.route
        }
        if (route in profileRoutes && route != targetRoute) {
            navController.navigate(targetRoute) {
                popUpTo(route) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    // Xác định tab hiện tại
    val currentTab = navItems.find { it.route == currentRoute }
    val isOnTabScreen = currentTab != null || isProfileRoute

    // Ẩn BottomBar khi keyboard đang mở — quan trọng cho AI Chat,
    // nếu không input bar sẽ bị đẩy lên thêm ~80dp (= chiều cao navBar)
    // do imePadding cộng dồn với paddingValues của Scaffold.
    val isImeVisible = WindowInsets.isImeVisible

    val scrollVisible by com.giathinh.canlua.ui.util.BottomBarVisibility.visible.collectAsStateWithLifecycle()
    val showBottomBar = isOnTabScreen && !isImeVisible && scrollVisible

    LaunchedEffect(showBottomBar) {
        com.giathinh.canlua.ui.util.BottomBarVisibility.setShown(showBottomBar)
    }
    DisposableEffect(Unit) {
        onDispose { com.giathinh.canlua.ui.util.BottomBarVisibility.setShown(false) }
    }

    // Title theo tab/route — riêng AI Chat đổi theo audience để truyền tải đúng identity của bot.
    val defaultScaleTitle = stringResource(com.giathinh.canlua.R.string.nav_scale)
    val topBarTitleRes = remember(currentRoute, isTrader, currentTab, isProfileRoute) {
        when (currentRoute) {
            BottomNavItem.AI_CHAT.route ->
                if (isTrader) com.giathinh.canlua.R.string.topbar_ai_trader else com.giathinh.canlua.R.string.topbar_ai_farmer
            "settings" -> com.giathinh.canlua.R.string.topbar_settings
            "sync_status" -> com.giathinh.canlua.R.string.topbar_sync_status
            "trader_transactions" -> com.giathinh.canlua.R.string.topbar_trader_transactions
            "trader_map" -> com.giathinh.canlua.R.string.nav_map
            else -> currentTab?.labelRes
                ?: if (isProfileRoute) com.giathinh.canlua.R.string.nav_account else null
        }
    }
    val topBarTitle = if (topBarTitleRes != null) stringResource(topBarTitleRes) else defaultScaleTitle

    // Subtitle — AI Chat hiện brand, các route khác ẩn.
    val topBarSubtitleRes = remember(currentRoute) {
        when (currentRoute) {
            BottomNavItem.AI_CHAT.route -> com.giathinh.canlua.R.string.topbar_ai_subtitle
            else -> null
        }
    }
    val topBarSubtitle = if (topBarSubtitleRes != null) stringResource(topBarSubtitleRes) else null

    val showTopBar = (isOnTabScreen && currentRoute != BottomNavItem.MARKET.route) ||
        currentRoute == "trader_map"

    // Drawer state cho AI Chat đã được gỡ bỏ hoàn toàn.

    // Mixed scroll behavior — pin TopBar ở các tab giao dịch (Cân Lúa) và Profile
    // để tránh nhảy ẩn-hiện khi tay dính nước scroll vô tình. Các tab đọc dài
    // (Market/Dashboard/AI Chat) dùng enterAlways để thu hồi không gian.
    // Tạo scrollBehavior 1 lần, persist qua mọi recomposition.
    // NẾU KHÔNG có remember → mỗi recomposition tạo instance MỚI →
    // scroll state bị reset → TopBar nhấp nháy (flicker).
    val rawPinnedBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val rawEnterAlwaysBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val pinnedRoutes = listOf(
        BottomNavItem.SCALE.route,
        BottomNavItem.ACCOUNT.route,
        BottomNavItem.TRADER_PROFILE.route,
        "trader_transactions",
        "trader_map"
    )
    val scrollBehavior = remember(currentRoute) {
        if (currentRoute in pinnedRoutes) rawPinnedBehavior else rawEnterAlwaysBehavior
    }

    Scaffold(
        modifier = if (showTopBar) {
            Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
        topBar = {
            if (showTopBar) {
                CenterAlignedTopAppBar(
                    scrollBehavior = scrollBehavior,
                    title = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = topBarTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (topBarSubtitle != null) {
                                Text(
                                    text = topBarSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.TextHint
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        when (currentRoute) {
                            "trader_transactions", "trader_map" -> IconButton(onClick = {
                                HapticUtil.tick(context)
                                navController.safePopBackStack()
                            }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(com.giathinh.canlua.R.string.content_back)
                                )
                            }

                            BottomNavItem.SCALE.route
                                // Trang Cân Lúa: nút Trợ giúp & Hướng dẫn ở trái.
                                -> IconButton(onClick = {
                                HapticUtil.tick(context)
                                showHelpSheet.value = true
                            }) {
                                Box {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                        contentDescription = stringResource(com.giathinh.canlua.R.string.help_sheet_open_content)
                                    )
                                    if (hasUnreadFeedback) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(AppColors.Error, CircleShape)
                                                .align(Alignment.TopEnd)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        // Tab Cân Lúa: nút Tune chỉnh default 3 mode cân (kg/%, A/B, SMALL/LARGE)
                        // áp cho mọi phiếu mới tạo.
                        if (currentRoute == BottomNavItem.SCALE.route) {
                            IconButton(onClick = {
                                HapticUtil.tick(context)
                                showWeighOptionsSheet.value = true
                            }) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = stringResource(com.giathinh.canlua.R.string.weigh_options_icon_content)
                                )
                            }
                        }
                        // Settings chỉ hiện ở tab Hồ sơ — các tab khác giữ topbar tối giản.
                        val isProfileTab = currentRoute == BottomNavItem.ACCOUNT.route ||
                                currentRoute == BottomNavItem.TRADER_PROFILE.route
                        if (isProfileTab) {
                            IconButton(onClick = {
                                HapticUtil.tick(context)
                                navController.navigateSingleTop("settings")
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(com.giathinh.canlua.R.string.content_settings)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = paddingValues.calculateTopPadding(),
                    start = paddingValues.calculateStartPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    end = paddingValues.calculateEndPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                )
        ) {
            // Offline banner
            OfflineStatusBanner(isOffline = isOffline)

            // Main content + BottomBar overlay lơ lửng (không chiếm slot bottomBar
            // của Scaffold để tránh "dải solid" che nội dung dưới capsule).
            Box(modifier = Modifier.fillMaxSize()) {
                AppNavHost(
                    navController = navController,
                    startDestination = navItems.first().route,
                    modifier = Modifier.fillMaxSize(),
                    deeplinkCardId = currentDeeplinkCardId,
                    onDeeplinkConsumed = { currentDeeplinkCardId = null },
                    onOpenCreateCard = onOpenCreateCard
                )

                val reducedMotion = com.giathinh.canlua.ui.motion.LocalReducedMotion.current
                androidx.compose.animation.AnimatedVisibility(
                    visible = showBottomBar,
                    enter = if (reducedMotion) {
                        androidx.compose.animation.EnterTransition.None
                    } else {
                        fadeIn(animationSpec = tween(200)) + slideInVertically(
                            animationSpec = spring(
                                dampingRatio = 0.88f,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            initialOffsetY = { it / 2 }
                        )
                    },
                    exit = if (reducedMotion) {
                        androidx.compose.animation.ExitTransition.None
                    } else {
                        fadeOut(animationSpec = tween(150)) + slideOutVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            targetOffsetY = { it / 2 }
                        )
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    val bottomBarSelectedRoute = if (isProfileRoute) activeProfileRoute else currentRoute
                    ModernBottomBar(
                        items = bottomBarItems,
                        currentRoute = bottomBarSelectedRoute,
                        onItemClick = { item ->
                            if (currentRoute != item.route) {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        onAddClick = onOpenCreateCard,
                        addContentDescription = stringResource(com.giathinh.canlua.R.string.nav_add_card)
                    )
                }
            }
        }
    }

    if (showWeighOptionsSheet.value) {
        WeighOptionsSheetWrapper(
            onDismiss = { showWeighOptionsSheet.value = false }
        )
    }

    if (showHelpSheet.value) {
        HelpBottomSheet(
            hasUnreadFeedback = hasUnreadFeedback,
            onFeedbackClick = { navController.navigateSingleTop("feedback") },
            onDismiss = { showHelpSheet.value = false }
        )
    }

    QuickCreateCardHost(
        visible = showCreateCardSheet,
        isTrader = isTrader,
        isPremium = isPremium,
        profileName = profile?.name.orEmpty(),
        profilePhone = profile?.phone.orEmpty(),
        hasGpsRegion = profile?.region?.isNotBlank() == true,
        onDismiss = { showCreateCardSheet = false },
        onNavigateToScale = {
            if (currentRoute != BottomNavItem.SCALE.route) {
                navController.navigate(BottomNavItem.SCALE.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    )

    if (showPremiumQuotaDialog) {
        PremiumQuotaDialog(
            cardsToday = cardsToday,
            freeLimit = PremiumState.FREE_CARDS_PER_DAY,
            onUpgrade = {
                showPremiumQuotaDialog = false
                navController.navigateSingleTop("premium")
            },
            onDismiss = { showPremiumQuotaDialog = false }
        )
    }
}

@Composable
private fun QuickCreateCardHost(
    visible: Boolean,
    isTrader: Boolean,
    isPremium: Boolean,
    profileName: String,
    profilePhone: String,
    hasGpsRegion: Boolean,
    onDismiss: () -> Unit,
    onNavigateToScale: () -> Unit,
    cardListViewModel: CardListViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
) {
    if (!visible) return

    val context = LocalContext.current
    val appToast = LocalAppToast.current
    val interstitialAdManager = LocalInterstitialAdManager.current
    val suggestedVarieties by cardListViewModel.suggestedRiceVarieties.collectAsStateWithLifecycle()
    val isCreatingCard by cardListViewModel.isCreatingCard.collectAsStateWithLifecycle()
    val defaultRoleLabel = if (isTrader) {
        stringResource(com.giathinh.canlua.R.string.trader)
    } else {
        stringResource(com.giathinh.canlua.R.string.farmer)
    }
    val ownerName = profileName.takeIf { it.isNotBlank() } ?: defaultRoleLabel
    val cardCreatedMsg = stringResource(com.giathinh.canlua.R.string.card_created_toast)
    val cardCreateErrorMsg = stringResource(com.giathinh.canlua.R.string.card_create_error_toast)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnNavigateToScale by rememberUpdatedState(onNavigateToScale)

    LaunchedEffect(cardListViewModel, isPremium, isTrader, hasGpsRegion) {
        cardListViewModel.createCardEvents.collect { event ->
            when (event) {
                is com.giathinh.canlua.ui.viewmodel.CreateCardEvent.Success -> {
                    if (!isPremium) {
                        PremiumState.incrementDailyCreated(context)
                    }
                    AnalyticsHelper.cardCreated(
                        role = if (isTrader) "TRADER" else "FARMER",
                        hasGps = hasGpsRegion
                    )
                    interstitialAdManager?.recordMeaningfulTaskCompleted(
                        taskKey = "card_created:${event.cardId}",
                        role = if (isTrader) "TRADER" else "FARMER",
                        taskType = "card_created",
                    )
                    appToast.success(cardCreatedMsg)
                    BottomBarVisibility.reset()
                    currentOnDismiss()
                    currentOnNavigateToScale()
                }
                is com.giathinh.canlua.ui.viewmodel.CreateCardEvent.Error -> {
                    appToast.error(cardCreateErrorMsg)
                }
            }
        }
    }

    CreateCardBottomSheet(
        ownerName = ownerName,
        suggestedVarieties = suggestedVarieties,
        mode = if (isTrader) CreateCardMode.TRADER else CreateCardMode.FARMER,
        isSubmitting = isCreatingCard,
        dismissOnSubmit = false,
        onDismiss = onDismiss,
        onCreate = { counterpartyName, counterpartyPhone, variety, season, moisture, price, deposit, cccd, impurityWeight, recordLocation ->
            val cardName = if (isTrader) counterpartyName else ownerName
            val cardTraderName = if (isTrader) ownerName else counterpartyName
            val cardTraderPhone = if (isTrader) profilePhone else counterpartyPhone
            cardListViewModel.createNewCard(
                name = cardName,
                cccd = cccd,
                traderName = cardTraderName,
                pricePerKg = price,
                depositAmount = deposit,
                riceVariety = variety,
                moisturePercent = moisture,
                seasonLabel = season,
                traderPhone = cardTraderPhone,
                impurityWeight = impurityWeight,
                recordLocation = recordLocation
            )
        }
    )
}

@Composable
private fun WeighOptionsSheetWrapper(
    onDismiss: () -> Unit,
    viewModel: SettingsViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
) {
    val weighDefaults by viewModel.weighDefaults.collectAsStateWithLifecycle()
    val ttsEnabled by viewModel.isTtsEnabled.collectAsStateWithLifecycle()
    val fontScale by viewModel.fontScale.collectAsStateWithLifecycle()
    WeighOptionsSheet(
        impurityIsPercent = weighDefaults.impurityIsPercent,
        bagMethodIsSampling = weighDefaults.bagMethodIsSampling,
        bagSampleCount = weighDefaults.bagSampleCount,
        bagSampleTotalWeight = weighDefaults.bagSampleTotalWeight,
        weightInputMode = weighDefaults.weightInputMode,
        ttsEnabled = ttsEnabled,
        fontScale = fontScale,
        onDismiss = onDismiss,
        onSave = { impurityPct, bagSampling, sampleCount, sampleWeight, inputMode, tts, font ->
            viewModel.setWeighDefaults(
                WeighDefaults(
                    impurityIsPercent = impurityPct,
                    bagMethodIsSampling = bagSampling,
                    bagSampleCount = sampleCount,
                    bagSampleTotalWeight = sampleWeight,
                    weightInputMode = inputMode
                )
            )
            viewModel.setTtsEnabled(tts)
            viewModel.setFontScale(font)
            onDismiss()
        }
    )
}

private fun isNetworkAvailable(context: Context): Boolean {
    val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
