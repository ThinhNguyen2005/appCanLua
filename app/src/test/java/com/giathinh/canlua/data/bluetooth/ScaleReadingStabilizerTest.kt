package com.giathinh.canlua.data.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleReadingStabilizerTest {

    private var fakeNowMs = 0L
    private val stabilizer = ScaleReadingStabilizer(clock = ScaleClock { fakeNowMs })

    @Test
    fun `auto capture waits full 700ms within 0_05kg tolerance before capturing`() {
        fakeNowMs = 1_000L
        assertNull(stabilizer.onReading(ScaleReading(52.10, null, "52.10"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)

        // Fluctuates by 0.03 kg at 1400 ms -> still under 700 ms window
        fakeNowMs = 1_400L
        val mid = stabilizer.onReading(ScaleReading(52.13, null, "52.13"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(mid.isStable)
        assertNull(mid.capturedWeightKg)

        // At 1699 ms (span = 699 ms < 700 ms) -> still must NOT capture
        fakeNowMs = 1_699L
        assertNull(stabilizer.onReading(ScaleReading(52.11, null, "52.11"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)

        // At 1700 ms (span = 700 ms >= 700 ms, spread 0.03 <= 0.05) -> captures
        fakeNowMs = 1_700L
        val captured = stabilizer.onReading(ScaleReading(52.12, null, "52.12"), ScaleCaptureMode.AUTO_CAPTURE)
        assertTrue(captured.isStable)
        assertTrue(captured.isWaitingForZero)
        assertEquals(52.12, captured.capturedWeightKg ?: 0.0, 0.001)
    }

    @Test
    fun `auto capture rejects unstable oscillation and weights below 5kg or above 200kg`() {
        val rejected = listOf(
            ScaleReading(0.0, true, "0.0"),
            ScaleReading(4.99, true, "4.99"),
            ScaleReading(205.0, true, "205.0"),
            ScaleReading(52.0, false, "US 52.0")
        )
        rejected.forEach { reading ->
            fakeNowMs += 1_000L
            val out = stabilizer.onReading(reading, ScaleCaptureMode.AUTO_CAPTURE)
            assertFalse("Expected unstable for $reading", out.isStable)
            assertNull("Expected no capture for $reading", out.capturedWeightKg)
        }

        // Sudden jump resets 700ms timer so old readings don't count toward new plateau
        fakeNowMs = 10_000L
        assertNull(stabilizer.onReading(ScaleReading(50.0, null, "50.0"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        fakeNowMs = 10_500L
        assertNull(stabilizer.onReading(ScaleReading(52.0, null, "52.0"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        fakeNowMs = 10_800L // Only 300ms since 52.0 arrived
        assertNull(stabilizer.onReading(ScaleReading(52.0, null, "52.0"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        fakeNowMs = 11_200L // Now 700ms since 52.0 arrived
        val stable = stabilizer.onReading(ScaleReading(52.0, null, "52.0"), ScaleCaptureMode.AUTO_CAPTURE)
        assertEquals(52.0, stable.capturedWeightKg ?: 0.0, 0.001)
    }

    @Test
    fun `explicit stable requires 3 consecutive readings within tolerance before capturing`() {
        val first = stabilizer.onReading(ScaleReading(52.10, true, "ST 52.10"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(first.isStable)
        assertNull(first.capturedWeightKg)

        val second = stabilizer.onReading(ScaleReading(52.12, true, "ST 52.12"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(second.isStable)
        assertNull(second.capturedWeightKg)

        // Jitter > 0.05 kg breaks consecutive window and restarts 3-frame count
        val jumped = stabilizer.onReading(ScaleReading(52.20, true, "ST 52.20"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(jumped.isStable)
        assertNull(jumped.capturedWeightKg)

        val retry2 = stabilizer.onReading(ScaleReading(52.21, true, "ST 52.21"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(retry2.isStable)
        assertNull(retry2.capturedWeightKg)

        val third = stabilizer.onReading(ScaleReading(52.22, true, "ST 52.22"), ScaleCaptureMode.AUTO_CAPTURE)
        assertTrue(third.isStable)
        assertTrue(third.isWaitingForZero)
        assertEquals(52.22, third.capturedWeightKg ?: 0.0, 0.001)
    }

    @Test
    fun `waiting for zero prevents duplicate capture until scale drops below 2kg then captures second bag`() {
        // Bag 1 stabilized via 3 consecutive hardware ST frames at 52.1 kg -> auto captures and locks
        assertNull(stabilizer.onReading(ScaleReading(52.1, true, "ST 52.1"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        assertNull(stabilizer.onReading(ScaleReading(52.1, true, "ST 52.1"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        val bag1 = stabilizer.onReading(ScaleReading(52.1, true, "ST 52.1"), ScaleCaptureMode.AUTO_CAPTURE)
        assertEquals(52.1, bag1.capturedWeightKg ?: 0.0, 0.001)
        assertTrue(bag1.isWaitingForZero)

        // Still holding 52.1 -> 25.0 -> 2.0 (>= 2.0 kg threshold): MUST stay locked, never duplicate
        listOf(52.1, 52.1, 25.0, 2.0).forEach { weight ->
            fakeNowMs += 1_000L
            val held = stabilizer.onReading(ScaleReading(weight, true, "ST $weight"), ScaleCaptureMode.AUTO_CAPTURE)
            assertTrue("Should stay waiting for zero at $weight kg", held.isWaitingForZero)
            assertNull("Must not re-capture at $weight kg", held.capturedWeightKg)
        }

        // Scale drops < 2.0 kg -> unlocks ready for bag 2
        val zeroed = stabilizer.onReading(ScaleReading(1.8, false, "US 1.8"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(zeroed.isWaitingForZero)
        assertNull(zeroed.capturedWeightKg)

        // Bag 2 placed at 48.5 kg -> requires 3 consecutive ST frames then captures bag 2
        assertNull(stabilizer.onReading(ScaleReading(48.5, true, "ST 48.5"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        assertNull(stabilizer.onReading(ScaleReading(48.5, true, "ST 48.5"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        val bag2 = stabilizer.onReading(ScaleReading(48.5, true, "ST 48.5"), ScaleCaptureMode.AUTO_CAPTURE)
        assertEquals(48.5, bag2.capturedWeightKg ?: 0.0, 0.001)
        assertTrue(bag2.isWaitingForZero)
    }

    @Test
    fun `semi auto tracks stability without auto capturing`() {
        assertFalse(stabilizer.onReading(ScaleReading(51.4, true, "ST 51.4"), ScaleCaptureMode.SEMI_AUTO).isStable)
        assertFalse(stabilizer.onReading(ScaleReading(51.4, true, "ST 51.4"), ScaleCaptureMode.SEMI_AUTO).isStable)
        val out = stabilizer.onReading(ScaleReading(51.4, true, "ST 51.4"), ScaleCaptureMode.SEMI_AUTO)
        assertEquals(51.4, out.liveWeightKg, 0.001)
        assertTrue(out.isStable)
        assertFalse(out.isWaitingForZero)
        assertNull(out.capturedWeightKg)
    }

    @Test
    fun `markManualCapture prevents double capture when switching semi auto to auto capture`() {
        stabilizer.onReading(ScaleReading(52.1, true, "ST 52.1"), ScaleCaptureMode.SEMI_AUTO)
        stabilizer.markManualCapture()

        // Switching to AUTO_CAPTURE while bag remains >= 2.0 kg must stay waiting for zero
        repeat(4) {
            val held = stabilizer.onReading(ScaleReading(52.1, true, "ST 52.1"), ScaleCaptureMode.AUTO_CAPTURE)
            assertTrue(held.isWaitingForZero)
            assertNull(held.capturedWeightKg)
        }

        // Remove bag (< 2.0 kg) then place next bag -> captures cleanly
        val zeroed = stabilizer.onReading(ScaleReading(0.5, true, "ST 0.5"), ScaleCaptureMode.AUTO_CAPTURE)
        assertFalse(zeroed.isWaitingForZero)

        assertNull(stabilizer.onReading(ScaleReading(49.2, true, "ST 49.2"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        assertNull(stabilizer.onReading(ScaleReading(49.2, true, "ST 49.2"), ScaleCaptureMode.AUTO_CAPTURE).capturedWeightKg)
        val nextBag = stabilizer.onReading(ScaleReading(49.2, true, "ST 49.2"), ScaleCaptureMode.AUTO_CAPTURE)
        assertEquals(49.2, nextBag.capturedWeightKg ?: 0.0, 0.001)
    }

    @Test
    fun `switching auto capture to semi auto and back keeps waiting for zero until bag removed`() {
        repeat(3) {
            stabilizer.onReading(ScaleReading(50.0, true, "ST 50.0"), ScaleCaptureMode.AUTO_CAPTURE)
        }

        val inSemiAuto = stabilizer.onReading(ScaleReading(50.0, true, "ST 50.0"), ScaleCaptureMode.SEMI_AUTO)
        assertTrue(inSemiAuto.isWaitingForZero)

        val backToAuto = stabilizer.onReading(ScaleReading(50.0, true, "ST 50.0"), ScaleCaptureMode.AUTO_CAPTURE)
        assertTrue(backToAuto.isWaitingForZero)
        assertNull(backToAuto.capturedWeightKg)
    }
}
