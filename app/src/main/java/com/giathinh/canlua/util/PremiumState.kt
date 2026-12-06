package com.giathinh.canlua.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.giathinh.canlua.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-account (`uid`) Offline-First Premium & Quota state manager.
 *
 * - Preferences are namespaced by Firebase `uid` (or `"anon"` when signed out) with a one-time
 *   migration from legacy flat keys on the first authenticated user.
 * - Permanent plans (`Early Adopter` and `Lifetime`) do NOT expire after 30 days offline, while
 *   time-limited subscriptions retain the 30-day offline grace period + clock-rollback protection.
 * - Cross-device quota & Early Adopter metadata syncs via [onSnapshotMutated] and
 *   [mergeRemoteAccountSnapshot].
 */
@Suppress("TooManyFunctions")
object PremiumState {

    private const val PREFS = "premium_prefs"
    private const val KEY_IS_PREMIUM = "is_premium"
    private const val KEY_LAST_VERIFIED = "last_verified_at"
    private const val KEY_PREMIUM_SINCE = "premium_since_ms"
    private const val KEY_PLAN = "premium_plan"
    private const val KEY_DAILY_COUNT = "daily_created_count"
    private const val KEY_DAILY_DATE = "daily_counter_date"
    private const val KEY_AI_DAILY_COUNT = "ai_daily_created_count"
    private const val KEY_AI_DAILY_DATE = "ai_daily_counter_date"
    private const val KEY_ANALYZED_SEASONS = "season_ai_analyzed_set"
    private const val KEY_ROLE_SWITCH_COUNT = "free_role_switch_count"
    private const val KEY_EARLY_ADOPTER_APPLIED = "early_adopter_applied"
    private const val KEY_LEGACY_MIGRATED = "legacy_flat_migrated_v1"

    private const val GRACE_MS = 30L * 24L * 60L * 60L * 1000L

    const val FREE_CARDS_PER_DAY = 3
    const val FREE_AI_QUERIES_PER_DAY = 3
    const val PREMIUM_AI_QUERIES_PER_DAY = 100
    const val EARLY_ADOPTER_CUTOFF_MS = 1782838800000L
    const val EARLY_ADOPTER_PLAN = "Early Adopter"

    data class Info(
        val isActive: Boolean,
        val plan: String? = null,
        val sinceMs: Long = 0L,
        val lastVerifiedMs: Long = 0L,
        val isEarlyAdopter: Boolean = false
    )

    private val _isPremium = MutableStateFlow(false)
    val isPremium: StateFlow<Boolean> = _isPremium.asStateFlow()

    private val _info = MutableStateFlow(Info(isActive = false))
    val info: StateFlow<Info> = _info.asStateFlow()

    private val _dailyCreated = MutableStateFlow(0)
    val dailyCreated: StateFlow<Int> = _dailyCreated.asStateFlow()

    private val _dailyAiQueries = MutableStateFlow(0)
    val dailyAiQueries: StateFlow<Int> = _dailyAiQueries.asStateFlow()

    private val _analyzedSeasons = MutableStateFlow<Set<String>>(emptySet())
    val analyzedSeasons: StateFlow<Set<String>> = _analyzedSeasons.asStateFlow()

    private val _roleSwitchCount = MutableStateFlow(0)
    val roleSwitchCount: StateFlow<Int> = _roleSwitchCount.asStateFlow()

    private val _debugPremiumOverride = MutableStateFlow<Boolean?>(null)
    val debugPremiumOverride: StateFlow<Boolean?> = _debugPremiumOverride.asStateFlow()

    @Volatile
    private var activeUid: String? = null

    /** Callback wired by Application layer to persist account quota/EA snapshot to Firestore. */
    @Volatile
    var onSnapshotMutated: ((uid: String, snapshot: AccountQuotaSnapshot) -> Unit)? = null

