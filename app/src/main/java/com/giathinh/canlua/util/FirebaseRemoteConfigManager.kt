package com.giathinh.canlua.util

import android.content.Context
import com.giathinh.canlua.BuildConfig
import com.giathinh.canlua.ads.AdConfigProvider
import com.giathinh.canlua.ads.AdEffectiveConfig
import com.giathinh.canlua.ads.AdEffectiveConfigParser
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Wrapper đơn giản cho Firebase Remote Config.
 * Cung cấp type-safe access đến các config key mà app sử dụng.
 *
 * Key hiện tại:
 *  - `early_adopter_enabled`   (Boolean) — bật/tắt feature Early Adopter
 *  - `early_adopter_cutoff_ms` (Long)   — timestamp cutoff (millis, UTC)
 *  - `tutorial_video_url`      (String) — URL video hướng dẫn (đổi không cần update app)
 *  - `website_url`             (String) — URL trang web giới thiệu (đổi không cần update app)
 *
 * Remote Config được fetch ở chế độ **thirty-minutes cache** trên device,
 * đủ để không gây lag khởi tạo mà vẫn cập nhật được trong vòng 30 phút.
 */
object FirebaseRemoteConfigManager {

    // Keys — giữ tại đây để dễ tìm/thay đổi
    private const val TAG = "RemoteConfigAds"
    const val KEY_EARLY_ADOPTER_ENABLED = "early_adopter_enabled"
    const val KEY_EARLY_ADOPTER_CUTOFF_MS = "early_adopter_cutoff_ms"
    const val KEY_TUTORIAL_VIDEO_URL = "tutorial_video_url"
    const val KEY_WEBSITE_URL = "website_url"
    const val KEY_BACKEND_PROXY_URL = "backend_proxy_url"
    const val KEY_ADS_KILL_SWITCH = "ads_kill_switch"
    const val KEY_ADS_CONFIG_JSON = "ads_config_json"

    // Defaults — fallback khi chưa fetch hoặc fetch lỗi
    private const val DEFAULT_EARLY_ADOPTER_ENABLED = true
    private const val DEFAULT_EARLY_ADOPTER_CUTOFF_MS = 0L
    private const val DEFAULT_TUTORIAL_VIDEO_URL = "https://canluavn.web.app/"
    private const val DEFAULT_WEBSITE_URL = "https://canluavn.web.app/"
    private const val DEFAULT_BACKEND_PROXY_URL = ""
    private const val DEFAULT_ADS_KILL_SWITCH = false
    private const val DEFAULT_ADS_CONFIG_JSON = ""
    private const val FETCH_INTERVAL_DEBUG_SEC = 0L
    private const val FETCH_INTERVAL_PROD_SEC = 1_800L
    private const val AD_CONFIG_CACHE_MAX_AGE_MS = 24 * 60 * 60_000L

    private var remoteConfig: FirebaseRemoteConfig = FirebaseRemoteConfig.getInstance()

    /** StateFlow để UI reactive — emit khi fetch hoàn tất. */
    private val _earlyAdopterEnabled = MutableStateFlow(DEFAULT_EARLY_ADOPTER_ENABLED)
    val earlyAdopterEnabledFlow: StateFlow<Boolean> = _earlyAdopterEnabled.asStateFlow()

    private val _cutoffMs = MutableStateFlow<Long?>(null)
    val cutoffMsFlow: StateFlow<Long?> = _cutoffMs.asStateFlow()

    private val _tutorialVideoUrl = MutableStateFlow(DEFAULT_TUTORIAL_VIDEO_URL)
    val tutorialVideoUrlFlow: StateFlow<String> = _tutorialVideoUrl.asStateFlow()

    private val _websiteUrl = MutableStateFlow(DEFAULT_WEBSITE_URL)
    val websiteUrlFlow: StateFlow<String> = _websiteUrl.asStateFlow()

    private val _adEffectiveConfig = MutableStateFlow(AdEffectiveConfig())
    val adEffectiveConfigFlow: StateFlow<AdEffectiveConfig> = _adEffectiveConfig.asStateFlow()

