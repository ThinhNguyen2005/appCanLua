package com.giathinh.canlua.ui.util

import androidx.compose.runtime.Composable

/**
 * Retained as a no-op compatibility stub; throttling display refresh rate is disabled
 * so device frame pacing remains native and unmasked.
 */
@Deprecated("Do not force display refresh rate to mask render performance.")
@Composable
fun RequestLowRefreshRate(@Suppress("UNUSED_PARAMETER") targetHz: Float = 60f) = Unit