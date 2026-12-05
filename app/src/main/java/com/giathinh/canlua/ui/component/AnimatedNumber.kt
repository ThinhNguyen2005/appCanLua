package com.giathinh.canlua.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion

/**
 * Animated number with vertical slide transition.
 * Increasing values slide up from below; decreasing values slide down from above.
 */
@Composable
fun AnimatedNumber(
    value: Double,
    formatter: (Double) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) {
        Text(
            text = formatter(value),
            modifier = modifier,
            style = style,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
        return
    }
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        transitionSpec = {
            if (targetState == initialState) {
                EnterTransition.None.togetherWith(ExitTransition.None)
            } else {
                val goingUp = targetState > initialState
                val specInt = tween<IntOffset>(
                    durationMillis = AppMotion.DURATION_SHORT_MS,
                    easing = AppMotion.EasingStandard
                )
                val specAlpha = tween<Float>(
                    durationMillis = AppMotion.DURATION_SHORT_MS,
                    easing = AppMotion.EasingStandard
                )
                val enter = slideInVertically(animationSpec = specInt) { height ->
                    if (goingUp) height else -height
                } + fadeIn(animationSpec = specAlpha)
                val exit = slideOutVertically(animationSpec = specInt) { height ->
                    if (goingUp) -height else height
                } + fadeOut(animationSpec = specAlpha)
                enter.togetherWith(exit).using(SizeTransform(clip = false))
            }
        },
        label = "animated_number",
    ) { current ->
        Text(
            text = formatter(current),
            style = style,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}

/**
 * Int variant — for counters like "X bao".
 */
@Composable
fun AnimatedNumber(
    value: Int,
    formatter: (Int) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val reducedMotion = LocalReducedMotion.current
    if (reducedMotion) {
        Text(
            text = formatter(value),
            modifier = modifier,
            style = style,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
        return
    }
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        transitionSpec = {
            if (targetState == initialState) {
                EnterTransition.None.togetherWith(ExitTransition.None)
            } else {
                val goingUp = targetState > initialState
                val specInt = tween<IntOffset>(
                    durationMillis = AppMotion.DURATION_SHORT_MS,
                    easing = AppMotion.EasingStandard
                )
                val specAlpha = tween<Float>(
                    durationMillis = AppMotion.DURATION_SHORT_MS,
                    easing = AppMotion.EasingStandard
                )
                val enter = slideInVertically(animationSpec = specInt) { height ->
                    if (goingUp) height else -height
                } + fadeIn(animationSpec = specAlpha)
                val exit = slideOutVertically(animationSpec = specInt) { height ->
                    if (goingUp) -height else height
                } + fadeOut(animationSpec = specAlpha)
                enter.togetherWith(exit).using(SizeTransform(clip = false))
            }
        },
        label = "animated_number_int",
    ) { current ->
        Text(
            text = formatter(current),
            style = style,
            color = color,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}
