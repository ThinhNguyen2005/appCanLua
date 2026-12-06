package com.giathinh.canlua.ads

import android.os.Bundle
import com.giathinh.canlua.BuildConfig
import com.giathinh.canlua.util.AnalyticsHelper
import com.google.android.libraries.ads.mobile.sdk.common.AdValue
import com.google.android.libraries.ads.mobile.sdk.common.ResponseInfo
import javax.inject.Inject
import javax.inject.Singleton

interface AdTelemetrySink {
    fun logEvent(name: String, params: Map<String, Any?>)
}

object NoOpAdTelemetrySink : AdTelemetrySink {
    override fun logEvent(name: String, params: Map<String, Any?>) = Unit
}

@Singleton
class FirebaseAdTelemetrySink @Inject constructor() : AdTelemetrySink {
    override fun logEvent(name: String, params: Map<String, Any?>) {
        if (BuildConfig.DEBUG) {
            android.util.Log.d(TAG, "event=$name params=$params")
        }
        val bundle = Bundle()
        params.forEach { (key, value) ->
            when (value) {
                is String -> bundle.putString(key, value.take(100))
                is Long -> bundle.putLong(key, value)
                is Int -> bundle.putInt(key, value)
                is Double -> bundle.putDouble(key, value)
                is Boolean -> bundle.putString(key, value.toString())
                null -> Unit
                else -> bundle.putString(key, value.toString().take(100))
            }
        }
        AnalyticsHelper.logExternalEvent(name, bundle)
    }

    private companion object {
        const val TAG = "AdTelemetry"
    }
}

/**
 * Structured, deduplicated telemetry logger for ad lifecycle, revenue, rewards, and experiment state.
 * Uses `canlua_*` event names so SDK automatic `ad_impression` events are never double-counted.
 */
@Singleton
class AdTelemetryLogger @Inject constructor(
    private val sink: AdTelemetrySink,
) {
    private val recentPaidDedupIds = LinkedHashSet<String>()

    fun logTaskOutcome(
        taskType: String,
        taskId: String,
        outcome: String,
        config: AdEffectiveConfig,
        sessionNumber: Int,
        role: String,
        errorCode: String? = null,
    ) {
        val params = baseParams(config, sessionNumber, role) + mapOf(
            "task_type" to taskType,
            "task_id" to taskId,
            "outcome" to outcome,
            "error_code" to errorCode,
        )
        sink.logEvent("canlua_task_outcome", params)
    }

    fun logAdOpportunity(
        format: String,
        placement: String,
        opportunityId: String,
        eligible: Boolean,
        blockReason: String?,
        config: AdEffectiveConfig,
        sessionNumber: Int,
        role: String,
    ) {
        val params = baseParams(config, sessionNumber, role) + mapOf(
            "format" to format,
            "placement" to placement,
            "opportunity_id" to opportunityId,
            "eligible" to eligible,
            "block_reason" to blockReason,
        )
        sink.logEvent("canlua_ad_opportunity", params)
    }

    fun logAdRequest(
        format: String,
        placement: String,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "format" to format,
            "placement" to placement,
        )
        sink.logEvent("canlua_ad_request", params)
    }

    fun logAdLoadResult(
        format: String,
        placement: String,
        status: String,
        latencyMs: Long,
        errorCode: String? = null,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "format" to format,
            "placement" to placement,
            "status" to status,
            "latency_ms" to latencyMs,
            "error_code" to errorCode,
        )
        sink.logEvent("canlua_ad_load_result", params)
    }

    fun logAdShow(
        format: String,
        placement: String,
        opportunityId: String,
        config: AdEffectiveConfig,
        sessionNumber: Int,
        role: String,
    ) {
        val params = baseParams(config, sessionNumber, role) + mapOf(
            "format" to format,
            "placement" to placement,
            "opportunity_id" to opportunityId,
        )
        sink.logEvent("canlua_ad_show", params)
    }

    fun logAdImpressionDiagnostic(
        format: String,
        placement: String,
        opportunityId: String,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "format" to format,
            "placement" to placement,
            "opportunity_id" to opportunityId,
        )
        sink.logEvent("canlua_ad_impression_diag", params)
    }

    fun logAdDismiss(
        format: String,
        placement: String,
        opportunityId: String,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "format" to format,
            "placement" to placement,
            "opportunity_id" to opportunityId,
        )
        sink.logEvent("canlua_ad_dismiss", params)
    }

    @Suppress("LongParameterList")
    fun logAdPaid(
        format: String,
        placement: String,
        opportunityId: String,
        adValue: AdValue,
        responseInfo: ResponseInfo?,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val responseId = runCatching { responseInfo?.responseId }.getOrNull().orEmpty()
        val dedupId = responseId.ifBlank { opportunityId }
        synchronized(recentPaidDedupIds) {
            if (!recentPaidDedupIds.add(dedupId)) return
            if (recentPaidDedupIds.size > MAX_DEDUP_CACHE) {
                val oldest = recentPaidDedupIds.firstOrNull()
                if (oldest != null) recentPaidDedupIds.remove(oldest)
            }
        }

        val valueMicros = runCatching { adValue.valueMicros }.getOrDefault(0L)
        val currencyCode = runCatching { adValue.currencyCode }.getOrDefault("")
        val precisionName = runCatching { adValue.precisionType.name }.getOrDefault("UNKNOWN")
        val isRevenueExact = precisionName != "UNKNOWN" && currencyCode.isNotBlank()
        val loadedSource = runCatching { responseInfo?.loadedAdSourceResponseInfo }.getOrNull()
        val adSourceName = runCatching { loadedSource?.name }.getOrNull().orEmpty()
        val adapterClass = runCatching { loadedSource?.adapterClassName }.getOrNull().orEmpty()

        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "format" to format,
            "placement" to placement,
            "opportunity_id" to opportunityId,
            "dedup_id" to dedupId,
            "value_micros" to valueMicros,
            "value_standard" to valueMicros / MICROS_DIVISOR,
            "currency_code" to currencyCode,
            "precision_type" to precisionName,
            "is_revenue_exact" to isRevenueExact,
            "ad_source_name" to adSourceName,
            "adapter_class" to adapterClass,
        )
        sink.logEvent("canlua_ad_paid", params)
    }

    fun logRewardGrant(
        placement: String,
        result: RewardGrantResult,
        rewardType: String,
        amount: Int,
        config: AdEffectiveConfig,
        sessionNumber: Int,
    ) {
        val params = baseParams(config, sessionNumber, role = null) + mapOf(
            "placement" to placement,
            "transaction_id" to result.transactionId,
            "reward_type" to rewardType,
            "amount" to amount,
            "status" to result.status.name.lowercase(),
            "total_balance" to result.totalBalance,
        )
        sink.logEvent("canlua_reward_grant", params)
    }

    private fun baseParams(
        config: AdEffectiveConfig,
        sessionNumber: Int,
        role: String?,
    ): Map<String, Any?> = buildMap {
        put("traffic_env", if (BuildConfig.DEBUG) "debug_qa" else "prod")
        put("experiment_id", config.experimentId)
        put("variant_id", config.variantId)
        put("config_version", config.configVersion)
        put("kill_switch", config.globalKillSwitch)
        put("is_fallback_config", config.isFallbackConfig)
        put("session_number", sessionNumber)
        if (!role.isNullOrBlank()) put("role", role)
    }

    companion object {
        private const val MICROS_DIVISOR = 1_000_000.0
        private const val MAX_DEDUP_CACHE = 200
    }
}
