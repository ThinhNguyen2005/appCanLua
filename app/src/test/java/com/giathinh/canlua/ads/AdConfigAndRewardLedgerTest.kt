package com.giathinh.canlua.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdConfigAndRewardLedgerTest {

    private class MutableFakeClock(
        var elapsedMs: Long = 10_000L,
        var wallMs: Long = 1_700_000_000_000L,
    ) : AdClock {
        override fun elapsedRealtimeMs(): Long = elapsedMs
        override fun wallTimeMs(): Long = wallMs
    }

    @Test
    fun `default effective config keeps unlaunched formats off and safe caps enabled`() {
        val defaults = AdEffectiveConfig()

        assertFalse(defaults.globalKillSwitch)
        assertTrue(defaults.interstitialEnabled)
        assertFalse(defaults.rewardedEnabled)
        assertFalse(defaults.bannerEnabled)
        assertFalse(defaults.appOpenEnabled)
        assertTrue(defaults.blockFullscreenInFirstSession)
        assertEquals(3, defaults.minTasksBeforeInterstitial)
        assertEquals(180_000L, defaults.farmerCooldownMs)
        assertEquals(240_000L, defaults.traderCooldownMs)
        assertEquals(2, defaults.maxInterstitialsPerSession)
        assertEquals(4, defaults.maxInterstitialsPer24h)
        assertEquals(8, defaults.nativeMinListItems)
        assertEquals(7, defaults.nativeFarmerAnchorIndex)
        assertEquals(7, defaults.nativeTraderAnchorIndex)
    }

    @Test
    fun `parser validates valid json and clamps out-of-range bounds`() {
        val json = """
            {
              "config_version": 4,
              "global_kill_switch": false,
              "interstitial_enabled": true,
              "native_card_list_enabled": false,
              "rewarded_enabled": false,
              "banner_enabled": false,
              "app_open_enabled": false,
              "block_fullscreen_first_session": true,
              "min_tasks_before_interstitial": 999,
              "farmer_cooldown_ms": 1000,
              "trader_cooldown_ms": 99999999,
              "max_interstitials_per_session": 50,
              "max_interstitials_per_24h": 50,
              "session_inactivity_reset_ms": 10,
              "native_min_list_items": 2,
              "native_farmer_anchor_index": 0,
              "native_trader_anchor_index": 100,
              "ad_expiry_ms": 100,
              "experiment_id": "exp_cap_v1",
              "variant_id": "treatment_a"
            }
        """.trimIndent()

        val parsed = AdEffectiveConfigParser.parse(rawJson = json, globalKillSwitch = false)

        assertFalse(parsed.isFallbackConfig)
        assertEquals(4, parsed.configVersion)
        assertFalse(parsed.nativeCardListEnabled)
        assertEquals(20, parsed.minTasksBeforeInterstitial)
        assertEquals(60_000L, parsed.farmerCooldownMs)
        assertEquals(3_600_000L, parsed.traderCooldownMs)
        assertEquals(5, parsed.maxInterstitialsPerSession)
        assertEquals(10, parsed.maxInterstitialsPer24h)
        assertEquals(300_000L, parsed.sessionInactivityResetMs)
        assertEquals(8, parsed.nativeMinListItems)
        assertEquals(7, parsed.nativeFarmerAnchorIndex)
        assertEquals(7, parsed.nativeTraderAnchorIndex)
        assertEquals(300_000L, parsed.adExpiryMs)
        assertEquals("exp_cap_v1", parsed.experimentId)
        assertEquals("treatment_a", parsed.variantId)
    }

    @Test
    fun `parser falls back safely on corrupt json, invalid schema version, or expired cache while preserving kill switch`() {
        val corrupt = AdEffectiveConfigParser.parse(rawJson = "{not-valid-json", globalKillSwitch = false)
        assertTrue(corrupt.isFallbackConfig)
        assertFalse(corrupt.globalKillSwitch)
        assertEquals(AdEffectiveConfig.DEFAULT_MAX_INTERSTITIALS_PER_SESSION, corrupt.maxInterstitialsPerSession)

        val badVersion = AdEffectiveConfigParser.parse(
            rawJson = """{"config_version": 0, "interstitial_enabled": true}""",
            globalKillSwitch = true,
        )
        assertTrue(badVersion.isFallbackConfig)
        assertTrue(badVersion.globalKillSwitch)

        val expired = AdEffectiveConfigParser.parse(
            rawJson = """{"config_version": 2, "rewarded_enabled": true}""",
            globalKillSwitch = true,
            isCacheExpired = true,
        )
        assertTrue(expired.isFallbackConfig)
        assertTrue(expired.globalKillSwitch)
        assertFalse(expired.rewardedEnabled)
    }

    @Test
    fun `exposure store protects against wall-clock rollback and device reboot`() {
        val clock = MutableFakeClock()
        var bootToken = 100L
        val store = InMemoryAdExposureStore(clock = clock, bootTokenProvider = { bootToken })

        val initial = store.currentSnapshot()
        assertEquals(1, initial.sessionNumber)

        store.recordFullscreenShown()
        store.recordFullscreenDismissed()

        // Simulate user rolling system clock back by 2 hours
        clock.wallMs -= 7_200_000L
        clock.elapsedMs += 30_000L
        val afterRollback = store.currentSnapshot()
        assertEquals(1, afterRollback.shownCountIn24h)
        assertTrue(afterRollback.cooldownElapsedMs >= 0L)

        // Simulate reboot: elapsedRealtime resets to 5_000ms and bootToken changes
        bootToken = 200L
        clock.elapsedMs = 5_000L
        clock.wallMs += 120_000L
        val afterReboot = store.currentSnapshot()
        assertEquals(1, afterReboot.shownCountIn24h)
        assertTrue(afterReboot.cooldownElapsedMs >= 0L)
    }

    @Test
    fun `reward ledger grants once per transactionId, rejects invalid, and keeps balance after rollback`() {
        val ledger = InMemoryRewardLedgerStore()

        val first = ledger.grantIfEligible(
            transactionId = "tx_reward_001",
            placement = "ai_bonus",
            rewardType = "ai_quota",
            amount = 3,
        )
        assertEquals(RewardGrantStatus.GRANTED, first.status)
        assertEquals(3, first.totalBalance)

        // Duplicate transaction callback must not double-credit
        val duplicate = ledger.grantIfEligible(
            transactionId = "tx_reward_001",
            placement = "ai_bonus",
            rewardType = "ai_quota",
            amount = 3,
        )
        assertEquals(RewardGrantStatus.DUPLICATE_IGNORED, duplicate.status)
        assertEquals(3, duplicate.totalBalance)
        assertTrue(ledger.hasTransaction("tx_reward_001"))

        val invalidEmptyTx = ledger.grantIfEligible("   ", "ai_bonus", "ai_quota", 1)
        assertEquals(RewardGrantStatus.INVALID_REQUEST, invalidEmptyTx.status)
        val invalidAmount = ledger.grantIfEligible("tx_reward_002", "ai_bonus", "ai_quota", 0)
        assertEquals(RewardGrantStatus.INVALID_REQUEST, invalidAmount.status)

        // Config rollback (e.g., turning rewarded off remotely) must preserve previously earned balance
        AdEffectiveConfigParser.parse(
            rawJson = """{"config_version": 5, "rewarded_enabled": false}""",
            globalKillSwitch = true,
        )
        assertEquals(3, ledger.balanceFor("ai_quota"))
    }
}
