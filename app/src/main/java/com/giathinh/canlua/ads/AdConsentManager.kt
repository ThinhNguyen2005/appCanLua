package com.giathinh.canlua.ads

import android.app.Activity
import android.content.Context
import com.giathinh.canlua.BuildConfig
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Trạng thái khởi tạo Mobile Ads Next-Gen SDK — phân biệt rõ 3 pha để
 * UI/loader chỉ tải quảng cáo khi SDK thật sự sẵn sàng.
 */
sealed interface MobileAdsSdkState {
    data object NotInitialized : MobileAdsSdkState
    data object Initializing : MobileAdsSdkState
    data object Ready : MobileAdsSdkState
}

/**
 * Điểm trừu tượng hóa trạng thái consent/SDK để test logic production
 * (NativeAdLoaderManager) mà không dựng thêm framework.
 */
interface ConsentProvider {
    val canRequestAds: StateFlow<Boolean>
    val isPrivacyOptionsRequired: StateFlow<Boolean>
    val sdkState: StateFlow<MobileAdsSdkState>
    val adUnitId: String
    val interstitialAdUnitId: String
        get() = ""

    fun initializeMobileAds()
    fun showPrivacyOptionsForm(activity: Activity, onDismissed: ((FormError?) -> Unit)? = null)
}

internal data class MobileAdsInitTiming(
    val pollIntervalMs: Long = INIT_POLL_INTERVAL_MS,
    val maxPollAttempts: Int = MAX_INIT_POLL_ATTEMPTS,
    val retryBackoffMs: Long = INIT_RETRY_BACKOFF_MS,
    val maxRetries: Int = MAX_INIT_RETRIES,
) {
    companion object {
        const val INIT_POLL_INTERVAL_MS = 250L
        const val MAX_INIT_POLL_ATTEMPTS = 12
        const val INIT_RETRY_BACKOFF_MS = 1_000L
        const val MAX_INIT_RETRIES = 2
    }
}

internal interface MobileAdsInitDriver {
    fun isInitialized(): Boolean
    fun initialize(onComplete: (String) -> Unit)
    fun logInfo(message: String) = Unit
    fun logWarn(message: String) = Unit
    fun logError(message: String, error: Throwable) = Unit
}

/**
 * Coordinates GMA Next-Gen SDK initialization. Some devices fire the init callback while the
 * internal core adapter is still in `INITIALIZING`; this coordinator polls briefly for completion
 * and retries before resetting back to [MobileAdsSdkState.NotInitialized].
 */
