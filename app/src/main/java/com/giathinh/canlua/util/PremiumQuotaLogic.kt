package com.giathinh.canlua.util

enum class SeasonAiLockReason {
    OLDER_SEASON,
    ALL_SEASONS,
    SEASON_QUOTA_USED,
}

sealed interface SeasonAiAccess {
    data object NoData : SeasonAiAccess
    data object FullAccess : SeasonAiAccess
    data class FreeLatestSeason(val cardCount: Int) : SeasonAiAccess
    data class FreeSamplePreview(val sampleCardCount: Int, val totalCardCount: Int) : SeasonAiAccess
    data class Locked(val reason: SeasonAiLockReason, val totalCardCount: Int) : SeasonAiAccess
}

sealed interface RoleSwitchAccess {
    data object Unlimited : RoleSwitchAccess
    data class FreeRemaining(val remaining: Int) : RoleSwitchAccess
    data object PremiumLocked : RoleSwitchAccess
}

/**
 * Per-account (`uid`) quota & Early Adopter snapshot synchronized between encrypted prefs and
 * Firestore `profiles/{uid}` so clear-data cannot reset free limits and switching phones preserves
 * Early Adopter status.
 */
data class AccountQuotaSnapshot(
    val earlyAdopterGrantedAtMs: Long = 0L,
    val dailyCreatedDate: String? = null,
    val dailyCreatedCount: Int = 0,
    val aiDailyDate: String? = null,
    val aiDailyCount: Int = 0,
    val roleSwitchCount: Int = 0,
    val analyzedSeasons: Set<String> = emptySet(),
)

/**
 * Pure logic for Premium entitlement & daily quotas — extracted from [PremiumState] so all
 * expiry, permanent-plan, clock-rollback, merge, and rollover behaviors are JVM unit-testable.
 */
object PremiumQuotaLogic {

    const val FREE_SEASON_AI_MAX_CARDS = 3
    const val FREE_SEASON_AI_LIMIT_PER_SEASON = 1
    const val FREE_ROLE_SWITCH_LIMIT = 1
    const val LIFETIME_PLAN = "Lifetime"
    const val MAX_SYNCED_SEASONS = 50

    fun isPermanentPlan(plan: String?, isEarlyAdopterApplied: Boolean): Boolean {
        if (isEarlyAdopterApplied && plan == PremiumState.EARLY_ADOPTER_PLAN) return true
        return plan.equals(LIFETIME_PLAN, ignoreCase = true)
    }

    @Suppress("LongParameterList", "ReturnCount")
    fun evaluatePremiumActive(
        isGuest: Boolean,
        isDebugBuild: Boolean,
        debugOverride: Boolean?,
        storedIsPremium: Boolean,
        plan: String?,
        isEarlyAdopterApplied: Boolean,
        lastVerifiedMs: Long,
        nowMs: Long,
        graceMs: Long,
    ): Boolean {
        if (isDebugBuild && debugOverride != null) return debugOverride
        if (isGuest || !storedIsPremium) return false
        if (lastVerifiedMs > 0L && nowMs < lastVerifiedMs) return false
        if (isPermanentPlan(plan, isEarlyAdopterApplied)) return true
        return lastVerifiedMs > 0L && (nowMs - lastVerifiedMs) <= graceMs
    }

    fun mergeAccountSnapshots(
        local: AccountQuotaSnapshot,
        cloud: AccountQuotaSnapshot,
        todayKey: String,
    ): AccountQuotaSnapshot {
        val (localCreatedToday, _) = rolloverDailyCount(local.dailyCreatedDate, local.dailyCreatedCount, todayKey)
        val (cloudCreatedToday, _) = rolloverDailyCount(cloud.dailyCreatedDate, cloud.dailyCreatedCount, todayKey)
        val (localAiToday, _) = rolloverDailyCount(local.aiDailyDate, local.aiDailyCount, todayKey)
        val (cloudAiToday, _) = rolloverDailyCount(cloud.aiDailyDate, cloud.aiDailyCount, todayKey)

        val earliestEa = listOf(local.earlyAdopterGrantedAtMs, cloud.earlyAdopterGrantedAtMs)
            .filter { it > 0L }
            .minOrNull() ?: 0L

        return AccountQuotaSnapshot(
            earlyAdopterGrantedAtMs = earliestEa,
            dailyCreatedDate = todayKey,
            dailyCreatedCount = maxOf(localCreatedToday.coerceAtLeast(0), cloudCreatedToday.coerceAtLeast(0)),
            aiDailyDate = todayKey,
            aiDailyCount = maxOf(localAiToday.coerceAtLeast(0), cloudAiToday.coerceAtLeast(0)),
            roleSwitchCount = maxOf(local.roleSwitchCount.coerceAtLeast(0), cloud.roleSwitchCount.coerceAtLeast(0)),
            analyzedSeasons = (local.analyzedSeasons + cloud.analyzedSeasons)
                .filter { it.isNotBlank() }
                .take(MAX_SYNCED_SEASONS)
                .toSet(),
        )
    }

