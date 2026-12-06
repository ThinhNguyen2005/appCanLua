package com.giathinh.canlua.ads

import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.EnumMap
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Các vị trí hiển thị Native Ad tách biệt slot để tránh dùng chung 1 NativeAd trên nhiều view. */
enum class NativeAdPlacement {
    MARKET,
    MARKET_PRICES,
    CARD_LIST,
    AI_CHAT,
    PROFILE,
    TRADER_TRANSACTIONS,
}

sealed interface NativeAdUiState {
    data object Idle : NativeAdUiState
    data object Loading : NativeAdUiState
    data class Success(val nativeAd: NativeAd) : NativeAdUiState
    data class Error(val message: String, val code: String? = null) : NativeAdUiState
}

/**
 * Seam bọc API tĩnh NativeAdLoader.load() của SDK để unit test drive được
 * logic production của [NativeAdLoaderManager] mà không mockk static và không
 * phải dựng đối tượng nội bộ SDK trên JVM.
 */
interface NativeAdLoaderBridge {
    fun load(adUnitId: String, callback: NativeAdLoaderCallback)
}

/** Implementation thật delegate tới Next-Gen GMA SDK. */
class SdkNativeAdLoaderBridge @Inject constructor() : NativeAdLoaderBridge {
    override fun load(adUnitId: String, callback: NativeAdLoaderCallback) {
        val adTypes = listOf(NativeAd.NativeAdType.NATIVE)
        val adRequest = NativeAdRequest.Builder(adUnitId, adTypes).build()
        NativeAdLoader.load(adRequest, callback)
    }
}

/**
 * Quản lý tải Native Ads ngoài chu trình Recomposition của Compose.
 *
 * Đảm bảo:
 *  - Premium User hoặc Kill Switch / Placement Flag OFF: không request/load và hủy toàn bộ ad đang giữ.
 *  - Consent: Chỉ request khi UMP cho phép (canRequestAds = true) VÀ SDK đã Ready.
 *  - Expiry: tự động phát hiện ad quá hạn (`adExpiryMs = 60 phút`) để thay mới khi load lại.
 *  - Lifecycle & Telemetry: gắn [NativeAdEventCallback] để theo dõi impression, external click trip và `onAdPaid`.
 */
