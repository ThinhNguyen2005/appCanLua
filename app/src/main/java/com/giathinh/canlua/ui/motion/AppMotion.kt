package com.giathinh.canlua.ui.motion

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import kotlinx.coroutines.delay

/**
 * Provides system reduced-motion state (`ANIMATOR_DURATION_SCALE == 0f`) across the UI tree.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Shared motion tokens ("Tactile Field Scale" — crisp, low-overshoot, field-ready).
 */
object AppMotion {
    const val DURATION_MICRO_MS = 120
    const val DURATION_COMPONENT_MS = 175
    const val DURATION_SHORT_MS = 175
    const val DURATION_MEDIUM_MS = 200
    const val DURATION_SCREEN_MS = 220
    const val DURATION_EMPHASIS_MS = 300
    const val LOADING_INDICATOR_DELAY_MS = 170L

    val EasingStandard: Easing = FastOutSlowInEasing
    val EasingEmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EasingEmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    fun <T> interactiveSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium)

    fun <T> spatialSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    fun <T> gentleSpring(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessLow)

    fun <T> standardTween(
        durationMillis: Int = DURATION_MEDIUM_MS,
        reducedMotion: Boolean = false
    ): FiniteAnimationSpec<T> =
        if (reducedMotion) snap()
        else tween(durationMillis = durationMillis, easing = EasingStandard)
}

/**
 * Observes `Settings.Global.ANIMATOR_DURATION_SCALE` so disabling animations in Android
 * developer/accessibility settings immediately turns off decorative/continuous motion.
 */
@Composable
fun rememberIsReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    val contentResolver = context.contentResolver

    fun readReduced(): Boolean = runCatching {
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    var reduced by remember { mutableStateOf(readReduced()) }

    DisposableEffect(contentResolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReduced()
            }
        }
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        runCatching {
            contentResolver.registerContentObserver(uri, false, observer)
        }
        onDispose {
            runCatching { contentResolver.unregisterContentObserver(observer) }
        }
    }

    return reduced
}

/**
 * Draw-phase subtle press feedback (`graphicsLayer` only — zero relayout).
 * Respects [LocalReducedMotion] and [enabled].
 */
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.98f
): Modifier {
    val reducedMotion = LocalReducedMotion.current
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed && !reducedMotion) pressedScale else 1f,
        animationSpec = AppMotion.interactiveSpring(reducedMotion),
        label = "press_scale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Delays showing a loading indicator by [delayMillis] (150-200ms) to avoid brief flicker
 * while returning `false` immediately once [isLoading] becomes `false`.
 */
@Composable
fun rememberDelayedLoading(
    isLoading: Boolean,
    delayMillis: Long = AppMotion.LOADING_INDICATOR_DELAY_MS
): Boolean {
    var showIndicator by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading, delayMillis) {
        if (!isLoading) {
            showIndicator = false
        } else {
            if (delayMillis > 0L) delay(delayMillis)
            showIndicator = true
        }
    }
    return isLoading && showIndicator
}
