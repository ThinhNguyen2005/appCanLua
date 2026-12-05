package com.giathinh.canlua.ads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

interface AdConfigProvider {
    val configFlow: StateFlow<AdEffectiveConfig>
    fun currentConfig(): AdEffectiveConfig
}

class StaticAdConfigProvider(
    initial: AdEffectiveConfig = AdEffectiveConfig(),
) : AdConfigProvider {
    private val state = MutableStateFlow(initial)
    override val configFlow: StateFlow<AdEffectiveConfig> = state.asStateFlow()
    override fun currentConfig(): AdEffectiveConfig = state.value

    fun update(config: AdEffectiveConfig) {
        state.value = config
    }
}

/**
 * Versioned, validated remote ad configuration with conservative safe fallbacks.
 * Any newly introduced placement formats (rewarded, banner, app-open) default to OFF.
 */
data class AdEffectiveConfig(
    val configVersion: Int = DEFAULT_CONFIG_VERSION,
    val globalKillSwitch: Boolean = false,
    val interstitialEnabled: Boolean = true,
    val nativeMarketNewsEnabled: Boolean = true,
    val nativeMarketPricesEnabled: Boolean = true,
    val nativeCardListEnabled: Boolean = true,
    val nativeAiChatEnabled: Boolean = true,
    val nativeProfileEnabled: Boolean = true,
    val nativeTraderTxEnabled: Boolean = true,
    val rewardedEnabled: Boolean = false,
    val bannerEnabled: Boolean = false,
    val appOpenEnabled: Boolean = false,
    val blockFullscreenInFirstSession: Boolean = true,
    val minTasksBeforeInterstitial: Int = DEFAULT_MIN_TASKS_BEFORE_INTERSTITIAL,
    val farmerCooldownMs: Long = DEFAULT_FARMER_COOLDOWN_MS,
    val traderCooldownMs: Long = DEFAULT_TRADER_COOLDOWN_MS,
    val maxInterstitialsPerSession: Int = DEFAULT_MAX_INTERSTITIALS_PER_SESSION,
    val maxInterstitialsPer24h: Int = DEFAULT_MAX_INTERSTITIALS_PER_24H,
    val sessionInactivityResetMs: Long = DEFAULT_SESSION_INACTIVITY_RESET_MS,
    val nativeMinListItems: Int = DEFAULT_NATIVE_MIN_LIST_ITEMS,
    val nativeFarmerAnchorIndex: Int = DEFAULT_NATIVE_ANCHOR_INDEX,
    val nativeTraderAnchorIndex: Int = DEFAULT_NATIVE_ANCHOR_INDEX,
    val adExpiryMs: Long = DEFAULT_AD_EXPIRY_MS,
    val experimentId: String = DEFAULT_EXPERIMENT_ID,
    val variantId: String = DEFAULT_VARIANT_ID,
    val isFallbackConfig: Boolean = false,
) {
    fun isNativePlacementEnabled(placement: NativeAdPlacement): Boolean {
        if (globalKillSwitch) return false
        return when (placement) {
            NativeAdPlacement.MARKET -> nativeMarketNewsEnabled
            NativeAdPlacement.MARKET_PRICES -> nativeMarketPricesEnabled
            NativeAdPlacement.CARD_LIST -> nativeCardListEnabled
            NativeAdPlacement.AI_CHAT -> nativeAiChatEnabled
            NativeAdPlacement.PROFILE -> nativeProfileEnabled
            NativeAdPlacement.TRADER_TRANSACTIONS -> nativeTraderTxEnabled
        }
    }

    fun isInterstitialAllowedByConfig(): Boolean = !globalKillSwitch && interstitialEnabled

    companion object {
        const val DEFAULT_CONFIG_VERSION = 1
        const val DEFAULT_MIN_TASKS_BEFORE_INTERSTITIAL = 3
        const val DEFAULT_FARMER_COOLDOWN_MS = 180_000L
        const val DEFAULT_TRADER_COOLDOWN_MS = 240_000L
        const val DEFAULT_MAX_INTERSTITIALS_PER_SESSION = 2
        const val DEFAULT_MAX_INTERSTITIALS_PER_24H = 4
        const val DEFAULT_SESSION_INACTIVITY_RESET_MS = 1_800_000L
        const val DEFAULT_NATIVE_MIN_LIST_ITEMS = 8
        const val DEFAULT_NATIVE_ANCHOR_INDEX = 7
        const val DEFAULT_AD_EXPIRY_MS = 3_600_000L
        const val DEFAULT_EXPERIMENT_ID = "baseline"
        const val DEFAULT_VARIANT_ID = "control"
    }
}

object AdEffectiveConfigParser {

    private const val MIN_COOLDOWN_MS = 60_000L
    private const val MAX_COOLDOWN_MS = 3_600_000L
    private const val MIN_SESSION_RESET_MS = 300_000L
    private const val MAX_SESSION_RESET_MS = 86_400_000L
    private const val MIN_EXPIRY_MS = 300_000L
    private const val MAX_EXPIRY_MS = 14_400_000L
    private const val MAX_TASKS_BEFORE_INTERSTITIAL = 20
    private const val MAX_SESSION_CAP = 5
    private const val MAX_24H_CAP = 10
    private const val MAX_NATIVE_LIST_ITEMS = 50

    val SAFE_FALLBACK = AdEffectiveConfig(isFallbackConfig = true)