    @Suppress("DEPRECATION")
    private fun createEncryptedPrefs(appCtx: Context): SharedPreferences {
        val masterKeyAlias = androidx.security.crypto.MasterKeys.getOrCreate(
            androidx.security.crypto.MasterKeys.AES256_GCM_SPEC
        )
        return androidx.security.crypto.EncryptedSharedPreferences.create(
            PREFS,
            masterKeyAlias,
            appCtx,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun getEncryptedPrefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext
        val basePrefs = try {
            createEncryptedPrefs(appCtx)
        } catch (_: Exception) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    appCtx.deleteSharedPreferences(PREFS)
                } else {
                    appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
                }
            }
            try {
                createEncryptedPrefs(appCtx)
            } catch (_: Exception) {
                appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            }
        }
        return SafeEncryptedSharedPreferences(basePrefs, appCtx, PREFS)
    }

    private fun isValidRealUid(uid: String?): Boolean =
        !uid.isNullOrBlank() && uid != "GUEST"

    private fun scopedKey(baseKey: String, uid: String? = activeUid): String =
        if (isValidRealUid(uid)) "uid_${uid}_$baseKey" else "anon_$baseKey"

    private fun isGuestMode(context: Context): Boolean = context.applicationContext
        .getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        .getBoolean("guest_mode", false)

    private fun migrateLegacyFlatPrefsIfNeeded(prefs: SharedPreferences, uid: String) {
        if (!isValidRealUid(uid) || prefs.getBoolean(KEY_LEGACY_MIGRATED, false)) return
        val editor = prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true)
        if (hasAnyLegacyFlatKey(prefs)) {
            copyLegacyPremiumFields(prefs, editor, uid)
            copyLegacyQuotaFields(prefs, editor, uid)
            LEGACY_FLAT_KEYS.forEach { editor.remove(it) }
        }
        editor.apply()
    }

    private fun hasAnyLegacyFlatKey(prefs: SharedPreferences): Boolean =
        LEGACY_FLAT_KEYS.any { prefs.contains(it) }

    private fun copyLegacyPremiumFields(
        prefs: SharedPreferences,
        editor: SharedPreferences.Editor,
        uid: String,
    ) {
        if (prefs.contains(scopedKey(KEY_IS_PREMIUM, uid))) return
        editor.putBoolean(scopedKey(KEY_IS_PREMIUM, uid), prefs.getBoolean(KEY_IS_PREMIUM, false))
        editor.putLong(scopedKey(KEY_LAST_VERIFIED, uid), prefs.getLong(KEY_LAST_VERIFIED, 0L))
        editor.putLong(scopedKey(KEY_PREMIUM_SINCE, uid), prefs.getLong(KEY_PREMIUM_SINCE, 0L))
        prefs.getString(KEY_PLAN, null)?.let { editor.putString(scopedKey(KEY_PLAN, uid), it) }
        editor.putBoolean(
            scopedKey(KEY_EARLY_ADOPTER_APPLIED, uid),
            prefs.getBoolean(KEY_EARLY_ADOPTER_APPLIED, false),
        )
    }

    private fun copyLegacyQuotaFields(
        prefs: SharedPreferences,
        editor: SharedPreferences.Editor,
        uid: String,
    ) {
        if (!prefs.contains(scopedKey(KEY_DAILY_DATE, uid))) {
            prefs.getString(KEY_DAILY_DATE, null)?.let { editor.putString(scopedKey(KEY_DAILY_DATE, uid), it) }
            editor.putInt(scopedKey(KEY_DAILY_COUNT, uid), prefs.getInt(KEY_DAILY_COUNT, 0))
        }
        if (!prefs.contains(scopedKey(KEY_AI_DAILY_DATE, uid))) {
            prefs.getString(KEY_AI_DAILY_DATE, null)?.let { editor.putString(scopedKey(KEY_AI_DAILY_DATE, uid), it) }
            editor.putInt(scopedKey(KEY_AI_DAILY_COUNT, uid), prefs.getInt(KEY_AI_DAILY_COUNT, 0))
        }
        if (!prefs.contains(scopedKey(KEY_ROLE_SWITCH_COUNT, uid))) {
            editor.putInt(scopedKey(KEY_ROLE_SWITCH_COUNT, uid), prefs.getInt(KEY_ROLE_SWITCH_COUNT, 0))
        }
        val legacySeasons = prefs.getStringSet(KEY_ANALYZED_SEASONS, null)
        if (!legacySeasons.isNullOrEmpty() && !prefs.contains(scopedKey(KEY_ANALYZED_SEASONS, uid))) {
            editor.putStringSet(scopedKey(KEY_ANALYZED_SEASONS, uid), HashSet(legacySeasons))
        }
    }

    private val LEGACY_FLAT_KEYS = listOf(
        KEY_IS_PREMIUM,
        KEY_LAST_VERIFIED,
        KEY_PREMIUM_SINCE,
        KEY_PLAN,
        KEY_DAILY_COUNT,
        KEY_DAILY_DATE,
        KEY_AI_DAILY_COUNT,
        KEY_AI_DAILY_DATE,
        KEY_ANALYZED_SEASONS,
        KEY_ROLE_SWITCH_COUNT,
        KEY_EARLY_ADOPTER_APPLIED,
    )

    fun init(context: Context, initialUid: String? = activeUid) {
        activeUid = initialUid?.takeIf { isValidRealUid(it) }
        val prefs = getEncryptedPrefs(context)
        activeUid?.let { migrateLegacyFlatPrefsIfNeeded(prefs, it) }
        reloadStateFromPrefs(context, prefs)
    }

    fun onAccountChanged(context: Context, uid: String?) {
        val normalizedUid = uid?.takeIf { isValidRealUid(it) }
        val prefs = getEncryptedPrefs(context)
        activeUid = normalizedUid
        if (normalizedUid != null) {
            migrateLegacyFlatPrefsIfNeeded(prefs, normalizedUid)
        }
        reloadStateFromPrefs(context, prefs)
    }

    private fun reloadStateFromPrefs(context: Context, prefs: SharedPreferences) {
        val isGuest = isGuestMode(context)
        val stored = if (isGuest) false else prefs.getBoolean(scopedKey(KEY_IS_PREMIUM), false)
        val lastVerified = prefs.getLong(scopedKey(KEY_LAST_VERIFIED), 0L)
        val since = prefs.getLong(scopedKey(KEY_PREMIUM_SINCE), 0L)
        val plan = if (isGuest) null else prefs.getString(scopedKey(KEY_PLAN), null)
        val isEaApplied = !isGuest && prefs.getBoolean(scopedKey(KEY_EARLY_ADOPTER_APPLIED), false)
        val now = System.currentTimeMillis()
        val debugOverride = if (BuildConfig.DEBUG) _debugPremiumOverride.value else null

        val active = PremiumQuotaLogic.evaluatePremiumActive(
            isGuest = isGuest,
            isDebugBuild = BuildConfig.DEBUG,
            debugOverride = debugOverride,
            storedIsPremium = stored,
            plan = plan,
            isEarlyAdopterApplied = isEaApplied,
            lastVerifiedMs = lastVerified,
            nowMs = now,
            graceMs = GRACE_MS,
        )

        val effectivePlan = if (active && debugOverride == true && !stored) "Debug QA" else plan
        _isPremium.value = active
        _info.value = Info(
            isActive = active,
            plan = effectivePlan,
            sinceMs = since,
            lastVerifiedMs = lastVerified,
            isEarlyAdopter = isEaApplied && plan == EARLY_ADOPTER_PLAN,
        )
        _dailyCreated.value = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_DAILY_DATE),
            countKey = scopedKey(KEY_DAILY_COUNT),
        )
        _dailyAiQueries.value = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_AI_DAILY_DATE),
            countKey = scopedKey(KEY_AI_DAILY_COUNT),
        )
        _analyzedSeasons.value = prefs.getStringSet(scopedKey(KEY_ANALYZED_SEASONS), emptySet())
            ?.toSet()
            ?: emptySet()
        _roleSwitchCount.value = prefs.getInt(scopedKey(KEY_ROLE_SWITCH_COUNT), 0).coerceAtLeast(0)
        AnalyticsHelper.setPremium(active, effectivePlan)
    }

    /**
     * Grants Early Adopter permanently when eligible and ALSO preserves existing Early Adopter
     * holders even if Remote Config later disables `early_adopter_enabled` for new installs.
     */
    @Suppress("ReturnCount")
    fun applyEarlyAdopterIfEligible(
        context: Context,
        firstInstallTimeMs: Long,
        earlyAdopterEnabled: Boolean = true,
        remoteCutoffMs: Long? = null
    ) {
        if (isGuestMode(context)) return
        val uid = activeUid?.takeIf { isValidRealUid(it) } ?: return
        val prefs = getEncryptedPrefs(context)
        val alreadyPremium = prefs.getBoolean(scopedKey(KEY_IS_PREMIUM, uid), false)
        val isApplied = prefs.getBoolean(scopedKey(KEY_EARLY_ADOPTER_APPLIED, uid), false)

        if (isApplied) {
            // Preserve existing Early Adopter forever regardless of Remote Config cutoff/toggle changes.
            if (!alreadyPremium) {
                val now = System.currentTimeMillis()
                val since = prefs.getLong(scopedKey(KEY_PREMIUM_SINCE, uid), 0L).takeIf { it > 0L } ?: now
                prefs.edit()
                    .putBoolean(scopedKey(KEY_IS_PREMIUM, uid), true)
                    .putLong(scopedKey(KEY_LAST_VERIFIED, uid), now)
                    .putLong(scopedKey(KEY_PREMIUM_SINCE, uid), since)
                    .putString(scopedKey(KEY_PLAN, uid), EARLY_ADOPTER_PLAN)
                    .apply()
            }
            reloadStateFromPrefs(context, prefs)
            return
        }

        if (!earlyAdopterEnabled) return
        val cutoff = remoteCutoffMs ?: EARLY_ADOPTER_CUTOFF_MS
        if (firstInstallTimeMs <= cutoff) {
            val now = System.currentTimeMillis()
            val since = prefs.getLong(scopedKey(KEY_PREMIUM_SINCE, uid), 0L).takeIf { it > 0L } ?: now
            prefs.edit()
                .putBoolean(scopedKey(KEY_EARLY_ADOPTER_APPLIED, uid), true)
                .putBoolean(scopedKey(KEY_IS_PREMIUM, uid), true)
                .putLong(scopedKey(KEY_LAST_VERIFIED, uid), now)
                .putLong(scopedKey(KEY_PREMIUM_SINCE, uid), since)
                .putString(scopedKey(KEY_PLAN, uid), EARLY_ADOPTER_PLAN)
                .apply()
            reloadStateFromPrefs(context, prefs)
            notifySnapshotMutated(uid, prefs)
        }
    }

    fun readAccountSnapshot(context: Context, uid: String? = activeUid): AccountQuotaSnapshot {
        val targetUid = uid?.takeIf { isValidRealUid(it) } ?: activeUid
        val prefs = getEncryptedPrefs(context)
        return buildSnapshotFromPrefs(prefs, targetUid)
    }

    fun mergeRemoteAccountSnapshot(
        context: Context,
        uid: String,
        cloud: AccountQuotaSnapshot,
    ): AccountQuotaSnapshot {
        if (!isValidRealUid(uid)) return cloud
        val prefs = getEncryptedPrefs(context)
        val local = buildSnapshotFromPrefs(prefs, uid)
        val today = PremiumQuotaLogic.todayKey()
        val merged = PremiumQuotaLogic.mergeAccountSnapshots(local, cloud, today)

        val editor = prefs.edit()
            .putString(scopedKey(KEY_DAILY_DATE, uid), merged.dailyCreatedDate)
            .putInt(scopedKey(KEY_DAILY_COUNT, uid), merged.dailyCreatedCount)
            .putString(scopedKey(KEY_AI_DAILY_DATE, uid), merged.aiDailyDate)
            .putInt(scopedKey(KEY_AI_DAILY_COUNT, uid), merged.aiDailyCount)
            .putInt(scopedKey(KEY_ROLE_SWITCH_COUNT, uid), merged.roleSwitchCount)
            .putStringSet(scopedKey(KEY_ANALYZED_SEASONS, uid), HashSet(merged.analyzedSeasons))

        if (merged.earlyAdopterGrantedAtMs > 0L) {
            val now = System.currentTimeMillis()
            editor.putBoolean(scopedKey(KEY_EARLY_ADOPTER_APPLIED, uid), true)
            editor.putBoolean(scopedKey(KEY_IS_PREMIUM, uid), true)
            editor.putLong(scopedKey(KEY_PREMIUM_SINCE, uid), merged.earlyAdopterGrantedAtMs)
            editor.putLong(scopedKey(KEY_LAST_VERIFIED, uid), now)
            editor.putString(scopedKey(KEY_PLAN, uid), EARLY_ADOPTER_PLAN)
        }
        editor.apply()

        if (uid == activeUid) {
            reloadStateFromPrefs(context, prefs)
        }
        return merged
    }

    fun refreshDailyQuotasIfNeeded(context: Context) {
        val prefs = getEncryptedPrefs(context)
        _dailyCreated.value = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_DAILY_DATE),
            countKey = scopedKey(KEY_DAILY_COUNT),
        )
        _dailyAiQueries.value = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_AI_DAILY_DATE),
            countKey = scopedKey(KEY_AI_DAILY_COUNT),
        )
    }

    fun currentDailyCreatedCount(context: Context): Int {
        val prefs = getEncryptedPrefs(context)
        val count = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_DAILY_DATE),
            countKey = scopedKey(KEY_DAILY_COUNT),
        )
        _dailyCreated.value = count
        return count
    }

    fun currentDailyAiQueryCount(context: Context): Int {
        val prefs = getEncryptedPrefs(context)
        val count = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_AI_DAILY_DATE),
            countKey = scopedKey(KEY_AI_DAILY_COUNT),
        )
        _dailyAiQueries.value = count
        return count
    }

    fun incrementDailyCreated(context: Context): Int {
        val prefs = getEncryptedPrefs(context)
        val current = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_DAILY_DATE),
            countKey = scopedKey(KEY_DAILY_COUNT),
        )
        val next = current + 1
        prefs.edit().putInt(scopedKey(KEY_DAILY_COUNT), next).apply()
        _dailyCreated.value = next
        activeUid?.takeIf { isValidRealUid(it) }?.let { notifySnapshotMutated(it, prefs) }
        return next
    }

    fun incrementDailyAiCreated(context: Context): Int {
        val prefs = getEncryptedPrefs(context)
        val current = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_AI_DAILY_DATE),
            countKey = scopedKey(KEY_AI_DAILY_COUNT),
        )
        val next = current + 1
        prefs.edit().putInt(scopedKey(KEY_AI_DAILY_COUNT), next).apply()
        _dailyAiQueries.value = next
        activeUid?.takeIf { isValidRealUid(it) }?.let { notifySnapshotMutated(it, prefs) }
        return next
    }

    fun getSeasonAiUsageCount(season: String): Int =
        if (season in _analyzedSeasons.value) 1 else 0

    fun markSeasonAiAnalyzed(context: Context, season: String) {
        if (season.isBlank()) return
        val prefs = getEncryptedPrefs(context)
        val key = scopedKey(KEY_ANALYZED_SEASONS)
        val existing = prefs.getStringSet(key, emptySet()) ?: emptySet()
        val updated = HashSet(existing).apply { add(season) }
        prefs.edit().putStringSet(key, updated).apply()
        _analyzedSeasons.value = updated.toSet()
        activeUid?.takeIf { isValidRealUid(it) }?.let { notifySnapshotMutated(it, prefs) }
    }

    fun incrementRoleSwitchCount(context: Context): Int {
        val prefs = getEncryptedPrefs(context)
        val key = scopedKey(KEY_ROLE_SWITCH_COUNT)
        val next = prefs.getInt(key, 0).coerceAtLeast(0) + 1
        prefs.edit().putInt(key, next).apply()
        _roleSwitchCount.value = next
        activeUid?.takeIf { isValidRealUid(it) }?.let { notifySnapshotMutated(it, prefs) }
        return next
    }

    fun setDebugPremiumOverride(context: Context, override: Boolean?) {
        if (!BuildConfig.DEBUG) return
        _debugPremiumOverride.value = override
        reloadStateFromPrefs(context, getEncryptedPrefs(context))
    }

    fun setPremium(context: Context, value: Boolean, plan: String? = null) {
        val prefs = getEncryptedPrefs(context)
        val now = System.currentTimeMillis()
        val existingSince = prefs.getLong(scopedKey(KEY_PREMIUM_SINCE), 0L)
        val newSince = when {
            !value -> 0L
            existingSince > 0L -> existingSince
            else -> now
        }
        val editor = prefs.edit()
            .putBoolean(scopedKey(KEY_IS_PREMIUM), value)
            .putLong(scopedKey(KEY_LAST_VERIFIED), if (value) now else 0L)
            .putLong(scopedKey(KEY_PREMIUM_SINCE), newSince)
        if (plan != null) editor.putString(scopedKey(KEY_PLAN), plan)
        editor.apply()

        reloadStateFromPrefs(context, prefs)
    }

    private fun readAndRolloverCounter(
        prefs: SharedPreferences,
        dateKey: String,
        countKey: String,
    ): Int {
        val today = PremiumQuotaLogic.todayKey()
        val savedDate = prefs.getString(dateKey, null)
        val savedCount = prefs.getInt(countKey, 0)
        val (newCount, newDate) = PremiumQuotaLogic.rolloverDailyCount(
            savedDate = savedDate,
            savedCount = savedCount,
            todayKey = today,
        )
        if (savedDate != newDate) {
            prefs.edit()
                .putString(dateKey, newDate)
                .putInt(countKey, newCount)
                .apply()
        }
        return newCount
    }

    private fun buildSnapshotFromPrefs(
        prefs: SharedPreferences,
        uid: String?,
    ): AccountQuotaSnapshot {
        val eaApplied = prefs.getBoolean(scopedKey(KEY_EARLY_ADOPTER_APPLIED, uid), false)
        val eaSince = if (eaApplied) {
            prefs.getLong(scopedKey(KEY_PREMIUM_SINCE, uid), 0L).coerceAtLeast(1L)
        } else {
            0L
        }
        val dailyCreatedCount = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_DAILY_DATE, uid),
            countKey = scopedKey(KEY_DAILY_COUNT, uid),
        )
        val aiDailyCount = readAndRolloverCounter(
            prefs = prefs,
            dateKey = scopedKey(KEY_AI_DAILY_DATE, uid),
            countKey = scopedKey(KEY_AI_DAILY_COUNT, uid),
        )
        val today = PremiumQuotaLogic.todayKey()
        return AccountQuotaSnapshot(
            earlyAdopterGrantedAtMs = eaSince,
            dailyCreatedDate = today,
            dailyCreatedCount = dailyCreatedCount,
            aiDailyDate = today,
            aiDailyCount = aiDailyCount,
            roleSwitchCount = prefs.getInt(scopedKey(KEY_ROLE_SWITCH_COUNT, uid), 0).coerceAtLeast(0),
            analyzedSeasons = prefs.getStringSet(scopedKey(KEY_ANALYZED_SEASONS, uid), emptySet())
                ?.toSet()
                ?: emptySet(),
        )
    }

    private fun notifySnapshotMutated(uid: String, prefs: SharedPreferences) {
        val callback = onSnapshotMutated ?: return
        callback.invoke(uid, buildSnapshotFromPrefs(prefs, uid))
    }
}