@Singleton
class NativeAdLoaderManager @Inject constructor(
    private val consentProvider: ConsentProvider,
    private val loaderBridge: NativeAdLoaderBridge,
    private val configProvider: AdConfigProvider,
    private val exposureStore: AdExposureStore,
    private val telemetryLogger: AdTelemetryLogger,
    private val clock: AdClock,
) {
    constructor(
        consentProvider: ConsentProvider,
        loaderBridge: NativeAdLoaderBridge,
    ) : this(
        consentProvider = consentProvider,
        loaderBridge = loaderBridge,
        configProvider = StaticAdConfigProvider(),
        exposureStore = InMemoryAdExposureStore(defaultFallbackClock()),
        telemetryLogger = AdTelemetryLogger(NoOpAdTelemetrySink),
        clock = defaultFallbackClock(),
    )

    private class PlacementSlot {
        val adState = MutableStateFlow<NativeAdUiState>(NativeAdUiState.Idle)
        @Volatile
        var activeNativeAd: NativeAd? = null
        @Volatile
        var loadedAtElapsedMs: Long = 0L
        val isLoading = AtomicBoolean(false)
        /** Tăng mỗi khi load mới hoặc hủy ad — vô hiệu hóa callback của request lỗi thời. */
        val generation = AtomicInteger(0)
    }

    private val slots: Map<NativeAdPlacement, PlacementSlot> =
        EnumMap<NativeAdPlacement, PlacementSlot>(NativeAdPlacement::class.java).apply {
            NativeAdPlacement.entries.forEach { put(it, PlacementSlot()) }
        }

    private val configScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    init {
        observeConfigChanges()
    }

    private fun observeConfigChanges() {
        configScope.launch {
            configProvider.configFlow.collect { config ->
                if (config.globalKillSwitch) {
                    destroyActiveAdsOnly()
                } else {
                    NativeAdPlacement.entries.forEach { placement ->
                        if (!config.isNativePlacementEnabled(placement) && hasActiveSlotState(placement)) {
                            destroyAd(placement)
                        }
                    }
                }
            }
        }
    }

    private fun hasActiveSlotState(placement: NativeAdPlacement): Boolean {
        val slot = slotFor(placement)
        return slot.activeNativeAd != null || slot.isLoading.get() || slot.adState.value !is NativeAdUiState.Idle
    }

    private fun destroyActiveAdsOnly() {
        NativeAdPlacement.entries.forEach { placement ->
            if (hasActiveSlotState(placement)) {
                destroyAd(placement)
            }
        }
    }

    private fun slotFor(placement: NativeAdPlacement): PlacementSlot = slots.getValue(placement)

    val adState: StateFlow<NativeAdUiState>
        get() = adStateFor(NativeAdPlacement.MARKET)

    fun adStateFor(placement: NativeAdPlacement): StateFlow<NativeAdUiState> =
        slotFor(placement).adState.asStateFlow()

    /** Điều kiện hiển thị ad hiện tại (premium/consent/config) — dùng cho callback kiểm tra lại. */
    private fun adsStillAllowed(placement: NativeAdPlacement): Boolean {
        val config = configProvider.currentConfig()
        return !PremiumState.isPremium.value &&
            consentProvider.canRequestAds.value &&
            config.isNativePlacementEnabled(placement)
    }

    /**
     * Tải quảng cáo Native Ad cho slot mặc định ([NativeAdPlacement.MARKET]).
     */
    fun loadAd(forceReload: Boolean = false) = loadAd(NativeAdPlacement.MARKET, forceReload)

    /**
     * Tải quảng cáo Native Ad cho [placement] nếu thỏa mãn điều kiện.
     */
    @Suppress("ReturnCount")
    fun loadAd(placement: NativeAdPlacement, forceReload: Boolean = false) {
        val config = configProvider.currentConfig()
        if (PremiumState.isPremium.value || config.globalKillSwitch) {
            android.util.Log.d("NativeAdLoader", "Ads disabled (premium or kill switch); destroying all ads.")
            destroyAllAds()
            return
        }

        if (!config.isNativePlacementEnabled(placement)) {
            android.util.Log.d("NativeAdLoader", "Placement $placement disabled by config.")
            destroyAd(placement)
            return
        }

        if (!consentProvider.canRequestAds.value) {
            android.util.Log.d("NativeAdLoader", "Cannot request ads for $placement: UMP consent not granted yet.")
            return
        }

        if (consentProvider.sdkState.value !is MobileAdsSdkState.Ready) {
            android.util.Log.d("NativeAdLoader", "MobileAds SDK not ready yet for $placement (state=${consentProvider.sdkState.value}).")
            return
        }

        val slot = slotFor(placement)
        val isExpired = isSlotExpired(slot, config)
        if (isExpired) {
            destroyAd(placement)
        }

        if (shouldSkipLoad(slot, forceReload, isExpired)) {
            android.util.Log.d("NativeAdLoader", "Ad for $placement already loaded or loading in progress.")
            return
        }

        val adUnitId = consentProvider.adUnitId
        if (adUnitId.isBlank()) {
            android.util.Log.e("NativeAdLoader", "Ad unit ID is blank; refusing to request ads.")
            return
        }

        slot.isLoading.set(true)
        slot.adState.value = NativeAdUiState.Loading
        val requestGeneration = slot.generation.incrementAndGet()
        val requestStartedMs = clock.elapsedRealtimeMs()
        val sessionNumber = exposureStore.currentSnapshot().sessionNumber
        telemetryLogger.logAdRequest(
            format = FORMAT_NATIVE,
            placement = placement.name,
            config = config,
            sessionNumber = sessionNumber,
        )

        val callback = createLoadCallback(placement, slot, requestGeneration, requestStartedMs)

        try {
            loaderBridge.load(adUnitId, callback)
        } catch (e: Exception) {
            slot.isLoading.set(false)
            android.util.Log.e("NativeAdLoader", "Exception during NativeAdLoader.load for $placement", e)
            slot.adState.value = NativeAdUiState.Error(e.message ?: "Exception loading native ad")
        }
    }

    private fun createLoadCallback(
        placement: NativeAdPlacement,
        slot: PlacementSlot,
        requestGeneration: Int,
        requestStartedMs: Long,
    ): NativeAdLoaderCallback = object : NativeAdLoaderCallback {
        override fun onNativeAdLoaded(nativeAd: NativeAd) {
            slot.isLoading.set(false)
            val latencyMs = (clock.elapsedRealtimeMs() - requestStartedMs).coerceAtLeast(0L)
            val latestConfig = configProvider.currentConfig()
            android.util.Log.i("NativeAdLoader", "Native Ad loaded for $placement: ${nativeAd.headline}")

            // Callback lỗi thời hoặc điều kiện không còn -> hủy ngay
            if (slot.generation.get() != requestGeneration || !adsStillAllowed(placement)) {
                android.util.Log.d("NativeAdLoader", "Ad for $placement no longer allowed/stale; destroying.")
                nativeAd.destroy()
                return
            }

            val opportunityId = "NATIVE:${placement.name}:${UUID.randomUUID()}"
            nativeAd.adEventCallback = object : NativeAdEventCallback {
                override fun onAdShowedFullScreenContent() {
                    exposureStore.setExternalAdTrip(true)
                }

                override fun onAdDismissedFullScreenContent() {
                    exposureStore.setExternalAdTrip(false)
                }

                override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                    exposureStore.setExternalAdTrip(false)
                }

                override fun onAdImpression() {
                    telemetryLogger.logAdImpressionDiagnostic(
                        format = FORMAT_NATIVE,
                        placement = placement.name,
                        opportunityId = opportunityId,
                        config = configProvider.currentConfig(),
                        sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                    )
                }

                override fun onAdClicked() {
                    exposureStore.setExternalAdTrip(true)
                }

                override fun onAdPaid(value: AdValue) {
                    val responseInfo = runCatching { nativeAd.getResponseInfo() }.getOrNull()
                    telemetryLogger.logAdPaid(
                        format = FORMAT_NATIVE,
                        placement = placement.name,
                        opportunityId = opportunityId,
                        adValue = value,
                        responseInfo = responseInfo,
                        config = configProvider.currentConfig(),
                        sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                    )
                }
            }

            slot.activeNativeAd?.destroy()
            slot.activeNativeAd = nativeAd
            slot.loadedAtElapsedMs = clock.elapsedRealtimeMs()
            slot.adState.value = NativeAdUiState.Success(nativeAd)
            telemetryLogger.logAdLoadResult(
                format = FORMAT_NATIVE,
                placement = placement.name,
                status = "loaded",
                latencyMs = latencyMs,
                config = latestConfig,
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
            )
        }

        override fun onAdFailedToLoad(adError: LoadAdError) {
            slot.isLoading.set(false)
            val latencyMs = (clock.elapsedRealtimeMs() - requestStartedMs).coerceAtLeast(0L)
            val codeName = runCatching { adError.code.name }.getOrDefault("ERROR")
            val status = if (codeName.contains("NO_FILL", ignoreCase = true)) "no_fill" else "error"
            telemetryLogger.logAdLoadResult(
                format = FORMAT_NATIVE,
                placement = placement.name,
                status = status,
                latencyMs = latencyMs,
                errorCode = codeName,
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
            )
            android.util.Log.w("NativeAdLoader", "Native Ad failed for $placement: [$codeName] ${adError.message}")
            if (slot.generation.get() != requestGeneration || !adsStillAllowed(placement)) return
            slot.adState.value = NativeAdUiState.Error(
                message = adError.message.ifBlank { "Failed to load native ad" },
                code = codeName,
            )
        }
    }

    private fun isSlotExpired(slot: PlacementSlot, config: AdEffectiveConfig): Boolean =
        slot.activeNativeAd != null &&
            slot.loadedAtElapsedMs > 0L &&
            (clock.elapsedRealtimeMs() - slot.loadedAtElapsedMs) > config.adExpiryMs

    private fun shouldSkipLoad(slot: PlacementSlot, forceReload: Boolean, isExpired: Boolean): Boolean {
        if (forceReload || isExpired) return false
        return slot.activeNativeAd != null || slot.isLoading.get()
    }

    /** Thu hồi và hủy NativeAd ở slot mặc định ([NativeAdPlacement.MARKET]). */
    fun destroyAd() = destroyAd(NativeAdPlacement.MARKET)

    /**
     * Thu hồi và hủy NativeAd đang hoạt động tại [placement] để tránh rò rỉ bộ nhớ.
     * Bump generation để callback của request đang chạy (nếu về sau) bị vô hiệu hóa.
     */
    fun destroyAd(placement: NativeAdPlacement) {
        val slot = slotFor(placement)
        slot.generation.incrementAndGet()
        slot.activeNativeAd?.destroy()
        slot.activeNativeAd = null
        slot.loadedAtElapsedMs = 0L
        slot.isLoading.set(false)
        slot.adState.value = NativeAdUiState.Idle
    }

    /** Hủy toàn bộ NativeAd ở tất cả các vị trí (dùng khi user nâng Premium, thu hồi consent, hoặc bật kill switch). */
    fun destroyAllAds() {
        NativeAdPlacement.entries.forEach { destroyAd(it) }
    }

    companion object {
        private const val FORMAT_NATIVE = "native"
    }
}
