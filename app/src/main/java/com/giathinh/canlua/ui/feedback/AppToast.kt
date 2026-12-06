package com.giathinh.canlua.ui.feedback

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.BottomBarVisibility
import com.giathinh.canlua.util.HapticUtil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Tracks whether an actionable Undo snackbar/toast is currently visible so fullscreen ads
 * never interrupt the user during a reversible action window.
 */
object UndoWindowTracker {
    private val _isUndoVisible = MutableStateFlow(false)
    val isUndoVisible: StateFlow<Boolean> = _isUndoVisible.asStateFlow()

    internal fun setUndoVisible(active: Boolean) {
        _isUndoVisible.value = active
    }
}

private const val TOAST_SUCCESS_MS = 2_200L
private const val TOAST_INFO_MS = 2_200L
private const val TOAST_WARNING_MS = 3_200L
private const val TOAST_ERROR_MS = 3_800L
private const val TOAST_ACTION_MIN_MS = 4_200L
private const val DISMISS_DRAG_THRESHOLD_DP = 72

internal fun toastDurationMs(variant: AppToastVariant, hasAction: Boolean): Long {
    val base = when (variant) {
        AppToastVariant.SUCCESS -> TOAST_SUCCESS_MS
        AppToastVariant.INFO -> TOAST_INFO_MS
        AppToastVariant.WARNING -> TOAST_WARNING_MS
        AppToastVariant.ERROR -> TOAST_ERROR_MS
    }
    return if (hasAction) maxOf(base, TOAST_ACTION_MIN_MS) else base
}

/**
 * AppToast — pill snackbar trong-app, thay thế `Toast.makeText` cũ.
 */
class AppToastController internal constructor(
    private val state: MutableState<AppToastMessage?>
) {
    fun show(message: AppToastMessage) {
        state.value = message
        UndoWindowTracker.setUndoVisible(
            message.isUndo && message.actionLabel != null && message.onAction != null
        )
    }

    fun dismiss() {
        state.value = null
        UndoWindowTracker.setUndoVisible(false)
    }

    fun success(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) = show(AppToastMessage(text, AppToastVariant.SUCCESS, actionLabel = actionLabel, onAction = onAction))

    fun undo(
        text: String,
        actionLabel: String,
        onAction: () -> Unit
    ) = show(
        AppToastMessage(
            text = text,
            variant = AppToastVariant.SUCCESS,
            actionLabel = actionLabel,
            onAction = onAction,
            isUndo = true
        )
    )

    fun info(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) = show(AppToastMessage(text, AppToastVariant.INFO, actionLabel = actionLabel, onAction = onAction))

    fun warning(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) = show(AppToastMessage(text, AppToastVariant.WARNING, actionLabel = actionLabel, onAction = onAction))

    fun error(
        text: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ) = show(AppToastMessage(text, AppToastVariant.ERROR, actionLabel = actionLabel, onAction = onAction))
}

enum class AppToastVariant { SUCCESS, INFO, WARNING, ERROR }

data class AppToastMessage(
    val text: String,
    val variant: AppToastVariant,
    /** Unique để LaunchedEffect re-trigger khi hiện lại cùng text. */
    val id: Long = System.nanoTime(),
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val isUndo: Boolean = false
)

val LocalAppToast = compositionLocalOf<AppToastController> {
    error("AppToastHost chưa được mount. Bọc app trong `AppToastHost { ... }` ở root.")
}