@Suppress("TooGenericExceptionCaught")
class SafeEncryptedSharedPreferences(
    private val delegate: SharedPreferences,
    private val context: Context,
    private val name: String
) : SharedPreferences {

    private fun handleDecryptionError(e: Throwable) {
        e.printStackTrace()
        try {
            delegate.edit().clear().commit()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.deleteSharedPreferences(name)
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    override fun getAll(): MutableMap<String, *> {
        return try {
            delegate.all
        } catch (e: Throwable) {
            handleDecryptionError(e)
            mutableMapOf<String, Any>()
        }
    }

    override fun getString(key: String?, defValue: String?): String? {
        return try {
            delegate.getString(key, defValue)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValue
        }
    }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
        return try {
            delegate.getStringSet(key, defValues)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValues
        }
    }

    override fun getInt(key: String?, defValue: Int): Int {
        return try {
            delegate.getInt(key, defValue)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValue
        }
    }

    override fun getLong(key: String?, defValue: Long): Long {
        return try {
            delegate.getLong(key, defValue)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValue
        }
    }

    override fun getFloat(key: String?, defValue: Float): Float {
        return try {
            delegate.getFloat(key, defValue)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValue
        }
    }

    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        return try {
            delegate.getBoolean(key, defValue)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            defValue
        }
    }

    override fun contains(key: String?): Boolean {
        return try {
            delegate.contains(key)
        } catch (e: Throwable) {
            handleDecryptionError(e)
            false
        }
    }

    override fun edit(): SharedPreferences.Editor = delegate.edit()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {
        delegate.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) {
        delegate.unregisterOnSharedPreferenceChangeListener(listener)
    }
}
