package com.giathinh.canlua.util

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction lưu quota phân tích AI theo mùa vụ để [com.giathinh.canlua.ui.viewmodel.DashboardViewModel]
 * test được độc lập trên JVM mà không phụ thuộc Context / EncryptedSharedPreferences.
 */
interface SeasonAiQuotaStore {
    val analyzedSeasons: StateFlow<Set<String>>
    fun usageCount(season: String): Int
    fun recordSuccess(season: String)
}

@Singleton
class PremiumSeasonAiQuotaStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SeasonAiQuotaStore {

    override val analyzedSeasons: StateFlow<Set<String>>
        get() = PremiumState.analyzedSeasons

    override fun usageCount(season: String): Int =
        PremiumState.getSeasonAiUsageCount(season)

    override fun recordSuccess(season: String) {
        PremiumState.markSeasonAiAnalyzed(context, season)
    }
}
