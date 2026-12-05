package com.giathinh.canlua.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.giathinh.canlua.ui.feedback.UndoWindowTracker
import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.UUID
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
 * Shared fullscreen ad coordinator enforcing:
 * - First-session suppression, meaningful-task cadence (>=3), dismiss-anchored cooldown (>=180s),
 *   session cap (<=2), rolling 24h cap (<=4), and 30-min inactivity session boundaries.
 * - Global fullscreen show lock, Undo-window protection, activity lifecycle checks,
 *   ad expiry checks (60m), remote kill switches, and impression-level paid telemetry.
 */
@Singleton
class InterstitialAdManager @Inject constructor(
    private val consentProvider: ConsentProvider,
    private val bridge: InterstitialAdBridge,
    private val exposureStore: AdExposureStore,
    private val configProvider: AdConfigProvider,
    private val telemetryLogger: AdTelemetryLogger,
    private val clock: AdClock,
) {
    constructor(
        consentProvider: ConsentProvider,
        bridge: InterstitialAdBridge,
    ) : this(
        consentProvider = consentProvider,
        bridge = bridge,
        exposureStore = InMemoryAdExposureStore(defaultFallbackClock()),
        configProvider = StaticAdConfigProvider(),
        telemetryLogger = AdTelemetryLogger(NoOpAdTelemetrySink),
        clock = defaultFallbackClock(),
    )

    @Volatile
    private var activeAd: InterstitialAd? = null

    @Volatile
    private var loadedAtElapsedMs: Long = 0L

    private val isLoading = AtomicBoolean(false)
    private val isFullscreenShowing = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val observing = AtomicBoolean(false)
    private var observeJob: Job? = null

    val hasReadyAd: Boolean
        get() = activeAd != null && !isCurrentAdExpired(configProvider.currentConfig())

    fun startObserving() {
        if (!observing.compareAndSet(false, true)) return
        observeJob = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(
                PremiumState.isPremium,
                consentProvider.canRequestAds,
                consentProvider.sdkState,
                configProvider.configFlow,
            ) { isPremium, canRequest, sdkState, effectiveConfig ->
                val allowedByConfig = effectiveConfig.isInterstitialAllowedByConfig()
                val eligible = !isPremium &&
                    canRequest &&
                    sdkState is MobileAdsSdkState.Ready &&
                    allowedByConfig
                val revoked = isPremium || !canRequest || !allowedByConfig
                eligible to revoked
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

    fun onAppBackgrounded() {
        exposureStore.onAppBackgrounded()
    }

    fun onAppForegrounded() {
        val config = configProvider.currentConfig()
        exposureStore.onAppForegrounded(config.sessionInactivityResetMs)
    }

    fun recordMeaningfulTaskCompleted(
        taskKey: String,
        role: String = "FARMER",
        taskType: String = "meaningful_task",
    ): Boolean {
        val accepted = exposureStore.recordMeaningfulTaskCompleted(taskKey)
        if (accepted) {
            telemetryLogger.logTaskOutcome(
                taskType = taskType,
                taskId = taskKey,
                outcome = "success",
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                role = role,
            )
        }
        return accepted
    }

    fun preload(forceReload: Boolean = false) {
        val config = configProvider.currentConfig()
        if (PremiumState.isPremium.value || !config.isInterstitialAllowedByConfig()) {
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

        val expired = activeAd != null && isCurrentAdExpired(config)
        if (expired) {
            clearAd()
        }
        if (shouldSkipPreload(forceReload, expired)) return

        isLoading.set(true)
        val reqGen = generation.incrementAndGet()
        val requestStartedMs = clock.elapsedRealtimeMs()
        val sessionNumber = exposureStore.currentSnapshot().sessionNumber
        telemetryLogger.logAdRequest(
            format = FORMAT_INTERSTITIAL,
            placement = PLACEMENT_INTERSTITIAL,
            config = config,
            sessionNumber = sessionNumber,
        )

        bridge.load(
            adUnitId,
            object : AdLoadCallback<InterstitialAd> {
                override fun onAdLoaded(ad: InterstitialAd) {
                    isLoading.set(false)
                    val latencyMs = (clock.elapsedRealtimeMs() - requestStartedMs).coerceAtLeast(0L)
                    val latestConfig = configProvider.currentConfig()
                    if (shouldDiscardLoadedAd(reqGen, latestConfig)) {
                        return
                    }
                    activeAd = ad
                    loadedAtElapsedMs = clock.elapsedRealtimeMs()
                    telemetryLogger.logAdLoadResult(
                        format = FORMAT_INTERSTITIAL,
                        placement = PLACEMENT_INTERSTITIAL,
                        status = "loaded",
                        latencyMs = latencyMs,
                        config = latestConfig,
                        sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                    )
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    isLoading.set(false)
                    val latencyMs = (clock.elapsedRealtimeMs() - requestStartedMs).coerceAtLeast(0L)
                    val code = runCatching { adError.code.name }.getOrDefault("ERROR")
                    val status = if (code.contains("NO_FILL", ignoreCase = true)) "no_fill" else "error"
                    telemetryLogger.logAdLoadResult(
                        format = FORMAT_INTERSTITIAL,
                        placement = PLACEMENT_INTERSTITIAL,
                        status = status,
                        latencyMs = latencyMs,
                        errorCode = code,
                        config = configProvider.currentConfig(),
                        sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                    )
                }
            },
        )
    }

    fun maybeShow(
        context: Context,
        trigger: InterstitialTrigger,
        isTrader: Boolean,
        route: String? = null,
        onDone: () -> Unit = {},
    ) {
        val config = configProvider.currentConfig()
        val snapshot = exposureStore.currentSnapshot()
        val role = if (isTrader) "TRADER" else "FARMER"
        val opportunityId = "${trigger.name}:${route.orEmpty()}:${UUID.randomUUID()}"

        val ad = activeAd
        val expired = ad != null && isCurrentAdExpired(config)
        val activity = context.findActivity()
        val finalBlockReason = resolveBlockReason(
            trigger = trigger,
            isTrader = isTrader,
            ad = ad,
            expired = expired,
            activity = activity,
            snapshot = snapshot,
            config = config,
        )

        if (finalBlockReason != null || ad == null || activity == null) {
            handleBlockedShow(
                trigger = trigger,
                opportunityId = opportunityId,
                blockReason = finalBlockReason ?: AdBlockReason.AD_NOT_READY,
                expired = expired,
                hasAd = ad != null,
                config = config,
                sessionNumber = snapshot.sessionNumber,
                role = role,
                onDone = onDone,
            )
            return
        }

        if (!isFullscreenShowing.compareAndSet(false, true)) {
            telemetryLogger.logAdOpportunity(
                format = FORMAT_INTERSTITIAL,
                placement = trigger.name,
                opportunityId = opportunityId,
                eligible = false,
                blockReason = AdBlockReason.FULLSCREEN_ACTIVE.name,
                config = config,
                sessionNumber = snapshot.sessionNumber,
                role = role,
            )
            onDone()
            return
        }

        telemetryLogger.logAdOpportunity(
            format = FORMAT_INTERSTITIAL,
            placement = trigger.name,
            opportunityId = opportunityId,
            eligible = true,
            blockReason = null,
            config = config,
            sessionNumber = snapshot.sessionNumber,
            role = role,
        )

        activeAd = null
        loadedAtElapsedMs = 0L

        val finished = AtomicBoolean(false)
        val completeOnce = {
            if (finished.compareAndSet(false, true)) {
                isFullscreenShowing.set(false)
                preload()
                onDone()
            }
        }

        ad.adEventCallback = createAdEventCallback(
            ad = ad,
            trigger = trigger,
            opportunityId = opportunityId,
            role = role,
            completeOnce = completeOnce,
        )

        if (runCatching { ad.show(activity) }.isFailure) {
            completeOnce()
        }
    }

    private fun shouldSkipPreload(forceReload: Boolean, expired: Boolean): Boolean {
        if (forceReload || expired) return false
        return activeAd != null || isLoading.get()
    }

    private fun shouldDiscardLoadedAd(reqGen: Int, latestConfig: AdEffectiveConfig): Boolean {
        if (generation.get() != reqGen) return true
        if (PremiumState.isPremium.value || !consentProvider.canRequestAds.value) return true
        return !latestConfig.isInterstitialAllowedByConfig()
    }

    private fun resolveBlockReason(
        trigger: InterstitialTrigger,
        isTrader: Boolean,
        ad: InterstitialAd?,
        expired: Boolean,
        activity: Activity?,
        snapshot: AdExposureSnapshot,
        config: AdEffectiveConfig,
    ): AdBlockReason? {
        val policyDecision = AdPlacementPolicy.evaluateInterstitial(
            trigger = trigger,
            isPremium = PremiumState.isPremium.value,
            canRequestAds = consentProvider.canRequestAds.value,
            isAdReady = ad != null,
            isAdExpired = expired,
            isTrader = isTrader,
            isUndoWindowActive = UndoWindowTracker.isUndoVisible.value,
            isFullscreenActive = isFullscreenShowing.get(),
            sessionNumber = snapshot.sessionNumber,
            completedTasksSinceLastAd = snapshot.completedTasksSinceLastAd,
            sessionShownCount = snapshot.sessionShownCount,
            shownCountIn24h = snapshot.shownCountIn24h,
            cooldownElapsedMs = snapshot.cooldownElapsedMs,
            config = config,
        )
        return when {
            policyDecision is InterstitialDecision.Blocked -> policyDecision.reason
            !isActivityForegroundAndResumed(activity) -> AdBlockReason.INVALID_ACTIVITY_OR_ROUTE
            else -> null
        }
    }

    @Suppress("LongParameterList")
    private fun handleBlockedShow(
        trigger: InterstitialTrigger,
        opportunityId: String,
        blockReason: AdBlockReason,
        expired: Boolean,
        hasAd: Boolean,
        config: AdEffectiveConfig,
        sessionNumber: Int,
        role: String,
        onDone: () -> Unit,
    ) {
        telemetryLogger.logAdOpportunity(
            format = FORMAT_INTERSTITIAL,
            placement = trigger.name,
            opportunityId = opportunityId,
            eligible = false,
            blockReason = blockReason.name,
            config = config,
            sessionNumber = sessionNumber,
            role = role,
        )
        if (shouldClearOnBlockReason(blockReason)) {
            clearAd()
        } else if (expired || !hasAd) {
            preload(forceReload = expired)
        }
        onDone()
    }

    private fun shouldClearOnBlockReason(reason: AdBlockReason): Boolean = when (reason) {
        AdBlockReason.PREMIUM,
        AdBlockReason.KILL_SWITCH,
        AdBlockReason.PLACEMENT_DISABLED,
        AdBlockReason.NO_CONSENT,
        -> true
        else -> false
    }

    private fun createAdEventCallback(
        ad: InterstitialAd,
        trigger: InterstitialTrigger,
        opportunityId: String,
        role: String,
        completeOnce: () -> Unit,
    ): InterstitialAdEventCallback = object : InterstitialAdEventCallback {
        override fun onAdShowedFullScreenContent() {
            exposureStore.recordFullscreenShown()
            telemetryLogger.logAdShow(
                format = FORMAT_INTERSTITIAL,
                placement = trigger.name,
                opportunityId = opportunityId,
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
                role = role,
            )
        }

        override fun onAdImpression() {
            telemetryLogger.logAdImpressionDiagnostic(
                format = FORMAT_INTERSTITIAL,
                placement = trigger.name,
                opportunityId = opportunityId,
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
            )
        }

        override fun onAdClicked() {
            exposureStore.setExternalAdTrip(true)
        }

        override fun onAdPaid(value: AdValue) {
            val responseInfo = runCatching { ad.getResponseInfo() }.getOrNull()
            telemetryLogger.logAdPaid(
                format = FORMAT_INTERSTITIAL,
                placement = trigger.name,
                opportunityId = opportunityId,
                adValue = value,
                responseInfo = responseInfo,
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
            )
        }

        override fun onAdDismissedFullScreenContent() {
            exposureStore.recordFullscreenDismissed()
            telemetryLogger.logAdDismiss(
                format = FORMAT_INTERSTITIAL,
                placement = trigger.name,
                opportunityId = opportunityId,
                config = configProvider.currentConfig(),
                sessionNumber = exposureStore.currentSnapshot().sessionNumber,
            )
            completeOnce()
        }

        override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
            completeOnce()
        }
    }

    fun clearAd() {
        generation.incrementAndGet()
        activeAd = null
        loadedAtElapsedMs = 0L
        isLoading.set(false)
    }

    private fun isCurrentAdExpired(config: AdEffectiveConfig): Boolean {
        val loadedMs = loadedAtElapsedMs
        if (loadedMs <= 0L) return false
        return (clock.elapsedRealtimeMs() - loadedMs) > config.adExpiryMs
    }

    private fun isActivityForegroundAndResumed(activity: Activity?): Boolean {
        if (activity == null || activity.isFinishing || activity.isDestroyed) return false
        if (activity is LifecycleOwner) {
            return activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        return true
    }

    companion object {
        private const val FORMAT_INTERSTITIAL = "interstitial"
        private const val PLACEMENT_INTERSTITIAL = "INTERSTITIAL"
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
