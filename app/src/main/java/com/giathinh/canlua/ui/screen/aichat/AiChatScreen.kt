package com.giathinh.canlua.ui.screen.aichat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.heightIn
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.giathinh.canlua.R
import com.giathinh.canlua.ads.NativeAdUiState
import com.giathinh.canlua.ui.component.market.NativeAdCard
import com.giathinh.canlua.ui.component.market.NativeAdStyle
import com.giathinh.canlua.ui.theme.AppColors
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.giathinh.canlua.ui.util.AiMarkdownText
import com.giathinh.canlua.ui.util.shake
import com.giathinh.canlua.ui.viewmodel.AiChatUiState
import com.giathinh.canlua.ui.viewmodel.AiChatViewModel
import com.giathinh.canlua.ui.viewmodel.UiMessage
import com.giathinh.canlua.ui.viewmodel.VoiceState
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.PremiumState
import com.giathinh.canlua.util.TrackScreenRender
import com.giathinh.canlua.util.SpeechRecognizerHelper

private const val AI_CHAT_AD_CADENCE = 6

/**
 * Chọn duy nhất 1 vị trí neo (index tin nhắn) cho NativeAdCard trong luồng AI Chat:
 * - Giai đoạn đầu / màn chào (< 6 tin nhắn): mặc định không chèn quảng cáo để không làm gián đoạn luồng hỏi đáp.
 * - Cuộc trò chuyện dài (>= 6 tin): đặt sau mốc 6 tin nhắn gần nhất để không gắn trùng NativeAd.
 */
internal fun computeAiChatAdAnchorIndex(
    messageCount: Int,
    allowWelcomeSlot: Boolean = false
): Int? = when {
    messageCount <= 1 -> if (allowWelcomeSlot) 0 else null
    messageCount < AI_CHAT_AD_CADENCE -> null
    else -> ((messageCount / AI_CHAT_AD_CADENCE) * AI_CHAT_AD_CADENCE) - 1
}

private val PRESET_RES_IDS = listOf(
    R.string.ai_chat_preset_1,
    R.string.ai_chat_preset_2,
    R.string.ai_chat_preset_3,
    R.string.ai_chat_preset_4
)

