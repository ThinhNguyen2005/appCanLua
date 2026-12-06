package com.giathinh.canlua

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.animation.DecelerateInterpolator
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.giathinh.canlua.ads.AdConsentManager
import com.giathinh.canlua.ads.InterstitialAdManager
import com.giathinh.canlua.ads.LocalInterstitialAdManager
import com.giathinh.canlua.data.model.AppThemeMode
import com.giathinh.canlua.data.model.FontScale
import com.giathinh.canlua.ui.MainScreen
import com.giathinh.canlua.ui.feedback.AppToastHost
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.screen.AppSplashScreen
import com.giathinh.canlua.ui.screen.AuthScreen
import com.giathinh.canlua.ui.screen.ProfileSetupScreen
import com.giathinh.canlua.ui.theme.CanLuaTheme
import com.giathinh.canlua.ui.viewmodel.AuthUiState
import com.giathinh.canlua.ui.viewmodel.AuthViewModel
import com.giathinh.canlua.ui.viewmodel.InitViewModel
import com.giathinh.canlua.ui.viewmodel.SettingsViewModel
import com.giathinh.canlua.util.LocaleUtil
import com.giathinh.canlua.util.PerformanceTracker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

private const val ROOT_ROUTE_SPLASH = "splash"
private const val ROOT_ROUTE_LOGIN = "login"
private const val ROOT_ROUTE_PROFILE_SETUP = "profile_setup"
private const val ROOT_ROUTE_MAIN = "main"
private const val ROOT_ROUTE_MAIN_PATTERN = "main?cardId={cardId}"
private const val KEY_PENDING_DEEPLINK = "pending_deeplink_card_id"
private const val ROOT_ENTER_DURATION_MS = 220
private const val ROOT_EXIT_DURATION_MS = 160
private const val ROOT_ENTER_INITIAL_SCALE = 0.97f
private const val SPLASH_EXIT_DURATION_MS = 200L

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private lateinit var initViewModel: InitViewModel
    private lateinit var authViewModel: AuthViewModel
    private val pendingDeeplinkCardId = MutableStateFlow<String?>(null)
    private val hasReportedFullyDrawn = AtomicBoolean(false)

    @Inject
    lateinit var adConsentManager: AdConsentManager

    @Inject
    lateinit var interstitialAdManager: InterstitialAdManager

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        pendingDeeplinkCardId.value = if (savedInstanceState == null) {
            extractShareCardId(intent)
        } else {
            savedInstanceState.getString(KEY_PENDING_DEEPLINK)
        }

        initViewModel = ViewModelProvider(this)[InitViewModel::class.java]
        authViewModel = ViewModelProvider(this)[AuthViewModel::class.java]

        // Giữ Native Splash cho đến khi cả Room DB lẫn trạng thái Profile (nếu đã login) xác định xong.
        splashScreen.setKeepOnScreenCondition {
            val dataReady = initViewModel.isDataReady.value
            val authState = authViewModel.uiState.value
            val authReady = !authState.isSignedIn || authState.needsProfileSetup != null
            !(dataReady && authReady)
        }

        val wasRestored = savedInstanceState != null
        splashScreen.setOnExitAnimationListener { provider ->
            val reducedMotion = runCatching {
                Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }.getOrDefault(false)
            if (wasRestored || reducedMotion) {
                provider.remove()
                return@setOnExitAnimationListener
            }
            val started = runCatching {
                val fadeOut = ObjectAnimator.ofFloat(provider.view, android.view.View.ALPHA, 1f, 0f)
                val animators = mutableListOf<Animator>(fadeOut)
                runCatching { provider.iconView }.getOrNull()?.let { icon ->
                    animators.add(ObjectAnimator.ofFloat(icon, android.view.View.SCALE_X, 1f, 1.05f))
                    animators.add(ObjectAnimator.ofFloat(icon, android.view.View.SCALE_Y, 1f, 1.05f))
                }
                AnimatorSet().apply {
                    playTogether(animators)
                    duration = SPLASH_EXIT_DURATION_MS
                    interpolator = DecelerateInterpolator()
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) = provider.remove()
                        override fun onAnimationCancel(animation: Animator) = provider.remove()
                    })
                    start()
                }
            }.isSuccess
            if (!started) provider.remove()
        }

        enableEdgeToEdge()
        PerformanceTracker.setActivity(this)
        adConsentManager.gatherConsent(this)
        interstitialAdManager.startObserving()

        setContent {
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val fontScale by settingsViewModel.fontScale.collectAsStateWithLifecycle(FontScale.NORMAL)
            val appThemeMode by settingsViewModel.appThemeMode.collectAsStateWithLifecycle(AppThemeMode.AUTO)
            val language by settingsViewModel.language.collectAsStateWithLifecycle()
            val authState by authViewModel.uiState.collectAsStateWithLifecycle()
            val isGuestMode by settingsViewModel.isGuestMode.collectAsStateWithLifecycle()
            val isDataReady by initViewModel.isDataReady.collectAsStateWithLifecycle()
            val pendingCardId by pendingDeeplinkCardId.collectAsStateWithLifecycle()
            val isFullyReady = isDataReady && (!authState.isSignedIn || authState.needsProfileSetup != null)

            LaunchedEffect(isFullyReady) {
                if (isFullyReady && hasReportedFullyDrawn.compareAndSet(false, true)) {
                    runCatching { reportFullyDrawn() }
                }
            }

            LaunchedEffect(language) {
                LocaleUtil.applyLanguage(this@MainActivity, language)
            }

            CanLuaTheme(appThemeMode = appThemeMode, fontScale = fontScale) {
                CompositionLocalProvider(
                    LocalInterstitialAdManager provides interstitialAdManager
                ) {
                    AppToastHost {
                        CanLuaRootNavHost(
                            authState = authState,
                            isGuestMode = isGuestMode,
                            isDataReady = isDataReady,
                            pendingCardId = pendingCardId,
                            onConsumeDeeplink = { pendingDeeplinkCardId.value = null },
                            onSkipLogin = { settingsViewModel.setGuestMode(true) },
                            onCompleteProfile = { authViewModel.markProfileCompleted() }
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_DEEPLINK, pendingDeeplinkCardId.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractShareCardId(intent)?.let { cardId ->
            pendingDeeplinkCardId.value = cardId
        }
    }

    override fun onStart() {
        super.onStart()
        com.giathinh.canlua.util.PremiumState.refreshDailyQuotasIfNeeded(this)
        interstitialAdManager.onAppForegrounded()
    }

    override fun onStop() {
        interstitialAdManager.onAppBackgrounded()
        super.onStop()
    }

    override fun onDestroy() {
        PerformanceTracker.clearActivity()
        super.onDestroy()
    }

    private fun extractShareCardId(intent: Intent?): String? {
        val segments = intent?.data?.pathSegments ?: return null
        if (segments.size != 2 || segments[0] != "share") return null
        return segments[1].takeIf { it.toLongOrNull() != null }
    }
}

private fun resolveRootTarget(
    isGuestMode: Boolean,
    isSignedIn: Boolean,
    needsProfileSetup: Boolean?,
    isDataReady: Boolean
): String? = when {
    isGuestMode -> ROOT_ROUTE_MAIN
    !isSignedIn -> ROOT_ROUTE_LOGIN
    needsProfileSetup == null || !isDataReady -> null
    needsProfileSetup -> ROOT_ROUTE_PROFILE_SETUP
    else -> ROOT_ROUTE_MAIN
}

private fun computeInitialRootDestination(
    authState: AuthUiState,
    isGuestMode: Boolean,
    isDataReady: Boolean
): String = when {
    isGuestMode -> ROOT_ROUTE_MAIN_PATTERN
    !authState.isSignedIn -> ROOT_ROUTE_LOGIN
    authState.needsProfileSetup == null || !isDataReady -> ROOT_ROUTE_SPLASH
    authState.needsProfileSetup == true -> ROOT_ROUTE_PROFILE_SETUP
    else -> ROOT_ROUTE_MAIN_PATTERN
}

private fun rootEnterTransition(reducedMotion: Boolean): EnterTransition =
    if (reducedMotion) {
        EnterTransition.None
    } else {
        fadeIn(
            animationSpec = tween(ROOT_ENTER_DURATION_MS, easing = AppMotion.EasingEmphasizedDecelerate)
        ) + scaleIn(
            initialScale = ROOT_ENTER_INITIAL_SCALE,
            animationSpec = tween(ROOT_ENTER_DURATION_MS, easing = AppMotion.EasingEmphasizedDecelerate)
        )
    }

private fun rootPopEnterTransition(reducedMotion: Boolean): EnterTransition =
    if (reducedMotion) {
        EnterTransition.None
    } else {
        fadeIn(animationSpec = tween(ROOT_ENTER_DURATION_MS, easing = AppMotion.EasingEmphasizedDecelerate))
    }

private fun rootExitTransition(reducedMotion: Boolean): ExitTransition =
    if (reducedMotion) {
        ExitTransition.None
    } else {
        fadeOut(animationSpec = tween(ROOT_EXIT_DURATION_MS, easing = AppMotion.EasingStandard))
    }

@Composable
private fun CanLuaRootNavHost(
    authState: AuthUiState,
    isGuestMode: Boolean,
    isDataReady: Boolean,
    pendingCardId: String?,
    onConsumeDeeplink: () -> Unit,
    onSkipLogin: () -> Unit,
    onCompleteProfile: () -> Unit
) {
    val rootNavController = rememberNavController()
    val latestOnConsumeDeeplink by rememberUpdatedState(onConsumeDeeplink)
    var isInitialNav by remember { mutableStateOf(true) }

    // Cố định startDestination lần đầu tiên để NavHost KHÔNG bị dựng lại và không mất Deeplink
    val initialDestination = remember {
        computeInitialRootDestination(
            authState = authState,
            isGuestMode = isGuestMode,
            isDataReady = isDataReady
        )
    }

    LaunchedEffect(
        authState.isSignedIn,
        authState.needsProfileSetup,
        isDataReady,
        isGuestMode,
        pendingCardId
    ) {
        val currentRoute = rootNavController.currentDestination?.route
        val targetBase = resolveRootTarget(
            isGuestMode = isGuestMode,
            isSignedIn = authState.isSignedIn,
            needsProfileSetup = authState.needsProfileSetup,
            isDataReady = isDataReady
        ) ?: return@LaunchedEffect

        val isTargetMain = targetBase == ROOT_ROUTE_MAIN
        val isCurrentMain = currentRoute?.startsWith(ROOT_ROUTE_MAIN) == true
        val activeCardId = pendingCardId

        if (isTargetMain && activeCardId != null) {
            val currentCardArg = rootNavController.currentBackStackEntry
                ?.arguments?.getString("cardId")
            val alreadyHandledColdStart = isInitialNav && isCurrentMain && currentCardArg == activeCardId
            if (!alreadyHandledColdStart) {
                rootNavController.navigate("$ROOT_ROUTE_MAIN?cardId=$activeCardId") {
                    if (!isCurrentMain) {
                        popUpTo(rootNavController.graph.id) { inclusive = true }
                    }
                    launchSingleTop = true
                }
            }
            latestOnConsumeDeeplink()
        } else if (currentRoute != targetBase && !(isTargetMain && isCurrentMain)) {
            rootNavController.navigate(targetBase) {
                popUpTo(rootNavController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
        isInitialNav = false
    }

    val reducedMotion = LocalReducedMotion.current
    NavHost(
        navController = rootNavController,
        startDestination = initialDestination,
        enterTransition = { rootEnterTransition(reducedMotion) },
        exitTransition = { rootExitTransition(reducedMotion) },
        popEnterTransition = { rootPopEnterTransition(reducedMotion) },
        popExitTransition = { rootExitTransition(reducedMotion) }
    ) {
        composable(ROOT_ROUTE_SPLASH) {
            AppSplashScreen()
        }

        composable(ROOT_ROUTE_LOGIN) {
            AuthScreen(
                onSuccess = { /* Điều hướng tự động qua LaunchedEffect */ },
                onSkipLogin = onSkipLogin
            )
        }

        composable(ROOT_ROUTE_PROFILE_SETUP) {
            ProfileSetupScreen(
                navController = rootNavController,
                onComplete = onCompleteProfile
            )
        }

        composable(
            route = ROOT_ROUTE_MAIN_PATTERN,
            arguments = listOf(
                navArgument("cardId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            ),
            deepLinks = listOf(
                navDeepLink { uriPattern = "https://canluavn.web.app/share/{cardId}" },
                navDeepLink { uriPattern = "https://canluavn.firebaseapp.com/share/{cardId}" }
            )
        ) { backStackEntry ->
            val cardId = backStackEntry.arguments?.getString("cardId")
                ?.takeIf { it.toLongOrNull() != null }
            MainScreen(deeplinkCardId = cardId)
        }
    }
}