package com.giathinh.canlua.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.giathinh.canlua.ads.ConsentProvider
import com.giathinh.canlua.ads.MobileAdsSdkState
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.Immutable
import com.giathinh.canlua.ui.viewmodel.AdsEligibility
import com.giathinh.canlua.util.AnalyticsHelper
import com.giathinh.canlua.util.PremiumQuotaLogic
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.util.PromptFormat
import com.giathinh.canlua.util.SeasonAiAccess
import com.giathinh.canlua.util.SeasonAiLockReason
import com.giathinh.canlua.util.SeasonAiQuotaStore
import com.giathinh.canlua.ui.util.DashboardFormatter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * State cho AI analysis.
 *  - idle: chưa bấm phân tích
 *  - loading: đang gọi API
 *  - success: có kết quả markdown
 *  - error: API lỗi
 *
 * @Immutable đảm bảo sealed class này được Compose nhận diện ổn định
 * trong DashboardData — tránh recompose cascade khi aiAnalysis thay đổi.
 */
@Immutable
sealed class AiAnalysisState {
    object Idle : AiAnalysisState()
    object Loading : AiAnalysisState()
    data class Success(
        val markdown: String,
        val isPartialPreview: Boolean = false,
        val analyzedCardCount: Int = 0,
        val totalCardCount: Int = 0,
    ) : AiAnalysisState()

    data class PremiumLocked(
        val reason: SeasonAiLockReason,
        val totalCardCount: Int = 0,
    ) : AiAnalysisState()

    /** Mang mã lỗi, không mang chuỗi hiển thị: UI tự dịch theo ngôn ngữ người dùng. */
    data class Error(val reason: Reason, val detail: String? = null) : AiAnalysisState() {
        enum class Reason { NO_DATA, FAILED }
    }
}

@Immutable
data class DashboardData(
    val seasons: List<String>,
    val selectedSeason: String?,
    val currentStats: SeasonStats?,
    val overallStats: SeasonStats?,
    val previousStats: SeasonStats?,
    val topTraders: List<TraderStat>,
    val seasonsComparison: List<SeasonStats>,
    val varieties: List<VarietyStat>,
    val aiAnalysis: AiAnalysisState,
    val isAggregated: Boolean,
    val aiAccess: SeasonAiAccess = SeasonAiAccess.NoData,
    // Tính sẵn ở ViewModel, UI chỉ hiển thị
    val weightDeltaPercent: Double? = null,
    val revenueDeltaPercent: Double? = null
) {
    companion object {
        val EMPTY = DashboardData(
            seasons = emptyList(),
            selectedSeason = null,
            currentStats = null,
            overallStats = null,
            previousStats = null,
            topTraders = emptyList(),
            seasonsComparison = emptyList(),
            varieties = emptyList(),
            aiAnalysis = AiAnalysisState.Idle,
            isAggregated = false
        )
    }
}