@androidx.compose.runtime.Immutable
private data class AiChatActions(
    val onLoadAd: () -> Unit,
    val onSelectPreset: (String) -> Unit,
    val onClearVoiceError: () -> Unit,
    val onClearError: () -> Unit,
    val onInputChange: (String) -> Unit,
    val onSend: () -> Unit,
    val onStartVoice: () -> Unit,
    val onStopVoice: () -> Unit,
    val onCancelVoice: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiChatScreen(
    viewModel: AiChatViewModel = hiltViewModel(),
    onUpgradeClick: (() -> Unit)? = null
) {
    TrackScreenRender("ai_chat")
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voice by viewModel.voiceState.collectAsStateWithLifecycle()
    val imeVisible = WindowInsets.isImeVisible
    val isGuestMode by viewModel.isGuestMode.collectAsStateWithLifecycle(initialValue = false)
    val isPremium by PremiumState.isPremium.collectAsStateWithLifecycle()
    val nativeAdState by viewModel.nativeAdState.collectAsStateWithLifecycle()

    if (isGuestMode) {
        AiChatLockedScreen(onLoginClick = viewModel::disableGuestMode)
    } else {
        val actions = remember(viewModel) {
            AiChatActions(
                onLoadAd = { viewModel.loadNativeAd(forceReload = true) },
                onSelectPreset = viewModel::usePresetPrompt,
                onClearVoiceError = viewModel::clearVoiceError,
                onClearError = viewModel::clearError,
                onInputChange = viewModel::onInputChange,
                onSend = viewModel::send,
                onStartVoice = viewModel::startVoice,
                onStopVoice = viewModel::stopVoice,
                onCancelVoice = viewModel::cancelVoice
            )
        }
        AiChatContent(
            state = state,
            voice = voice,
            imeVisible = imeVisible,
            isPremium = isPremium,
            nativeAdState = nativeAdState,
            actions = actions,
            onUpgradeClick = onUpgradeClick
        )
    }
}

@Composable
private fun AiChatContent(
    state: AiChatUiState,
    voice: VoiceState,
    imeVisible: Boolean,
    isPremium: Boolean,
    nativeAdState: NativeAdUiState,
    actions: AiChatActions,
    onUpgradeClick: (() -> Unit)?
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var inputShakeTrigger by remember { mutableIntStateOf(0) }
    var prevErrorMsg by remember { mutableStateOf<String?>(null) }
    var prevRateLimited by remember { mutableStateOf(false) }

    val adMilestone = state.messages.size / AI_CHAT_AD_CADENCE
    LaunchedEffect(adMilestone, isPremium) {
        if (adMilestone > 0 && !isPremium) {
            actions.onLoadAd()
        }
    }

    val loadedAd = if (!isPremium && !imeVisible) {
        (nativeAdState as? NativeAdUiState.Success)?.nativeAd
    } else {
        null
    }
    val adAnchorIndex = if (loadedAd != null) computeAiChatAdAnchorIndex(state.messages.size) else null

    LaunchedEffect(state.errorMessage, state.rateLimitSeconds > 0) {
        val isRateLimited = state.rateLimitSeconds > 0
        val hasNewError = state.errorMessage != null && state.errorMessage != prevErrorMsg
        val startedRateLimit = isRateLimited && !prevRateLimited
        if (hasNewError || startedRateLimit) {
            inputShakeTrigger++
            HapticUtil.error(context)
        }
        prevErrorMsg = state.errorMessage
        prevRateLimited = isRateLimited
    }

    LaunchedEffect(state.messages.size, imeVisible, adAnchorIndex) {
        if (state.messages.isNotEmpty()) {
            val extraAd = if (adAnchorIndex != null) 1 else 0
            val extraTyping = if (state.isStreaming) 1 else 0
            listState.animateScrollToItem((state.messages.lastIndex + extraAd + extraTyping).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Surface)
            .imePadding()
    ) {
        AnimatedVisibility(visible = state.messages.size <= 1) {
            AiChatPresetRow(
                onSelectPreset = { text ->
                    HapticUtil.tick(context)
                    actions.onSelectPreset(text)
                }
            )
        }

        AiChatMessageList(
            listState = listState,
            messages = state.messages,
            isStreaming = state.isStreaming,
            loadedAd = loadedAd,
            adAnchorIndex = adAnchorIndex,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        AiChatBanners(
            voiceError = voice.error,
            chatError = state.errorMessage,
            rateLimitSeconds = state.rateLimitSeconds,
            showUpgrade = !isPremium && onUpgradeClick != null,
            onDismissVoiceError = actions.onClearVoiceError,
            onDismissChatError = actions.onClearError,
            onUpgrade = {
                HapticUtil.tick(context)
                onUpgradeClick?.invoke()
            }
        )

        AiChatInputSection(
            state = state,
            voice = voice,
            imeVisible = imeVisible,
            shakeTrigger = inputShakeTrigger,
            onTriggerError = {
                inputShakeTrigger++
                HapticUtil.error(context)
            },
            onSend = {
                HapticUtil.tick(context)
                actions.onSend()
            },
            actions = actions
        )
    }
}

@Composable
private fun AiChatInputSection(
    state: AiChatUiState,
    voice: VoiceState,
    imeVisible: Boolean,
    shakeTrigger: Int,
    onTriggerError: () -> Unit,
    onSend: () -> Unit,
    actions: AiChatActions,
) {
    val bottomPadding = if (imeVisible) {
        0.dp
    } else {
        80.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    }
    Box(
        modifier = Modifier.padding(bottom = bottomPadding)
    ) {
        InputBar(
            value = state.input,
            partial = voice.partial,
            voice = voice,
            shakeTrigger = shakeTrigger,
            onValueChange = actions.onInputChange,
            onSend = {
                if (state.rateLimitSeconds > 0 || state.errorMessage != null) {
                    onTriggerError()
                } else {
                    onSend()
                }
            },
            onStartVoice = actions.onStartVoice,
            onStopVoice = actions.onStopVoice,
            onCancelVoice = actions.onCancelVoice,
            isStreaming = state.isStreaming
        )
    }
}


@Composable
private fun AiChatPresetRow(onSelectPreset: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(PRESET_RES_IDS, key = { it }) { resId ->
            val text = stringResource(resId)
            PresetChip(
                text = text,
                onClick = { onSelectPreset(text) }
            )
        }
    }
}

@Composable
private fun AiChatBanners(
    voiceError: String?,
    chatError: String?,
    rateLimitSeconds: Int,
    showUpgrade: Boolean,
    onDismissVoiceError: () -> Unit,
    onDismissChatError: () -> Unit,
    onUpgrade: () -> Unit,
) {
    AnimatedVisibility(visible = voiceError != null) {
        VoiceErrorBanner(
            message = voiceError.orEmpty(),
            onDismiss = onDismissVoiceError
        )
    }
    AnimatedVisibility(visible = chatError != null) {
        ChatErrorBanner(
            message = chatError.orEmpty(),
            showUpgrade = showUpgrade,
            onUpgrade = onUpgrade,
            onDismiss = onDismissChatError
        )
    }
    AnimatedVisibility(visible = rateLimitSeconds > 0) {
        RateLimitBanner(seconds = rateLimitSeconds)
    }
}

@Composable
private fun AiChatMessageList(
    listState: LazyListState,
    messages: List<UiMessage>,
    isStreaming: Boolean,
    loadedAd: NativeAd?,
    adAnchorIndex: Int?,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (adAnchorIndex != null && loadedAd != null) {
            if (messages.isEmpty()) {
                item(key = "ai_chat_native_ad") {
                    NativeAdCard(
                        nativeAd = loadedAd,
                        style = NativeAdStyle.NOTIFICATION_STRIP
                    )
                }
            } else {
                val splitAt = (adAnchorIndex + 1).coerceAtMost(messages.size)
                items(messages.take(splitAt), key = { it.id }) { msg ->
                    MessageBubble(
                        msg = msg,
                        modifier = Modifier.animateItem()
                    )
                }
                item(key = "ai_chat_native_ad") {
                    NativeAdCard(
                        nativeAd = loadedAd,
                        style = NativeAdStyle.NOTIFICATION_STRIP
                    )
                }
                items(messages.drop(splitAt), key = { it.id }) { msg ->
                    MessageBubble(
                        msg = msg,
                        modifier = Modifier.animateItem()
                    )
                }
            }
        } else {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    modifier = Modifier.animateItem()
                )
            }
        }
        if (isStreaming) {
            item { TypingIndicator() }
        }
    }
}

