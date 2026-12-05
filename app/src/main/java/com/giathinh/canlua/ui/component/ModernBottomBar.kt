package com.giathinh.canlua.ui.component

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.util.HapticUtil

internal fun visualSlotCount(tabCount: Int, hasCenterAction: Boolean): Int =
    if (hasCenterAction) tabCount + 1 else tabCount

internal fun visualSlotIndex(
    selectedTabIndex: Int,
    tabCount: Int,
    hasCenterAction: Boolean
): Int {
    if (tabCount <= 0) return 0
    val clamped = selectedTabIndex.coerceIn(0, tabCount - 1)
    if (!hasCenterAction) return clamped
    val split = tabCount / 2
    return if (clamped < split) clamped else clamped + 1
}

/**
 * Compact Floating Pill Bottom Bar with an integrated center quick-add button.
 */
@Composable
fun ModernBottomBar(
    items: List<BottomBarItemSpec>,
    currentRoute: String?,
    onItemClick: (BottomBarItemSpec) -> Unit,
    modifier: Modifier = Modifier,
    onAddClick: (() -> Unit)? = null,
    addContentDescription: String = ""
) {
    if (items.isEmpty()) return

    val context = LocalContext.current
    val density = LocalDensity.current
    val hasCenterAction = onAddClick != null
    val totalSlots = visualSlotCount(items.size, hasCenterAction)

    val selectedIndex = remember(currentRoute, items) {
        val idx = items.indexOfFirst { it.route == currentRoute }
        if (idx >= 0) idx else 0
    }
    val targetSlot = remember(selectedIndex, items.size, hasCenterAction) {
        visualSlotIndex(selectedIndex, items.size, hasCenterAction)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            shape = CircleShape,
            color = AppColors.CardBg,
            border = BorderStroke(1.dp, AppColors.Divider.copy(alpha = 0.45f)),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                val slotWidthPx = constraints.maxWidth.toFloat() / totalSlots
                val slotWidth = with(density) { slotWidthPx.toDp() }

                val reducedMotion = LocalReducedMotion.current
                val indicatorOffset = remember {
                    Animatable(targetSlot * slotWidthPx)
                }

                LaunchedEffect(targetSlot, slotWidthPx, reducedMotion) {
                    val targetOffset = targetSlot * slotWidthPx
                    if (reducedMotion) {
                        indicatorOffset.snapTo(targetOffset)
                    } else {
                        indicatorOffset.animateTo(
                            targetValue = targetOffset,
                            animationSpec = spring(
                                dampingRatio = 0.82f,
                                stiffness = 420f
                            )
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(slotWidth)
                        .graphicsLayer {
                            translationX = indicatorOffset.value
                        }
                        .padding(horizontal = 3.dp, vertical = 3.dp)
                        .background(
                            color = AppColors.GreenPrimary.copy(alpha = 0.13f),
                            shape = CircleShape
                        )
                )

                val split = items.size / 2
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hasCenterAction && onAddClick != null) {
                        items.take(split).forEachIndexed { index, item ->
                            ModernBottomTabItem(
                                item = item,
                                label = stringResource(item.labelRes),
                                isSelected = index == selectedIndex,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    HapticUtil.tick(context)
                                    onItemClick(item)
                                }
                            )
                        }

                        CenterAddNavButton(
                            contentDescription = addContentDescription,
                            onClick = {
                                HapticUtil.tick(context)
                                onAddClick()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )

                        items.drop(split).forEachIndexed { offsetIndex, item ->
                            val actualIndex = split + offsetIndex
                            ModernBottomTabItem(
                                item = item,
                                label = stringResource(item.labelRes),
                                isSelected = actualIndex == selectedIndex,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    HapticUtil.tick(context)
                                    onItemClick(item)
                                }
                            )
                        }
                    } else {
                        items.forEachIndexed { index, item ->
                            ModernBottomTabItem(
                                item = item,
                                label = stringResource(item.labelRes),
                                isSelected = index == selectedIndex,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = {
                                    HapticUtil.tick(context)
                                    onItemClick(item)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterAddNavButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "centerAddScale"
    )

    Box(
        modifier = modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 26.dp),
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                if (contentDescription.isNotBlank()) {
                    this.contentDescription = contentDescription
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .size(44.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            shape = CircleShape,
            color = AppColors.GreenPrimary,
            contentColor = AppColors.OnGreenPrimary,
            shadowElevation = 3.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

@Composable
private fun ModernBottomTabItem(
    item: BottomBarItemSpec,
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val selectionProgress by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = AppMotion.interactiveSpring(reducedMotion),
        label = "tabSelectionProgress"
    )

    val activeColor by animateColorAsState(
        targetValue = if (isSelected) AppColors.GreenPrimary else AppColors.TextSecondary,
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "tabActiveColor"
    )

    Box(
        modifier = modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true, radius = 26.dp),
                role = Role.Tab,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.graphicsLayer {
                val scale = 0.94f + (0.06f * selectionProgress)
                scaleX = scale
                scaleY = scale
            },
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (isSelected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = activeColor,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                ),
                color = activeColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Spec data class đại diện cho từng tab trong BottomBar.
 * Tách biệt domain navigation khỏi giao diện hiển thị.
 */
data class BottomBarItemSpec(
    val route: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    @param:StringRes val labelRes: Int,
    @Deprecated("Dùng labelRes để đảm bảo đa ngôn ngữ") val label: String = ""
)