/**
 * Host bọc toàn bộ content app, lo việc render pill toast nổi đè lên trên.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppToastHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val state = remember { mutableStateOf<AppToastMessage?>(null) }
    val controller = remember { AppToastController(state) }
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val bottomBarShown by BottomBarVisibility.isShown.collectAsStateWithLifecycle()
    val isImeVisible = WindowInsets.isImeVisible

    val bottomPadding by animateDpAsState(
        targetValue = when {
            isImeVisible -> 12.dp
            bottomBarShown -> 88.dp
            else -> 20.dp
        },
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "toast_bottom_padding"
    )

    Box(modifier = modifier.fillMaxSize()) {
        androidx.compose.runtime.CompositionLocalProvider(LocalAppToast provides controller) {
            content()
        }

        val current = state.value
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose { UndoWindowTracker.setUndoVisible(false) }
        }
        LaunchedEffect(current?.id) {
            val undoActive = current != null &&
                current.isUndo &&
                current.actionLabel != null &&
                current.onAction != null
            UndoWindowTracker.setUndoVisible(undoActive)
            if (current != null) {
                triggerToastHaptic(context, current.variant)
                val durationMs = toastDurationMs(
                    variant = current.variant,
                    hasAction = current.actionLabel != null && current.onAction != null
                )
                delay(durationMs)
                if (state.value?.id == current.id) {
                    controller.dismiss()
                }
            }
        }

        AnimatedVisibility(
            visible = current != null,
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                slideInVertically(
                    animationSpec = tween(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedDecelerate),
                    initialOffsetY = { it / 2 }
                ) + fadeIn(animationSpec = tween(AppMotion.DURATION_SHORT_MS))
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                slideOutVertically(
                    animationSpec = tween(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingEmphasizedAccelerate),
                    targetOffsetY = { it / 2 }
                ) + fadeOut(animationSpec = tween(AppMotion.DURATION_MICRO_MS))
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(bottom = bottomPadding, start = 16.dp, end = 16.dp)
        ) {
            current?.let { message ->
                ToastPill(
                    message = message,
                    onDismiss = { controller.dismiss() }
                )
            }
        }
    }
}

@Composable
private fun ToastPill(message: AppToastMessage, onDismiss: () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { DISMISS_DRAG_THRESHOLD_DP.dp.toPx() }
    val offsetX = remember(message.id) { Animatable(0f) }

    val (icon, bg, fg) = when (message.variant) {
        AppToastVariant.SUCCESS -> Triple(Icons.Default.CheckCircle, AppColors.GreenPrimary, Color.White)
        AppToastVariant.INFO -> Triple(Icons.Default.Info, AppColors.Info, Color.White)
        AppToastVariant.WARNING -> Triple(Icons.Default.Warning, AppColors.GoldDark, Color.White)
        AppToastVariant.ERROR -> Triple(Icons.Default.Error, AppColors.Error, Color.White)
    }

    val a11yDismissLabel = stringResource(R.string.toast_dismiss_a11y, message.text)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = offsetX.value
                alpha = (1f - (abs(offsetX.value) / (dismissThresholdPx * 2.2f))).coerceIn(0.35f, 1f)
            }
            .shadow(elevation = 10.dp, shape = RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    scope.launch { offsetX.snapTo(offsetX.value + delta) }
                },
                onDragStopped = {
                    scope.launch {
                        if (abs(offsetX.value) >= dismissThresholdPx) {
                            onDismiss()
                        } else {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = AppMotion.interactiveSpring(reducedMotion)
                            )
                        }
                    }
                }
            )
            .semantics {
                role = Role.Button
                contentDescription = a11yDismissLabel
                liveRegion = LiveRegionMode.Polite
            }
            .clickable(onClick = onDismiss)
            .padding(start = 16.dp, end = if (message.actionLabel != null) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = message.text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.weight(1f)
        )
        val actionLabel = message.actionLabel
        val onAction = message.onAction
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = {
                    onAction()
                    onDismiss()
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = fg),
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = fg
                )
            }
        }
    }
}

private fun triggerToastHaptic(context: Context, variant: AppToastVariant) {
    when (variant) {
        AppToastVariant.SUCCESS -> HapticUtil.confirm(context)
        AppToastVariant.INFO -> HapticUtil.tick(context)
        AppToastVariant.WARNING -> HapticUtil.tick(context)
        AppToastVariant.ERROR -> HapticUtil.error(context)
    }
}

private operator fun <A, B, C> Triple<A, B, C>.component1() = first
private operator fun <A, B, C> Triple<A, B, C>.component2() = second
private operator fun <A, B, C> Triple<A, B, C>.component3() = third
