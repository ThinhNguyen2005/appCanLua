package com.giathinh.canlua.ads

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface AdClock {
    fun elapsedRealtimeMs(): Long
    fun wallTimeMs(): Long
}

class SystemAdClock @Inject constructor() : AdClock {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun wallTimeMs(): Long = System.currentTimeMillis()
}

internal fun defaultFallbackClock(): AdClock = object : AdClock {
    override fun elapsedRealtimeMs(): Long = System.currentTimeMillis()
    override fun wallTimeMs(): Long = System.currentTimeMillis()
}

data class AdExposureSnapshot(
    val sessionNumber: Int,
    val sessionStartedElapsedMs: Long,
    val sessionStartedWallMs: Long,
    val completedTasksSinceLastAd: Int,
    val sessionShownCount: Int,
    val lastFullscreenDismissedElapsedMs: Long,
    val lastFullscreenDismissedWallMs: Long,
    val shownCountIn24h: Int,
    val inExternalAdTrip: Boolean,
    val nowElapsedMs: Long,
    val nowWallMs: Long,
    val cooldownAnchorElapsedMs: Long,
    val cooldownElapsedMs: Long,
)

interface AdExposureStore {
    fun currentSnapshot(): AdExposureSnapshot
    fun recordMeaningfulTaskCompleted(taskKey: String): Boolean
    fun recordFullscreenShown()
    fun recordFullscreenDismissed()
    fun setExternalAdTrip(inTrip: Boolean)
    fun onAppBackgrounded()
    fun onAppForegrounded(sessionInactivityResetMs: Long): Boolean
}

internal data class PersistedAdExposureState(
    val sessionNumber: Int = 1,
    val sessionStartedElapsedMs: Long = 0L,
    val sessionStartedWallMs: Long = 0L,
    val completedTasksSinceLastAd: Int = 0,
    val sessionShownCount: Int = 0,
    val lastFullscreenDismissedElapsedMs: Long = 0L,
    val lastFullscreenDismissedWallMs: Long = 0L,
    val lastBackgroundElapsedMs: Long = 0L,
    val lastBackgroundWallMs: Long = 0L,
    val inExternalAdTrip: Boolean = false,
    val bootSessionToken: Long = 0L,
    val shownWallTimestampsMs: List<Long> = emptyList(),
    val recentTaskKeys: List<String> = emptyList(),
)