    fun evaluateRoleSwitchAccess(
        isPremium: Boolean,
        usedSwitches: Int,
        maxFreeSwitches: Int = FREE_ROLE_SWITCH_LIMIT,
    ): RoleSwitchAccess = when {
        isPremium -> RoleSwitchAccess.Unlimited
        usedSwitches < maxFreeSwitches -> RoleSwitchAccess.FreeRemaining(
            remaining = (maxFreeSwitches - usedSwitches).coerceAtLeast(1)
        )
        else -> RoleSwitchAccess.PremiumLocked
    }

    fun canEnableAutoSync(isPremium: Boolean): Boolean = isPremium

    fun evaluateSeasonAiAccess(
        isPremium: Boolean,
        selectedSeason: String?,
        latestSeason: String?,
        cardCount: Int,
        usedCountForSeason: Int,
        maxFreeCards: Int = FREE_SEASON_AI_MAX_CARDS,
        maxFreeRunsPerSeason: Int = FREE_SEASON_AI_LIMIT_PER_SEASON,
    ): SeasonAiAccess = when {
        cardCount <= 0 -> SeasonAiAccess.NoData
        isPremium -> SeasonAiAccess.FullAccess
        selectedSeason.isNullOrBlank() -> SeasonAiAccess.Locked(SeasonAiLockReason.ALL_SEASONS, cardCount)
        latestSeason != null && selectedSeason != latestSeason ->
            SeasonAiAccess.Locked(SeasonAiLockReason.OLDER_SEASON, cardCount)
        usedCountForSeason >= maxFreeRunsPerSeason ->
            SeasonAiAccess.Locked(SeasonAiLockReason.SEASON_QUOTA_USED, cardCount)
        cardCount > maxFreeCards -> SeasonAiAccess.FreeSamplePreview(maxFreeCards, cardCount)
        else -> SeasonAiAccess.FreeLatestSeason(cardCount)
    }

    fun splitPreviewMarkdown(
        markdown: String,
        maxPreviewLines: Int = 2,
        maxChars: Int = 180,
    ): Pair<String, Boolean> {
        val normalized = markdown.trim()
        if (normalized.isEmpty()) return "" to false

        val lines = normalized.lines().filter { it.isNotBlank() }
        val takenLines = lines.take(maxPreviewLines).joinToString("\n")
        val clipped = if (takenLines.length > maxChars) {
            val raw = takenLines.take(maxChars)
            val lastSpace = raw.lastIndexOf(' ')
            if (lastSpace > maxChars / 2) raw.take(lastSpace).trimEnd() else raw.trimEnd()
        } else {
            takenLines
        }
        val hasMoreLines = lines.size > maxPreviewLines
        val hasClippedChars = clipped.length < takenLines.length
        return if (hasMoreLines || hasClippedChars) {
            "$clipped..." to true
        } else {
            clipped to false
        }
    }

    fun rolloverDailyCount(savedDate: String?, savedCount: Int, todayKey: String): Pair<Int, String> {
        return if (savedDate != todayKey) {
            0 to todayKey
        } else {
            savedCount to todayKey
        }
    }

    fun todayKey(now: java.util.Calendar = java.util.Calendar.getInstance()): String {
        return "%04d-%02d-%02d".format(
            now.get(java.util.Calendar.YEAR),
            now.get(java.util.Calendar.MONTH) + 1,
            now.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    fun hasReachedFreeQuota(currentCount: Int, isPremium: Boolean, maxPerDay: Int): Boolean {
        if (isPremium) return false
        return currentCount >= maxPerDay
    }
}
