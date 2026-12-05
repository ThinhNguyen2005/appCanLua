package com.giathinh.canlua.ads

import android.app.Activity
import com.giathinh.canlua.ui.feedback.UndoWindowTracker
import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InterstitialAdManagerTest {

    private val testDispatcher = StandardTestDispatcher()
    private val managersToStop = mutableListOf<InterstitialAdManager>()

    private class FakeAdClock(
        var elapsedMs: Long = 1_000L,
        var wallMs: Long = 1_700_000_000_000L,
    ) : AdClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun wallTimeMs(): Long = wallMs

        fun advance(deltaMs: Long) {
            elapsedMs += deltaMs
            wallMs += deltaMs
        }
    }

    private class RecordingTelemetrySink : AdTelemetrySink {
        data class RecordedEvent(val name: String, val params: Map<String, Any?>)

        val events = mutableListOf<RecordedEvent>()

        override fun logEvent(name: String, params: Map<String, Any?>) {
            events += RecordedEvent(name, params)
        }
    }

    private class FakeConsentProvider(
        override val interstitialAdUnitId: String = "ca-app-pub-TEST/INTERSTITIAL",
    ) : ConsentProvider {
        override val canRequestAds = MutableStateFlow(true)
        override val isPrivacyOptionsRequired = MutableStateFlow(false)
        override val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.Ready)
        override val adUnitId: String = "ca-app-pub-TEST/NATIVE"
        override fun initializeMobileAds() = Unit
        override fun showPrivacyOptionsForm(
            activity: Activity,
            onDismissed: ((com.google.android.ump.FormError?) -> Unit)?,
        ) = Unit
    }

    private class FakeInterstitialBridge : InterstitialAdBridge {
        val callbacks = mutableListOf<AdLoadCallback<InterstitialAd>>()
        var requestCount = 0

        override fun load(adUnitId: String, callback: AdLoadCallback<InterstitialAd>) {
            requestCount++
            callbacks.add(callback)
        }
    }

    private data class Harness(
        val clock: FakeAdClock = FakeAdClock(),
        val store: InMemoryAdExposureStore = InMemoryAdExposureStore(clock),
        val configProvider: StaticAdConfigProvider = StaticAdConfigProvider(),
        val sink: RecordingTelemetrySink = RecordingTelemetrySink(),
        val consentProvider: FakeConsentProvider = FakeConsentProvider(),
        val bridge: FakeInterstitialBridge = FakeInterstitialBridge(),
    ) {
        val manager = InterstitialAdManager(
            consentProvider = consentProvider,
            bridge = bridge,
            exposureStore = store,
            configProvider = configProvider,
            telemetryLogger = AdTelemetryLogger(sink),
            clock = clock,
        )

        fun moveToSession2WithElapsedCooldown(cooldownMs: Long = 200_000L) {
            manager.onAppBackgrounded()
            clock.advance(1_900_000L) // > 30 minutes
            assertTrue(store.currentSnapshot().sessionNumber == 1)
            manager.onAppForegrounded()
            assertEquals(2, store.currentSnapshot().sessionNumber)
            clock.advance(cooldownMs)
        }
    }

    @Before
    fun setUp() {
        setPremium(false)
        UndoWindowTracker.setUndoVisible(false)
    }

    @After
    fun tearDown() {
        managersToStop.forEach { it.stopObserving() }
        managersToStop.clear()
        setPremium(false)
        UndoWindowTracker.setUndoVisible(false)
    }

    private fun setPremium(value: Boolean) {
        val field = PremiumState::class.java.getDeclaredField("_isPremium")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(PremiumState) as MutableStateFlow<Boolean>
        flow.value = value
    }

    @Test
    fun `premium user never preloads and maybeShow immediately invokes onDone`() {
        setPremium(true)
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        var doneCount = 0

        harness.manager.preload()
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false) {
            doneCount++
        }

        assertEquals(0, harness.bridge.requestCount)
        assertFalse(harness.manager.hasReadyAd)
        assertEquals(1, doneCount)
    }

    @Test
    fun `blank interstitial ad unit skips preload`() {
        val bridge = FakeInterstitialBridge()
        val manager = InterstitialAdManager(FakeConsentProvider(interstitialAdUnitId = ""), bridge)

        manager.preload()

        assertEquals(0, bridge.requestCount)
        assertFalse(manager.hasReadyAd)
    }

    @Test
    fun `first session suppresses fullscreen ad even when cadence and cooldown are met`() {
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        harness.manager.preload()
        harness.bridge.callbacks.last().onAdLoaded(ad1)

        harness.clock.advance(300_000L)
        harness.manager.recordMeaningfulTaskCompleted("t1")
        harness.manager.recordMeaningfulTaskCompleted("t2")
        harness.manager.recordMeaningfulTaskCompleted("t3")

        var done = false
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false) {
            done = true
        }

        assertTrue(done)
        verify(exactly = 0) { ad1.show(any()) }
        val oppEvent = harness.sink.events.last { it.name == "canlua_ad_opportunity" }
        assertEquals(AdBlockReason.FIRST_SESSION.name, oppEvent.params["block_reason"])
    }

    @Test
    fun `farmer shows interstitial on 3rd distinct task in session 2 and measures cooldown from dismiss`() {
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val callbackSlot = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callbackSlot) } returns Unit

        harness.moveToSession2WithElapsedCooldown(200_000L)
        harness.manager.preload()
        harness.bridge.callbacks.last().onAdLoaded(ad1)

        // Duplicate task key should only count once; total 2 distinct tasks < cadence 3
        assertTrue(harness.manager.recordMeaningfulTaskCompleted("lock:1"))
        assertFalse(harness.manager.recordMeaningfulTaskCompleted("lock:1"))
        assertTrue(harness.manager.recordMeaningfulTaskCompleted("lock:2"))
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 0) { ad1.show(any()) }

        // 3rd distinct task reaches cadence -> shows ad; cap counts only at onAdShowedFullScreenContent
        assertTrue(harness.manager.recordMeaningfulTaskCompleted("lock:3"))
        var done1 = false
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false) {
            done1 = true
        }
        verify(exactly = 1) { ad1.show(activity) }
        assertFalse(done1)
        assertEquals(0, harness.store.currentSnapshot().sessionShownCount)

        callbackSlot.captured?.onAdShowedFullScreenContent()
        assertEquals(1, harness.store.currentSnapshot().sessionShownCount)
        assertEquals(0, harness.store.currentSnapshot().completedTasksSinceLastAd)

        // Advance time while user is still viewing ad; cooldown anchors on dismiss, not show
        harness.clock.advance(20_000L)
        callbackSlot.captured?.onAdDismissedFullScreenContent()
        assertTrue(done1)
        assertEquals(2, harness.bridge.requestCount)

        // 179s after dismiss -> blocked by cooldown
        val ad2 = mockk<InterstitialAd>(relaxed = true)
        harness.bridge.callbacks.last().onAdLoaded(ad2)
        harness.manager.recordMeaningfulTaskCompleted("lock:4")
        harness.manager.recordMeaningfulTaskCompleted("lock:5")
        harness.manager.recordMeaningfulTaskCompleted("lock:6")
        harness.clock.advance(179_000L)
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 0) { ad2.show(any()) }

        // At 180s after dismiss -> allowed
        harness.clock.advance(1_000L)
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 1) { ad2.show(activity) }
    }

    @Test
    fun `trader enforces 240s cooldown and card_created trigger is blocked`() {
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val ad2 = mockk<InterstitialAd>(relaxed = true)
        val callback1 = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callback1) } returns Unit

        harness.moveToSession2WithElapsedCooldown(250_000L)
        harness.manager.preload()
        harness.bridge.callbacks.last().onAdLoaded(ad1)

        harness.manager.recordMeaningfulTaskCompleted("bid:1")
        harness.manager.recordMeaningfulTaskCompleted("bid:2")
        harness.manager.recordMeaningfulTaskCompleted("bid:3")

        // CARD_CREATED trigger never shows interstitial
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = true)
        verify(exactly = 0) { ad1.show(any()) }

        harness.manager.maybeShow(activity, InterstitialTrigger.TRADER_BID_PUBLISHED, isTrader = true)
        verify(exactly = 1) { ad1.show(activity) }
        callback1.captured?.onAdShowedFullScreenContent()
        callback1.captured?.onAdDismissedFullScreenContent()

        harness.bridge.callbacks.last().onAdLoaded(ad2)
        harness.manager.recordMeaningfulTaskCompleted("bid:4")
        harness.manager.recordMeaningfulTaskCompleted("bid:5")
        harness.manager.recordMeaningfulTaskCompleted("bid:6")
        harness.clock.advance(239_000L)
        harness.manager.maybeShow(activity, InterstitialTrigger.MARKET_CHART_CLOSED, isTrader = true)
        verify(exactly = 0) { ad2.show(any()) }

        harness.clock.advance(1_000L)
        harness.manager.maybeShow(activity, InterstitialTrigger.MARKET_CHART_CLOSED, isTrader = true)
        verify(exactly = 1) { ad2.show(activity) }
    }

    @Test
    fun `external click background trip preserves session and undo window blocks fullscreen`() {
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val callback1 = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callback1) } returns Unit

        harness.moveToSession2WithElapsedCooldown(200_000L)
        harness.manager.preload()
        harness.bridge.callbacks.last().onAdLoaded(ad1)
        harness.manager.recordMeaningfulTaskCompleted("t1")
        harness.manager.recordMeaningfulTaskCompleted("t2")
        harness.manager.recordMeaningfulTaskCompleted("t3")

        // Undo active blocks show
        UndoWindowTracker.setUndoVisible(true)
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 0) { ad1.show(any()) }

        UndoWindowTracker.setUndoVisible(false)
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 1) { ad1.show(activity) }

        // User clicks ad -> background > 30m -> returns: still session 2 (not session 3)
        callback1.captured?.onAdShowedFullScreenContent()
        callback1.captured?.onAdClicked()
        harness.manager.onAppBackgrounded()
        harness.clock.advance(2_400_000L)
        harness.manager.onAppForegrounded()
        assertEquals(2, harness.store.currentSnapshot().sessionNumber)
    }

    @Test
    fun `failed show does not count cap, expired ad reloads without showing, and onAdPaid dedups`() {
        val harness = Harness()
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val ad2 = mockk<InterstitialAd>(relaxed = true)
        val callback1 = slot<InterstitialAdEventCallback?>()
        val callback2 = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callback1) } returns Unit
        every { ad2.adEventCallback = captureNullable(callback2) } returns Unit

        val responseInfo = mockk<ResponseInfo>(relaxed = true) {
            every { responseId } returns "resp_dedup_1"
        }
        every { ad2.getResponseInfo() } returns responseInfo

        harness.moveToSession2WithElapsedCooldown(200_000L)
        harness.manager.preload()
        harness.bridge.callbacks.last().onAdLoaded(ad1)
        harness.manager.recordMeaningfulTaskCompleted("t1")
        harness.manager.recordMeaningfulTaskCompleted("t2")
        harness.manager.recordMeaningfulTaskCompleted("t3")

        // Expire ad1 (> 60 minutes)
        harness.clock.advance(3_700_000L)
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false)
        verify(exactly = 0) { ad1.show(any()) }
        assertEquals(2, harness.bridge.requestCount)

        // Late-arriving ad2 loads; it does NOT auto-show, waits for next explicit maybeShow
        harness.bridge.callbacks.last().onAdLoaded(ad2)
        verify(exactly = 0) { ad2.show(any()) }

        // Trigger explicit opportunity; simulate onAdPaid twice with same responseId, then fail-to-show
        var done = false
        harness.manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false) {
            done = true
        }
        verify(exactly = 1) { ad2.show(activity) }
        val adValue = mockk<AdValue>(relaxed = true) {
            every { valueMicros } returns 12_500L
            every { currencyCode } returns "USD"
        }
        callback2.captured?.onAdPaid(adValue)
        callback2.captured?.onAdPaid(adValue)
        callback2.captured?.onAdFailedToShowFullScreenContent(mockk<FullScreenContentError>(relaxed = true))

        assertTrue(done)
        assertEquals(0, harness.store.currentSnapshot().sessionShownCount)
        assertEquals(1, harness.sink.events.count { it.name == "canlua_ad_paid" })
    }

    @Test
    fun `mid-session premium upgrade or kill switch clears preloaded ad via observer`() = runTest(testDispatcher) {
        Dispatchers.setMain(testDispatcher)
        try {
            val provider = FakeConsentProvider()
            val bridge = FakeInterstitialBridge()
            val configProvider = StaticAdConfigProvider()
            val clock = FakeAdClock()
            val manager = InterstitialAdManager(
                consentProvider = provider,
                bridge = bridge,
                exposureStore = InMemoryAdExposureStore(clock),
                configProvider = configProvider,
                telemetryLogger = AdTelemetryLogger(NoOpAdTelemetrySink),
                clock = clock,
            ).also { managersToStop.add(it) }
            val ad1 = mockk<InterstitialAd>(relaxed = true)
            val ad2 = mockk<InterstitialAd>(relaxed = true)

            manager.startObserving()
            advanceUntilIdle()
            assertEquals(1, bridge.requestCount)

            bridge.callbacks.last().onAdLoaded(ad1)
            assertTrue(manager.hasReadyAd)

            configProvider.update(AdEffectiveConfig(globalKillSwitch = true))
            advanceUntilIdle()
            assertFalse(manager.hasReadyAd)

            configProvider.update(AdEffectiveConfig(globalKillSwitch = false))
            advanceUntilIdle()
            bridge.callbacks.last().onAdLoaded(ad2)
            assertTrue(manager.hasReadyAd)

            setPremium(true)
            advanceUntilIdle()
            assertFalse(manager.hasReadyAd)
        } finally {
            managersToStop.forEach { it.stopObserving() }
            managersToStop.clear()
            setPremium(false)
            Dispatchers.resetMain()
        }
    }
}
