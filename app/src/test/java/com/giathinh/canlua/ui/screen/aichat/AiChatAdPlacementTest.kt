package com.giathinh.canlua.ui.screen.aichat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiChatAdPlacementTest {

    @Test
    fun `computeAiChatAdAnchorIndex places welcome ad, stays silent early, and uses single milestone anchor`() {
        // Welcome state (empty or 1 welcome message) -> index 0
        assertEquals(0, computeAiChatAdAnchorIndex(0))
        assertEquals(0, computeAiChatAdAnchorIndex(1))

        // Early Q&A (messages 2..5) -> ad-free to avoid disrupting early flow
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
}
