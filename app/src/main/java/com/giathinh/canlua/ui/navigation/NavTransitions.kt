package com.giathinh.canlua.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import com.giathinh.canlua.ui.motion.AppMotion

private const val TAB_FADE_IN_MS = 180
private const val TAB_FADE_OUT_MS = 120
private const val TAB_NUDGE_DIVISOR = 14

private const val DRILL_SLIDE_DIVISOR = 4
private const val DRILL_PARALLAX_DIVISOR = 12
private const val DRILL_EXIT_SCALE = 0.97f
private const val DRILL_POP_EXIT_SCALE = 0.94f

private const val UTILITY_DURATION_MS = 210
private const val UTILITY_SLIDE_DIVISOR = 10

private val UTILITY_ROUTES = setOf("premium", "feedback")

private val TAB_ORDER: List<String> = listOf(
    BottomNavItem.SCALE.route,
    BottomNavItem.MARKET.route,
    BottomNavItem.AI_CHAT.route,
    BottomNavItem.TRADER_MAP.route,
    BottomNavItem.ACCOUNT.route,
    BottomNavItem.TRADER_PROFILE.route
)

private enum class NavTransitionCategory {
    TAB_SWITCH,
    UTILITY_VERTICAL,
    DRILL_DOWN
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.classifyTransition(): NavTransitionCategory {
    val fromRoute = initialState.destination.route
    val toRoute = targetState.destination.route
    val bothTabs = TAB_ORDER.contains(fromRoute) && TAB_ORDER.contains(toRoute)
    return when {
        bothTabs -> NavTransitionCategory.TAB_SWITCH
        fromRoute in UTILITY_ROUTES || toRoute in UTILITY_ROUTES -> NavTransitionCategory.UTILITY_VERTICAL
        else -> NavTransitionCategory.DRILL_DOWN
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabDirection(): Int {
    val fromIdx = TAB_ORDER.indexOf(initialState.destination.route)
    val toIdx = TAB_ORDER.indexOf(targetState.destination.route)
    if (fromIdx < 0 || toIdx < 0) return 0
    return when {
        toIdx > fromIdx -> 1
        toIdx < fromIdx -> -1
        else -> 0
    }
}

private fun tabEnter(dir: Int): EnterTransition {
    val sign = if (dir >= 0) 1 else -1
    return fadeIn(
        animationSpec = tween(TAB_FADE_IN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    ) + slideInHorizontally(
        initialOffsetX = { width -> sign * (width / TAB_NUDGE_DIVISOR) },
        animationSpec = tween<IntOffset>(TAB_FADE_IN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    )
}

private fun tabExit(dir: Int): ExitTransition {
    val sign = if (dir >= 0) -1 else 1
    return fadeOut(
        animationSpec = tween(TAB_FADE_OUT_MS, easing = AppMotion.EasingStandard)
    ) + slideOutHorizontally(
        targetOffsetX = { width -> sign * (width / TAB_NUDGE_DIVISOR) },
        animationSpec = tween<IntOffset>(TAB_FADE_OUT_MS, easing = AppMotion.EasingStandard)
    )
}

private fun drillEnterForward(): EnterTransition =
    fadeIn(
        animationSpec = tween(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    ) + slideInHorizontally(
        initialOffsetX = { width -> width / DRILL_SLIDE_DIVISOR },
        animationSpec = tween<IntOffset>(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    )

private fun drillExitForward(): ExitTransition =
    fadeOut(
        animationSpec = tween(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingStandard)
    ) + slideOutHorizontally(
        targetOffsetX = { width -> -(width / DRILL_PARALLAX_DIVISOR) },
        animationSpec = tween<IntOffset>(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingStandard)
    ) + scaleOut(
        targetScale = DRILL_EXIT_SCALE,
        animationSpec = tween(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingStandard)
    )

private fun drillPopEnter(): EnterTransition =
    fadeIn(
        animationSpec = tween(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    ) + slideInHorizontally(
        initialOffsetX = { width -> -(width / DRILL_PARALLAX_DIVISOR) },
        animationSpec = tween<IntOffset>(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    ) + scaleIn(
        initialScale = DRILL_EXIT_SCALE,
        animationSpec = tween(AppMotion.DURATION_SCREEN_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    )

private fun drillPopExit(): ExitTransition =
    fadeOut(
        animationSpec = tween(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedAccelerate)
    ) + slideOutHorizontally(
        targetOffsetX = { width -> width / DRILL_SLIDE_DIVISOR },
        animationSpec = tween<IntOffset>(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedAccelerate)
    ) + scaleOut(
        targetScale = DRILL_POP_EXIT_SCALE,
        animationSpec = tween(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedAccelerate)
    )

private fun utilityEnterForward(): EnterTransition =
    fadeIn(
        animationSpec = tween(UTILITY_DURATION_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    ) + slideInVertically(
        initialOffsetY = { height -> height / UTILITY_SLIDE_DIVISOR },
        animationSpec = tween<IntOffset>(UTILITY_DURATION_MS, easing = AppMotion.EasingEmphasizedDecelerate)
    )

private fun utilityExitForward(): ExitTransition =
    fadeOut(animationSpec = tween(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingStandard))

private fun utilityPopEnter(): EnterTransition =
    fadeIn(animationSpec = tween(AppMotion.DURATION_MEDIUM_MS, easing = AppMotion.EasingEmphasizedDecelerate))

private fun utilityPopExit(): ExitTransition =
    fadeOut(
        animationSpec = tween(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingEmphasizedAccelerate)
    ) + slideOutVertically(
        targetOffsetY = { height -> height / UTILITY_SLIDE_DIVISOR },
        animationSpec = tween<IntOffset>(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingEmphasizedAccelerate)
    )

fun appEnterTransition(
    reducedMotion: Boolean
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (reducedMotion) {
        EnterTransition.None
    } else {
        when (classifyTransition()) {
            NavTransitionCategory.TAB_SWITCH -> tabEnter(tabDirection())
            NavTransitionCategory.UTILITY_VERTICAL -> utilityEnterForward()
            NavTransitionCategory.DRILL_DOWN -> drillEnterForward()
        }
    }
}

fun appExitTransition(
    reducedMotion: Boolean
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (reducedMotion) {
        ExitTransition.None
    } else {
        when (classifyTransition()) {
            NavTransitionCategory.TAB_SWITCH -> tabExit(tabDirection())
            NavTransitionCategory.UTILITY_VERTICAL -> utilityExitForward()
            NavTransitionCategory.DRILL_DOWN -> drillExitForward()
        }
    }
}

fun appPopEnterTransition(
    reducedMotion: Boolean
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    if (reducedMotion) {
        EnterTransition.None
    } else {
        when (classifyTransition()) {
            NavTransitionCategory.TAB_SWITCH -> tabEnter(tabDirection())
            NavTransitionCategory.UTILITY_VERTICAL -> utilityPopEnter()
            NavTransitionCategory.DRILL_DOWN -> drillPopEnter()
        }
    }
}

fun appPopExitTransition(
    reducedMotion: Boolean
): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    if (reducedMotion) {
        ExitTransition.None
    } else {
        when (classifyTransition()) {
            NavTransitionCategory.TAB_SWITCH -> tabExit(tabDirection())
            NavTransitionCategory.UTILITY_VERTICAL -> utilityPopExit()
            NavTransitionCategory.DRILL_DOWN -> drillPopExit()
        }
    }
}

val FadeScaleEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
    appEnterTransition(reducedMotion = false)

val FadeScaleExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
    appExitTransition(reducedMotion = false)

val FadeScalePopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
    appPopEnterTransition(reducedMotion = false)

val FadeScalePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
    appPopExitTransition(reducedMotion = false)
