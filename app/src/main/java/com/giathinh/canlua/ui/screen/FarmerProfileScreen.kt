package com.giathinh.canlua.ui.screen

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.giathinh.canlua.R
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.ui.component.market.NativeAdCard
import com.giathinh.canlua.ui.navigation.BottomNavItem
import com.giathinh.canlua.ui.navigation.navigateSingleTop
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.ui.component.dashboard.AiInsightsCard
import com.giathinh.canlua.ui.component.dashboard.ChartMetric
import com.giathinh.canlua.ui.component.dashboard.KpiGrid
import com.giathinh.canlua.ui.component.dashboard.KpiGridItem
import com.giathinh.canlua.ui.component.dashboard.SeasonComparisonBarChart
import com.giathinh.canlua.ui.component.dashboard.SeasonSelectorChip
import com.giathinh.canlua.ui.component.profile.FarmerProfileSkeleton
import com.giathinh.canlua.ui.component.profile.GradientProfileHeader
import com.giathinh.canlua.ui.component.profile.ProfileSectionTitle
import com.giathinh.canlua.ui.component.profile.QuickStatsGlassGrid
import com.giathinh.canlua.ui.component.profile.SecondaryStatsRow
import com.giathinh.canlua.ui.screen.profile.PremiumStatusCard
import com.giathinh.canlua.ui.screen.profile.PremiumUpsellCard
import com.giathinh.canlua.ui.screen.profile.GuestLoginPromoCard
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.rememberDashboardFormatter
import com.giathinh.canlua.ui.viewmodel.DashboardData
import com.giathinh.canlua.ui.viewmodel.DashboardViewModel
import com.giathinh.canlua.ui.viewmodel.ProfileViewModel
import com.giathinh.canlua.util.TrackScreenRender
import com.google.firebase.auth.FirebaseAuth
import java.text.NumberFormat
import java.util.Locale

/**
 * Tab "Tài khoản" cho NÔNG DÂN — phiên bản Premium 2026.
 *
 * Layout 8 tiers (theo phân cấp UX):
 *  0. Gradient Hero Header (không avatar)
 *  1. Quick Stats Glass Grid (3 ô chồng lên header)
 *  2. Season Selector Chips
 *  3. Primary KPI Grid 2x2 (Sản lượng / Doanh thu / KG-bao TB / Số bao)
 *  4. Secondary Stats Pills (Độ ẩm + Tạp chất + Khô/Ướt)
 *  5. Season Comparison Bar Chart
 *  6. AI Crop Insights
 *  7. Top Traders + Trader History
 *  8. Account Operations (Thông tin · Đổi vai trò · Premium · Logout)
 *
 * PERFORMANCE: Tiêu thụ dashboardData thay vì 7 StateFlow riêng lẻ.
 * DashboardViewModel.combine() gom TẤT CẢ data thành 1 atomic emission,
 * chống Flow Avalanche — chỉ 1 recomposition thay vì 5-7.
 */
@Composable
fun FarmerProfileScreen(
    navController: NavController
) {
    TrackScreenRender("farmer_profile")
    val profileViewModel: ProfileViewModel = hiltViewModel()
    val dashboardViewModel: DashboardViewModel = hiltViewModel()

    val profile by profileViewModel.profile.collectAsStateWithLifecycle()
    val dash by dashboardViewModel.dashboardData.collectAsStateWithLifecycle(DashboardData.EMPTY)
    val isDataReady = profile != null && dash.isAggregated
    var hasLoadedOnce by rememberSaveable { mutableStateOf(isDataReady) }
    LaunchedEffect(isDataReady) {
        if (isDataReady) hasLoadedOnce = true
    }
    val showSkeleton = !hasLoadedOnce && !isDataReady
    val isGuestMode by profileViewModel.isGuestMode.collectAsStateWithLifecycle(initialValue = false)

    val firebaseUser = remember { FirebaseAuth.getInstance().currentUser }
    val isGoogleLoggedIn = remember(firebaseUser) {
        firebaseUser?.providerData?.any { it.providerId == "google.com" } == true
    }
    val googleAvatarUrl = remember(firebaseUser) {
        firebaseUser?.photoUrl?.toString()
    }

    Crossfade(
        targetState = showSkeleton,
        label = "farmer_profile_crossfade"
    ) { isSkeleton ->
        if (isSkeleton) {
            FarmerProfileSkeleton()
        } else {
            FarmerProfileScreenContent(
                navController = navController,
                profile = profile,
                dash = dash,
                profileViewModel = profileViewModel,
                dashboardViewModel = dashboardViewModel,
                isGoogleLoggedIn = isGoogleLoggedIn,
                googleAvatarUrl = googleAvatarUrl,
                isGuestMode = isGuestMode
            )
        }
    }
}