    fun parse(
        rawJson: String?,
        globalKillSwitch: Boolean,
        isCacheExpired: Boolean = false,
    ): AdEffectiveConfig {
        if (isCacheExpired) {
            return SAFE_FALLBACK.copy(
                globalKillSwitch = globalKillSwitch,
                isFallbackConfig = true,
            )
        }
        if (rawJson.isNullOrBlank()) {
            return AdEffectiveConfig(globalKillSwitch = globalKillSwitch)
        }

        return runCatching {
            val json = JSONObject(rawJson)
            val version = json.optInt("config_version", AdEffectiveConfig.DEFAULT_CONFIG_VERSION)
            if (version < 1) {
                SAFE_FALLBACK.copy(
                    globalKillSwitch = globalKillSwitch,
                    isFallbackConfig = true,
                )
            } else {
                parseJson(json, version, globalKillSwitch)
            }
        }.getOrElse {
            SAFE_FALLBACK.copy(
                globalKillSwitch = globalKillSwitch,
                isFallbackConfig = true,
            )
        }
    }

    private fun parseJson(
        json: JSONObject,
        version: Int,
        globalKillSwitch: Boolean,
    ): AdEffectiveConfig {
        val jsonKillSwitch = json.optBoolean("global_kill_switch", false)
        val minNativeItems = json.optInt(
            "native_min_list_items",
            AdEffectiveConfig.DEFAULT_NATIVE_MIN_LIST_ITEMS,
        ).coerceIn(AdEffectiveConfig.DEFAULT_NATIVE_MIN_LIST_ITEMS, MAX_NATIVE_LIST_ITEMS)

        val maxAnchor = (minNativeItems - 1).coerceAtLeast(AdEffectiveConfig.DEFAULT_NATIVE_ANCHOR_INDEX)
        val farmerAnchor = json.optInt(
            "native_farmer_anchor_index",
            AdEffectiveConfig.DEFAULT_NATIVE_ANCHOR_INDEX,
        ).coerceIn(AdEffectiveConfig.DEFAULT_NATIVE_ANCHOR_INDEX, maxAnchor)
        val traderAnchor = json.optInt(
            "native_trader_anchor_index",
            AdEffectiveConfig.DEFAULT_NATIVE_ANCHOR_INDEX,
        ).coerceIn(AdEffectiveConfig.DEFAULT_NATIVE_ANCHOR_INDEX, maxAnchor)

        return AdEffectiveConfig(
            configVersion = version,
            globalKillSwitch = globalKillSwitch || jsonKillSwitch,
            interstitialEnabled = json.optBoolean("interstitial_enabled", true),
            nativeMarketNewsEnabled = json.optBoolean("native_market_news_enabled", true),
            nativeMarketPricesEnabled = json.optBoolean("native_market_prices_enabled", true),
            nativeCardListEnabled = json.optBoolean("native_card_list_enabled", true),
            nativeAiChatEnabled = json.optBoolean("native_ai_chat_enabled", true),
            nativeProfileEnabled = json.optBoolean("native_profile_enabled", true),
            nativeTraderTxEnabled = json.optBoolean("native_trader_tx_enabled", true),
            rewardedEnabled = json.optBoolean("rewarded_enabled", false),
            bannerEnabled = json.optBoolean("banner_enabled", false),
            appOpenEnabled = json.optBoolean("app_open_enabled", false),
            blockFullscreenInFirstSession = json.optBoolean("block_fullscreen_first_session", true),
            minTasksBeforeInterstitial = json.optInt(
                "min_tasks_before_interstitial",
                AdEffectiveConfig.DEFAULT_MIN_TASKS_BEFORE_INTERSTITIAL,
            ).coerceIn(1, MAX_TASKS_BEFORE_INTERSTITIAL),
            farmerCooldownMs = json.optLong(
                "farmer_cooldown_ms",
                AdEffectiveConfig.DEFAULT_FARMER_COOLDOWN_MS,
            ).coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS),
            traderCooldownMs = json.optLong(
                "trader_cooldown_ms",
                AdEffectiveConfig.DEFAULT_TRADER_COOLDOWN_MS,
            ).coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS),
            maxInterstitialsPerSession = json.optInt(
                "max_interstitials_per_session",
                AdEffectiveConfig.DEFAULT_MAX_INTERSTITIALS_PER_SESSION,
            ).coerceIn(0, MAX_SESSION_CAP),
            maxInterstitialsPer24h = json.optInt(
                "max_interstitials_per_24h",
                AdEffectiveConfig.DEFAULT_MAX_INTERSTITIALS_PER_24H,
            ).coerceIn(0, MAX_24H_CAP),
            sessionInactivityResetMs = json.optLong(
                "session_inactivity_reset_ms",
                AdEffectiveConfig.DEFAULT_SESSION_INACTIVITY_RESET_MS,
            ).coerceIn(MIN_SESSION_RESET_MS, MAX_SESSION_RESET_MS),
            nativeMinListItems = minNativeItems,
            nativeFarmerAnchorIndex = farmerAnchor,
            nativeTraderAnchorIndex = traderAnchor,
            adExpiryMs = json.optLong(
                "ad_expiry_ms",
                AdEffectiveConfig.DEFAULT_AD_EXPIRY_MS,
            ).coerceIn(MIN_EXPIRY_MS, MAX_EXPIRY_MS),
            experimentId = json.optString("experiment_id", AdEffectiveConfig.DEFAULT_EXPERIMENT_ID)
                .ifBlank { AdEffectiveConfig.DEFAULT_EXPERIMENT_ID },
            variantId = json.optString("variant_id", AdEffectiveConfig.DEFAULT_VARIANT_ID)
                .ifBlank { AdEffectiveConfig.DEFAULT_VARIANT_ID },
            isFallbackConfig = false,
        )
    }
}
