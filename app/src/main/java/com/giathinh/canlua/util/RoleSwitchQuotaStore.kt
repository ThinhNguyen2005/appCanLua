package com.giathinh.canlua.util

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction lưu quota đổi vai trò miễn phí để [com.giathinh.canlua.ui.viewmodel.SettingsViewModel]
 * test được độc lập trên JVM mà không phụ thuộc Context / EncryptedSharedPreferences.
 */
interface RoleSwitchQuotaStore {
    val usedCount: StateFlow<Int>
    fun recordRoleSwitch()
}

@Singleton
class PremiumRoleSwitchQuotaStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : RoleSwitchQuotaStore {

    override val usedCount: StateFlow<Int>
        get() = PremiumState.roleSwitchCount

    override fun recordRoleSwitch() {
        PremiumState.incrementRoleSwitchCount(context)
    }
}
