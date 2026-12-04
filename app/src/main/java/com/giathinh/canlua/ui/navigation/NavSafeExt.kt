package com.giathinh.canlua.ui.navigation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController

/**
 * Navigates to [route] safely, ignoring rapid duplicate taps or clicks triggered
 * while a transition/back pop has already moved the current entry out of RESUMED.
 */
fun NavController.navigateSingleTop(route: String) {
    val currentState = currentBackStackEntry?.lifecycle?.currentState
    if (currentState != null && !currentState.isAtLeast(Lifecycle.State.RESUMED)) return
    if (currentDestination?.route == route) return
    navigate(route) {
        launchSingleTop = true
    }
}

/**
 * Pops the back stack only when the active entry is still RESUMED so rapid double-taps
 * on Back buttons do not pop two screens at once.
 */
fun NavController.safePopBackStack(): Boolean {
    val currentState = currentBackStackEntry?.lifecycle?.currentState
    if (currentState != null && !currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
    return navigateUp()
}