@Composable
private fun PresetChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.GreenSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = AppColors.GreenPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun MessageBubble(
    msg: UiMessage,
    modifier: Modifier = Modifier
) {
    val isUser = msg.role == "user"
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 20.dp
                    )
                )
                .background(
                    when {
                        msg.isError -> AppColors.Error.copy(alpha = 0.1f)
                        isUser -> AppColors.GreenPrimary
                        else -> AppColors.CardBg
                    }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            val textColor = when {
                msg.isError -> AppColors.Error
                isUser -> Color.White
                else -> AppColors.TextPrimary
            }
            if (msg.role == "assistant" && !msg.isError) {
                AiMarkdownText(
                    markdown = msg.content,
                    textColor = textColor,
                    linkColor = AppColors.GreenPrimary,
                    textSizeSp = 14f
                )
            } else {
                Text(
                    text = msg.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun TypingIndicator() {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 20.dp))
                .background(AppColors.CardBg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                color = AppColors.GreenPrimary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp)
            )
            Text(
                stringResource(R.string.ai_chat_typing_status),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextHint,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun VoiceErrorBanner(message: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Error.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Mic,
            contentDescription = null,
            tint = AppColors.Error,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(8.dp))
        Text(
            message,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.Error
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.ai_chat_action_close),
                tint = AppColors.Error,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ChatErrorBanner(
    message: String,
    showUpgrade: Boolean,
    onUpgrade: () -> Unit,
    onDismiss: () -> Unit
) {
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
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showUpgrade) {
            Spacer(Modifier.size(6.dp))
            androidx.compose.material3.Surface(
                onClick = onUpgrade,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.12f)
            ) {
                Text(
                    text = stringResource(R.string.ai_chat_upgrade_short),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.ai_chat_action_close),
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun RateLimitBanner(seconds: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Warning.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = AppColors.TextPrimary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = stringResource(R.string.rate_limit_wait_message, seconds),
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun InputBar(
    value: String,
    partial: String,
    voice: VoiceState,
    shakeTrigger: Int,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    isStreaming: Boolean
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isListening = voice.state == SpeechRecognizerHelper.State.LISTENING ||
        voice.state == SpeechRecognizerHelper.State.PROCESSING

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoice()
    }

    fun requestVoice() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onStartVoice()
        } else {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Column outer ở AiChatScreen đã có imePadding() → InputBar tự push lên theo IME.
    // Khi keyboard tắt: paddingValues của Scaffold đã reserve bottom bar height (80dp)
    //   và bottom bar đã tự vẽ với navigationBars inset → InputBar dán sát bottom bar.
    // Không cần add độc lập navigationBarsPadding/imePadding ở đây — tránh cộng dồn.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(AppColors.Surface)
            .shake(shakeTrigger)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Khi đang lắng nghe → hiển thị partial text dưới dạng placeholder mờ
        val displayValue = if (isListening && partial.isNotBlank() && value.isBlank()) partial else value
        val displayPlaceholder = when {
            isListening -> stringResource(R.string.ai_chat_listening_placeholder)
            else -> stringResource(R.string.ai_chat_input_placeholder)
        }

        OutlinedTextField(
            value = displayValue,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text(displayPlaceholder, color = AppColors.TextHint) },
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = if (isListening) AppColors.Error else AppColors.GreenPrimary,
                unfocusedBorderColor = if (isListening) AppColors.Error else AppColors.Divider,
                focusedTextColor = AppColors.TextPrimary,
                unfocusedTextColor = AppColors.TextPrimary,
                cursorColor = AppColors.GreenPrimary
            ),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Send,
                capitalization = KeyboardCapitalization.Sentences
            ),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (!isStreaming && value.isNotBlank()) {
                        onSend()
                    }
                }
            ),
            maxLines = 4,
            readOnly = isListening
        )
        Spacer(Modifier.size(8.dp))

        // Smart action button: Mic | Stop | Send
        ActionButton(
            value = value,
            isStreaming = isStreaming,
            isListening = isListening,
            voiceAvailable = voice.available,
            onMic = ::requestVoice,
            onStop = onStopVoice,
            onCancel = onCancelVoice,
            onSend = onSend
        )
    }
}

