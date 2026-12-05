package com.giathinh.canlua.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.giathinh.canlua.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.giathinh.canlua.util.RiceCalculator
import androidx.compose.material.icons.outlined.Info
import com.giathinh.canlua.data.bluetooth.ScaleCaptureMode
import com.giathinh.canlua.data.bluetooth.ScaleConnectionState
import com.giathinh.canlua.domain.WeighValidation
import com.giathinh.canlua.ui.component.ShimmerBox
import com.giathinh.canlua.ui.component.weight.BluetoothScaleSheet
import com.giathinh.canlua.ui.component.weight.WeightInputSkeleton
import com.giathinh.canlua.ui.component.weight.WeightMetricsCard
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.navigation.safePopBackStack
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.theme.AppDimensions
import com.giathinh.canlua.ui.util.shake
import com.giathinh.canlua.ui.viewmodel.WeightInputViewModel
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.TrackScreenRender
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightInputScreen(
    cardId: Long,
    navController: NavController,
    onEditCard: () -> Unit = {},
    onDeleteCard: () -> Unit = {},
    onCreateQr: () -> Unit = {},
    onScanQr: () -> Unit = {}
) {
    TrackScreenRender("weight_input")
    val viewModel: WeightInputViewModel = hiltViewModel()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isDataReady = !isLoading

    // Kích hoạt load dữ liệu ban đầu ngay lập tức ở ngoài wrapper để tránh deadlock.
    LaunchedEffect(cardId) {
        viewModel.loadCardById(cardId)
    }

    WeightInputScreenContent(
        cardId = cardId,
        navController = navController,
        viewModel = viewModel,
        onEditCard = onEditCard,
        onDeleteCard = onDeleteCard,
        onCreateQr = onCreateQr,
        onScanQr = onScanQr
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightInputScreenContent(
    cardId: Long,
    navController: NavController,
    viewModel: WeightInputViewModel,
    onEditCard: () -> Unit = {},
    onDeleteCard: () -> Unit = {},
    onCreateQr: () -> Unit = {},
    onScanQr: () -> Unit = {}
) {
    // Trang nhập cân chủ yếu là gõ số vào ô → 120Hz không mang lại lợi ích thị giác.
    // Request 60Hz để tiết kiệm pin vì user dành phần lớn thời gian ở đây.
    com.giathinh.canlua.ui.util.RequestLowRefreshRate()
    
    // Sử dụng collectAsStateWithLifecycle để tự động giải phóng tài nguyên khi chạy nền
    val currentCard by viewModel.currentCard.collectAsStateWithLifecycle()
    val weightEntries by viewModel.weightEntries.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appToast = com.giathinh.canlua.ui.feedback.LocalAppToast.current

    val onBagWeightChange = remember(cardId) { { weight: Double -> viewModel.updateCardBagWeight(cardId, weight) } }
    val onBagMethodChange = remember(cardId) {
        { isSampling: Boolean, count: Int, weight: Double ->
            viewModel.updateCardBagMethod(cardId, isSampling, count, weight)
        }
    }
    val onImpurityWeightChange = remember(cardId) { { weight: Double -> viewModel.updateCardImpurityWeight(cardId, weight) } }
    val onMoistureChange = remember(cardId) { { moisture: Double -> viewModel.updateCardMoisture(cardId, moisture) } }
    val onPriceChange = remember(cardId) { { price: Double -> viewModel.updateCardPricePerKg(cardId, price) } }

    // === KHAI BÁO STATE (MANDATORY: Đặt trước check null để bảo toàn Composition Tree) ===

    var showLockConfirmDialog by remember { mutableStateOf(false) }
    var showBluetoothSheet by remember { mutableStateOf(false) }

    val tables by viewModel.tables.collectAsStateWithLifecycle()
    val settlement by viewModel.settlement.collectAsStateWithLifecycle()
    val weightUiState by viewModel.weightInputState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.scaleCaptureEvents.collect {
            HapticUtil.confirm(context)
        }
    }

    // === STABLE STATE REFS (rememberUpdatedState) ===
    // Cho phép lambda onCellWeightEntered được tạo một lần duy nhất (remember {})
    // nhưng vẫn đọc được giá trị mới nhất mà không recreate → 24 ô còn lại không bị
    // invalidate khi người dùng gõ vào ô số 1.
    val currentWeightEntries by rememberUpdatedState(weightEntries)
    val currentCardState by rememberUpdatedState(currentCard)

    // Chuyển dữ liệu bảng sang PersistentList — kiểu này được Compose Compiler
    // nhận diện NATIVELY là Stable (không cần @Immutable) → WeightTableCard
    // và ColumnTotalsRow trở thành Skippable hoàn toàn theo báo cáo Compiler
    val stableTables = remember(tables) {
        tables.map { outer ->
            ImmutableTableData(
                outer.map { inner -> inner.toPersistentList() }.toPersistentList()
            )
        }.toPersistentList()
    }

    // Stable callback duy nhất cho toàn màn hình — tham chiếu KHÔNG đổi qua mọi recompose.
    // Nhờ rememberUpdatedState, lambda này luôn đọc weightEntries và card mới nhất mà
    // không cần recreate → các GridCell giữ nguyên tham chiếu callback → Skippable hoàn toàn.
    val onCellWeightEntered: (Int, Double) -> Unit = remember {
        { entryIdx, weight ->
            val entries = currentWeightEntries
            val activeCard = currentCardState
            val existingEntry = if (entryIdx < entries.size) entries[entryIdx] else null
            if (existingEntry != null && activeCard != null) {
                val netWeight = RiceCalculator.calcNetWeight(
                    rawWeight = weight,
                    bagWeight = activeCard.bagWeight,
                    impurityWeight = 0.0,
                    moisturePercent = activeCard.moisturePercent
                )
                viewModel.updateWeightEntry(
                    existingEntry.copy(
                        weight = weight,
                        bagWeight = activeCard.bagWeight,
                        impurityWeight = 0.0,
                        netWeight = netWeight
                    )
                )
            } else if (entryIdx == entries.size) {
                viewModel.addWeightEntryDirectly(cardId, weight)
                HapticUtil.tick(context)
            } else {
                appToast.warning(context.getString(R.string.weight_input_fill_consecutive_warning))
            }
        }
    }


    val liveTotalWeight = remember(weightEntries) { weightEntries.sumOf { it.weight } }
    val liveBagCount = weightEntries.size
    // T02/T08: preview lấy từ settlement (trọng lượng thật, tính off-main) — khớp DB.
    val liveNetWeight = settlement?.totalNetKg ?: 0.0
    val liveTotalAmount = settlement?.totalAmountVnd?.toDouble() ?: 0.0

    val lazyListState = rememberLazyListState()



    // Collapse animation fade hoàn toàn sau ~400px scroll
    // Nếu firstVisibleItemIndex > 0 → card đã cuộn khỏi màn hình → fade = 1.0f ngay
    val scrollFraction by remember {
        derivedStateOf {
            val firstOffset = if (lazyListState.firstVisibleItemIndex == 0) {
                lazyListState.firstVisibleItemScrollOffset.toFloat()
            } else {
                Float.MAX_VALUE
            }
            (firstOffset / 400f).coerceIn(0f, 1f)
        }
    }

    // === LAZY INIT (Performance Optimization) ===
    // Trì hoãn render hệ thống grid 25 ô × N bảng + FocusRequesters + khởi tạo TTS
    // đến khi enter animation (NAV_DURATION_MS = 300ms) hoàn tất + 50ms buffer.
    // Tại sao? Mở màn trùng với enter animation → main thread bị nghẽn:
    //   - HorizontalPager measure tất cả pages
    //   - 25 FocusRequester per table được tạo (5×5 grid)
    //   - TTS engine init bounce qua system binder dù chạy trên Dispatchers.IO
    // 350ms đảm bảo enter animation chạy mượt 60fps trước khi composition heavy
    // work bắt đầu. Gate 150ms cũ chỉ che ~½ animation → vẫn drop frame.
    val reducedMotion = LocalReducedMotion.current
    var isAnimationFinished by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            isAnimationFinished = true
        } else if (!isAnimationFinished) {
            delay(350L)
            isAnimationFinished = true
        }
    }

    // TTS init đợi đến sau animation — binder transaction tới TextToSpeech service
    // có thể block main thread vài chục ms dù launch trên IO dispatcher.
    LaunchedEffect(isAnimationFinished) {
        if (isAnimationFinished) viewModel.startTts()
    }

    // === CHECK NULL DỮ LIỆU (Đặt SAU khi các state remember đã được đăng ký) ===
    val card = currentCard
    Box(modifier = Modifier.fillMaxSize()) {
        if (card == null) {
            WeightInputEmptyOrLoadingState(
                isLoading = isLoading,
                onBack = { navController.safePopBackStack() }
            )
        } else {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    WeightInputTopBar(
                        displayName = card.traderName.ifBlank { card.name },
                        isLocked = card.isLocked,
                        liveTotalWeight = liveTotalWeight,
                        liveBagCount = liveBagCount,
                        scrollFraction = scrollFraction,
                        scaleConnectionState = weightUiState.scaleConnectionState,
                        scaleCaptureMode = weightUiState.scaleCaptureMode,
                        onBack = { navController.safePopBackStack() },
                        onLockIconClick = {
                            if (card.isLocked) {
                                viewModel.toggleCardLock(card.id)
                                HapticUtil.confirm(context)
                            } else {
                                showLockConfirmDialog = true
                            }
                        },
                        onOpenScaleSheet = {
                            HapticUtil.tick(context)
                            showBluetoothSheet = true
                        },
                        onCaptureScaleNow = { viewModel.captureCurrentScaleWeight() }
                    )
                }
            ) { paddingValues ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp)
        ) {
            // === CARD 1: Chỉ số cân ===
            // shadow() được đặt TRƯỚC clip() trong WeightMetricsCard modifier chain
            // → vẽ ở parent layer, không bị offscreen bitmap của graphicsLayer clip.
            item(key = "metrics") {
                WeightMetricsCard(
                    totalWeight = liveTotalWeight,
                    bagWeight = card.bagWeight,
                    impurityWeight = card.impurityWeight,
                    moisturePercent = card.moisturePercent,
                    netWeight = liveNetWeight,
                    pricePerKg = card.pricePerKg,
                    totalAmount = liveTotalAmount,
                    bagCount = liveBagCount,
                    isLocked = card.isLocked,
                    onBagWeightChange = onBagWeightChange,
                    onImpurityWeightChange = onImpurityWeightChange,
                    onMoistureChange = onMoistureChange,
                    onPriceChange = onPriceChange,
                    impurityIsPercent = card.impurityIsPercent,
                    bagMethodIsSampling = card.bagMethodIsSampling,
                    bagSampleCount = card.bagSampleCount,
                    bagSampleTotalWeight = card.bagSampleTotalWeight,
                    onBagMethodChange = onBagMethodChange
                )
            }

            // === Thanh chọn Bảng dữ liệu và Thêm Bảng Thủ Công [Chọn bảng nhập          + Thêm] ===
            item(key = "table_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.weight_input_select_table),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = AppColors.TextPrimary
                        )

                        if (!card.isLocked) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.incrementManualTableCount()
                                    HapticUtil.confirm(context)
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AppColors.GreenPrimary,
                                    contentColor = AppColors.OnGreenPrimary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.weight_input_add_table), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.ExtraBold))
                            }
                        }
                    }
                }
            }

            if (isAnimationFinished) {
                stableTables.forEachIndexed { pageIndex, stableTable ->
                    item(key = "weight_table_$pageIndex") {
                        val onNeedNextTable = remember { { viewModel.incrementManualTableCount() } }
                        Column(
                            modifier = Modifier.animateItem(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WeightTableCard(
                                tableIndex = pageIndex + 1,
                                stableTableData = stableTable,
                                tableIndexInList = pageIndex,
                                onNeedNextTable = onNeedNextTable,
                                onWeightEntered = onCellWeightEntered,
                                isLocked = card.isLocked,
                                weightInputMode = card.weightInputMode
                            )
                            // Truyền trực tiếp wrapper — ColumnTotalsRow tự remember tính tổng
                            // → Skippable hoàn toàn khi bảng khác thay đổi
                            ColumnTotalsRow(stableTableData = stableTable)
                        }
                    }
                }
            } else {
                item(key = "weight_table_placeholder") {
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                        cornerRadius = 16.dp
                    )
                }
            }

            // Bottom spacing
            item {
                Spacer(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .height(32.dp)
                )
            }
        }
    }

            if (showLockConfirmDialog) {
                WeightInputLockConfirmDialog(
                    onConfirm = {
                        viewModel.toggleCardLock(card.id)
                        HapticUtil.confirm(context)
                        showLockConfirmDialog = false
                    },
                    onDismiss = { showLockConfirmDialog = false }
                )
            }

            if (showBluetoothSheet) {
                BluetoothScaleSheet(
                    connectionState = weightUiState.scaleConnectionState,
                    captureMode = weightUiState.scaleCaptureMode,
                    pairedDevices = weightUiState.pairedScaleDevices,
                    hasBluetoothPermission = weightUiState.hasBluetoothPermission,
                    isBluetoothEnabled = weightUiState.isBluetoothEnabled,
                    onRefreshDevices = { viewModel.refreshScaleStatus() },
                    onSelectCaptureMode = { mode -> viewModel.setScaleCaptureMode(mode) },
                    onConnectDevice = { device -> viewModel.connectToScale(device) },
                    onConnectMockScale = { mockName -> viewModel.connectMockScale(mockName) },
                    onDisconnect = { viewModel.disconnectScale() },
                    onCaptureNow = { viewModel.captureCurrentScaleWeight() },
                    onDismiss = { showBluetoothSheet = false }
                )
            }
        }
    }
}