internal class AdExposureStateMachine(
    private val clock: AdClock,
    private val currentBootTokenProvider: () -> Long,
    private val loadState: () -> PersistedAdExposureState,
    private val saveState: (PersistedAdExposureState) -> Unit,
) {
    companion object {
        private const val WINDOW_24H_MS = 86_400_000L
        private const val MAX_STORED_TASK_KEYS = 50
    }

    private val lock = Any()

    private fun ensureInitializedLocked(): PersistedAdExposureState {
        val current = loadState()
        val nowElapsed = clock.elapsedRealtimeMs()
        val nowWall = clock.wallTimeMs()
        val bootToken = currentBootTokenProvider()

        var updated = current
        if (updated.sessionStartedWallMs <= 0L) {
            updated = updated.copy(
                sessionNumber = updated.sessionNumber.coerceAtLeast(1),
                sessionStartedElapsedMs = nowElapsed,
                sessionStartedWallMs = nowWall,
                bootSessionToken = bootToken,
            )
        } else if (updated.bootSessionToken != bootToken || nowElapsed < updated.sessionStartedElapsedMs) {
            // Reboot detected: re-anchor monotonic timestamps conservatively from wall clock.
            updated = reanchorAfterReboot(updated, nowElapsed, nowWall, bootToken)
        } else if (nowWall < updated.sessionStartedWallMs ||
            (updated.lastFullscreenDismissedWallMs > 0L && nowWall < updated.lastFullscreenDismissedWallMs)
        ) {
            // Conservative guard against manual wall-clock rollback.
            updated = reanchorOnClockRollback(updated, nowElapsed, nowWall)
        }

        if (updated != current) {
            saveState(updated)
        }
        return updated
    }

    private fun reanchorAfterReboot(
        state: PersistedAdExposureState,
        nowElapsed: Long,
        nowWall: Long,
        bootToken: Long,
    ): PersistedAdExposureState {
        val safeSessionStartWall = if (nowWall < state.sessionStartedWallMs) nowWall else state.sessionStartedWallMs
        val sessionAge = (nowWall - safeSessionStartWall).coerceAtLeast(0L)
        val reanchoredSessionElapsed = (nowElapsed - sessionAge).coerceAtLeast(0L)

        val safeDismissWall = when {
            state.lastFullscreenDismissedWallMs <= 0L -> 0L
            nowWall < state.lastFullscreenDismissedWallMs -> nowWall
            else -> state.lastFullscreenDismissedWallMs
        }
        val reanchoredDismissElapsed = if (safeDismissWall <= 0L) {
            0L
        } else {
            val dismissAge = (nowWall - safeDismissWall).coerceAtLeast(0L)
            (nowElapsed - dismissAge).coerceAtLeast(0L)
        }

        val safeBgWall = when {
            state.lastBackgroundWallMs <= 0L -> 0L
            nowWall < state.lastBackgroundWallMs -> nowWall
            else -> state.lastBackgroundWallMs
        }
        val reanchoredBgElapsed = if (safeBgWall <= 0L) {
            0L
        } else {
            val bgAge = (nowWall - safeBgWall).coerceAtLeast(0L)
            (nowElapsed - bgAge).coerceAtLeast(0L)
        }

        return state.copy(
            sessionStartedElapsedMs = reanchoredSessionElapsed,
            sessionStartedWallMs = safeSessionStartWall,
            lastFullscreenDismissedElapsedMs = reanchoredDismissElapsed,
            lastFullscreenDismissedWallMs = safeDismissWall,
            lastBackgroundElapsedMs = reanchoredBgElapsed,
            lastBackgroundWallMs = safeBgWall,
            bootSessionToken = bootToken,
        )
    }

    private fun reanchorOnClockRollback(
        state: PersistedAdExposureState,
        nowElapsed: Long,
        nowWall: Long,
    ): PersistedAdExposureState {
        val updatedSessionWall = minOf(state.sessionStartedWallMs, nowWall)
        val updatedDismissWall = if (state.lastFullscreenDismissedWallMs > 0L) {
            nowWall
        } else {
            0L
        }
        val updatedDismissElapsed = if (state.lastFullscreenDismissedWallMs > 0L) {
            nowElapsed
        } else {
            state.lastFullscreenDismissedElapsedMs
        }
        return state.copy(
            sessionStartedWallMs = updatedSessionWall,
            lastFullscreenDismissedWallMs = updatedDismissWall,
            lastFullscreenDismissedElapsedMs = updatedDismissElapsed,
        )
    }

    fun currentSnapshot(): AdExposureSnapshot = synchronized(lock) {
        val state = ensureInitializedLocked()
        val nowElapsed = clock.elapsedRealtimeMs()
        val nowWall = clock.wallTimeMs()
        val active24h = prune24h(state.shownWallTimestampsMs, nowWall)
        if (active24h.size != state.shownWallTimestampsMs.size) {
            saveState(state.copy(shownWallTimestampsMs = active24h))
        }

        val cooldownAnchorElapsed = if (state.lastFullscreenDismissedElapsedMs > 0L) {
            state.lastFullscreenDismissedElapsedMs
        } else {
            state.sessionStartedElapsedMs
        }
        val cooldownElapsed = (nowElapsed - cooldownAnchorElapsed).coerceAtLeast(0L)

        AdExposureSnapshot(
            sessionNumber = state.sessionNumber,
            sessionStartedElapsedMs = state.sessionStartedElapsedMs,
            sessionStartedWallMs = state.sessionStartedWallMs,
            completedTasksSinceLastAd = state.completedTasksSinceLastAd,
            sessionShownCount = state.sessionShownCount,
            lastFullscreenDismissedElapsedMs = state.lastFullscreenDismissedElapsedMs,
            lastFullscreenDismissedWallMs = state.lastFullscreenDismissedWallMs,
            shownCountIn24h = active24h.size,
            inExternalAdTrip = state.inExternalAdTrip,
            nowElapsedMs = nowElapsed,
            nowWallMs = nowWall,
            cooldownAnchorElapsedMs = cooldownAnchorElapsed,
            cooldownElapsedMs = cooldownElapsed,
        )
    }

    fun recordMeaningfulTaskCompleted(taskKey: String): Boolean = synchronized(lock) {
        val trimmed = taskKey.trim()
        if (trimmed.isBlank()) return false
        val state = ensureInitializedLocked()
        if (trimmed in state.recentTaskKeys) return false

        val nextKeys = (state.recentTaskKeys + trimmed).takeLast(MAX_STORED_TASK_KEYS)
        saveState(
            state.copy(
                completedTasksSinceLastAd = state.completedTasksSinceLastAd + 1,
                recentTaskKeys = nextKeys,
            ),
        )
        true
    }

    fun recordFullscreenShown() = synchronized(lock) {
        val state = ensureInitializedLocked()
        val nowWall = clock.wallTimeMs()
        val active24h = prune24h(state.shownWallTimestampsMs, nowWall) + nowWall
        saveState(
            state.copy(
                completedTasksSinceLastAd = 0,
                sessionShownCount = state.sessionShownCount + 1,
                shownWallTimestampsMs = active24h,
            ),
        )
    }

    fun recordFullscreenDismissed() = synchronized(lock) {
        val state = ensureInitializedLocked()
        saveState(
            state.copy(
                lastFullscreenDismissedElapsedMs = clock.elapsedRealtimeMs(),
                lastFullscreenDismissedWallMs = clock.wallTimeMs(),
                inExternalAdTrip = false,
            ),
        )
    }

    fun setExternalAdTrip(inTrip: Boolean) = synchronized(lock) {
        val state = ensureInitializedLocked()
        if (state.inExternalAdTrip != inTrip) {
            saveState(state.copy(inExternalAdTrip = inTrip))
        }
    }

    fun onAppBackgrounded() = synchronized(lock) {
        val state = ensureInitializedLocked()
        saveState(
            state.copy(
                lastBackgroundElapsedMs = clock.elapsedRealtimeMs(),
                lastBackgroundWallMs = clock.wallTimeMs(),
            ),
        )
    }

    fun onAppForegrounded(sessionInactivityResetMs: Long): Boolean = synchronized(lock) {
        val state = ensureInitializedLocked()
        val nowElapsed = clock.elapsedRealtimeMs()
        val nowWall = clock.wallTimeMs()

        if (state.inExternalAdTrip) {
            saveState(state.copy(inExternalAdTrip = false, lastBackgroundElapsedMs = 0L, lastBackgroundWallMs = 0L))
            return false
        }

        if (state.lastBackgroundElapsedMs <= 0L && state.lastBackgroundWallMs <= 0L) {
            return false
        }

        val awayDurationMs = when {
            state.lastBackgroundElapsedMs > 0L && nowElapsed >= state.lastBackgroundElapsedMs ->
                nowElapsed - state.lastBackgroundElapsedMs
            state.lastBackgroundWallMs > 0L && nowWall >= state.lastBackgroundWallMs ->
                nowWall - state.lastBackgroundWallMs
            else -> 0L
        }

        if (awayDurationMs >= sessionInactivityResetMs) {
            saveState(
                state.copy(
                    sessionNumber = state.sessionNumber + 1,
                    sessionStartedElapsedMs = nowElapsed,
                    sessionStartedWallMs = nowWall,
                    completedTasksSinceLastAd = 0,
                    sessionShownCount = 0,
                    lastFullscreenDismissedElapsedMs = 0L,
                    lastFullscreenDismissedWallMs = 0L,
                    lastBackgroundElapsedMs = 0L,
                    lastBackgroundWallMs = 0L,
                    recentTaskKeys = emptyList(),
                ),
            )
            return true
        }

        saveState(state.copy(lastBackgroundElapsedMs = 0L, lastBackgroundWallMs = 0L))
        return false
    }

    private fun prune24h(timestamps: List<Long>, nowWall: Long): List<Long> =
        timestamps.filter { ts ->
            // Keep timestamps within the rolling 24h window AND any future timestamps if clock rolled back.
            ts >= nowWall - WINDOW_24H_MS
        }
}