@Composable
fun FarmerProfileScreenContent(
    navController: NavController,
    profile: com.giathinh.canlua.data.model.Profile?,
    dash: DashboardData,
    profileViewModel: ProfileViewModel,
    dashboardViewModel: DashboardViewModel,
    isGoogleLoggedIn: Boolean,
    googleAvatarUrl: String?,
    isGuestMode: Boolean
) {
    val context = LocalContext.current
    val isPremium by PremiumState.isPremium.collectAsStateWithLifecycle()
    val profileAdState by dashboardViewModel.nativeAdState.collectAsStateWithLifecycle()

    // Lifetime stats cho QuickStatsGlassGrid (tổng tất cả vụ, không lọc theo season chip)
    // Luôn tính giá trị — hiển thị 0 cho tài khoản mới thay vì ẩn hoàn toàn grid
    val lifetimeStats = dash.overallStats
    val lifetimeSeasonCount = dash.seasons.size
    val lifetimeTotalNetWeight = lifetimeStats?.totalNetWeight ?: 0.0
    val lifetimeTotalRevenue = lifetimeStats?.totalRevenue ?: 0.0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Surface)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ─── TIER 0: Gradient Hero Header ───
            item(key = "header") {
                Box(modifier = Modifier.animateItem()) {
                    GradientProfileHeader(
                        name = profile?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.profile_farmer_default_name),
                        role = profile?.role ?: "FARMER",
                        email = profile?.email.orEmpty(),
                        isGoogleLoggedIn = isGoogleLoggedIn,
                        googleAvatarUrl = googleAvatarUrl
                    )
                }
            }

            // ─── Guest Mode Login Card ───
            if (isGuestMode) {
                item(key = "guest_promo") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        GuestLoginPromoCard(onLoginClick = { profileViewModel.disableGuestMode() })
                    }
                }
            }

            // ─── TIER 1: Quick Stats Glass Grid ───
            // Luôn hiển thị (kể cả khi user mới, seasonsComparison rỗng → hiển thị 0)
            item(key = "quick_stats") {
                Box(modifier = Modifier.animateItem()) {
                    QuickStatsGlassGrid(
                        seasonCount = lifetimeSeasonCount,
                        totalNetWeight = lifetimeTotalNetWeight,
                        totalRevenue = lifetimeTotalRevenue,
                        revenueLabel = stringResource(R.string.profile_stats_revenue)
                    )
                }
            }

            // Section title cho phần thống kê mùa vụ
            item(key = "season_section_title") {
                Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                    ProfileSectionTitle(
                        title = stringResource(R.string.profile_season_stats_title),
                        subtitle = stringResource(R.string.profile_season_stats_subtitle)
                    )
                }
            }

            // ─── TIER 2: Season Selector Chips ───
            if (dash.seasons.isNotEmpty()) {
                item(key = "season_selector") {
                    SeasonSelectorChip(
                        seasons = dash.seasons,
                        selectedSeason = dash.selectedSeason,
                        onSelect = { season ->
                            HapticUtil.tick(context)
                            dashboardViewModel.selectSeason(season)
                        },
                        modifier = Modifier.animateItem()
                    )
                }
            }

            // ─── TIER 3: Primary KPI Grid 2×2 or Empty Season Stats ───
            val stats = dash.currentStats
            if (stats != null && !stats.isEmpty) {
                item(key = "kpi_grid") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        FarmerPrimaryKpiGrid(
                            stats = stats,
                            previous = dash.previousStats,
                            weightDelta = dash.weightDeltaPercent,
                            revenueDelta = dash.revenueDeltaPercent
                        )
                    }
                }

                // ─── TIER 4: Secondary Stats Pills ───
                item(key = "secondary_stats") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        SecondaryStatsRow(
                            avgMoisture = stats.avgMoisture,
                            totalImpurity = stats.totalImpurity,
                            dryCardCount = stats.dryCardCount,
                            wetCardCount = stats.wetCardCount
                        )
                    }
                }

                // ─── TIER 5: Season Comparison Bar Chart ───
                if (dash.seasonsComparison.isNotEmpty()) {
                    item(key = "season_comparison_chart") {
                        Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                            SeasonComparisonBarChart(
                                seasons = dash.seasonsComparison,
                                selectedSeason = dash.selectedSeason,
                                metric = ChartMetric.WEIGHT
                            )
                        }
                    }
                }

                // ─── TIER 6: AI Crop Insights ───
                item(key = "ai_insights") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        AiInsightsCard(
                            state = dash.aiAnalysis,
                            access = dash.aiAccess,
                            onAnalyze = dashboardViewModel::analyzeWithAi,
                            onReset = dashboardViewModel::resetAiAnalysis,
                            onUpgradeClick = { navController.navigateSingleTop("premium") }
                        )
                    }
                }

                // ─── Behavior-safe Native Ad (ẩn với user Premium hoặc tài khoản chưa có vụ) ───
                if (!isPremium && profileAdState is NativeAdUiState.Success) {
                    val loadedAd = (profileAdState as NativeAdUiState.Success).nativeAd
                    item(key = "profile_native_ad") {
                        Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                            NativeAdCard(nativeAd = loadedAd)
                        }
                    }
                }
            } else {
                item(key = "empty_season") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        EmptySeasonStatsCard(
                            onCreateSlip = {
                                HapticUtil.tick(context)
                                navController.navigate(BottomNavItem.SCALE.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }
                }
            }

            // ─── TIER 7: Khối Tóm tắt Vụ mùa (thay thế cho Top thương lái mua) ───
            if (dash.seasonsComparison.isNotEmpty()) {
                item(key = "season_summary") {
                    Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                        SeasonSummaryCard(dash = dash)
                    }
                }
            }

            // ─── Premium card (active hoặc upsell) ───
            item(key = "premium_card") {
                Box(modifier = Modifier.animateItem().padding(horizontal = 16.dp)) {
                    val premiumInfo by com.giathinh.canlua.util.PremiumState.info.collectAsStateWithLifecycle()
                    if (premiumInfo.isActive) {
                        PremiumStatusCard(
                            plan = premiumInfo.plan,
                            sinceMs = premiumInfo.sinceMs,
                            isEarlyAdopter = premiumInfo.isEarlyAdopter,
                            onClick = {
                                HapticUtil.tick(context)
                                navController.navigateSingleTop("premium")
                            }
                        )
                    } else {
                        PremiumUpsellCard(
                            onClick = {
                                HapticUtil.tick(context)
                                navController.navigateSingleTop("premium")
                            }
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Khối Empty Season Stats khi chưa có phiếu cân
// ─────────────────────────────────────────────────────────────
@Composable
private fun EmptySeasonStatsCard(onCreateSlip: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg),
        border = BorderStroke(1.dp, AppColors.Divider.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppColors.GreenSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Scale,
                    contentDescription = null,
                    tint = AppColors.GreenPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = stringResource(R.string.profile_empty_season_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary
            )
            Text(
                text = stringResource(R.string.profile_empty_season_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onCreateSlip,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.GreenPrimary)
            ) {
                Text(
                    text = stringResource(R.string.profile_empty_season_action),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Khối Tóm tắt Vụ mùa
// ─────────────────────────────────────────────────────────────
@Composable
private fun SeasonSummaryCard(dash: DashboardData) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.profile_season_summary_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary
            )
            
            Spacer(Modifier.height(4.dp))
            
            val formatter = remember { NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")) }
            
            dash.seasonsComparison.forEach { seasonStat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Vế trái: Tên Vụ mùa
                    Text(
                        text = seasonStat.season,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    
                    // Vế giữa: Số liệu sản lượng dưới dạng "số KG / số bao" với màu xám nhẹ
                    Text(
                        text = stringResource(
                            R.string.profile_season_summary_yield,
                            formatter.format(seasonStat.totalNetWeight),
                            formatter.format(seasonStat.totalBags)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextHint,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    
                    // Vế phải: Số tiền cuối cùng nhận được, in đậm và dùng màu xanh lá
                    Text(
                        text = stringResource(
                            R.string.profile_season_summary_revenue,
                            formatter.format(seasonStat.totalRevenue)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.GreenPrimary
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Primary KPI Grid (Farmer): Sản lượng / Doanh thu / KG-bao / Số bao
// ─────────────────────────────────────────────────────────────
@Composable
private fun FarmerPrimaryKpiGrid(
    stats: com.giathinh.canlua.data.model.SeasonStats,
    previous: com.giathinh.canlua.data.model.SeasonStats?,
    weightDelta: Double?,
    revenueDelta: Double?
) {
    val fmt = rememberDashboardFormatter()
    val deltaLabelPrefix = stringResource(R.string.profile_delta_vs)
    val deltaLabel = previous?.season?.let { "$deltaLabelPrefix $it" }

    KpiGrid(
        items = listOf(
            KpiGridItem(
                icon = Icons.Outlined.Scale,
                label = stringResource(R.string.profile_kpi_sold_yield),
                value = fmt.weight(stats.totalNetWeight),
                accentColor = AppColors.GreenPrimary,
                deltaPercent = weightDelta,
                deltaLabel = deltaLabel,
                highlight = true
            ),
            KpiGridItem(
                icon = Icons.Outlined.Wallet,
                label = stringResource(R.string.profile_stats_revenue),
                value = fmt.money(stats.totalRevenue),
                accentColor = Color(0xFFF9A825),
                deltaPercent = revenueDelta,
                deltaLabel = deltaLabel,
                highlight = true
            ),
            KpiGridItem(
                icon = Icons.Outlined.Inventory,
                label = stringResource(R.string.profile_kpi_avg_kg_per_bag),
                value = if (stats.avgKgPerBag > 0) stringResource(
                    R.string.profile_kg_per_bag_value,
                    fmt.weight(stats.avgKgPerBag)
                ) else "—",
                accentColor = Color(0xFF8D6E63)
            ),
            KpiGridItem(
                icon = Icons.Outlined.Receipt,
                label = stringResource(R.string.profile_kpi_total_bags),
                value = "${stats.totalBags}",
                accentColor = AppColors.Info
            )
        )
    )
}
