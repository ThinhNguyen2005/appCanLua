package com.giathinh.canlua.ads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdConsentManagerInitTest {

    private val testDispatcher = StandardTestDispatcher()

    @Test
    fun `immediate initialization marks sdkState Ready in one attempt`() = runTest(testDispatcher) {
        val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)
        var ready = false
        var initCalls = 0
        val driver = object : MobileAdsInitDriver {
            override fun isInitialized(): Boolean = ready
            override fun initialize(onComplete: (String) -> Unit) {
                initCalls++
                ready = true
                onComplete("READY")
            }
        }
        val coordinator = MobileAdsInitCoordinator(
            scope = this,
            sdkState = sdkState,
            driver = driver,
        )

        coordinator.ensureInitialized()
        assertEquals(MobileAdsSdkState.Initializing, sdkState.value)

        advanceUntilIdle()
        assertEquals(1, initCalls)
        assertEquals(MobileAdsSdkState.Ready, sdkState.value)

        // Calling again when Ready must not re-initialize
        coordinator.ensureInitialized()
        advanceUntilIdle()
        assertEquals(1, initCalls)
    }

    @Test
    fun `callback fired while INITIALIZING recovers to Ready via polling window`() = runTest(testDispatcher) {
        val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)
        var ready = false
        var initCalls = 0
        val driver = object : MobileAdsInitDriver {
            override fun isInitialized(): Boolean = ready
            override fun initialize(onComplete: (String) -> Unit) {
                initCalls++
                // Mirrors real-device GMA Next-Gen SDK 1.7.0 behavior where callback fires while INITIALIZING
                onComplete("MobileAds=INITIALIZING")
                launch {
                    kotlinx.coroutines.delay(500L)
                    ready = true
                }
            }
        }
        val coordinator = MobileAdsInitCoordinator(
            scope = this,
            sdkState = sdkState,
            driver = driver,
            timing = MobileAdsInitTiming(
                pollIntervalMs = 250L,
                maxPollAttempts = 6,
                retryBackoffMs = 1_000L,
                maxRetries = 1,
            ),
        )

        coordinator.ensureInitialized()
        runCurrent()
        assertEquals(MobileAdsSdkState.Initializing, sdkState.value)

        advanceTimeBy(499L)
        runCurrent()
        assertEquals(MobileAdsSdkState.Initializing, sdkState.value)

        advanceUntilIdle()
        assertEquals(1, initCalls)
        assertEquals(MobileAdsSdkState.Ready, sdkState.value)
    }

    @Test
    fun `retries initialization after poll timeout and recovers on second attempt`() = runTest(testDispatcher) {
        val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)
        var ready = false
        var initCalls = 0
        val driver = object : MobileAdsInitDriver {
            override fun isInitialized(): Boolean = ready
            override fun initialize(onComplete: (String) -> Unit) {
                initCalls++
                if (initCalls == 2) {
                    ready = true
                }
                onComplete("attempt=$initCalls")
            }
        }
        val coordinator = MobileAdsInitCoordinator(
            scope = this,
            sdkState = sdkState,
            driver = driver,
            timing = MobileAdsInitTiming(
                pollIntervalMs = 100L,
                maxPollAttempts = 2,
                retryBackoffMs = 500L,
                maxRetries = 2,
            ),
        )

        coordinator.ensureInitialized()
        advanceUntilIdle()

        assertEquals(2, initCalls)
        assertEquals(MobileAdsSdkState.Ready, sdkState.value)
    }

    @Test
    fun `resets to NotInitialized after exhausting retries so later calls can re-attempt`() = runTest(testDispatcher) {
        val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)
        var ready = false
        var initCalls = 0
        val driver = object : MobileAdsInitDriver {
            override fun isInitialized(): Boolean = ready
            override fun initialize(onComplete: (String) -> Unit) {
                initCalls++
                if (initCalls >= 4) {
                    ready = true
                }
                onComplete("attempt=$initCalls")
            }
        }
        val coordinator = MobileAdsInitCoordinator(
            scope = this,
            sdkState = sdkState,
            driver = driver,
            timing = MobileAdsInitTiming(
                pollIntervalMs = 50L,
                maxPollAttempts = 1,
                retryBackoffMs = 100L,
                maxRetries = 2,
            ),
        )

        coordinator.ensureInitialized()
        advanceUntilIdle()

        assertEquals(3, initCalls)
        assertEquals(MobileAdsSdkState.NotInitialized, sdkState.value)

        // Later call succeeds cleanly
        coordinator.ensureInitialized()
        advanceUntilIdle()
        assertEquals(4, initCalls)
        assertEquals(MobileAdsSdkState.Ready, sdkState.value)
    }
}
