package com.giathinh.canlua.ads

enum class InterstitialTrigger {
    CARD_CREATED,
    CARD_LOCKED_OR_COMPLETED,
    TRADER_BID_PUBLISHED,
    MARKET_CHART_CLOSED,
}

enum class AdBlockReason {
    PREMIUM,
    KILL_SWITCH,
    PLACEMENT_DISABLED,
    NO_CONSENT,
    FIRST_SESSION,
    TRIGGER_DISALLOWED,
    UNDO_ACTIVE,
    CADENCE_NOT_MET,
    COOLDOWN_ACTIVE,
    SESSION_CAP_REACHED,
    DAILY_24H_CAP_REACHED,
    AD_NOT_READY,
    AD_EXPIRED,
    FULLSCREEN_ACTIVE,
    INVALID_ACTIVITY_OR_ROUTE,
}

sealed interface InterstitialDecision {
    data object Allowed : InterstitialDecision
    data class Blocked(val reason: AdBlockReason) : InterstitialDecision
}

data class InterstitialConfig(
    val actionCadence: Int,
    val cooldownMs: Long,
    val maxPerSession: Int,
    val maxPer24h: Int = AdPlacementPolicy.MAX_INTERSTITIAL_24H,
    val blockFirstSession: Boolean = true,
)

/**
 * Pure, JVM-testable rules controlling role-aware ad interleaving and fullscreen frequency caps.
 */
object AdPlacementPolicy {

    const val MIN_CARDS_FOR_INTERLEAVED_AD = 8
    const val FARMER_CARD_AD_ANCHOR_INDEX = 7
    const val TRADER_CARD_AD_ANCHOR_INDEX = 7

    const val MIN_PRICES_FOR_AD = 8
    const val FARMER_PRICES_AD_ANCHOR_INDEX = 7
    const val TRADER_PRICES_AD_ANCHOR_INDEX = 7

    const val MIN_TRADER_TX_FOR_AD = 8
    const val TRADER_TX_AD_ANCHOR_INDEX = 7

    const val FARMER_INTERSTITIAL_CADENCE = 3
    const val FARMER_INTERSTITIAL_COOLDOWN_MS = 180_000L
    const val FARMER_INTERSTITIAL_MAX_SESSION = 2

    const val TRADER_INTERSTITIAL_CADENCE = 3
    const val TRADER_INTERSTITIAL_COOLDOWN_MS = 240_000L
    const val TRADER_INTERSTITIAL_MAX_SESSION = 2

    const val MAX_INTERSTITIAL_24H = 4

    fun interstitialConfigFor(
        isTrader: Boolean,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): InterstitialConfig = if (isTrader) {
        InterstitialConfig(
            actionCadence = config.minTasksBeforeInterstitial,
            cooldownMs = config.traderCooldownMs,
            maxPerSession = config.maxInterstitialsPerSession,
            maxPer24h = config.maxInterstitialsPer24h,
            blockFirstSession = config.blockFullscreenInFirstSession,
        )
    } else {
        InterstitialConfig(
            actionCadence = config.minTasksBeforeInterstitial,
            cooldownMs = config.farmerCooldownMs,
            maxPerSession = config.maxInterstitialsPerSession,
            maxPer24h = config.maxInterstitialsPer24h,
            blockFirstSession = config.blockFullscreenInFirstSession,
        )
    }

    /**
     * Returns the card ID immediately after which one compact feed ad should appear,
     * or `null` when hidden (Premium, unloaded ad, disabled by config, or fewer than 8 visible slips).
     */
    fun computeCardListAdAnchorCardId(
        orderedCardIds: List<Long>,
        isPremium: Boolean,
        isTrader: Boolean,
        hasLoadedAd: Boolean,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): Long? {
        if (isPremium || !hasLoadedAd || !config.isNativePlacementEnabled(NativeAdPlacement.CARD_LIST)) {
            return null
        }
        if (orderedCardIds.size < config.nativeMinListItems) {
            return null
        }
        val targetIndex = if (isTrader) config.nativeTraderAnchorIndex else config.nativeFarmerAnchorIndex
        return orderedCardIds[targetIndex.coerceIn(0, orderedCardIds.lastIndex)]
    }

    /**
     * Returns the rice-price index after which one notification-strip ad appears on the Price Board.
     */
    fun computePricesAdAnchorIndex(
        priceCount: Int,
        isPremium: Boolean,
        isTrader: Boolean,
        hasLoadedAd: Boolean,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): Int? {
        if (isPremium || !hasLoadedAd || !config.isNativePlacementEnabled(NativeAdPlacement.MARKET_PRICES)) {
            return null
        }
        if (priceCount < config.nativeMinListItems) {
            return null
        }
        val targetIndex = if (isTrader) config.nativeTraderAnchorIndex else config.nativeFarmerAnchorIndex
        return targetIndex.coerceIn(0, priceCount - 1)
    }