@Composable
private fun WeightInputEmptyOrLoadingState(
    isLoading: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Surface)
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            WeightInputSkeleton(modifier = Modifier.fillMaxSize())
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(AppDimensions.SpacingLg)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = AppColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(AppDimensions.SpacingMd))
                Text(
                    text = stringResource(R.string.weight_input_card_not_found),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = AppColors.TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(AppDimensions.SpacingSm))
                Text(
                    text = stringResource(R.string.weight_input_card_not_found_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(AppDimensions.SpacingLg))
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.GreenPrimary,
                        contentColor = AppColors.OnGreenPrimary
                    ),
                    shape = RoundedCornerShape(AppDimensions.CornerRadiusMd),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = AppDimensions.SpacingMd)
                ) {
                    Text(
                        text = stringResource(R.string.weight_input_back_content),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun WeightInputTopBar(
    displayName: String,
    isLocked: Boolean,
    liveTotalWeight: Double,
    liveBagCount: Int,
    scrollFraction: Float,
    scaleConnectionState: ScaleConnectionState,
    scaleCaptureMode: ScaleCaptureMode,
    onBack: () -> Unit,
    onLockIconClick: () -> Unit,
    onOpenScaleSheet: () -> Unit,
    onCaptureScaleNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shadowElevation = 3.dp,
        tonalElevation = 0.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.weight_input_back_content)
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = (1f - scrollFraction).coerceIn(0f, 1f)
                        }
                    )

                    val totalWeightStr = remember(liveTotalWeight) {
                        "%.1f".format(Locale.US, liveTotalWeight).replace(".", ",")
                    }
                    Text(
                        text = stringResource(
                            R.string.weight_input_collapsed_title,
                            totalWeightStr,
                            liveBagCount
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = AppColors.RemainingHighlight
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = scrollFraction.coerceIn(0f, 1f)
                        }
                    )
                }

                IconButton(onClick = onLockIconClick) {
                    if (isLocked) {
                        Icon(
                            Icons.Default.Lock,
                            stringResource(R.string.weight_input_unlock_content),
                            tint = Color.Red
                        )
                    } else {
                        Icon(
                            Icons.Default.LockOpen,
                            stringResource(R.string.weight_input_lock_content),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!isLocked) {
                BluetoothScaleToolbar(
                    connectionState = scaleConnectionState,
                    captureMode = scaleCaptureMode,
                    onOpenSheet = onOpenScaleSheet,
                    onCaptureNow = onCaptureScaleNow
                )
            }
        }
    }
}

