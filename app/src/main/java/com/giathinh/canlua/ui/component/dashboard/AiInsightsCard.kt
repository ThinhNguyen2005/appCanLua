package com.giathinh.canlua.ui.component.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.PremiumQuotaLogic
import com.giathinh.canlua.util.SeasonAiAccess
import com.giathinh.canlua.util.SeasonAiLockReason
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.AiMarkdownText
import com.giathinh.canlua.ui.viewmodel.AiAnalysisState

/**
 * Card "AI Insights" cho Dashboard.
 *
 * 4 states:
 *  - Idle: hiển thị button + tagline.
 *  - Loading: shimmer gradient + spinner.
 *  - Success: render markdown headings + paragraphs.
 *  - Error: thông báo + nút thử lại.
 */
@Composable
fun AiInsightsCard(
    state: AiAnalysisState,
    onAnalyze: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    access: SeasonAiAccess = SeasonAiAccess.FullAccess,
    onUpgradeClick: () -> Unit = {},
) {
    val aiAccent = AppColors.GreenPrimary
    val lockedReason = when {
        state is AiAnalysisState.PremiumLocked -> state.reason to state.totalCardCount
        state is AiAnalysisState.Idle && access is SeasonAiAccess.Locked -> access.reason to access.totalCardCount
        else -> null
    }
    val contentKey = when {
        lockedReason != null -> "Locked_${lockedReason.first}"
        state is AiAnalysisState.Success -> "Success_${state.isPartialPreview}"
        else -> state::class.simpleName
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            HeaderRow(
                state = state,
                accentColor = aiAccent,
                onReset = onReset
            )

            Spacer(Modifier.height(12.dp))

            AnimatedContent(
                targetState = contentKey,
                label = "ai_state",
                transitionSpec = {
                    (fadeIn(tween(220)) + expandVertically(tween(260))) togetherWith
                        (fadeOut(tween(120)) + shrinkVertically(tween(180)))
                }
            ) { _ ->
                when {
                    lockedReason != null -> LockedPreviewContent(
                        reason = lockedReason.first,
                        totalCardCount = lockedReason.second,
                        onUpgradeClick = onUpgradeClick
                    )
                    state is AiAnalysisState.Idle -> IdleContent(
                        accentColor = aiAccent,
                        access = access,
                        onAnalyze = onAnalyze
                    )
                    state is AiAnalysisState.Loading -> LoadingContent(accentColor = aiAccent)
                    state is AiAnalysisState.Success -> SuccessContent(
                        state = state,
                        onUpgradeClick = onUpgradeClick
                    )
                    state is AiAnalysisState.Error -> {
                        val errorMessage = when (state.reason) {
                            AiAnalysisState.Error.Reason.NO_DATA -> stringResource(R.string.ai_error_no_data)
                            AiAnalysisState.Error.Reason.FAILED -> state.detail ?: stringResource(R.string.ai_error_failed)
                        }
                        ErrorContent(
                            message = errorMessage,
                            onRetry = onAnalyze
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(
    state: AiAnalysisState,
    accentColor: Color,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(accentColor, AppColors.GoldDark)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.ai_insights_title),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary
                )
            )
            Text(
                text = when (state) {
                    is AiAnalysisState.Loading -> stringResource(R.string.ai_insights_loading)
                    is AiAnalysisState.Success -> stringResource(R.string.ai_insights_success_subtitle)
                    is AiAnalysisState.Error -> stringResource(R.string.ai_insights_error_subtitle)
                    else -> stringResource(R.string.ai_insights_idle_subtitle)
                },
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextSecondary
            )
        }

        // Nút reset chỉ hiện khi có result
        AnimatedVisibility(
            visible = state is AiAnalysisState.Success,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            OutlinedButton(
                onClick = {
                    HapticUtil.tick(context)
                    onReset()
                },
                modifier = Modifier.heightIn(min = 40.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 12.dp, vertical = 8.dp
                )
            ) {
                Text(stringResource(R.string.ai_insights_close), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun IdleContent(
    accentColor: Color,
    access: SeasonAiAccess,
    onAnalyze: () -> Unit
) {
    val context = LocalContext.current
    Column {
        when (access) {
            is SeasonAiAccess.FreeSamplePreview -> {
                QuotaBadge(
                    text = stringResource(
                        R.string.ai_insights_free_sample_badge,
                        access.sampleCardCount,
                        access.totalCardCount
                    ),
                    accentColor = AppColors.GoldDark
                )
                Spacer(Modifier.height(8.dp))
            }
            is SeasonAiAccess.FreeLatestSeason -> {
                QuotaBadge(
                    text = stringResource(R.string.ai_insights_free_latest_badge),
                    accentColor = accentColor
                )
                Spacer(Modifier.height(8.dp))
            }
            else -> Unit
        }
        Text(
            text = stringResource(R.string.ai_insights_idle_body),
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                HapticUtil.tick(context)
                onAnalyze()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accentColor,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.ai_insights_analyze_action),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}

@Composable
private fun QuotaBadge(text: String, accentColor: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accentColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = accentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LoadingContent(accentColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShimmerLine(width = 1f, color = accentColor)
        ShimmerLine(width = 0.85f, color = accentColor)
        ShimmerLine(width = 0.6f, color = accentColor)
    }
}

@Composable
private fun ShimmerLine(width: Float, color: Color) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.15f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth(width)
            .height(12.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        color.copy(alpha = 0.08f),
                        color.copy(alpha = alpha),
                        color.copy(alpha = 0.08f)
                    )
                )
            )
    )
}

@Composable
private fun SuccessContent(
    state: AiAnalysisState.Success,
    onUpgradeClick: () -> Unit
) {
    if (!state.isPartialPreview) {
        AiMarkdownText(
            markdown = state.markdown,
            modifier = Modifier.fillMaxWidth(),
            textColor = AppColors.TextPrimary,
            linkColor = AppColors.GreenPrimary,
            textSizeSp = 12f
        )
        return
    }

    val (previewMarkdown, _) = remember(state.markdown) {
        PremiumQuotaLogic.splitPreviewMarkdown(state.markdown)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QuotaBadge(
            text = stringResource(
                R.string.ai_insights_partial_badge,
                state.analyzedCardCount,
                state.totalCardCount
            ),
            accentColor = AppColors.GoldDark
        )
        AiMarkdownText(
            markdown = previewMarkdown,
            modifier = Modifier.fillMaxWidth(),
            textColor = AppColors.TextPrimary,
            linkColor = AppColors.GreenPrimary,
            textSizeSp = 12f
        )
        BlurredTeaserOverlay(
            ctaLabel = stringResource(R.string.ai_insights_unlock_full_action, state.totalCardCount),
            onUpgradeClick = onUpgradeClick
        )
    }
}

@Composable
private fun LockedPreviewContent(
    reason: SeasonAiLockReason,
    totalCardCount: Int,
    onUpgradeClick: () -> Unit
) {
    val reasonText = when (reason) {
        SeasonAiLockReason.OLDER_SEASON -> stringResource(R.string.ai_insights_locked_older_season)
        SeasonAiLockReason.ALL_SEASONS -> stringResource(R.string.ai_insights_locked_all_seasons)
        SeasonAiLockReason.SEASON_QUOTA_USED -> stringResource(R.string.ai_insights_locked_quota_used)
    }
    val ctaLabel = if (totalCardCount > PremiumQuotaLogic.FREE_SEASON_AI_MAX_CARDS) {
        stringResource(R.string.ai_insights_unlock_full_action, totalCardCount)
    } else {
        stringResource(R.string.ai_insights_upgrade_premium_action)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = AppColors.GoldDark,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.ai_insights_locked_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = AppColors.TextPrimary
            )
        }
        Text(
            text = reasonText,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary
        )
        BlurredTeaserOverlay(
            ctaLabel = ctaLabel,
            onUpgradeClick = onUpgradeClick
        )
    }
}

@Composable
private fun BlurredTeaserOverlay(
    ctaLabel: String,
    onUpgradeClick: () -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.Surface)
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .blur(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RedactedBar(widthFraction = 0.92f)
                RedactedBar(widthFraction = 0.78f)
                RedactedBar(widthFraction = 0.64f)
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                AppColors.CardBg.copy(alpha = 0.15f),
                                AppColors.CardBg.copy(alpha = 0.78f)
                            )
                        )
                    )
            )
        }
        Button(
            onClick = {
                HapticUtil.tick(context)
                onUpgradeClick()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AppColors.GoldDark,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = Icons.Default.WorkspacePremium,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = ctaLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun RedactedBar(widthFraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .height(12.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(AppColors.TextSecondary.copy(alpha = 0.22f))
    )
}

@Composable
private fun ErrorContent(message: String, onRetry: () -> Unit) {
    val context = LocalContext.current
    Column {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.Error
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                HapticUtil.tick(context)
                onRetry()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ai_insights_retry), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
