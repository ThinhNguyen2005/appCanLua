package com.giathinh.canlua.ui.screen.aichat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiChatAdPlacementTest {

    @Test
    fun `computeAiChatAdAnchorIndex disables welcome slot by default and uses 6-message milestones`() {
        // Default: welcome state (0..1 messages) stays ad-free
        assertNull(computeAiChatAdAnchorIndex(0))
        assertNull(computeAiChatAdAnchorIndex(1))

        // Early Q&A (messages 2..5) stays ad-free
        for (count in 2..5) {
            assertNull("count=$count should not show an inline ad", computeAiChatAdAnchorIndex(count))
        }

        // Long conversations (>= 6) -> single anchor at latest 6-message milestone
        assertEquals(5, computeAiChatAdAnchorIndex(6))
        assertEquals(5, computeAiChatAdAnchorIndex(7))
        assertEquals(5, computeAiChatAdAnchorIndex(11))
        assertEquals(11, computeAiChatAdAnchorIndex(12))
        assertEquals(11, computeAiChatAdAnchorIndex(17))
        assertEquals(17, computeAiChatAdAnchorIndex(18))
    }

    @Test
    fun `computeAiChatAdAnchorIndex places welcome ad only when explicitly allowed`() {
        assertEquals(0, computeAiChatAdAnchorIndex(0, allowWelcomeSlot = true))
        assertEquals(0, computeAiChatAdAnchorIndex(1, allowWelcomeSlot = true))
        assertNull(computeAiChatAdAnchorIndex(2, allowWelcomeSlot = true))
    }
}
