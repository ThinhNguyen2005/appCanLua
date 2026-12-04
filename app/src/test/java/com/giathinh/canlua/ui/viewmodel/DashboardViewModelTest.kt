package com.giathinh.canlua.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giathinh.canlua.ads.ConsentProvider
import com.giathinh.canlua.ads.MobileAdsSdkState
import com.giathinh.canlua.ads.NativeAdLoaderBridge
import com.giathinh.canlua.ads.NativeAdLoaderManager
import com.giathinh.canlua.ads.NativeAdPlacement
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.data.model.Profile
import com.giathinh.canlua.data.model.SeasonStats
import com.giathinh.canlua.data.model.TraderStat
import com.giathinh.canlua.data.model.VarietyStat
import com.giathinh.canlua.repository.AiChatRepository
import com.giathinh.canlua.repository.CardRepository
import com.giathinh.canlua.repository.ProfileRepository
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.util.SeasonAiAccess
import com.giathinh.canlua.util.SeasonAiLockReason
import com.giathinh.canlua.util.SeasonAiQuotaStore
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val repository = mockk<CardRepository>(relaxed = true)
    private val aiChatRepository = mockk<AiChatRepository>(relaxed = true)
    private val profileRepository = mockk<ProfileRepository>(relaxed = true)

    private val seasonsFlow = MutableStateFlow<List<String>>(emptyList())
    private val comparisonFlow = MutableStateFlow<List<SeasonStats>>(emptyList())

    private class FakeQuotaStore : SeasonAiQuotaStore {
        private val _analyzed = MutableStateFlow<Set<String>>(emptySet())
        override val analyzedSeasons = _analyzed
        override fun usageCount(season: String): Int = if (season in _analyzed.value) 1 else 0
        override fun recordSuccess(season: String) {
            _analyzed.value = _analyzed.value + season
        }
    }

    private class FakeConsentProvider : ConsentProvider {
        override val canRequestAds = MutableStateFlow(false)
        override val isPrivacyOptionsRequired = MutableStateFlow(false)
        override val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)
        override val adUnitId: String = "ca-app-pub-TEST/FAKE"
        override fun initializeMobileAds() = Unit
        override fun showPrivacyOptionsForm(
            activity: android.app.Activity,
            onDismissed: ((com.google.android.ump.FormError?) -> Unit)?
        ) = Unit
    }

    private class FakeAdBridge : NativeAdLoaderBridge {
        var requestCount = 0
        val callbacks = mutableListOf<NativeAdLoaderCallback>()
        override fun load(adUnitId: String, callback: NativeAdLoaderCallback) {
            requestCount++
            callbacks.add(callback)
        }
    }

    private lateinit var quotaStore: FakeQuotaStore
    private lateinit var consentProvider: FakeConsentProvider
    private lateinit var adBridge: FakeAdBridge
    private lateinit var adLoaderManager: NativeAdLoaderManager

    private fun setPremium(value: Boolean) {
        val field = PremiumState::class.java.getDeclaredField("_isPremium")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(PremiumState) as MutableStateFlow<Boolean>
        flow.value = value
    }

    private val heThuStats = SeasonStats(
        season = "Hè Thu 2025",
        cardCount = 4,
        totalNetWeight = 12_000.0,
        totalRevenue = 96_000_000.0,
        totalPaid = 80_000_000.0,
        totalRemaining = 16_000_000.0,
        avgPricePerKg = 8_000.0,
        avgMoisture = 14.5,
        totalBags = 240,
        wetCardCount = 3,
        dryCardCount = 1
    )

    private val dongXuanStats = SeasonStats(
        season = "Đông Xuân 2025",
        cardCount = 3,
        totalNetWeight = 10_000.0,
        totalRevenue = 80_000_000.0,
        totalPaid = 80_000_000.0,
        totalRemaining = 0.0,
        avgPricePerKg = 8_000.0,
        avgMoisture = 13.8,
        totalBags = 200,
        wetCardCount = 0,
        dryCardCount = 3
    )

    private val overallEmptyStats = SeasonStats(
        season = "Tất cả",
        cardCount = 0,
        totalNetWeight = 0.0,
        totalRevenue = 0.0,
        totalPaid = 0.0,
        totalRemaining = 0.0,
        avgPricePerKg = 0.0,
        avgMoisture = 0.0,
        totalBags = 0
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        setPremium(false)
        quotaStore = FakeQuotaStore()
        consentProvider = FakeConsentProvider()
        adBridge = FakeAdBridge()
        adLoaderManager = NativeAdLoaderManager(consentProvider, adBridge)
        every { repository.getDistinctSeasons() } returns seasonsFlow
        every { repository.getAllSeasonsComparison() } returns comparisonFlow
        every { repository.getOverallStats() } returns flowOf(overallEmptyStats)
        every { repository.getSeasonStats("Hè Thu 2025") } returns flowOf(heThuStats)
        every { repository.getSeasonStats("Đông Xuân 2025") } returns flowOf(dongXuanStats)
        every { repository.getVarietyBreakdown("Hè Thu 2025") } returns flowOf(
            listOf(VarietyStat(variety = "OM18", weight = 12_000.0, count = 4))
        )
        every { repository.getVarietyBreakdown("Đông Xuân 2025") } returns flowOf(
            listOf(VarietyStat(variety = "ST25", weight = 10_000.0, count = 3))
        )
        every { repository.getTopTraders("Hè Thu 2025") } returns flowOf(
            listOf(TraderStat(traderName = "Thương lái Ba", revenue = 96_000_000.0, deals = 4))
        )
        every { repository.getTopTraders("Đông Xuân 2025") } returns flowOf(emptyList())
        every { profileRepository.latestProfile() } returns flowOf(
            Profile(uid = "user-1", name = "Chú Năm", region = "Cần Thơ")
        )
    }

    private val createdViewModels = mutableListOf<ViewModel>()

    @After
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        setPremium(false)
        Dispatchers.resetMain()
    }

    private fun createViewModel(): DashboardViewModel = DashboardViewModel(
        repository = repository,
        aiChatRepository = aiChatRepository,
        profileRepository = profileRepository,
        seasonAiQuotaStore = quotaStore,
        nativeAdLoaderManager = adLoaderManager,
        consentProvider = consentProvider,
    ).also { createdViewModels.add(it) }

    @Test
    fun `empty repository leaves seasons empty and aggregates at zero`() = runTest(testDispatcher) {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        val data = vm.dashboardData.value
        assertTrue(data.seasons.isEmpty())
        assertNull(data.selectedSeason)
        assertEquals(0, data.currentStats?.cardCount)
        assertTrue(data.isAggregated)
        assertNull(data.weightDeltaPercent)
        assertNull(data.revenueDeltaPercent)
    }

    @Test
    fun `auto selects newest season and computes aggregates plus delta against previous season`() = runTest(testDispatcher) {
        seasonsFlow.value = listOf("Hè Thu 2025", "Đông Xuân 2025")
        comparisonFlow.value = listOf(heThuStats, dongXuanStats)

        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        val data = vm.dashboardData.value
        assertEquals("Hè Thu 2025", data.selectedSeason)
        assertEquals(heThuStats, data.currentStats)
        assertEquals(dongXuanStats, data.previousStats)
        assertEquals(20.0, data.weightDeltaPercent ?: 0.0, 0.01)
        assertEquals(20.0, data.revenueDeltaPercent ?: 0.0, 0.01)
        assertEquals(listOf("OM18"), data.varieties.map { it.variety })
        assertEquals(listOf("Thương lái Ba"), data.topTraders.map { it.traderName })
    }

    @Test
    fun `selectSeason updates active stats, clears delta for oldest season, and resets AI analysis`() = runTest(testDispatcher) {
        seasonsFlow.value = listOf("Hè Thu 2025", "Đông Xuân 2025")
        comparisonFlow.value = listOf(heThuStats, dongXuanStats)
        coEvery { aiChatRepository.analyzeSeason(any(), any()) } returns Result.success("## Kết quả")

        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        vm.analyzeWithAi()
        advanceUntilIdle()
        val analyzed = vm.aiAnalysis.first { it is AiAnalysisState.Success }
        assertTrue(analyzed is AiAnalysisState.Success)

        vm.selectSeason("Đông Xuân 2025")
        advanceUntilIdle()

        val data = vm.dashboardData.value
        assertEquals("Đông Xuân 2025", data.selectedSeason)
        assertEquals(dongXuanStats, data.currentStats)
        assertNull(data.previousStats)
        assertNull(data.weightDeltaPercent)
        assertNull(data.revenueDeltaPercent)
        assertEquals(AiAnalysisState.Idle, data.aiAnalysis)
    }

    @Test
    fun `analyzeWithAi emits NO_DATA when current stats empty and handles success or failure`() = runTest(testDispatcher) {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        vm.analyzeWithAi()
        assertEquals(AiAnalysisState.Error(AiAnalysisState.Error.Reason.NO_DATA), vm.aiAnalysis.value)

        // Populate season data -> test failure then success
        seasonsFlow.value = listOf("Hè Thu 2025", "Đông Xuân 2025")
        comparisonFlow.value = listOf(heThuStats, dongXuanStats)
        advanceUntilIdle()

        coEvery { aiChatRepository.analyzeSeason(any(), any()) } returns Result.failure(RuntimeException("Timeout"))
        vm.analyzeWithAi()
        advanceUntilIdle()
        val failed = vm.aiAnalysis.first { it is AiAnalysisState.Error } as AiAnalysisState.Error
        assertEquals(AiAnalysisState.Error.Reason.FAILED, failed.reason)
        assertEquals("Timeout", failed.detail)

        vm.resetAiAnalysis()
        coEvery { aiChatRepository.analyzeSeason(any(), any()) } returns Result.success("## Vụ Hè Thu tốt")
        vm.analyzeWithAi()
        advanceUntilIdle()
        val success = vm.aiAnalysis.first { it is AiAnalysisState.Success } as AiAnalysisState.Success
        assertEquals("## Vụ Hè Thu tốt", success.markdown)
        assertTrue(success.isPartialPreview)
        assertEquals(3, success.analyzedCardCount)
        assertEquals(4, success.totalCardCount)
        coVerify(exactly = 2) { aiChatRepository.analyzeSeason(match { it.contains("Hè Thu 2025") }, any()) }
    }

    @Test
    fun `free user is limited to one sample run on latest season and locked on older seasons`() = runTest(testDispatcher) {
        seasonsFlow.value = listOf("Hè Thu 2025", "Đông Xuân 2025")
        comparisonFlow.value = listOf(heThuStats, dongXuanStats)
        coEvery { aiChatRepository.analyzeSeason(any(), any()) } returns Result.success("Tóm tắt")

        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        assertEquals(SeasonAiAccess.FreeSamplePreview(3, 4), vm.dashboardData.value.aiAccess)

        // Lần 1 thành công tiêu thụ lượt duy nhất của vụ mới nhất
        vm.analyzeWithAi()
        val firstRun = vm.aiAnalysis.first { it is AiAnalysisState.Success } as AiAnalysisState.Success
        assertTrue(firstRun.isPartialPreview)
        advanceUntilIdle()
        assertEquals(SeasonAiAccess.Locked(SeasonAiLockReason.SEASON_QUOTA_USED, 4), vm.dashboardData.value.aiAccess)

        // Thử reset & phân tích lại phải bị chặn ngay (không gọi API lần 2)
        vm.resetAiAnalysis()
        vm.analyzeWithAi()
        assertEquals(
            AiAnalysisState.PremiumLocked(SeasonAiLockReason.SEASON_QUOTA_USED, 4),
            vm.aiAnalysis.value
        )
        coVerify(exactly = 1) { aiChatRepository.analyzeSeason(any(), any()) }

        // Chuyển sang vụ cũ -> khóa ngay từ đầu với OLDER_SEASON
        vm.selectSeason("Đông Xuân 2025")
        advanceUntilIdle()
        assertEquals(SeasonAiAccess.Locked(SeasonAiLockReason.OLDER_SEASON, 3), vm.dashboardData.value.aiAccess)
        vm.analyzeWithAi()
        assertEquals(
            AiAnalysisState.PremiumLocked(SeasonAiLockReason.OLDER_SEASON, 3),
            vm.aiAnalysis.value
        )
        coVerify(exactly = 1) { aiChatRepository.analyzeSeason(any(), any()) }
    }

    @Test
    fun `premium user bypasses season and card limits and suppresses profile ad`() = runTest(testDispatcher) {
        setPremium(true)
        consentProvider.canRequestAds.value = true
        consentProvider.sdkState.value = MobileAdsSdkState.Ready
        seasonsFlow.value = listOf("Hè Thu 2025", "Đông Xuân 2025")
        comparisonFlow.value = listOf(heThuStats, dongXuanStats)
        coEvery { aiChatRepository.analyzeSeason(any(), any()) } returns Result.success("Phân tích đầy đủ")

        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.dashboardData.collect()
        }
        advanceUntilIdle()

        assertEquals(0, adBridge.requestCount)
        assertEquals(NativeAdUiState.Idle, vm.nativeAdState.value)

        vm.selectSeason("Đông Xuân 2025")
        advanceUntilIdle()
        assertEquals(SeasonAiAccess.FullAccess, vm.dashboardData.value.aiAccess)

        vm.analyzeWithAi()
        advanceUntilIdle()
        val success = vm.aiAnalysis.first { it is AiAnalysisState.Success } as AiAnalysisState.Success
        assertEquals(false, success.isPartialPreview)
        assertEquals(3, success.totalCardCount)
    }

    @Test
    fun `eligible free user loads profile native ad and destroys on premium upgrade`() = runTest(testDispatcher) {
        consentProvider.canRequestAds.value = true
        consentProvider.sdkState.value = MobileAdsSdkState.Ready
        val mockAd: NativeAd = mockk(relaxed = true)

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(1, adBridge.requestCount)
        adBridge.callbacks.single().onNativeAdLoaded(mockAd)
        assertTrue(vm.nativeAdState.value is NativeAdUiState.Success)

        setPremium(true)
        advanceUntilIdle()

        assertEquals(NativeAdUiState.Idle, vm.nativeAdState.value)
        assertEquals(NativeAdUiState.Idle, adLoaderManager.adStateFor(NativeAdPlacement.PROFILE).value)
    }
}