@Composable
private fun WeightInputLockConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = AppColors.Error,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.weight_input_lock_dialog_title),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        text = {
            Text(
                text = stringResource(R.string.weight_input_lock_dialog_message),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextPrimary
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = AppColors.Error),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.weight_input_lock_confirm), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel), color = AppColors.TextSecondary)
            }
        },
        shape = RoundedCornerShape(20.dp),
        containerColor = AppColors.Surface
    )
}

@Composable
private fun BluetoothScaleToolbar(
    connectionState: ScaleConnectionState,
    captureMode: ScaleCaptureMode,
    onOpenSheet: () -> Unit,
    onCaptureNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val targetDotColor: Color
    val targetContainerColor: Color
    val statusIcon: androidx.compose.ui.graphics.vector.ImageVector
    val statusText: String

    when (connectionState) {
        ScaleConnectionState.Disconnected -> {
            targetDotColor = AppColors.TextHint
            targetContainerColor = AppColors.SurfaceContainer
            statusIcon = Icons.Default.Bluetooth
            statusText = stringResource(R.string.scale_status_disconnected)
        }

        is ScaleConnectionState.Connecting -> {
            targetDotColor = AppColors.Warning
            targetContainerColor = AppColors.Warning.copy(alpha = 0.12f)
            statusIcon = Icons.Default.Bluetooth
            statusText = stringResource(R.string.scale_status_connecting, connectionState.deviceName)
        }

        is ScaleConnectionState.Connected -> {
            val weightText = "%.1f".format(Locale.US, connectionState.liveWeightKg).replace('.', ',')
            targetDotColor = if (connectionState.isWaitingForZero) AppColors.Warning else AppColors.GreenPrimary
            targetContainerColor = AppColors.GreenSurface
            statusIcon = Icons.Default.BluetoothConnected
            statusText = when {
                connectionState.isWaitingForZero -> stringResource(R.string.scale_status_waiting_zero)
                connectionState.isStable -> stringResource(R.string.scale_status_live_stable, weightText)
                else -> stringResource(R.string.scale_status_live_weight, weightText)
            }
        }

        is ScaleConnectionState.Error -> {
            targetDotColor = AppColors.Error
            targetContainerColor = AppColors.Error.copy(alpha = 0.1f)
            statusIcon = Icons.Default.BluetoothDisabled
            statusText = stringResource(R.string.scale_status_error_short)
        }
    }

    val dotColor by animateColorAsState(
        targetValue = targetDotColor,
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "scale_dot_color"
    )
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "scale_container_color"
    )
    val dotAlpha = if (connectionState is ScaleConnectionState.Connecting && !reducedMotion) {
        rememberInfiniteTransition(label = "scale_connecting").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale_dot_alpha"
        ).value
    } else {
        1f
    }

    val chipDescription = stringResource(R.string.scale_accessibility_chip, statusText)
    val connectedState = connectionState as? ScaleConnectionState.Connected
    val quickCaptureWeightKg = connectedState
        ?.takeIf {
            captureMode == ScaleCaptureMode.SEMI_AUTO &&
                WeighValidation.isValidWeight(it.liveWeightKg)
        }
        ?.liveWeightKg
    var lastValidCaptureWeight by remember { mutableDoubleStateOf(0.0) }
    if (quickCaptureWeightKg != null) {
        lastValidCaptureWeight = quickCaptureWeightKg
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onOpenSheet,
            shape = RoundedCornerShape(24.dp),
            color = containerColor,
            border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = chipDescription
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = dotAlpha))
                )
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = if (connectionState is ScaleConnectionState.Disconnected) {
                        AppColors.TextSecondary
                    } else {
                        dotColor
                    },
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = AppColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AnimatedVisibility(
            visible = quickCaptureWeightKg != null,
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(AppMotion.DURATION_SHORT_MS)) + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = tween(AppMotion.DURATION_SHORT_MS, easing = AppMotion.EasingEmphasizedDecelerate)
                )
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(AppMotion.DURATION_MICRO_MS)) + scaleOut(
                    targetScale = 0.92f,
                    animationSpec = tween(AppMotion.DURATION_MICRO_MS)
                )
            }
        ) {
            val weightText = "%.1f".format(Locale.US, lastValidCaptureWeight).replace('.', ',')
            Button(
                onClick = onCaptureNow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = AppColors.OnGreenPrimary
                ),
                shape = RoundedCornerShape(24.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.scale_capture_button, weightText),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
        }
    }
}