    /**
     * Khởi tạo bất đồng bộ và chờ setConfigSettings/setDefaults hoàn tất trước khi đọc giá trị.
     */
    suspend fun initAwait() {
        val minFetchIntervalSec = if (BuildConfig.DEBUG) FETCH_INTERVAL_DEBUG_SEC else FETCH_INTERVAL_PROD_SEC
        val configSettings = FirebaseRemoteConfigSettings.Builder()
            .setMinimumFetchIntervalInSeconds(minFetchIntervalSec)
            .build()

        runCatching { remoteConfig.setConfigSettingsAsync(configSettings).await() }
        runCatching {
            remoteConfig.setDefaultsAsync(
                mapOf(
                    KEY_EARLY_ADOPTER_ENABLED to DEFAULT_EARLY_ADOPTER_ENABLED,
                    KEY_EARLY_ADOPTER_CUTOFF_MS to DEFAULT_EARLY_ADOPTER_CUTOFF_MS,
                    KEY_TUTORIAL_VIDEO_URL to DEFAULT_TUTORIAL_VIDEO_URL,
                    KEY_WEBSITE_URL to DEFAULT_WEBSITE_URL,
                    KEY_BACKEND_PROXY_URL to DEFAULT_BACKEND_PROXY_URL,
                    KEY_ADS_KILL_SWITCH to DEFAULT_ADS_KILL_SWITCH,
                    KEY_ADS_CONFIG_JSON to DEFAULT_ADS_CONFIG_JSON
                )
            ).await()
        }
        refreshAdEffectiveConfig()
        fetchAndActivate()
    }

    /**
     * Gọi 1 lần trong Application.onCreate() — KHÔNG blocking UI thread.
     * Thực hiện fetch + activate trên background.
     */
    fun init(context: Context) {
        // remoteConfig đã được khởi tạo inline, không cần gán lại.

        // 30 phút cache (minimum theo Firebase quota-free).
        // 0 giờ = không dùng cache → luôn fetch mới → không recommended cho production.
        val minFetchIntervalSec = if (BuildConfig.DEBUG) FETCH_INTERVAL_DEBUG_SEC else FETCH_INTERVAL_PROD_SEC
        val configSettings = FirebaseRemoteConfigSettings.Builder()
            .setMinimumFetchIntervalInSeconds(minFetchIntervalSec)
            .build()

        remoteConfig.setConfigSettingsAsync(configSettings)

        // Defaults — dùng putAll để đặt nhiều key cùng lúc.
        remoteConfig.setDefaultsAsync(
            mapOf(
                KEY_EARLY_ADOPTER_ENABLED to DEFAULT_EARLY_ADOPTER_ENABLED,
                KEY_EARLY_ADOPTER_CUTOFF_MS to DEFAULT_EARLY_ADOPTER_CUTOFF_MS,
                KEY_TUTORIAL_VIDEO_URL to DEFAULT_TUTORIAL_VIDEO_URL,
                KEY_WEBSITE_URL to DEFAULT_WEBSITE_URL,
                KEY_ADS_KILL_SWITCH to DEFAULT_ADS_KILL_SWITCH,
                KEY_ADS_CONFIG_JSON to DEFAULT_ADS_CONFIG_JSON
            )
        )
        refreshAdEffectiveConfig()

        // Fetch + activate ngay để lấy giá trị mới nhất.
        // Nếu lỗi → dùng cached/default value (không crash).
        fetchAndActivate()
    }

