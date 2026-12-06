package com.giathinh.canlua.ui.feedback

import androidx.compose.runtime.mutableStateOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppToastControllerTest {

    @Before
    fun setUp() {
        UndoWindowTracker.setUndoVisible(false)
    }

    @After
    fun tearDown() {
        UndoWindowTracker.setUndoVisible(false)
    }

    @Test
    fun `show methods populate variant text and optional action`() {
        val state = mutableStateOf<AppToastMessage?>(null)
        val controller = AppToastController(state)
        var actionInvoked = false

        controller.success(
            text = "Deleted",
            actionLabel = "Restore",
            onAction = { actionInvoked = true }
        )

        val current = state.value
        assertNotNull(current)
        assertEquals(AppToastVariant.SUCCESS, current?.variant)
        assertEquals("Deleted", current?.text)
        assertEquals("Restore", current?.actionLabel)
        current?.onAction?.invoke()
        assertTrue(actionInvoked)
    }

    @Test
    fun `undo updates UndoWindowTracker and dismiss or normal toast clears it`() {
        val state = mutableStateOf<AppToastMessage?>(null)
        val controller = AppToastController(state)
        assertFalse(UndoWindowTracker.isUndoVisible.value)

        controller.undo(
            text = "Deleted item",
            actionLabel = "Undo",
            onAction = {}
        )
        assertTrue(UndoWindowTracker.isUndoVisible.value)
        assertTrue(state.value?.isUndo == true)

        controller.dismiss()
        assertFalse(UndoWindowTracker.isUndoVisible.value)
        assertNull(state.value)

        controller.undo(
            text = "Deleted bag",
            actionLabel = "Undo",
            onAction = {}
        )
        assertTrue(UndoWindowTracker.isUndoVisible.value)

        controller.info("Synced")
        assertFalse(UndoWindowTracker.isUndoVisible.value)
    }

    @Test
    fun `newer toast replaces previous message immediately instead of queueing`() {
        val state = mutableStateOf<AppToastMessage?>(null)
        val controller = AppToastController(state)

        controller.info("First")
        val firstId = state.value?.id
        controller.error("Second")

        val current = state.value
        assertEquals("Second", current?.text)
        assertEquals(AppToastVariant.ERROR, current?.variant)
        assertNull(current?.actionLabel)
        assertTrue(firstId != current?.id)
    }

    @Test
    fun `toastDurationMs gives errors longer visibility and extends when action exists`() {
        val successMs = toastDurationMs(AppToastVariant.SUCCESS, hasAction = false)
        val warningMs = toastDurationMs(AppToastVariant.WARNING, hasAction = false)
        val errorMs = toastDurationMs(AppToastVariant.ERROR, hasAction = false)
        val actionMs = toastDurationMs(AppToastVariant.SUCCESS, hasAction = true)

        assertTrue(warningMs > successMs)
        assertTrue(errorMs > warningMs)
        assertTrue(actionMs >= errorMs)
    }
}