@Composable
private fun ActionButton(
    value: String,
    isStreaming: Boolean,
    isListening: Boolean,
    voiceAvailable: Boolean,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val showSend = value.isNotBlank() && !isListening
    val showMic = !showSend && voiceAvailable

    // Pulse khi đang nghe
    val infiniteTransition = rememberInfiniteTransition(label = "mic-pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mic-pulse-scale"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .scale(if (isListening) pulseScale else 1f)
            .clip(CircleShape)
            .background(
                when {
                    isListening -> AppColors.Error
                    showSend && !isStreaming -> AppColors.GreenPrimary
                    else -> AppColors.SurfaceContainer
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            isListening -> {
                IconButton(onClick = onStop) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = stringResource(R.string.ai_chat_action_stop),
                        tint = Color.White
                    )
                }
            }
            showSend -> {
                IconButton(
                    onClick = onSend,
                    enabled = !isStreaming
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.ai_chat_action_send),
                        tint = if (isStreaming) AppColors.TextHint else Color.White
                    )
                }
            }
            showMic -> {
                IconButton(onClick = onMic, enabled = !isStreaming) {
                    Icon(
                        Icons.Filled.Mic,
                        contentDescription = stringResource(R.string.ai_chat_action_voice_input),
                        tint = if (isStreaming) AppColors.TextHint else AppColors.GreenPrimary
                    )
                }
            }
            else -> {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    tint = AppColors.TextHint
                )
            }
        }
    }
}

@Composable
private fun AiChatLockedScreen(onLoginClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Surface)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            // Icon
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .background(AppColors.OrangeSurface, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = AppColors.Orange,
                    modifier = Modifier.size(40.dp)
                )
            }

            // Text
            Text(
                text = stringResource(R.string.ai_chat_locked_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary
            )

            Text(
                text = stringResource(R.string.ai_chat_locked_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            // Comparison Table
            ComparisonTable()

            // Early Adopter Promo Banner
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AppColors.GreenSurface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = AppColors.GreenPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.ai_chat_early_adopter_promo),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.GreenPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Login button
            Button(
                onClick = onLoginClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.GreenPrimary)
            ) {
                Text(
                    text = stringResource(R.string.ai_chat_btn_login_signup),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ComparisonTable() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AppColors.Divider.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.SurfaceContainer, RoundedCornerShape(8.dp))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = stringResource(R.string.ai_chat_col_type), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(text = stringResource(R.string.ai_chat_col_qa), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(text = stringResource(R.string.ai_chat_col_ads), modifier = Modifier.weight(1.2f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(text = stringResource(R.string.ai_chat_col_backup), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(text = stringResource(R.string.ai_chat_col_early_promo), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Khách Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = stringResource(R.string.ai_chat_tier_guest), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary)
                Text(text = stringResource(R.string.ai_chat_val_locked), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, color = AppColors.Error)
                Text(text = stringResource(R.string.ai_chat_val_yes), modifier = Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                Text(text = stringResource(R.string.ai_chat_val_no), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextHint)
                Text(text = stringResource(R.string.ai_chat_val_no), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextHint)
            }

            HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.3f), thickness = 0.5.dp)

            // Thường Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = stringResource(R.string.ai_chat_tier_standard), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = AppColors.TextSecondary)
                Text(text = stringResource(R.string.ai_chat_val_free_questions), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, color = AppColors.Blue)
                Text(text = stringResource(R.string.ai_chat_val_yes), modifier = Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                Text(text = stringResource(R.string.ai_chat_val_no), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextHint)
                Text(text = stringResource(R.string.ai_chat_val_gift_pre), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, color = AppColors.GreenPrimary, fontWeight = FontWeight.Medium)
            }

            HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.3f), thickness = 0.5.dp)

            // Premium Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = stringResource(R.string.ai_chat_tier_premium), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AppColors.GreenPrimary)
                Text(text = stringResource(R.string.ai_chat_val_premium_questions), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = AppColors.GreenPrimary)
                Text(text = stringResource(R.string.ai_chat_val_no_ads), modifier = Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall, color = AppColors.GreenPrimary, fontWeight = FontWeight.Medium)
                Text(text = stringResource(R.string.ai_chat_val_export_json), modifier = Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                Text(text = stringResource(R.string.ai_chat_val_activated), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
    }
}
