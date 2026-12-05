package com.giathinh.canlua.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PerformanceTrackerTest {

    @Test
    fun `sanitizeRouteName normalizes dynamic detail routes to match TrackScreenRender`() {
        assertEquals("card_detail", PerformanceTracker.sanitizeRouteName("card_detail/{cardId}"))
        assertEquals("card_detail", PerformanceTracker.sanitizeRouteName("card_detail"))
        assertEquals("weight_input", PerformanceTracker.sanitizeRouteName("weight_input/{cardId}"))
        assertEquals("weight_input", PerformanceTracker.sanitizeRouteName("weight_input"))
    }

    @Test
    fun `sanitizeRouteName maps profile screens consistently to account`() {
        assertEquals("account", PerformanceTracker.sanitizeRouteName("account"))
        assertEquals("account", PerformanceTracker.sanitizeRouteName("farmer_profile"))
        assertEquals("account", PerformanceTracker.sanitizeRouteName("trader_profile"))
    }

    @Test
    fun `sanitizeRouteName handles blank or punctuation-only routes safely`() {
        assertEquals("unknown", PerformanceTracker.sanitizeRouteName(""))
        assertEquals("unknown", PerformanceTracker.sanitizeRouteName("///"))
        assertEquals("market", PerformanceTracker.sanitizeRouteName("market"))
    }

    @Test
    fun `summarizeFrameHistogram computes p50 p95 p99 and display-budget jank at 60Hz and 120Hz`() {
        // 100 frames: 50@6ms, 40@11ms, 5@15ms, 4@22ms, 1@750ms (frozen)
        val durations = intArrayOf(6, 11, 15, 22, 750)
        val counts = intArrayOf(50, 40, 5, 4, 1)

        val summary60Hz = PerformanceTracker.summarizeFrameHistogram(
            size = durations.size,
            keyAt = { durations[it] },
            valueAt = { counts[it] },
            refreshRateHz = 60f,
        )
        assertEquals(100, summary60Hz.totalFrames)
        assertEquals(17, summary60Hz.budgetMs)
        assertEquals(6, summary60Hz.p50FrameMs)
        assertEquals(15, summary60Hz.p95FrameMs)
        assertEquals(22, summary60Hz.p99FrameMs)
        assertEquals(5, summary60Hz.slowFramesLegacy16ms)
        assertEquals(5, summary60Hz.jankFramesDisplayBudget)
        assertEquals(1, summary60Hz.frozenFrames)

        val summary120Hz = PerformanceTracker.summarizeFrameHistogram(
            size = durations.size,
            keyAt = { durations[it] },
            valueAt = { counts[it] },
            refreshRateHz = 120f,
        )
        assertEquals(9, summary120Hz.budgetMs)
        // 40@11ms + 5@15ms + 4@22ms + 1@750ms exceed 9ms budget at 120Hz
        assertEquals(50, summary120Hz.jankFramesDisplayBudget)
        assertEquals(5, summary120Hz.slowFramesLegacy16ms)
        assertEquals(1, summary120Hz.frozenFrames)
    }

    @Test
    fun `summarizeFrameHistogram handles empty histogram safely`() {
        val empty = PerformanceTracker.summarizeFrameHistogram(
            size = 0,
            keyAt = { 0 },
            valueAt = { 0 },
            refreshRateHz = 120f,
        )
        assertEquals(0, empty.totalFrames)
        assertEquals(9, empty.budgetMs)
        assertEquals(0, empty.p95FrameMs)
    }
}