// =============================================================================
// Weight Table (kept from original, cleaned up)
// =============================================================================

@Composable
private fun WeightTableCard(
    tableIndex: Int,
    stableTableData: ImmutableTableData,
    tableIndexInList: Int,
    onNeedNextTable: () -> Unit,
    onWeightEntered: (Int, Double) -> Unit,
    isLocked: Boolean,
    weightInputMode: String = "SMALL"
) {
    val tableData = stableTableData.data
    // remember(stableTableData) → tableTotal chỉ tính lại khi nội dung bảng này thay đổi
    val tableTotal = remember(stableTableData) { tableData.flatten().filterNotNull().sum() }
    val focusRequesters = remember { List(5) { List(5) { FocusRequester() } } }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.CardBg),
        elevation = CardDefaults.cardElevation(2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.GreenPrimary, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .padding(vertical = 14.dp, horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.weight_input_table_title, tableIndex), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = AppColors.OnGreenPrimary))
                val formattedTableTotal = String.format(Locale.US, "%.1f", tableTotal)
                Text(
                    text = "$formattedTableTotal " + stringResource(R.string.unit_kg),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = AppColors.OnGreenPrimary
                    )
                )
            }

            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Column headers
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(5) { i ->
                        Text(
                            stringResource(R.string.weight_input_column_header, i + 1), modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium, color = AppColors.GreenPrimary
                        )
                    }
                }

                // Grid cells - Vẽ theo cấu trúc Cột từ trên xuống (Column-Major)
                val displayRows = List(5) { r -> if (r < tableData.size) tableData[r] else List(5) { null } }
                displayRows.forEachIndexed { rowIdx, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val displayCols = List(5) { c -> if (c < row.size) row[c] else null }
                        displayCols.forEachIndexed { colIdx, weightVal ->
                            // Công thức tính index theo Cột (Column-Major)
                            val entryIdx = (tableIndexInList * 25) + (colIdx * 5) + rowIdx

                            // onWeightEntered từ screen có tham chiếu ổn định →
                            // remember chỉ cần key entryIdx, không đổi khi ô khác thay đổi
                            val onCellWeightEntered = remember(entryIdx, onWeightEntered) {
                                { weight: Double -> onWeightEntered(entryIdx, weight) }
                            }
                            val onCellNextFocus = remember(rowIdx, colIdx, onNeedNextTable) {
                                {
                                    if (rowIdx < 4) {
                                        focusRequesters[rowIdx + 1][colIdx].requestFocus()
                                    } else if (colIdx < 4) {
                                        focusRequesters[0][colIdx + 1].requestFocus()
                                    } else {
                                        onNeedNextTable()
                                    }
                                    Unit
                                }
                            }

                            GridCell(
                                value = weightVal,
                                onValueEntered = onCellWeightEntered,
                                onNextFocus = onCellNextFocus,
                                focusRequester = focusRequesters[rowIdx][colIdx],
                                isLocked = isLocked,
                                weightInputMode = weightInputMode,
                                bagNumber = entryIdx + 1,
                                tableNumber = tableIndex,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun parseWeightInput(input: String): Double? {
    val digits = input.filter { it.isDigit() }
    if (digits.isEmpty()) return null
    return digits.toDoubleOrNull()?.div(10)
}

private fun maxInputDigits(mode: String): Int = if (mode == "LARGE") 4 else 3

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GridCell(
    value: Double?,
    onValueEntered: (Double) -> Unit,
    onNextFocus: () -> Unit,
    focusRequester: FocusRequester,
    isLocked: Boolean,
    weightInputMode: String,
    bagNumber: Int,
    tableNumber: Int,
    modifier: Modifier
) {
    val displayValue = value?.let {
        String.format(Locale.US, "%.1f", it)
    } ?: ""
    // T09 (#13): nhãn vị trí bao cho TalkBack — người dùng khiếm thị biết đang
    // nhập ô nào (bao thứ mấy, bảng mấy) thay vì chỉ nghe con số trống trơn.
    val cellLabel = stringResource(R.string.weight_input_cell_label, bagNumber, tableNumber)
    val cellState = if (value != null) {
        stringResource(R.string.weight_input_cell_filled, cellLabel, displayValue)
    } else {
        stringResource(R.string.weight_input_cell_empty, cellLabel)
    }
    val textFieldState = rememberTextFieldState(initialText = displayValue)
    var lastTypedLength by remember { mutableIntStateOf(0) }
    var isFocused by remember { mutableStateOf(false) }
    var cellErrorShake by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val appToast = com.giathinh.canlua.ui.feedback.LocalAppToast.current
    val latestOnValueEntered by rememberUpdatedState(onValueEntered)
    val latestOnNextFocus by rememberUpdatedState(onNextFocus)
    val maxLen = maxInputDigits(weightInputMode)
    val digitInputTransformation = remember(maxLen) {
        InputTransformation.byValue { current, proposed ->
            if (proposed.all { it.isDigit() } && proposed.length <= maxLen) proposed else current
        }
    }

    LaunchedEffect(displayValue, isFocused) {
        if (!isFocused && textFieldState.text.toString() != displayValue) {
            textFieldState.setTextAndPlaceCursorAtEnd(displayValue)
        }
    }

    LaunchedEffect(textFieldState, isFocused, maxLen) {
        if (!isFocused) return@LaunchedEffect
        snapshotFlow { textFieldState.text.toString() }
            .distinctUntilChanged()
            .collect { input ->
                if (input.length > lastTypedLength) {
                    HapticUtil.textHandleMove(context)
                }
                lastTypedLength = input.length
                if (input.length == maxLen && input.all { it.isDigit() }) {
                    parseWeightInput(input)?.let { parsed ->
                        // T08: chỉ xóa + chuyển focus khi giá trị hợp lệ; nếu vượt
                        // 200kg giữ nguyên chữ và báo lỗi (không im lặng đánh rơi).
                        if (com.giathinh.canlua.domain.WeighValidation.isValidWeight(parsed)) {
                            textFieldState.clearText()
                            lastTypedLength = 0
                            latestOnValueEntered(parsed)
                            // Chờ kết thúc frame hiện tại để IME hoàn tất batch edit trên InputConnection cũ
                            withFrameNanos { }
                            latestOnNextFocus()
                        } else if (parsed > 0) {
                            cellErrorShake++
                            HapticUtil.error(context)
                            appToast.warning(context.getString(R.string.weight_input_invalid_weight))
                        }
                    }
                }
            }
    }

    // Auto-lift: khi cell focus, kéo cell lên trên bàn phím để không bị che.
    // bringIntoViewRequester phối hợp với .imePadding() của LazyColumn — IME pad
    // đảm bảo view rút lại, bringIntoView scroll thêm để cell nằm trong vùng visible.
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    // Viền sắc nét cho điều kiện ngoài trời nắng / màn hình giảm sáng:
    //  - Empty: nền trắng (CardBg) + viền xám đậm DividerStrong → cell rõ ranh giới
    //  - Filled: nền GreenSurface + viền GreenPrimary 1.5dp
    //  - Focused: viền GreenPrimary 2dp (dày hơn để nhận biết ô đang gõ)
    val reducedMotion = LocalReducedMotion.current
    val borderColor by animateColorAsState(
        targetValue = when {
            isFocused -> AppColors.GreenPrimary
            value != null -> AppColors.GreenPrimary
            else -> AppColors.DividerStrong
        },
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_MICRO_MS, reducedMotion),
        label = "cell_border"
    )
    val borderWidth = if (isFocused) 2.dp else 1.5.dp
    val cellBg by animateColorAsState(
        targetValue = if (value != null) AppColors.GreenSurface else AppColors.CardBg,
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_MICRO_MS, reducedMotion),
        label = "cell_bg"
    )

    Box(
        modifier = modifier
            .heightIn(min = 60.dp)
            .padding(vertical = 4.dp)
            .shake(cellErrorShake, amplitudeDp = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(cellBg)
            .border(borderWidth, borderColor, RoundedCornerShape(8.dp))
            .bringIntoViewRequester(bringIntoView)
            .then(
                if (isLocked) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        appToast.warning(context.getString(R.string.weight_input_unlock_before_edit))
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!isLocked) {
            BasicTextField(
                state = textFieldState,
                inputTransformation = digitInputTransformation,
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentHeight(Alignment.CenterVertically)
                    .semantics { contentDescription = cellLabel }
                    .focusRequester(focusRequester)
                    .onFocusChanged { state ->
                        val wasFocused = isFocused
                        isFocused = state.isFocused
                        if (state.isFocused && !wasFocused) {
                            textFieldState.clearText()
                            lastTypedLength = 0
                            // Đẩy cell vào tầm nhìn — chờ IME mở (~250ms) rồi mới scroll.
                            scope.launch {
                                delay(280L)
                                runCatching { bringIntoView.bringIntoView() }
                            }
                        }
                        if (!state.isFocused && wasFocused) {
                            val entered = textFieldState.text.toString()
                            if (entered.isNotEmpty()) {
                                textFieldState.clearText()
                                lastTypedLength = 0
                                parseWeightInput(entered)?.let {
                                    if (com.giathinh.canlua.domain.WeighValidation.isValidWeight(it)) onValueEntered(it)
                                }
                            }
                            if (textFieldState.text.toString() != displayValue) {
                                textFieldState.setTextAndPlaceCursorAtEnd(displayValue)
                            }
                        }
                    },
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                onKeyboardAction = {
                    val entered = textFieldState.text.toString()
                    val parsed = parseWeightInput(entered)
                    when {
                        parsed == null -> onNextFocus()
                        com.giathinh.canlua.domain.WeighValidation.isValidWeight(parsed) -> {
                            textFieldState.clearText()
                            lastTypedLength = 0
                            onValueEntered(parsed)
                            onNextFocus()
                        }
                        else -> appToast.warning(context.getString(R.string.weight_input_invalid_weight))
                    }
                },
                lineLimits = TextFieldLineLimits.SingleLine
            )
        } else {
            Text(
                displayValue,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = cellState
                }
            )
        }
    }
}

@Composable
private fun ColumnTotalsRow(stableTableData: ImmutableTableData) {
    // remember(stableTableData): phép tính tổng cột chỉ chạy lại khi bảng này thay đổi
    // → ColumnTotalsRow trở thành Skippable hoàn toàn khi bảng khác được cập nhật
    val totals = remember(stableTableData) { calculateColumnTotals(stableTableData.data) }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.GoldLight),
        elevation = CardDefaults.cardElevation(1.dp),
        border = BorderStroke(1.5.dp, AppColors.GoldDark.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.weight_input_column_totals), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold, color = AppColors.GoldDark))
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                totals.forEach { total ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(AppColors.SurfaceContainer.copy(alpha = 0.7f))
                            .border(1.dp, AppColors.GoldDark.copy(alpha = 0.5f), RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f", total),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = AppColors.TextPrimary
                            )
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// Logic helpers (Column-Major implementation)
// =============================================================================

private fun calculateColumnTotals(tableData: List<List<Double?>>): List<Double> {
    val totals = MutableList(5) { 0.0 }
    tableData.forEach { row ->
        row.forEachIndexed { col, weight ->
            if (col in 0..4 && weight != null) {
                totals[col] += weight
            }
        }
    }
    return totals
}

// ImmutableTableData dùng PersistentList<PersistentList<Double?>> — kiểu dữ liệu này
// được Compose Compiler nhận diện NATIVELY là Stable mà không cần @Immutable.
// Kết quả: WeightTableCard và ColumnTotalsRow được máy biên dịch xác nhận là
// "restartable AND skippable" trong báo cáo Compose Compiler Stability Reports.
data class ImmutableTableData(val data: PersistentList<PersistentList<Double?>>)