internal class MobileAdsInitCoordinator(
    private val scope: CoroutineScope,
    private val sdkState: MutableStateFlow<MobileAdsSdkState>,
    private val driver: MobileAdsInitDriver,
    private val timing: MobileAdsInitTiming = MobileAdsInitTiming(),
) {
    private val initRequested = AtomicBoolean(false)

    fun ensureInitialized() {
        if (sdkState.value is MobileAdsSdkState.Ready || !initRequested.compareAndSet(false, true)) return
        sdkState.value = MobileAdsSdkState.Initializing
        driver.logInfo("Initializing Google Mobile Ads Next-Gen SDK...")
        scope.launch {
            runInitSequence()
        }
    }

    private suspend fun runInitSequence() {
        var ready = false
        try {
            for (attempt in 0..timing.maxRetries) {
                val callbackDetail = awaitSdkCallback()
                ready = driver.isInitialized() || waitForAdapterCompletion()
                if (ready) break

                driver.logWarn("MobileAds init attempt ${attempt + 1} incomplete: $callbackDetail")
                if (attempt < timing.maxRetries) {
                    delay(timing.retryBackoffMs)
                }
            }
            if (ready) {
                sdkState.value = MobileAdsSdkState.Ready
                driver.logInfo("Google Mobile Ads initialized successfully.")
            } else {
                sdkState.value = MobileAdsSdkState.NotInitialized
                initRequested.set(false)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            driver.logError("Error initializing MobileAds", e)
            sdkState.value = MobileAdsSdkState.NotInitialized
            initRequested.set(false)
        }
    }

    private suspend fun awaitSdkCallback(): String {
        val callbackReceived = CompletableDeferred<String>()
        driver.initialize { summary ->
            callbackReceived.complete(summary)
        }
        return callbackReceived.await()
    }

    private suspend fun waitForAdapterCompletion(): Boolean {
        repeat(timing.maxPollAttempts) {
            delay(timing.pollIntervalMs)
            if (driver.isInitialized()) return true
        }
        return false
    }
}

/**
 * Quản lý sự đồng thuận quyền riêng tư (UMP - User Messaging Platform)
 * và khởi tạo Google Mobile Ads (GMA) Next-Gen SDK.
 *
 * Đảm bảo:
 *  - Luôn kiểm tra consent trước khi request quảng cáo (luồng UMP chính thức:
 *    requestConsentInfoUpdate -> loadAndShowConsentFormIfRequired -> showPrivacyOptionsForm).
 *  - Chỉ đánh dấu Ready khi MobileAds.isInitialized thật sự true (kể cả khi callback
 *    trên cold start nổ lúc adapter lõi còn INITIALIZING).
 *  - App ID nhất quán: cùng một giá trị BuildConfig.ADMOB_APP_ID được truyền vào
 *    MobileAds.initialize và manifest placeholder APPLICATION_ID.
 *  - Debug dùng test ID chính thức của Google; release lấy ID thật từ local.properties
 *    (build release fail nếu thiếu/placeholder/test ID — xem checkAdmobReleaseIds).
 *  - Không giữ Activity: chỉ nhận Activity tại thời điểm gọi API form, lưu applicationContext.
 */
@Singleton
class AdConsentManager @Inject constructor(
    @ApplicationContext private val appContext: Context,
) : ConsentProvider {

    companion object {
        private const val TAG = "AdConsentManager"
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val canRequestAds = MutableStateFlow(false)
    override val isPrivacyOptionsRequired = MutableStateFlow(false)
    override val sdkState = MutableStateFlow<MobileAdsSdkState>(MobileAdsSdkState.NotInitialized)

    private var consentInformation: ConsentInformation? = null
    private val consentRequestInFlight = AtomicBoolean(false)

    private val initCoordinator = MobileAdsInitCoordinator(
        scope = appScope,
        sdkState = sdkState,
        driver = object : MobileAdsInitDriver {
            override fun isInitialized(): Boolean = MobileAds.isInitialized

            override fun initialize(onComplete: (String) -> Unit) {
                val initConfig = InitializationConfig.Builder(BuildConfig.ADMOB_APP_ID).build()
                MobileAds.initialize(appContext, initConfig) { status ->
                    onComplete(status.adapterStatusMap.toString())
                }
            }

            override fun logInfo(message: String) {
                android.util.Log.i(TAG, message)
            }

            override fun logWarn(message: String) {
                android.util.Log.w(TAG, message)
            }

            override fun logError(message: String, error: Throwable) {
                android.util.Log.e(TAG, message, error)
            }
        },
    )

    /** Test ID chính thức của Google cho debug; release override bằng ID thật (BuildConfig). */
    override val adUnitId: String =
        if (BuildConfig.DEBUG) "ca-app-pub-3940256099942544/2247696110" else BuildConfig.ADMOB_NATIVE_UNIT_ID

    override val interstitialAdUnitId: String =
        if (BuildConfig.DEBUG) "ca-app-pub-3940256099942544/1033173712" else BuildConfig.ADMOB_INTERSTITIAL_UNIT_ID

    /**
     * Thu thập sự đồng thuận UMP và khởi tạo MobileAds nếu được phép.
     * Gọi trong Activity.onCreate() (thường là MainActivity).
     */
    fun gatherConsent(activity: Activity, onConsentCompleted: ((Boolean) -> Unit)? = null) {
        val info = UserMessagingPlatform.getConsentInformation(activity).also { consentInformation = it }

        // Kiểm tra ngay trạng thái hiện tại (nếu phiên trước đã có consent)
        if (info.canRequestAds()) {
            canRequestAds.value = true
            initializeMobileAds()
        }

        if (!consentRequestInFlight.compareAndSet(false, true)) return

        val params = ConsentRequestParameters.Builder().build()

        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    consentRequestInFlight.set(false)
                    if (formError != null) {
                        android.util.Log.w(TAG, "Consent form error: [${formError.errorCode}] ${formError.message}")
                    }
                    updateConsentState(info)
                    onConsentCompleted?.invoke(info.canRequestAds())
                }
            },
            { requestConsentError ->
                consentRequestInFlight.set(false)
                android.util.Log.w(TAG, "Consent request error: [${requestConsentError.errorCode}] ${requestConsentError.message}")
                // Theo mẫu chính thức của Google: vẫn dùng consent của phiên trước nếu có.
                updateConsentState(info)
                onConsentCompleted?.invoke(info.canRequestAds())
            }
        )
    }

    private fun updateConsentState(info: ConsentInformation) {
        val canRequest = info.canRequestAds()
        canRequestAds.value = canRequest
        // UMP không cung cấp listener trạng thái consent; đọc trực tiếp sau mỗi lần
        // cập nhật thông tin consent / đóng form privacy options.
        val isRequired = info.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        isPrivacyOptionsRequired.value = isRequired
        android.util.Log.i(TAG, "Consent updated: canRequestAds = $canRequest, isPrivacyOptionsRequired = $isRequired")

        if (canRequest) {
            initializeMobileAds()
        }
    }

    /**
     * Khởi tạo Google Mobile Ads Next-Gen SDK — tối đa MỘT lần khởi tạo đang chạy.
     * Native Validator được giữ NGUYÊN trạng thái bật mặc định (không gọi setNativeValidatorDisabled()).
     */
    override fun initializeMobileAds() {
        initCoordinator.ensureInitialized()
    }

    /**
     * Mở form Tùy chọn quyền riêng tư (Privacy Options) khi người dùng yêu cầu từ Cài đặt.
     * UMP trả về cùng một thể singleton ConsentInformation cho một context, nên reuse
     * thể đã lưu thay vì gọi lại getConsentInformation.
     */
    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: ((FormError?) -> Unit)?) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            (consentInformation ?: UserMessagingPlatform.getConsentInformation(activity.applicationContext))
                ?.let { updateConsentState(it) }
            onDismissed?.invoke(formError)
        }
    }
}
