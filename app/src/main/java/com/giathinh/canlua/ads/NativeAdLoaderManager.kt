package com.giathinh.canlua.ads

import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.EnumMap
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
 *  - Premium User: Không bao giờ gửi request hay load ad.
 *  - Consent: Chỉ request khi UMP cho phép (canRequestAds = true) VÀ SDK đã Ready.
 *  - Lifecycle: destroy() ad cũ khi có ad mới, khi mất consent/premium, hoặc khi giải phóng.
 *  - Callback lỗi thời (request cũ/trước khi revoke) không ghi đè trạng thái mới:
 *    dùng generation counter — mọi destroyAd()/load lại bump generation, callback sai
 *    generation sẽ hủy ad vừa nhận và return.
 *  - Ad Unit ID: debug = test ID Google, release = ID thật từ BuildConfig (qua ConsentProvider).
 */
@Singleton
class NativeAdLoaderManager @Inject constructor(
    private val consentProvider: ConsentProvider,
    private val loaderBridge: NativeAdLoaderBridge,
) {

    private class PlacementSlot {
        val adState = MutableStateFlow<NativeAdUiState>(NativeAdUiState.Idle)
        @Volatile
        var activeNativeAd: NativeAd? = null
        val isLoading = AtomicBoolean(false)
        /** Tăng mỗi khi load mới hoặc hủy ad — vô hiệu hóa callback của request lỗi thời. */
        val generation = AtomicInteger(0)
    }

    private val slots: Map<NativeAdPlacement, PlacementSlot> =
        EnumMap<NativeAdPlacement, PlacementSlot>(NativeAdPlacement::class.java).apply {
            NativeAdPlacement.entries.forEach { put(it, PlacementSlot()) }
        }

    private fun slotFor(placement: NativeAdPlacement): PlacementSlot = slots.getValue(placement)

    val adState: StateFlow<NativeAdUiState>
        get() = adStateFor(NativeAdPlacement.MARKET)

    fun adStateFor(placement: NativeAdPlacement): StateFlow<NativeAdUiState> =
        slotFor(placement).adState.asStateFlow()

    /** Điều kiện hiển thị ad hiện tại (premium/consent) — dùng cho callback kiểm tra lại. */
    private fun adsStillAllowed(): Boolean =
        !PremiumState.isPremium.value && consentProvider.canRequestAds.value

    /**
     * Tải quảng cáo Native Ad cho slot mặc định ([NativeAdPlacement.MARKET]).
     */
    fun loadAd(forceReload: Boolean = false) = loadAd(NativeAdPlacement.MARKET, forceReload)

    /**
     * Tải quảng cáo Native Ad cho [placement] nếu thỏa mãn điều kiện:
     * 1. Người dùng không phải là Premium.
     * 2. UMP consent cho phép (canRequestAds = true).
     * 3. MobileAds SDK đã khởi tạo xong (sdkState = Ready).
     * 4. Hiện tại slot chưa đang load và chưa có ad.
     */
    fun loadAd(placement: NativeAdPlacement, forceReload: Boolean = false) {
        // Nguyên tắc 19: User Premium tuyệt đối không request/load ad ở bất kỳ vị trí nào
        if (PremiumState.isPremium.value) {
            android.util.Log.d("NativeAdLoader", "User is Premium; skipping ad load for $placement.")
            destroyAllAds()
            return
        }

        // Nguyên tắc 14: Chỉ request ads khi UMP cho phép
        if (!consentProvider.canRequestAds.value) {
            android.util.Log.d("NativeAdLoader", "Cannot request ads for $placement: UMP consent not granted yet.")
            return
        }

        // Chỉ tải khi SDK đã sẵn sàng (callback hoàn tất init đã chạy)
        if (consentProvider.sdkState.value !is MobileAdsSdkState.Ready) {
            android.util.Log.d("NativeAdLoader", "MobileAds SDK not ready yet for $placement (state=${consentProvider.sdkState.value}).")
            return
        }

        val slot = slotFor(placement)
        if (!forceReload && (slot.activeNativeAd != null || slot.isLoading.get())) {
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
        android.util.Log.d("NativeAdLoader", "Requesting Native Ad for $placement from AdMob...")

        val callback = createLoadCallback(placement, slot, requestGeneration)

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
        requestGeneration: Int
    ): NativeAdLoaderCallback = object : NativeAdLoaderCallback {
        override fun onNativeAdLoaded(nativeAd: NativeAd) {
            slot.isLoading.set(false)
            android.util.Log.i("NativeAdLoader", "Native Ad loaded for $placement: ${nativeAd.headline}")

            // Callback lỗi thời (ad đã bị hủy/request mới đã thay) hoặc điều kiện không còn -> hủy ngay
            if (slot.generation.get() != requestGeneration || !adsStillAllowed()) {
                android.util.Log.d("NativeAdLoader", "Ad for $placement no longer allowed/stale; destroying.")
                nativeAd.destroy()
                return
            }

            slot.activeNativeAd?.destroy()
            slot.activeNativeAd = nativeAd
            slot.adState.value = NativeAdUiState.Success(nativeAd)
        }

        override fun onAdFailedToLoad(adError: LoadAdError) {
            slot.isLoading.set(false)
            android.util.Log.w("NativeAdLoader", "Native Ad failed for $placement: [${adError.code.name}] ${adError.message}")
            if (slot.generation.get() != requestGeneration || !adsStillAllowed()) return
            slot.adState.value = NativeAdUiState.Error(
                message = adError.message.ifBlank { "Failed to load native ad" },
                code = adError.code.name
            )
        }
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
        slot.isLoading.set(false)
        slot.adState.value = NativeAdUiState.Idle
    }

    /** Hủy toàn bộ NativeAd ở tất cả các vị trí (dùng khi user nâng Premium hoặc thu hồi consent). */
    fun destroyAllAds() {
        NativeAdPlacement.entries.forEach { destroyAd(it) }
    }
}
