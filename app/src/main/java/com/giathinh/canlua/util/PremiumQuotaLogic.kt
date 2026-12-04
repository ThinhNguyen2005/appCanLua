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
 * Logic pure cho Premium daily quota — extract khỏi `PremiumState` (vốn couple
 * với `Context` + `SharedPreferences`) để test được bằng JVM unit test, không
 * cần Robolectric.
 *
 * `PremiumState` gọi các function này rồi mới persist sang prefs.
 */
object PremiumQuotaLogic {

    const val FREE_SEASON_AI_MAX_CARDS = 3
    const val FREE_SEASON_AI_LIMIT_PER_SEASON = 1
    const val FREE_ROLE_SWITCH_LIMIT = 1

    /**
     * Đánh giá quyền chuyển đổi vai trò:
     * - Premium -> `Unlimited`.
     * - Free + chưa dùng hết lượt miễn phí -> `FreeRemaining`.
     * - Free + đã dùng hết -> `PremiumLocked`.
     */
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

    /**
     * Chỉ tài khoản Premium mới được bật tự động đồng bộ nền.
     */
    fun canEnableAutoSync(isPremium: Boolean): Boolean = isPremium

    /**
     * Đánh giá quyền phân tích mùa vụ bằng AI ở Tab Tôi:
     * - Không có phiếu (`cardCount <= 0`) -> `NoData`.
     * - Premium -> `FullAccess`.
     * - Free + chọn "Tất cả" (`selectedSeason` blank) -> `Locked(ALL_SEASONS)`.
     * - Free + chọn vụ cũ hơn vụ mới nhất -> `Locked(OLDER_SEASON)`.
     * - Free + đã dùng hết lượt miễn phí trong vụ -> `Locked(SEASON_QUOTA_USED)`.
     * - Free + vụ hiện tại có > 3 phiếu -> `FreeSamplePreview(3, cardCount)`.
     * - Free + vụ hiện tại có 1..3 phiếu -> `FreeLatestSeason(cardCount)`.
     */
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

    /**
     * Tách phần mở đầu ngắn gọn của markdown AI để hiển thị teaser trước khi khóa mờ.
     */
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

    /**
     * Tính daily count mới khi rollover. Nếu `savedDate != todayKey` → ngày
     * mới → reset về 0. Cùng ngày → giữ counter cũ.
     *
     * Trả về `Pair(newCount, dateToWrite)` để caller persist atomic.
     */
    fun rolloverDailyCount(savedDate: String?, savedCount: Int, todayKey: String): Pair<Int, String> {
        return if (savedDate != todayKey) {
            0 to todayKey
        } else {
            savedCount to todayKey
        }
    }

    /**
     * Format ngày "yyyy-MM-dd" theo local timezone — khoá rollover.
     * Dùng `Calendar` thay vì `LocalDate` để tránh phụ thuộc Java 8 desugar.
     */
    fun todayKey(now: java.util.Calendar = java.util.Calendar.getInstance()): String {
        return "%04d-%02d-%02d".format(
            now.get(java.util.Calendar.YEAR),
            now.get(java.util.Calendar.MONTH) + 1,
            now.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    /**
     * User có vượt quota free không?
     * Premium → luôn `false` (không bao giờ block).
     * Free + đã đạt `FREE_CARDS_PER_DAY` → `true` → UI mở dialog upsell.
     */
    fun hasReachedFreeQuota(currentCount: Int, isPremium: Boolean, maxPerDay: Int): Boolean {
        if (isPremium) return false
        return currentCount >= maxPerDay
    }
}
