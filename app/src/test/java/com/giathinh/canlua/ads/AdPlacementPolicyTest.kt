package com.giathinh.canlua.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPlacementPolicyTest {

    // ── CardList interleaving ────────────────────────────────────────────────

    @Test
    fun `computeCardListAdAnchorCardId returns null for premium, unloaded ad, or fewer than 3 cards`() {
        val ids = listOf(10L, 20L, 30L, 40L)

        assertNull(
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = true,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = false,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = listOf(10L, 20L),
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
    }

    @Test
    fun `computeCardListAdAnchorCardId places ad after 2nd slip for farmer and 3rd slip for trader`() {
        val ids = listOf(101L, 102L, 103L, 104L)

        assertEquals(
            102L,
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertEquals(
            103L,
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = true,
            ),
        )
    }

    // ── Market Prices interleaving ───────────────────────────────────────────

    @Test
    fun `computePricesAdAnchorIndex handles role anchors and gating`() {
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 5,
                isPremium = true,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 5,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = false,
            ),
        )
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 2,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )

        assertEquals(
            2,
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 5,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertEquals(
            3,
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 5,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = true,
            ),
        )
        // Trader with exactly 3 prices coerces to last index (2)
        assertEquals(
            2,
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 3,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = true,
            ),
        )
    }

    // ── Trader Transactions interleaving ─────────────────────────────────────

    @Test
    fun `computeTraderTransactionsAdAnchorIndex places after 3rd item only when eligible`() {
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 4,
                isPremium = true,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 4,
                isPremium = false,
                hasLoadedAd = false,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 2,
                isPremium = false,
                hasLoadedAd = true,
            ),
        )
        assertEquals(
            2,
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 4,
                isPremium = false,
                hasLoadedAd = true,
            ),
        )
    }

    // ── Interstitial frequency & role rules ──────────────────────────────────

    @Test
    fun `shouldShowInterstitial blocks premium, missing consent, or unready ad`() {
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = true,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 5,
                sessionShownCount = 0,
                nowMs = 500_000L,
                lastShownMs = 0L,
            ),
        )
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = false,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 5,
                sessionShownCount = 0,
                nowMs = 500_000L,
                lastShownMs = 0L,
            ),
        )
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = false,
                isTrader = false,
                completedActionsSinceLastAd = 5,
                sessionShownCount = 0,
                nowMs = 500_000L,
                lastShownMs = 0L,
            ),
        )
    }

    @Test
    fun `shouldShowInterstitial enforces farmer cadence 2, cooldown 180s, and cap 4`() {
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 1,
                sessionShownCount = 0,
                nowMs = 1_000L,
                lastShownMs = 0L,
            ),
        )
        // First show once cadence reached (lastShownMs == 0)
        assertTrue(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 0,
                nowMs = 10_000L,
                lastShownMs = 0L,
            ),
        )
        // Blocked before 180_000ms cooldown
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 1,
                nowMs = 189_999L,
                lastShownMs = 10_000L,
            ),
        )
        // Allowed at exactly 180_000ms elapsed
        assertTrue(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 1,
                nowMs = 190_000L,
                lastShownMs = 10_000L,
            ),
        )
        // Blocked once session cap 4 reached
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 4,
                nowMs = 1_000_000L,
                lastShownMs = 10_000L,
            ),
        )
    }

    @Test
    fun `shouldShowInterstitial enforces trader cadence 3, cooldown 240s, and cap 3`() {
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = true,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 0,
                nowMs = 10_000L,
                lastShownMs = 0L,
            ),
        )
        assertTrue(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = true,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 0,
                nowMs = 10_000L,
                lastShownMs = 0L,
            ),
        )
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = true,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 1,
                nowMs = 249_999L,
                lastShownMs = 10_000L,
            ),
        )
        assertTrue(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = true,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 2,
                nowMs = 250_000L,
                lastShownMs = 10_000L,
            ),
        )
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = true,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 3,
                nowMs = 1_000_000L,
                lastShownMs = 10_000L,
            ),
        )
    }
}