    /**
     * Returns the ledger item index after which one inline ad appears on Trader Transactions.
     */
    fun computeTraderTransactionsAdAnchorIndex(
        itemCount: Int,
        isPremium: Boolean,
        hasLoadedAd: Boolean,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): Int? {
        if (isPremium || !hasLoadedAd || !config.isNativePlacementEnabled(NativeAdPlacement.TRADER_TRANSACTIONS)) {
            return null
        }
        if (itemCount < config.nativeMinListItems) {
            return null
        }
        return config.nativeTraderAnchorIndex.coerceIn(0, itemCount - 1)
    }

    /**
     * Evaluates full interstitial eligibility and returns the specific block reason if disallowed.
     */
    @Suppress("LongParameterList", "ReturnCount")
    fun evaluateInterstitial(
        trigger: InterstitialTrigger,
        isPremium: Boolean,
        canRequestAds: Boolean,
        isAdReady: Boolean,
        isAdExpired: Boolean,
        isTrader: Boolean,
        isUndoWindowActive: Boolean,
        isFullscreenActive: Boolean,
        sessionNumber: Int,
        completedTasksSinceLastAd: Int,
        sessionShownCount: Int,
        shownCountIn24h: Int,
        cooldownElapsedMs: Long,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): InterstitialDecision {
        if (isPremium) return InterstitialDecision.Blocked(AdBlockReason.PREMIUM)
        if (config.globalKillSwitch) return InterstitialDecision.Blocked(AdBlockReason.KILL_SWITCH)
        if (!config.interstitialEnabled) return InterstitialDecision.Blocked(AdBlockReason.PLACEMENT_DISABLED)
        if (!canRequestAds) return InterstitialDecision.Blocked(AdBlockReason.NO_CONSENT)
        if (trigger == InterstitialTrigger.CARD_CREATED) {
            return InterstitialDecision.Blocked(AdBlockReason.TRIGGER_DISALLOWED)
        }
        if (isUndoWindowActive) return InterstitialDecision.Blocked(AdBlockReason.UNDO_ACTIVE)
        if (isFullscreenActive) return InterstitialDecision.Blocked(AdBlockReason.FULLSCREEN_ACTIVE)

        val interstitialConfig = interstitialConfigFor(isTrader, config)
        if (interstitialConfig.blockFirstSession && sessionNumber <= 1) {
            return InterstitialDecision.Blocked(AdBlockReason.FIRST_SESSION)
        }
        if (sessionShownCount >= interstitialConfig.maxPerSession) {
            return InterstitialDecision.Blocked(AdBlockReason.SESSION_CAP_REACHED)
        }
        if (shownCountIn24h >= interstitialConfig.maxPer24h) {
            return InterstitialDecision.Blocked(AdBlockReason.DAILY_24H_CAP_REACHED)
        }
        if (completedTasksSinceLastAd < interstitialConfig.actionCadence) {
            return InterstitialDecision.Blocked(AdBlockReason.CADENCE_NOT_MET)
        }
        if (cooldownElapsedMs < interstitialConfig.cooldownMs) {
            return InterstitialDecision.Blocked(AdBlockReason.COOLDOWN_ACTIVE)
        }
        if (!isAdReady) return InterstitialDecision.Blocked(AdBlockReason.AD_NOT_READY)
        if (isAdExpired) return InterstitialDecision.Blocked(AdBlockReason.AD_EXPIRED)
        return InterstitialDecision.Allowed
    }

    /**
     * Convenience boolean wrapper for callers that only need an allow/deny decision.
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
        sessionNumber: Int = 2,
        shownCountIn24h: Int = sessionShownCount,
        sessionStartedMs: Long = 0L,
        isUndoWindowActive: Boolean = false,
        config: AdEffectiveConfig = AdEffectiveConfig(),
    ): Boolean {
        val anchorMs = if (lastShownMs > 0L) lastShownMs else sessionStartedMs
        val elapsedMs = if (anchorMs > 0L) {
            (nowMs - anchorMs).coerceAtLeast(0L)
        } else {
            if (isTrader) config.traderCooldownMs else config.farmerCooldownMs
        }
        return evaluateInterstitial(
            trigger = InterstitialTrigger.CARD_LOCKED_OR_COMPLETED,
            isPremium = isPremium,
            canRequestAds = canRequestAds,
            isAdReady = isAdReady,
            isAdExpired = false,
            isTrader = isTrader,
            isUndoWindowActive = isUndoWindowActive,
            isFullscreenActive = false,
            sessionNumber = sessionNumber,
            completedTasksSinceLastAd = completedActionsSinceLastAd,
            sessionShownCount = sessionShownCount,
            shownCountIn24h = shownCountIn24h,
            cooldownElapsedMs = elapsedMs,
            config = config,
        ) is InterstitialDecision.Allowed
    }
}
