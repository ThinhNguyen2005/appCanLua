package com.giathinh.canlua.ads

enum class InterstitialTrigger {
    CARD_CREATED,
    CARD_LOCKED_OR_COMPLETED,
    TRADER_BID_PUBLISHED,
    MARKET_CHART_CLOSED,
}

data class InterstitialConfig(
    val actionCadence: Int,
    val cooldownMs: Long,
    val maxPerSession: Int,
)

/**
 * Pure, JVM-testable rules controlling role-aware ad interleaving and fullscreen frequency caps.
 *
 * Design principles:
 * - Premium users NEVER see any ad or interstitial trigger.
 * - CardList / PriceBoard / Trader Ledger insert at most 1 compact ad after users have visible content.
 * - Traders scan lists faster than farmers during field purchase, so trader cadence is gentler.
 */
object AdPlacementPolicy {

    const val MIN_CARDS_FOR_INTERLEAVED_AD = 3
    const val FARMER_CARD_AD_ANCHOR_INDEX = 1
    const val TRADER_CARD_AD_ANCHOR_INDEX = 2

    const val MIN_PRICES_FOR_AD = 3
    const val FARMER_PRICES_AD_ANCHOR_INDEX = 2
    const val TRADER_PRICES_AD_ANCHOR_INDEX = 3

    const val MIN_TRADER_TX_FOR_AD = 3
    const val TRADER_TX_AD_ANCHOR_INDEX = 2

    const val FARMER_INTERSTITIAL_CADENCE = 2
    const val FARMER_INTERSTITIAL_COOLDOWN_MS = 180_000L
    const val FARMER_INTERSTITIAL_MAX_SESSION = 4

    const val TRADER_INTERSTITIAL_CADENCE = 3
    const val TRADER_INTERSTITIAL_COOLDOWN_MS = 240_000L
    const val TRADER_INTERSTITIAL_MAX_SESSION = 3

    fun interstitialConfigFor(isTrader: Boolean): InterstitialConfig = if (isTrader) {
        InterstitialConfig(
            actionCadence = TRADER_INTERSTITIAL_CADENCE,
            cooldownMs = TRADER_INTERSTITIAL_COOLDOWN_MS,
            maxPerSession = TRADER_INTERSTITIAL_MAX_SESSION,
        )
    } else {
        InterstitialConfig(
            actionCadence = FARMER_INTERSTITIAL_CADENCE,
            cooldownMs = FARMER_INTERSTITIAL_COOLDOWN_MS,
            maxPerSession = FARMER_INTERSTITIAL_MAX_SESSION,
        )
    }

    /**
     * Returns the card ID immediately after which one compact feed ad should appear,
     * or `null` when hidden (Premium, unloaded ad, or fewer than 3 visible slips).
     */
    fun computeCardListAdAnchorCardId(
        orderedCardIds: List<Long>,
        isPremium: Boolean,
        isTrader: Boolean,
        hasLoadedAd: Boolean,
    ): Long? {
        if (isPremium || !hasLoadedAd || orderedCardIds.size < MIN_CARDS_FOR_INTERLEAVED_AD) {
            return null
        }
        val targetIndex = if (isTrader) TRADER_CARD_AD_ANCHOR_INDEX else FARMER_CARD_AD_ANCHOR_INDEX
        return orderedCardIds[targetIndex.coerceAtMost(orderedCardIds.lastIndex)]
    }

    /**
     * Returns the rice-price index after which one notification-strip ad appears on the Price Board.
     */
    fun computePricesAdAnchorIndex(
        priceCount: Int,
        isPremium: Boolean,
        isTrader: Boolean,
        hasLoadedAd: Boolean,
    ): Int? {
        if (isPremium || !hasLoadedAd || priceCount < MIN_PRICES_FOR_AD) {
            return null
        }
        val targetIndex = if (isTrader) TRADER_PRICES_AD_ANCHOR_INDEX else FARMER_PRICES_AD_ANCHOR_INDEX
        return targetIndex.coerceAtMost(priceCount - 1)
    }

    /**
     * Returns the ledger item index after which one inline ad appears on Trader Transactions.
     */
    fun computeTraderTransactionsAdAnchorIndex(
        itemCount: Int,
        isPremium: Boolean,
        hasLoadedAd: Boolean,
    ): Int? {
        if (isPremium || !hasLoadedAd || itemCount < MIN_TRADER_TX_FOR_AD) {
            return null
        }
        return TRADER_TX_AD_ANCHOR_INDEX.coerceAtMost(itemCount - 1)
    }

    /**
     * Evaluates whether a fullscreen interstitial may be shown at a natural transition point.
     */
    @Suppress("LongParameterList")
    fun shouldShowInterstitial(
        isPremium: Boolean,
        canRequestAds: Boolean,
        isAdReady: Boolean,
        isTrader: Boolean,
        completedActionsSinceLastAd: Int,
        sessionShownCount: Int,
        nowMs: Long,
        lastShownMs: Long,
    ): Boolean {
        if (isPremium || !canRequestAds || !isAdReady) return false
        val config = interstitialConfigFor(isTrader)
        if (sessionShownCount >= config.maxPerSession) return false
        if (completedActionsSinceLastAd < config.actionCadence) return false
        return lastShownMs <= 0L || (nowMs - lastShownMs) >= config.cooldownMs
    }
}