    /**
     * Fetch config từ Firebase, activate ngay nếu có thay đổi.
     * Chạy trên IO coroutine — không block UI.
     */
    private fun fetchAndActivate() {
        remoteConfig.fetch()
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    remoteConfig.activate()
                    // Cập nhật StateFlows sau khi activate thành công
                    _earlyAdopterEnabled.value = remoteConfig.getBoolean(KEY_EARLY_ADOPTER_ENABLED)
                    val cutoff = remoteConfig.getLong(KEY_EARLY_ADOPTER_CUTOFF_MS)
                    _cutoffMs.value = cutoff.takeIf { it > 0 }
                    val tutorialUrl = remoteConfig.getString(KEY_TUTORIAL_VIDEO_URL)
                    if (tutorialUrl.isNotBlank()) _tutorialVideoUrl.value = tutorialUrl
                    val webUrl = remoteConfig.getString(KEY_WEBSITE_URL)
                    if (webUrl.isNotBlank()) _websiteUrl.value = webUrl
                    refreshAdEffectiveConfig(logDiagnostic = true)
                }
                // else: dùng cached/default, không cần xử lý
            }
    }

    /**
     * Force fetch ngay lập tức — dùng khi cần đảm bảo config mới nhất
     * (ví dụ: trước khi check premium eligibility).
     *
     * Returns giá trị mới nhất (activated) hoặc cached/default nếu chưa fetch xong.
     */
    suspend fun forceFetch(): Boolean {
        return try {
            val activated = remoteConfig.fetchAndActivate().await()
            refreshAdEffectiveConfig(logDiagnostic = true)
            activated
        } catch (e: Exception) {
            // Lỗi network/Firebase → dùng cached
            refreshAdEffectiveConfig(logDiagnostic = true)
            false
        }
    }

    private fun isAdConfigCacheExpired(): Boolean {
        val lastFetchMs = runCatching { remoteConfig.info.fetchTimeMillis }.getOrDefault(0L)
        if (lastFetchMs <= 0L) return false
        return (System.currentTimeMillis() - lastFetchMs) > AD_CONFIG_CACHE_MAX_AGE_MS
    }

    private fun refreshAdEffectiveConfig(logDiagnostic: Boolean = false): AdEffectiveConfig {
        val killSwitchValue = runCatching { remoteConfig.getValue(KEY_ADS_KILL_SWITCH) }.getOrNull()
        val killSwitch = if (
            killSwitchValue != null &&
            killSwitchValue.source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC
        ) {
            runCatching { killSwitchValue.asBoolean() }.getOrDefault(DEFAULT_ADS_KILL_SWITCH)
        } else {
            DEFAULT_ADS_KILL_SWITCH
        }

        val rawJsonValue = runCatching { remoteConfig.getValue(KEY_ADS_CONFIG_JSON) }.getOrNull()
        val rawJson = if (
            rawJsonValue != null &&
            rawJsonValue.source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC
        ) {
            runCatching { rawJsonValue.asString() }.getOrDefault(DEFAULT_ADS_CONFIG_JSON)
        } else {
            DEFAULT_ADS_CONFIG_JSON
        }

        val parsed = AdEffectiveConfigParser.parse(
            rawJson = rawJson,
            globalKillSwitch = killSwitch,
            isCacheExpired = isAdConfigCacheExpired(),
        )
        val changed = _adEffectiveConfig.value != parsed
        _adEffectiveConfig.value = parsed
        if (BuildConfig.DEBUG && (logDiagnostic || changed)) {
            android.util.Log.i(
                TAG,
                "Effective AdConfig: version=${parsed.configVersion}, killSwitch=${parsed.globalKillSwitch}, " +
                    "exp=${parsed.experimentId}/${parsed.variantId}, fallback=${parsed.isFallbackConfig}, " +
                    "interstitial=${parsed.interstitialEnabled}",
            )
        }
        return parsed
    }

    val currentAdEffectiveConfig: AdEffectiveConfig
        get() = refreshAdEffectiveConfig()

    // ─── Type-safe getters ───────────────────────────────────────────

    val earlyAdopterEnabled: Boolean
        get() = remoteConfig.getBoolean(KEY_EARLY_ADOPTER_ENABLED)

    /**
     * Trả về timestamp cutoff (milliseconds, UTC).
     * = 0 có nghĩa là không set trên Firebase → dùng default trong code.
     */
    val earlyAdopterCutoffMs: Long
        get() = remoteConfig.getLong(KEY_EARLY_ADOPTER_CUTOFF_MS)
            .takeIf { it > 0 }
            ?: DEFAULT_EARLY_ADOPTER_CUTOFF_MS

    /**
     * URL video hướng dẫn sử dụng — có thể đổi qua Firebase Console
     * (vd YouTube, Drive, web link...) mà không cần update app.
     */
    val tutorialVideoUrl: String
        get() = remoteConfig.getString(KEY_TUTORIAL_VIDEO_URL)
            .takeIf { it.isNotBlank() }
            ?: DEFAULT_TUTORIAL_VIDEO_URL

    /**
     * URL trang web giới thiệu — có thể đổi qua Firebase Console
     * (vd landing page, blog, marketing site...) mà không cần update app.
     */
    val websiteUrl: String
        get() = remoteConfig.getString(KEY_WEBSITE_URL)
            .takeIf { it.isNotBlank() }
            ?: DEFAULT_WEBSITE_URL

    /**
     * HTTPS Backend Proxy URL (GAS / Cloud Functions) for AI chat & Telegram feedback.
     * Falls back to BuildConfig.BACKEND_PROXY_URL when Remote Config is unset.
     */
    val backendProxyUrl: String
        get() = remoteConfig.getString(KEY_BACKEND_PROXY_URL)
            .trim()
            .takeIf { it.isNotBlank() }
            ?: BuildConfig.BACKEND_PROXY_URL.trim()
}

class RemoteAdConfigProvider @javax.inject.Inject constructor() : AdConfigProvider {
    override val configFlow: StateFlow<AdEffectiveConfig> =
        FirebaseRemoteConfigManager.adEffectiveConfigFlow

    override fun currentConfig(): AdEffectiveConfig =
        FirebaseRemoteConfigManager.currentAdEffectiveConfig
}
