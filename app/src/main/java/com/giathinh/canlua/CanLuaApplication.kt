package com.giathinh.canlua

import android.app.Application
import android.content.pm.PackageManager
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.giathinh.canlua.repository.AuthManager
import com.giathinh.canlua.repository.CardRepository
import com.giathinh.canlua.repository.SettingsRepository
import com.giathinh.canlua.repository.SyncManager
import com.giathinh.canlua.util.AnalyticsHelper
import com.giathinh.canlua.util.FirebaseRemoteConfigManager
import com.giathinh.canlua.util.PremiumQuotaLogic
import com.giathinh.canlua.util.PremiumState
import com.google.firebase.Firebase
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CanLuaApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: Lazy<HiltWorkerFactory>

    @Inject
    lateinit var authManager: AuthManager

    @Inject
    lateinit var cardRepository: Lazy<CardRepository>

    @Inject
    lateinit var syncManager: Lazy<SyncManager>

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var sessionCoordinator: com.giathinh.canlua.repository.SyncSessionCoordinator

    @Inject
    lateinit var firestoreRepository: Lazy<com.giathinh.canlua.repository.FirestoreRepository>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory.get())
            .build()

    override fun onCreate() {
        super.onCreate()
        val factory = if (BuildConfig.DEBUG) {
            runCatching {
                val clazz = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                clazz.getMethod("getInstance").invoke(null) as AppCheckProviderFactory
            }.getOrNull() ?: PlayIntegrityAppCheckProviderFactory.getInstance()
        } else {
            PlayIntegrityAppCheckProviderFactory.getInstance()
        }
        Firebase.appCheck.installAppCheckProviderFactory(factory)

        appScope.launch {
            AnalyticsHelper.init(this@CanLuaApplication)
            PremiumState.onSnapshotMutated = { uid, snapshot ->
                appScope.launch {
                    firestoreRepository.get().pushAccountQuotaSnapshot(uid, snapshot)
                }
            }
            val currentRealUid = authManager.currentUser?.takeIf { !it.isAnonymous }?.uid
            PremiumState.init(this@CanLuaApplication, currentRealUid)
            FirebaseRemoteConfigManager.initAwait()
            applyEarlyAdopterPremiumSync()
            scheduleOrphanClaim()
            val fetched = FirebaseRemoteConfigManager.forceFetch()
            if (fetched) {
                applyEarlyAdopterPremiumSync()
            }
        }
        observeAutoSyncPreference()
        observeAuthSession()
    }

    /**
     * T05: Theo dõi MỌI thay đổi auth (kể cả null lúc logout) để tăng generation
     * phiên sync. Khi logout, hủy sync đã lên lịch — không để job cũ chạy sang
     * tài khoản khác. Không dùng filterNotNull ở đây (sẽ bỏ sót logout).
     */
    private fun observeAuthSession() {
        appScope.launch {
            authManager.authStateFlow.collect { user ->
                val realUid = user?.takeIf { !it.isAnonymous }?.uid
                sessionCoordinator.onAuthChanged(user?.uid)
                PremiumState.onAccountChanged(applicationContext, realUid)
                if (user == null) {
                    syncManager.get().cancelScheduledSync()
                } else if (realUid != null) {
                    syncAccountEntitlement(realUid)
                }
            }
        }
    }

    private suspend fun syncAccountEntitlement(uid: String) {
        val cloudSnapshot = firestoreRepository.get().fetchAccountQuotaSnapshot(uid)
        if (cloudSnapshot != null) {
            PremiumState.mergeRemoteAccountSnapshot(applicationContext, uid, cloudSnapshot)
        }
        applyEarlyAdopterPremiumSync()
        val latest = PremiumState.readAccountSnapshot(applicationContext, uid)
        if (cloudSnapshot == null || latest != cloudSnapshot) {
            firestoreRepository.get().pushAccountQuotaSnapshot(uid, latest)
        }
    }

    private fun applyEarlyAdopterPremiumSync() {
        try {
            val firstInstallTime = packageManager.getPackageInfo(packageName, 0).firstInstallTime
            PremiumState.applyEarlyAdopterIfEligible(
                context = applicationContext,
                firstInstallTimeMs = firstInstallTime,
                earlyAdopterEnabled = FirebaseRemoteConfigManager.earlyAdopterEnabled,
                remoteCutoffMs = FirebaseRemoteConfigManager.earlyAdopterCutoffMs.takeIf { it > 0 },
            )
        } catch (_: PackageManager.NameNotFoundException) {
            // Không xác định được first install time -> bỏ qua early adopter
        }
    }

    private fun scheduleOrphanClaim() {
        appScope.launch {
            authManager.authStateFlow.filterNotNull().collect { user ->
                settingsRepository.setGuestMode(false)
                if (!user.isAnonymous) {
                    cardRepository.get().claimOrphanCardsForCurrentUser()
                }
                if (syncManager.get().refreshPendingSyncState()) {
                    syncManager.get().scheduleImmediateSync()
                }
            }
        }
    }

    private fun observeAutoSyncPreference() {
        appScope.launch {
            combine(
                settingsRepository.autoSyncEnabled,
                settingsRepository.syncOnlyWifi,
                PremiumState.isPremium
            ) { autoSync, onlyWifi, isPremium ->
                Triple(autoSync, onlyWifi, isPremium)
            }.collect { (autoSync, _, isPremium) ->
                val manager = syncManager.get()
                if (autoSync && PremiumQuotaLogic.canEnableAutoSync(isPremium)) {
                    if (manager.refreshPendingSyncState()) {
                        manager.scheduleImmediateSync(replaceExisting = true)
                    }
                } else {
                    manager.cancelScheduledSync()
                }
            }
        }
    }
}