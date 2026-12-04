package com.giathinh.canlua.ui.screen.profile

import com.giathinh.canlua.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.giathinh.canlua.data.firestore.FirestoreFeedback
import com.giathinh.canlua.ui.feedback.LocalAppToast
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.navigation.safePopBackStack
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.shake
import com.giathinh.canlua.ui.viewmodel.FeedbackViewModel
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.TrackScreenRender
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(
    navController: NavController,
    viewModel: FeedbackViewModel = hiltViewModel()
) {
    TrackScreenRender("feedback")
    val context = LocalContext.current
    val appToast = LocalAppToast.current
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()

    val feedbacks by viewModel.feedbacks.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current

    var inputText by rememberSaveable { mutableStateOf("") }
    var inputShakeTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(uiState.error) {
        if (uiState.error != null) {
            inputShakeTrigger++
            HapticUtil.error(context)
        }
    }

    val sendFeedbackAction: () -> Unit = {
        if (inputText.isNotBlank() && !uiState.isSending) {
            HapticUtil.tick(context)
            val textToSend = inputText
            viewModel.sendFeedback(textToSend) {
                inputText = ""
                focusManager.clearFocus()
                HapticUtil.confirm(context)
                appToast.success(context.getString(R.string.feedback_toast_success))
            }
        }
    }

    // Đánh dấu các tin nhắn đã đọc ngay khi vào màn hình
    LaunchedEffect(Unit) {
        viewModel.markAsRead()
    }

    // Auto-scroll xuống cuối danh sách khi có tin nhắn mới hoặc tải xong
    LaunchedEffect(feedbacks.size) {
        if (feedbacks.isNotEmpty()) {
            listState.animateScrollToItem(feedbacks.size * 2) // Nhân 2 vì mỗi doc có thể tách thành 2 bubble (gửi + trả lời)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.feedback_screen_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        HapticUtil.tick(context)
                        navController.safePopBackStack()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.content_back),
                            tint = AppColors.TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AppColors.Surface,
                    titleContentColor = AppColors.TextPrimary
                ),
                windowInsets = WindowInsets(0.dp)
            )
        },
        containerColor = AppColors.Surface
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(AppColors.Surface)
        ) {
            // Danh sách tin nhắn dạng bong bóng chat
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (feedbacks.isEmpty()) {
                    // Trạng thái trống
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(AppColors.GreenSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Chat,
                                contentDescription = null,
                                tint = AppColors.GreenPrimary,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.feedback_empty_messages),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppColors.TextHint,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        feedbacks.forEach { feedback ->
                            // 1. Bong bóng chat của User (gửi đi)
                            item(key = "${feedback.id}_user") {
                                Box(modifier = Modifier.animateItem()) {
                                    UserFeedbackBubble(feedback = feedback)
                                }
                            }

                            // 2. Bong bóng chat của Admin (trả lời - nếu có)
                            if (feedback.replyText != null) {
                                item(key = "${feedback.id}_admin") {
                                    Box(modifier = Modifier.animateItem()) {
                                        AdminReplyBubble(feedback = feedback)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            FeedbackErrorBanner(
                error = uiState.error,
                canRetry = uiState.error != FeedbackViewModel.ERROR_EMPTY_INPUT && inputText.isNotBlank(),
                reducedMotion = reducedMotion,
                onRetry = sendFeedbackAction,
                onDismiss = viewModel::clearError
            )

            FeedbackInputBar(
                inputText = inputText,
                isSending = uiState.isSending,
                hasError = uiState.error != null,
                shakeTrigger = inputShakeTrigger,
                onInputChange = {
                    inputText = it
                    if (uiState.error != null) viewModel.clearError()
                },
                onSend = sendFeedbackAction
            )
        }
    }
}

@Composable
private fun FeedbackErrorBanner(
    error: String?,
    canRetry: Boolean,
    reducedMotion: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = error != null,
        modifier = modifier,
        enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
        exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically()
    ) {
        val resolvedError = when (error) {
            FeedbackViewModel.ERROR_EMPTY_INPUT -> stringResource(R.string.feedback_toast_empty)
            FeedbackViewModel.ERROR_SEND_FAILED, null, "" -> stringResource(R.string.feedback_error_send_failed)
            else -> error
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = resolvedError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            if (canRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_retry),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.popover_close),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FeedbackInputBar(
    inputText: String,
    isSending: Boolean,
    hasError: Boolean,
    shakeTrigger: Int,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        tonalElevation = 2.dp,
        color = AppColors.CardBg,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = onInputChange,
                placeholder = {
                    Text(
                        stringResource(R.string.feedback_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextHint
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .shake(if (hasError) shakeTrigger else 0),
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = { onSend() }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppColors.GreenPrimary,
                    unfocusedBorderColor = AppColors.Divider
                )
            )

            IconButton(
                onClick = onSend,
                enabled = inputText.isNotBlank() && !isSending,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (inputText.isNotBlank() && !isSending) AppColors.GreenPrimary
                        else AppColors.Divider.copy(alpha = 0.5f)
                    )
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.feedback_btn_send),
                        tint = if (inputText.isNotBlank()) Color.White else AppColors.TextHint
                    )
                }
            }
        }
    }
}

@Composable
fun UserFeedbackBubble(feedback: FirestoreFeedback) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 40.dp),
        horizontalAlignment = Alignment.End
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp, 16.dp, 0.dp, 16.dp))
                .background(AppColors.GreenPrimary)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = feedback.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = formatTime(feedback.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.TextHint
        )
    }
}

@Composable
fun AdminReplyBubble(feedback: FirestoreFeedback) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 40.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 2.dp)
        ) {
            Text(
                text = stringResource(R.string.feedback_admin_name),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = AppColors.GoldDark
            )
            Spacer(modifier = Modifier.width(4.dp))
            Surface(
                color = AppColors.GoldLight,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                Text(
                    text = "ADMIN",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AppColors.GoldDark,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 0.dp))
                .background(AppColors.SurfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = feedback.replyText ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextPrimary
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = formatTime(feedback.replyTimestamp ?: 0L),
            style = MaterialTheme.typography.labelSmall,
            color = AppColors.TextHint
        )
    }
}

// Cache formatter top-level — SimpleDateFormat không thread-safe, chỉ dùng từ Main thread (composable).
private val TIME_FORMAT = SimpleDateFormat("HH:mm, dd/MM/yyyy", Locale.getDefault())

private fun formatTime(timestamp: Long): String {
    if (timestamp == 0L) return ""
    return TIME_FORMAT.format(Date(timestamp))
}
