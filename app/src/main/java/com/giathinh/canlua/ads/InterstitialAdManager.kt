package com.giathinh.canlua.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.staticCompositionLocalOf
import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Seam bọc `InterstitialAd.load` của Next-Gen GMA SDK để test JVM thuần không phụ thuộc SDK tĩnh.
 */
interface InterstitialAdBridge {
    fun load(adUnitId: String, callback: AdLoadCallback<InterstitialAd>)
}

@Singleton
class SdkInterstitialAdBridge @Inject constructor() : InterstitialAdBridge {
    override fun load(adUnitId: String, callback: AdLoadCallback<InterstitialAd>) {
        val request = AdRequest.Builder(adUnitId).build()
        InterstitialAd.load(request, callback)
    }
}

val LocalInterstitialAdManager = staticCompositionLocalOf<InterstitialAdManager?> { null }

/**
 * Quản lý quảng cáo toàn màn hình (Interstitial) an toàn theo hành vi & vai trò:
 * - User Premium: tuyệt đối không preload hay hiển thị, huỷ ngay ad đang cache nếu lên Premium giữa phiên.
 * - Chỉ hiển thị tại các điểm kết thúc tác vụ tự nhiên (tạo/chốt phiếu, đăng giá, đóng biểu đồ).
 * - Luôn gọi `onDone` ngay cả khi quảng cáo chưa sẵn sàng hoặc bị bỏ qua để không chặn luồng người dùng.
 */
@Singleton
class InterstitialAdManager @Inject constructor(
    private val consentProvider: ConsentProvider,
    private val bridge: InterstitialAdBridge,
) {
    internal var clockMs: () -> Long = System::currentTimeMillis

    @Volatile
    private var activeAd: InterstitialAd? = null
    private val isLoading = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val observing = AtomicBoolean(false)

    private var completedActionsSinceLastAd = 0
    private var sessionShownCount = 0
    private var lastShownMs = 0L

    private var observeJob: kotlinx.coroutines.Job? = null

    val hasReadyAd: Boolean
        get() = activeAd != null

    fun startObserving() {
        if (!observing.compareAndSet(false, true)) return
        observeJob = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(
                PremiumState.isPremium,
                consentProvider.canRequestAds,
                consentProvider.sdkState,
            ) { isPremium, canRequest, sdkState ->
                (!isPremium && canRequest && sdkState is MobileAdsSdkState.Ready) to (isPremium || !canRequest)
            }
                .distinctUntilChanged()
                .collect { (eligible, revoked) ->
                    if (revoked) clearAd()
                    if (eligible) preload()
                }
        }
    }

    internal fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        observing.set(false)
    }

    fun preload(forceReload: Boolean = false) {
        if (PremiumState.isPremium.value) {
            clearAd()
            return
        }
        if (!consentProvider.canRequestAds.value ||
            consentProvider.sdkState.value !is MobileAdsSdkState.Ready
        ) {
            return
        }
        val adUnitId = consentProvider.interstitialAdUnitId
        if (adUnitId.isBlank()) return
        if (!forceReload && (activeAd != null || isLoading.get())) return

        isLoading.set(true)
        val reqGen = generation.incrementAndGet()
        bridge.load(
            adUnitId,
            object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) {
                    isLoading.set(false)
                    if (generation.get() != reqGen ||
                        PremiumState.isPremium.value ||
                        !consentProvider.canRequestAds.value
                    ) {
                        return
                    }
                    activeAd = ad
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    isLoading.set(false)
                }
            },
        )
    }

    fun maybeShow(
        context: Context,
        @Suppress("UNUSED_PARAMETER") trigger: InterstitialTrigger,
        isTrader: Boolean,
        onDone: () -> Unit = {},
    ) {
        if (PremiumState.isPremium.value || !consentProvider.canRequestAds.value) {
            clearAd()
            onDone()
            return
        }

        completedActionsSinceLastAd++
        val ad = activeAd
        val now = clockMs()
        val allowed = AdPlacementPolicy.shouldShowInterstitial(
            isPremium = PremiumState.isPremium.value,
            canRequestAds = consentProvider.canRequestAds.value,
            isAdReady = ad != null,
            isTrader = isTrader,
            completedActionsSinceLastAd = completedActionsSinceLastAd,
            sessionShownCount = sessionShownCount,
            nowMs = now,
            lastShownMs = lastShownMs,
        )

        val activity = context.findActivity()
        if (!allowed || ad == null || activity == null) {
            if (ad == null) preload()
            onDone()
            return
        }

        activeAd = null
        completedActionsSinceLastAd = 0
        sessionShownCount++
        lastShownMs = now

        val finished = AtomicBoolean(false)
        val completeOnce = {
            if (finished.compareAndSet(false, true)) {
                preload()
                onDone()
            }
        }

        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                completeOnce()
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                completeOnce()
            }
        }
        ad.show(activity)
    }

    fun clearAd() {
        generation.incrementAndGet()
        activeAd = null
        isLoading.set(false)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