class InMemoryAdExposureStore(
    clock: AdClock,
    private val bootTokenProvider: () -> Long = { 1L },
) : AdExposureStore {
    private var state = PersistedAdExposureState()
    private val machine = AdExposureStateMachine(
        clock = clock,
        currentBootTokenProvider = bootTokenProvider,
        loadState = { state },
        saveState = { state = it },
    )

    override fun currentSnapshot(): AdExposureSnapshot = machine.currentSnapshot()
    override fun recordMeaningfulTaskCompleted(taskKey: String): Boolean =
        machine.recordMeaningfulTaskCompleted(taskKey)
    override fun recordFullscreenShown() = machine.recordFullscreenShown()
    override fun recordFullscreenDismissed() = machine.recordFullscreenDismissed()
    override fun setExternalAdTrip(inTrip: Boolean) = machine.setExternalAdTrip(inTrip)
    override fun onAppBackgrounded() = machine.onAppBackgrounded()
    override fun onAppForegrounded(sessionInactivityResetMs: Long): Boolean =
        machine.onAppForegrounded(sessionInactivityResetMs)
}

@Singleton
class PrefsAdExposureStore @Inject constructor(
    @ApplicationContext context: Context,
    private val clock: AdClock,
) : AdExposureStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val machine = AdExposureStateMachine(
        clock = clock,
        currentBootTokenProvider = ::computeBootEpochBucket,
        loadState = ::readFromPrefs,
        saveState = ::writeToPrefs,
    )

    override fun currentSnapshot(): AdExposureSnapshot = machine.currentSnapshot()
    override fun recordMeaningfulTaskCompleted(taskKey: String): Boolean =
        machine.recordMeaningfulTaskCompleted(taskKey)
    override fun recordFullscreenShown() = machine.recordFullscreenShown()
    override fun recordFullscreenDismissed() = machine.recordFullscreenDismissed()
    override fun setExternalAdTrip(inTrip: Boolean) = machine.setExternalAdTrip(inTrip)
    override fun onAppBackgrounded() = machine.onAppBackgrounded()
    override fun onAppForegrounded(sessionInactivityResetMs: Long): Boolean =
        machine.onAppForegrounded(sessionInactivityResetMs)

    private fun computeBootEpochBucket(): Long {
        val bootMs = clock.wallTimeMs() - clock.elapsedRealtimeMs()
        // Round to 5-second buckets so minor NTP/elapsed jitter within the same boot is ignored.
        return bootMs / BOOT_BUCKET_MS
    }

    private fun readFromPrefs(): PersistedAdExposureState {
        val shownCsv = prefs.getString(KEY_SHOWN_24H, "").orEmpty()
        val keysCsv = prefs.getString(KEY_TASK_KEYS, "").orEmpty()
        return PersistedAdExposureState(
            sessionNumber = prefs.getInt(KEY_SESSION_NUMBER, 1).coerceAtLeast(1),
            sessionStartedElapsedMs = prefs.getLong(KEY_SESSION_START_ELAPSED, 0L),
            sessionStartedWallMs = prefs.getLong(KEY_SESSION_START_WALL, 0L),
            completedTasksSinceLastAd = prefs.getInt(KEY_TASKS_SINCE_AD, 0).coerceAtLeast(0),
            sessionShownCount = prefs.getInt(KEY_SESSION_SHOWN, 0).coerceAtLeast(0),
            lastFullscreenDismissedElapsedMs = prefs.getLong(KEY_DISMISS_ELAPSED, 0L),
            lastFullscreenDismissedWallMs = prefs.getLong(KEY_DISMISS_WALL, 0L),
            lastBackgroundElapsedMs = prefs.getLong(KEY_BG_ELAPSED, 0L),
            lastBackgroundWallMs = prefs.getLong(KEY_BG_WALL, 0L),
            inExternalAdTrip = prefs.getBoolean(KEY_EXTERNAL_TRIP, false),
            bootSessionToken = prefs.getLong(KEY_BOOT_TOKEN, 0L),
            shownWallTimestampsMs = shownCsv.split(",")
                .mapNotNull { it.trim().toLongOrNull() },
            recentTaskKeys = keysCsv.split("|")
                .map { it.trim() }
                .filter { it.isNotEmpty() },
        )
    }

    private fun writeToPrefs(state: PersistedAdExposureState) {
        prefs.edit()
            .putInt(KEY_SESSION_NUMBER, state.sessionNumber)
            .putLong(KEY_SESSION_START_ELAPSED, state.sessionStartedElapsedMs)
            .putLong(KEY_SESSION_START_WALL, state.sessionStartedWallMs)
            .putInt(KEY_TASKS_SINCE_AD, state.completedTasksSinceLastAd)
            .putInt(KEY_SESSION_SHOWN, state.sessionShownCount)
            .putLong(KEY_DISMISS_ELAPSED, state.lastFullscreenDismissedElapsedMs)
            .putLong(KEY_DISMISS_WALL, state.lastFullscreenDismissedWallMs)
            .putLong(KEY_BG_ELAPSED, state.lastBackgroundElapsedMs)
            .putLong(KEY_BG_WALL, state.lastBackgroundWallMs)
            .putBoolean(KEY_EXTERNAL_TRIP, state.inExternalAdTrip)
            .putLong(KEY_BOOT_TOKEN, state.bootSessionToken)
            .putString(KEY_SHOWN_24H, state.shownWallTimestampsMs.joinToString(","))
            .putString(KEY_TASK_KEYS, state.recentTaskKeys.joinToString("|"))
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "canlua_ad_exposure_prefs"
        private const val KEY_SESSION_NUMBER = "session_number"
        private const val KEY_SESSION_START_ELAPSED = "session_start_elapsed_ms"
        private const val KEY_SESSION_START_WALL = "session_start_wall_ms"
        private const val KEY_TASKS_SINCE_AD = "tasks_since_ad"
        private const val KEY_SESSION_SHOWN = "session_shown"
        private const val KEY_DISMISS_ELAPSED = "dismiss_elapsed_ms"
        private const val KEY_DISMISS_WALL = "dismiss_wall_ms"
        private const val KEY_BG_ELAPSED = "bg_elapsed_ms"
        private const val KEY_BG_WALL = "bg_wall_ms"
        private const val KEY_EXTERNAL_TRIP = "external_trip"
        private const val KEY_BOOT_TOKEN = "boot_token"
        private const val KEY_SHOWN_24H = "shown_24h_wall"
        private const val KEY_TASK_KEYS = "recent_task_keys"
        private const val BOOT_BUCKET_MS = 5_000L
    }
}
