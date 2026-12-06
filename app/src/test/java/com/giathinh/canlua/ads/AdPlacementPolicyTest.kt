package com.giathinh.canlua.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPlacementPolicyTest {

    // ── CardList interleaving ────────────────────────────────────────────────

    @Test
    fun `computeCardListAdAnchorCardId returns null for premium, unloaded ad, disabled config, or fewer than 8 cards`() {
        val ids = (1L..10L).toList()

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
                orderedCardIds = (1L..7L).toList(),
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
                config = AdEffectiveConfig(globalKillSwitch = true),
            ),
        )
        assertNull(
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
                config = AdEffectiveConfig(nativeCardListEnabled = false),
            ),
        )
    }

    @Test
    fun `computeCardListAdAnchorCardId places ad after 8th slip for farmer and trader`() {
        val ids = (101L..110L).toList()

        assertEquals(
            108L,
            AdPlacementPolicy.computeCardListAdAnchorCardId(
                orderedCardIds = ids,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertEquals(
            108L,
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
                priceCount = 10,
                isPremium = true,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 10,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = false,
            ),
        )
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 7,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 10,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
                config = AdEffectiveConfig(nativeMarketPricesEnabled = false),
            ),
        )

        assertEquals(
            7,
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 8,
                isPremium = false,
                isTrader = false,
                hasLoadedAd = true,
            ),
        )
        assertEquals(
            7,
            AdPlacementPolicy.computePricesAdAnchorIndex(
                priceCount = 12,
                isPremium = false,
                isTrader = true,
                hasLoadedAd = true,
            ),
        )
    }

    // ── Trader Transactions interleaving ─────────────────────────────────────

    @Test
    fun `computeTraderTransactionsAdAnchorIndex places after 8th item only when eligible`() {
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 10,
                isPremium = true,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 10,
                isPremium = false,
                hasLoadedAd = false,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 7,
                isPremium = false,
                hasLoadedAd = true,
            ),
        )
        assertNull(
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 10,
                isPremium = false,
                hasLoadedAd = true,
                config = AdEffectiveConfig(nativeTraderTxEnabled = false),
            ),
        )
        assertEquals(
            7,
            AdPlacementPolicy.computeTraderTransactionsAdAnchorIndex(
                itemCount = 10,
                isPremium = false,
                hasLoadedAd = true,
            ),
        )
    }

    // ── Interstitial frequency & role rules ──────────────────────────────────

    @Test
    fun `shouldShowInterstitial blocks premium, missing consent, unready ad, or first session`() {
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
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 5,
                sessionShownCount = 0,
                nowMs = 500_000L,
                lastShownMs = 0L,
                sessionNumber = 1,
            ),
        )
    }

    @Test
    fun `shouldShowInterstitial enforces farmer cadence 3, cooldown 180s, and cap 2`() {
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 2,
                sessionShownCount = 0,
                nowMs = 1_000_000L,
                lastShownMs = 0L,
            ),
        )
        // First eligible show once cadence 3 reached
        assertTrue(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 0,
                nowMs = 1_000_000L,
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
                completedActionsSinceLastAd = 3,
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
                completedActionsSinceLastAd = 3,
                sessionShownCount = 1,
                nowMs = 190_000L,
                lastShownMs = 10_000L,
            ),
        )
        // Blocked once session cap 2 reached
        assertFalse(
            AdPlacementPolicy.shouldShowInterstitial(
                isPremium = false,
                canRequestAds = true,
                isAdReady = true,
                isTrader = false,
                completedActionsSinceLastAd = 3,
                sessionShownCount = 2,
                nowMs = 1_000_000L,
                lastShownMs = 10_000L,
            ),
        )
    }

    @Test
    fun `shouldShowInterstitial enforces trader cadence 3, cooldown 240s, and cap 2`() {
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
                sessionShownCount = 1,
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
                sessionShownCount = 2,
                nowMs = 1_000_000L,
                lastShownMs = 10_000L,
            ),
        )
    }

    @Test
    fun `evaluateInterstitial returns explicit block reasons for all M3 safety guards`() {
        fun eval(
            trigger: InterstitialTrigger = InterstitialTrigger.CARD_LOCKED_OR_COMPLETED,
            isUndoWindowActive: Boolean = false,
            isFullscreenActive: Boolean = false,
            isAdExpired: Boolean = false,
            sessionNumber: Int = 2,
            shownCountIn24h: Int = 0,
            config: AdEffectiveConfig = AdEffectiveConfig(),
        ): InterstitialDecision = AdPlacementPolicy.evaluateInterstitial(
            trigger = trigger,
            isPremium = false,
            canRequestAds = true,
            isAdReady = true,
            isAdExpired = isAdExpired,
            isTrader = false,
            isUndoWindowActive = isUndoWindowActive,
            isFullscreenActive = isFullscreenActive,
            sessionNumber = sessionNumber,
            completedTasksSinceLastAd = 3,
            sessionShownCount = 0,
            shownCountIn24h = shownCountIn24h,
            cooldownElapsedMs = 200_000L,
            config = config,
        )

        assertEquals(InterstitialDecision.Allowed, eval())
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.TRIGGER_DISALLOWED),
            eval(trigger = InterstitialTrigger.CARD_CREATED),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.UNDO_ACTIVE),
            eval(isUndoWindowActive = true),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.FULLSCREEN_ACTIVE),
            eval(isFullscreenActive = true),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.FIRST_SESSION),
            eval(sessionNumber = 1),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.DAILY_24H_CAP_REACHED),
            eval(shownCountIn24h = 4),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.KILL_SWITCH),
            eval(config = AdEffectiveConfig(globalKillSwitch = true)),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.PLACEMENT_DISABLED),
            eval(config = AdEffectiveConfig(interstitialEnabled = false)),
        )
        assertEquals(
            InterstitialDecision.Blocked(AdBlockReason.AD_EXPIRED),
            eval(isAdExpired = true),
        )
    }
}
