package com.giathinh.canlua.ui.viewmodel

import com.giathinh.canlua.repository.FeedbackRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedbackViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val feedbackRepository = mockk<FeedbackRepository>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { feedbackRepository.observeMyFeedbacks() } returns flowOf(emptyList())
        every { feedbackRepository.observeUnreadReplyCount() } returns flowOf(0)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sendFeedback blank sets empty input error without calling repository`() = runTest(testDispatcher) {
        val vm = FeedbackViewModel(feedbackRepository)
        var onSuccessCalled = false

        vm.sendFeedback("   ") { onSuccessCalled = true }

        assertFalse(onSuccessCalled)
        assertEquals(FeedbackViewModel.ERROR_EMPTY_INPUT, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSending)
    }

    @Test
    fun `sendFeedback success sets sendSuccess and invokes callback`() = runTest(testDispatcher) {
        coEvery { feedbackRepository.sendFeedback("Great app") } returns Result.success(Unit)
        val vm = FeedbackViewModel(feedbackRepository)
        var onSuccessCalled = false

        vm.sendFeedback("Great app") { onSuccessCalled = true }
        advanceUntilIdle()

        assertTrue(onSuccessCalled)
        assertTrue(vm.uiState.value.sendSuccess)
        assertNull(vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSending)
    }

    @Test
    fun `sendFeedback failure sets error state and does not invoke callback`() = runTest(testDispatcher) {
        coEvery { feedbackRepository.sendFeedback("Bug report") } returns Result.failure(IllegalStateException("Network error"))
        val vm = FeedbackViewModel(feedbackRepository)
        var onSuccessCalled = false

        vm.sendFeedback("Bug report") { onSuccessCalled = true }
        advanceUntilIdle()

        assertFalse(onSuccessCalled)
        assertFalse(vm.uiState.value.sendSuccess)
        assertEquals("Network error", vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSending)

        vm.clearError()
        assertNull(vm.uiState.value.error)
    }
}
