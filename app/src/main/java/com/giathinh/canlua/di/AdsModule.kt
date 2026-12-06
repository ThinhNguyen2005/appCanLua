package com.giathinh.canlua.di

import com.giathinh.canlua.ads.AdClock
import com.giathinh.canlua.ads.AdConfigProvider
import com.giathinh.canlua.ads.AdConsentManager
import com.giathinh.canlua.ads.AdExposureStore
import com.giathinh.canlua.ads.AdTelemetrySink
import com.giathinh.canlua.ads.ConsentProvider
import com.giathinh.canlua.ads.FirebaseAdTelemetrySink
import com.giathinh.canlua.ads.InterstitialAdBridge
import com.giathinh.canlua.ads.NativeAdLoaderBridge
import com.giathinh.canlua.ads.PrefsAdExposureStore
import com.giathinh.canlua.ads.PrefsRewardLedgerStore
import com.giathinh.canlua.ads.RewardLedgerStore
import com.giathinh.canlua.ads.SdkInterstitialAdBridge
import com.giathinh.canlua.ads.SdkNativeAdLoaderBridge
import com.giathinh.canlua.ads.SystemAdClock
import com.giathinh.canlua.util.PremiumRoleSwitchQuotaStore
import com.giathinh.canlua.util.PremiumSeasonAiQuotaStore
import com.giathinh.canlua.util.RemoteAdConfigProvider
import com.giathinh.canlua.util.RoleSwitchQuotaStore
import com.giathinh.canlua.util.SeasonAiQuotaStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Bindings cho lớp ads/consent/telemetry/config.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AdsModule {

    @Binds
    @Singleton
    abstract fun bindConsentManager(impl: AdConsentManager): ConsentProvider

    @Binds
    @Singleton
    abstract fun bindNativeAdLoaderBridge(impl: SdkNativeAdLoaderBridge): NativeAdLoaderBridge

    @Binds
    @Singleton
    abstract fun bindInterstitialAdBridge(impl: SdkInterstitialAdBridge): InterstitialAdBridge

    @Binds
    @Singleton
    abstract fun bindAdClock(impl: SystemAdClock): AdClock

    @Binds
    @Singleton
    abstract fun bindAdExposureStore(impl: PrefsAdExposureStore): AdExposureStore

    @Binds
    @Singleton
    abstract fun bindRewardLedgerStore(impl: PrefsRewardLedgerStore): RewardLedgerStore

    @Binds
    @Singleton
    abstract fun bindAdConfigProvider(impl: RemoteAdConfigProvider): AdConfigProvider

    @Binds
    @Singleton
    abstract fun bindAdTelemetrySink(impl: FirebaseAdTelemetrySink): AdTelemetrySink

    @Binds
    @Singleton
    abstract fun bindSeasonAiQuotaStore(impl: PremiumSeasonAiQuotaStore): SeasonAiQuotaStore

    @Binds
    @Singleton
    abstract fun bindRoleSwitchQuotaStore(impl: PremiumRoleSwitchQuotaStore): RoleSwitchQuotaStore
}