/**
 * ViewModel cho tab Thống Kê Mùa Vụ.
 *
 * Kiến trúc:
 *  - `seasons` = danh sách vụ trong DB (sort newest first).
 *  - `selectedSeason` = state người dùng đang xem.
 *  - Các stream khác phụ thuộc selectedSeason → flatMapLatest cancel stream cũ
 *    khi user đổi vụ → tránh leak observer + UI tự refresh realtime khi DB thay đổi.
 *  - `seasonsComparison` lấy 6 vụ gần nhất cho bar chart.
 *  - `aiAnalysis` state độc lập, trigger qua `analyzeWithAi()`. Reset khi đổi vụ.
 *  - `dashboardData` = combined StateFlow phát ra TẤT CẢ data 1 lần — chống Flow Avalanche.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: CardRepository,
    private val aiChatRepository: AiChatRepository,
    profileRepository: ProfileRepository,
    private val seasonAiQuotaStore: SeasonAiQuotaStore,
    private val nativeAdLoaderManager: NativeAdLoaderManager,
    private val consentProvider: ConsentProvider,
) : ViewModel() {

    val nativeAdState: StateFlow<NativeAdUiState> =
        nativeAdLoaderManager.adStateFor(NativeAdPlacement.PROFILE)

    private val _selectedSeason = MutableStateFlow<String?>(null)

    /** Danh sách vụ có dữ liệu trong DB. */
    val seasons: StateFlow<List<String>> = repository.getDistinctSeasons()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // === AI Analysis state ===
    // Khai báo TRƯỚC init {} để init block không gặp NPE khi reference _aiAnalysis.
    private val _aiAnalysis = MutableStateFlow<AiAnalysisState>(AiAnalysisState.Idle)
    val aiAnalysis: StateFlow<AiAnalysisState> = _aiAnalysis.asStateFlow()

    init {
        // Tự chọn vụ mới nhất khi dữ liệu load lần đầu
        seasons
            .onEach { list ->
                if (_selectedSeason.value == null && list.isNotEmpty()) {
                    _selectedSeason.value = list.first()
                }
            }
            .launchIn(viewModelScope)

        // Đổi vụ thì xóa kết quả AI cũ
        _selectedSeason
            .onEach { _aiAnalysis.value = AiAnalysisState.Idle }
            .launchIn(viewModelScope)

        observeAdRequirements()
    }

    private fun observeAdRequirements() {
        viewModelScope.launch {
            combine(
                PremiumState.isPremium,
                consentProvider.canRequestAds,
                consentProvider.sdkState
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
                        nativeAdLoaderManager.loadAd(NativeAdPlacement.PROFILE)
                    }
                }
        }
    }

    override fun onCleared() {
        nativeAdLoaderManager.destroyAd(NativeAdPlacement.PROFILE)
    }

    /** Stats của vụ đang chọn — fallback overall stats nếu null. */
    val currentStats: StateFlow<SeasonStats?> = _selectedSeason
        .flatMapLatest { season ->
            if (season.isNullOrBlank()) {
                repository.getOverallStats()
            } else {
                repository.getSeasonStats(season)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Stats tổng toàn bộ phiếu, không phụ thuộc seasonLabel. Dùng cho profile overview. */
    val overallStats: StateFlow<SeasonStats?> = repository.getOverallStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Phân bổ giống lúa của vụ đang chọn. */
    val varieties: StateFlow<List<VarietyStat>> = _selectedSeason
        .flatMapLatest { season ->
            if (season.isNullOrBlank()) flowOf(emptyList())
            else repository.getVarietyBreakdown(season)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Top 5 thương lái trong vụ đang chọn. */
    val topTraders: StateFlow<List<TraderStat>> = _selectedSeason
        .flatMapLatest { season ->
            if (season.isNullOrBlank()) flowOf(emptyList())
            else repository.getTopTraders(season)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * True khi seasonsComparison Room query đã emit ≥ 1 lần (kể cả emptyList nếu user mới).
     * Dùng làm tín hiệu "DashboardVM đã chạm DB" để Profile/Dashboard screen biết
     * chuyển từ skeleton sang UI thật — không dựa thời gian cố định.
     */
    private val _isAggregated = MutableStateFlow(false)

    /** So sánh 6 vụ gần nhất — dùng cho bar chart. */
    val seasonsComparison: StateFlow<List<SeasonStats>> = repository.getAllSeasonsComparison()
        .onEach { _isAggregated.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Stats vụ liền trước → tính delta (tăng/giảm) so với vụ hiện tại. */
    val previousSeasonStats: StateFlow<SeasonStats?> = combine(
        seasons, _selectedSeason
    ) { list, current ->
        if (current.isNullOrBlank() || list.isEmpty()) return@combine null
        val idx = list.indexOf(current)
        list.getOrNull(idx + 1)
    }.flatMapLatest { prevSeason ->
        if (prevSeason.isNullOrBlank()) flowOf<SeasonStats?>(null)
        else repository.getSeasonStats(prevSeason).map<SeasonStats, SeasonStats?> { it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Combined dashboard state — TẤT CẢ data phát ra trong 1 atomic emission.
     *
     * Thay vì UI subscribe 7 StateFlow riêng lẻ (mỗi cái emit không đồng bộ),
     * subscribe vào dashboardData duy nhất giảm recomposition từ 5-7 lần xuống 1 lần.
     *
     * NGUYÊN TẮC QUAN TRỌNG: không flatMapLatest bên trong combine —
     * sub-flow (currentStats, varieties, topTraders) vẫn dùng flatMapLatest riêng
     * để cancel query cũ khi đổi vụ, nhưng chúng được combine() gom lại
     * thành 1 emission trước khi đến UI.
     */
    private val aiAccessFlow: Flow<SeasonAiAccess> = combine(
        PremiumState.isPremium,
        seasonAiQuotaStore.analyzedSeasons,
        seasons,
        _selectedSeason,
        currentStats
    ) { isPremium, analyzedSet, seasonList, selected, stats ->
        val usedCount = if (selected != null && selected in analyzedSet) 1 else 0
        PremiumQuotaLogic.evaluateSeasonAiAccess(
            isPremium = isPremium,
            selectedSeason = selected,
            latestSeason = seasonList.firstOrNull(),
            cardCount = stats?.cardCount ?: 0,
            usedCountForSeason = usedCount
        )
    }

    private val dashboardDataFlow = combine(
        seasons,
        _selectedSeason,
        currentStats,
        overallStats,
        previousSeasonStats,
        topTraders,
        seasonsComparison,
        varieties,
        aiAnalysis,
        _isAggregated,  // H-04: thêm vào combine để dashboardData emit khi isAggregated flip
        aiAccessFlow
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val seasonsVal = arr[0] as List<String>
        val selectedSeasonVal = arr[1] as? String
        val currentStatsVal = arr[2] as? SeasonStats
        val overallStatsVal = arr[3] as? SeasonStats
        val previousStatsVal = arr[4] as? SeasonStats
        @Suppress("UNCHECKED_CAST")
        val topTradersVal = arr[5] as List<TraderStat>
        @Suppress("UNCHECKED_CAST")
        val seasonsComparisonVal = arr[6] as List<SeasonStats>
        @Suppress("UNCHECKED_CAST")
        val varietiesVal = arr[7] as List<VarietyStat>
        val aiAnalysisVal = arr[8] as AiAnalysisState
        val isAggregatedVal = arr[9] as Boolean
        val aiAccessVal = arr[10] as SeasonAiAccess

        DashboardData(
            seasons = seasonsVal,
            selectedSeason = selectedSeasonVal,
            currentStats = currentStatsVal,
            overallStats = overallStatsVal,
            previousStats = previousStatsVal,
            topTraders = topTradersVal,
            seasonsComparison = seasonsComparisonVal,
            varieties = varietiesVal,
            aiAnalysis = aiAnalysisVal,
            isAggregated = isAggregatedVal,
            aiAccess = aiAccessVal,
            weightDeltaPercent = currentStatsVal?.let {
                DashboardFormatter.deltaPercent(it.totalNetWeight, previousStatsVal?.totalNetWeight)
            },
            revenueDeltaPercent = currentStatsVal?.let {
                DashboardFormatter.deltaPercent(it.totalRevenue, previousStatsVal?.totalRevenue)
            }
        )
    }

    val dashboardData: StateFlow<DashboardData> = dashboardDataFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardData.EMPTY)

    // === AI dependencies (profile + weather làm ngữ cảnh cho prompt) ===

    private val profile: StateFlow<Profile?> = profileRepository.latestProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)



    fun selectSeason(season: String) {
        _selectedSeason.value = season
    }

    fun resetAiAnalysis() {
        _aiAnalysis.value = AiAnalysisState.Idle
    }

    /**
     * Trigger AI phân tích vụ đang chọn theo quota Free/Premium.
     * - Free: tối đa 3 phiếu ở mùa vụ mới nhất, 1 lần/vụ (vượt 3 phiếu trả preview giới hạn).
     * - Premium: không giới hạn, bao gồm so sánh liên mùa vụ.
     */
    fun analyzeWithAi() {
        val stats = currentStats.value ?: return
        if (stats.isEmpty) {
            _aiAnalysis.value = AiAnalysisState.Error(AiAnalysisState.Error.Reason.NO_DATA)
            return
        }
        if (_aiAnalysis.value is AiAnalysisState.Loading) return

        val selected = _selectedSeason.value
        val usedCount = selected?.let { seasonAiQuotaStore.usageCount(it) } ?: 0
        val access = PremiumQuotaLogic.evaluateSeasonAiAccess(
            isPremium = PremiumState.isPremium.value,
            selectedSeason = selected,
            latestSeason = seasons.value.firstOrNull(),
            cardCount = stats.cardCount,
            usedCountForSeason = usedCount
        )

        when (access) {
            is SeasonAiAccess.NoData -> {
                _aiAnalysis.value = AiAnalysisState.Error(AiAnalysisState.Error.Reason.NO_DATA)
            }
            is SeasonAiAccess.Locked -> {
                _aiAnalysis.value = AiAnalysisState.PremiumLocked(access.reason, access.totalCardCount)
            }
            is SeasonAiAccess.FullAccess,
            is SeasonAiAccess.FreeLatestSeason,
            is SeasonAiAccess.FreeSamplePreview -> runSeasonAiAnalysis(stats, access)
        }
    }

    private fun runSeasonAiAnalysis(stats: SeasonStats, access: SeasonAiAccess) {
        _aiAnalysis.value = AiAnalysisState.Loading
        viewModelScope.launch {
            val summary = withContext(Dispatchers.Default) {
                when (access) {
                    is SeasonAiAccess.FullAccess -> buildSeasonSummary(
                        stats = stats,
                        previous = previousSeasonStats.value,
                        varieties = varieties.value,
                        topTraders = topTraders.value,
                        comparison = seasonsComparison.value
                    )
                    is SeasonAiAccess.FreeSamplePreview -> buildFreeSampleSummary(
                        stats = stats,
                        sampleCardCount = access.sampleCardCount,
                        varieties = varieties.value
                    )
                    else -> buildSeasonSummary(
                        stats = stats,
                        previous = null,
                        varieties = varieties.value,
                        topTraders = emptyList(),
                        comparison = emptyList()
                    )
                }
            }
            val result = aiChatRepository.analyzeSeason(
                seasonSummary = summary,
                profile = profile.value
            )
            _aiAnalysis.value = result.fold(
                onSuccess = { markdown ->
                    if (access !is SeasonAiAccess.FullAccess) {
                        seasonAiQuotaStore.recordSuccess(stats.season)
                    }
                    AiAnalysisState.Success(
                        markdown = markdown,
                        isPartialPreview = access is SeasonAiAccess.FreeSamplePreview,
                        analyzedCardCount = (access as? SeasonAiAccess.FreeSamplePreview)?.sampleCardCount ?: stats.cardCount,
                        totalCardCount = stats.cardCount
                    )
                },
                onFailure = {
                    AnalyticsHelper.logNonFatal(it, tag = "ai_season_analysis")
                    AiAnalysisState.Error(AiAnalysisState.Error.Reason.FAILED, it.message)
                }
            )
        }
    }

    private fun buildFreeSampleSummary(
        stats: SeasonStats,
        sampleCardCount: Int,
        varieties: List<VarietyStat>,
    ): String {
        val sb = StringBuilder()
        sb.append("📊 PHÂN TÍCH MẪU $sampleCardCount/${stats.cardCount} PHIẾU VỤ ${stats.season}:\n")
        sb.append("- Tổng số phiếu trong vụ: ${stats.cardCount} (đang xem mẫu $sampleCardCount phiếu)\n")
        sb.append("- Sản lượng: ${PromptFormat.weight(stats.totalNetWeight)}\n")
        sb.append("- Giá TB: ${PromptFormat.money(stats.avgPricePerKg)}/kg\n")
        if (stats.avgMoisture > 0) {
            sb.append("- Độ ẩm TB: ${PromptFormat.percent(stats.avgMoisture)}\n")
        }
        if (varieties.isNotEmpty()) {
            sb.append("- Giống chủ lực: ${varieties.first().variety}\n")
        }
        sb.append("Lưu ý: Đây là bản tóm tắt mẫu miễn phí, giữ ngắn gọn 2-3 ý chính.")
        return sb.toString()
    }

    private fun buildSeasonSummary(
        stats: SeasonStats,
        previous: SeasonStats?,
        varieties: List<VarietyStat>,
        topTraders: List<TraderStat>,
        comparison: List<SeasonStats>
    ): String {
        val sb = StringBuilder()
        sb.append("📊 SỐ LIỆU VỤ ${stats.season}:\n")
        sb.append("- Tổng số phiếu cân: ${stats.cardCount}\n")
        sb.append("- Sản lượng: ${PromptFormat.weight(stats.totalNetWeight)}\n")
        sb.append("- Doanh thu: ${PromptFormat.money(stats.totalRevenue)}\n")
        sb.append("- Đã thanh toán: ${PromptFormat.money(stats.totalPaid)}\n")
        sb.append("- Công nợ còn lại: ${PromptFormat.money(stats.totalRemaining)}\n")
        sb.append("- Giá TB: ${PromptFormat.money(stats.avgPricePerKg)}/kg\n")
        if (stats.avgMoisture > 0) {
            sb.append("- Độ ẩm TB: ${PromptFormat.percent(stats.avgMoisture)}\n")
        }
        sb.append("- Tổng số bao: ${stats.totalBags}\n")

        if (previous != null) {
            sb.append("\n📈 VỤ TRƯỚC (${previous.season}) ĐỂ SO SÁNH:\n")
            sb.append("- Sản lượng: ${PromptFormat.weight(previous.totalNetWeight)}\n")
            sb.append("- Doanh thu: ${PromptFormat.money(previous.totalRevenue)}\n")
            sb.append("- Số phiếu: ${previous.cardCount}\n")
            DashboardFormatter.deltaPercent(stats.totalNetWeight, previous.totalNetWeight)?.let {
                sb.append("- Delta sản lượng: ${PromptFormat.delta(it)}\n")
            }
            DashboardFormatter.deltaPercent(stats.totalRevenue, previous.totalRevenue)?.let {
                sb.append("- Delta doanh thu: ${PromptFormat.delta(it)}\n")
            }
        } else {
            sb.append("\n📈 VỤ TRƯỚC: Không có dữ liệu (đây là vụ đầu tiên).\n")
        }

        if (varieties.isNotEmpty()) {
            sb.append("\n🌾 PHÂN BỔ GIỐNG LÚA TRONG VỤ:\n")
            val totalVariety = varieties.sumOf { it.weight }
            varieties.forEach { v ->
                val pct = if (totalVariety > 0) v.weight / totalVariety * 100 else 0.0
                sb.append("- ${v.variety}: ${PromptFormat.weight(v.weight)} " +
                        "(${PromptFormat.percent(pct)}, ${v.count} phiếu)\n")
            }
        }

        if (topTraders.isNotEmpty()) {
            sb.append("\n🤝 TOP THƯƠNG LÁI:\n")
            topTraders.take(3).forEachIndexed { idx, t ->
                sb.append("${idx + 1}. ${t.traderName}: " +
                        "${PromptFormat.money(t.revenue)} (${t.deals} phiếu)\n")
            }
        }

        if (comparison.size > 1) {
            sb.append("\n📅 LỊCH SỬ ${comparison.size} VỤ GẦN NHẤT:\n")
            comparison.forEach { c ->
                sb.append("- ${c.season}: ${PromptFormat.weight(c.totalNetWeight)} · " +
                        "${PromptFormat.money(c.totalRevenue)} · ${c.cardCount} phiếu\n")
            }
        }

        return sb.toString().trimEnd()
    }
}
