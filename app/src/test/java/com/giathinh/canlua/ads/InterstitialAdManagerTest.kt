package com.giathinh.canlua.ads

import android.app.Activity
import com.giathinh.canlua.util.PremiumState
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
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

    @Before
    fun setUp() {
        setPremium(false)
    }

    @After
    fun tearDown() {
        managersToStop.forEach { it.stopObserving() }
        managersToStop.clear()
        setPremium(false)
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
        val bridge = FakeInterstitialBridge()
        val manager = InterstitialAdManager(FakeConsentProvider(), bridge)
        val activity = mockk<Activity>(relaxed = true)
        var doneCount = 0

        manager.preload()
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = false) {
            doneCount++
        }

        assertEquals(0, bridge.requestCount)
        assertFalse(manager.hasReadyAd)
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
    fun `farmer shows interstitial on 2nd action and invokes onDone on dismiss`() {
        val bridge = FakeInterstitialBridge()
        val manager = InterstitialAdManager(FakeConsentProvider(), bridge)
        var now = 10_000L
        manager.clockMs = { now }
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val callbackSlot = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callbackSlot) } returns Unit

        manager.preload()
        assertEquals(1, bridge.requestCount)
        bridge.callbacks.last().onAdLoaded(ad1)
        assertTrue(manager.hasReadyAd)

        // 1st action: cadence = 2 -> skip showing, still call onDone
        var done1 = false
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = false) { done1 = true }
        assertTrue(done1)
        verify(exactly = 0) { ad1.show(any()) }

        // 2nd action: cadence reached -> show ad and wait for dismiss to invoke onDone & preload next
        var done2 = false
        manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = false) {
            done2 = true
        }
        verify(exactly = 1) { ad1.show(activity) }
        assertFalse(done2)
        assertFalse(manager.hasReadyAd)

        callbackSlot.captured?.onAdDismissedFullScreenContent()
        assertTrue(done2)
        assertEquals(2, bridge.requestCount)
    }

    @Test
    fun `trader cadence 3 and 240s cooldown gate subsequent interstitial`() {
        val bridge = FakeInterstitialBridge()
        val manager = InterstitialAdManager(FakeConsentProvider(), bridge)
        var now = 50_000L
        manager.clockMs = { now }
        val activity = mockk<Activity>(relaxed = true)
        val ad1 = mockk<InterstitialAd>(relaxed = true)
        val ad2 = mockk<InterstitialAd>(relaxed = true)
        val callback1 = slot<InterstitialAdEventCallback?>()
        every { ad1.adEventCallback = captureNullable(callback1) } returns Unit

        manager.preload()
        bridge.callbacks.last().onAdLoaded(ad1)

        manager.maybeShow(activity, InterstitialTrigger.TRADER_BID_PUBLISHED, isTrader = true)
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = true)
        verify(exactly = 0) { ad1.show(any()) }

        manager.maybeShow(activity, InterstitialTrigger.MARKET_CHART_CLOSED, isTrader = true)
        verify(exactly = 1) { ad1.show(activity) }
        callback1.captured?.onAdDismissedFullScreenContent()

        // Next ad arrives during cooldown
        bridge.callbacks.last().onAdLoaded(ad2)
        now = 289_000L // 239s after last show (< 240_000ms)
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = true)
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = true)
        manager.maybeShow(activity, InterstitialTrigger.CARD_CREATED, isTrader = true)
        verify(exactly = 0) { ad2.show(any()) }

        // Advance past 240_000ms cooldown
        now = 295_000L
        manager.maybeShow(activity, InterstitialTrigger.CARD_LOCKED_OR_COMPLETED, isTrader = true)
        verify(exactly = 1) { ad2.show(activity) }
    }

    @Test
    fun `mid-session premium upgrade clears preloaded ad via observer`() = runTest(testDispatcher) {
        Dispatchers.setMain(testDispatcher)
        try {
            val provider = FakeConsentProvider()
            val bridge = FakeInterstitialBridge()
            val manager = InterstitialAdManager(provider, bridge).also { managersToStop.add(it) }
            val ad1 = mockk<InterstitialAd>(relaxed = true)

            manager.startObserving()
            advanceUntilIdle()
            assertEquals(1, bridge.requestCount)

            bridge.callbacks.last().onAdLoaded(ad1)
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
