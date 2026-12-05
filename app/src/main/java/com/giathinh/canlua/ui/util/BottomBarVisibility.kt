package com.giathinh.canlua.ui.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared state holder để các tab screen (CardListScreen, ...) báo MainScreen
 * ẩn/hiện ModernBottomBar theo hướng cuộn, đồng thời cho phép AppToast biết
 * thanh điều hướng đáy có đang hiển thị trên màn hình hay không.
 */
object BottomBarVisibility {
    private val _visible = MutableStateFlow(true)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private val _isShown = MutableStateFlow(false)
    val isShown: StateFlow<Boolean> = _isShown.asStateFlow()

    fun set(value: Boolean) {
        if (_visible.value != value) _visible.value = value
    }

    fun setShown(value: Boolean) {
        if (_isShown.value != value) _isShown.value = value
    }

    fun reset() {
        _visible.value = true
    }
}
