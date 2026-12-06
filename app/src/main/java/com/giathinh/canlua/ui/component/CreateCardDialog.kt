package com.giathinh.canlua.ui.component

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContactPhone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.giathinh.canlua.R
import com.giathinh.canlua.ui.feedback.LocalAppToast
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.shake
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.SeasonOption
import com.giathinh.canlua.util.SeasonUtil

/**
 * Mode điều khiển layout của bottom sheet theo vai trò:
 * - FARMER: nông dân tạo phiếu -> owner = nông dân, counterparty = thương lái.
 * - TRADER: thương lái tạo phiếu đối chiếu -> owner = thương lái, counterparty = nông dân.
 */
enum class CreateCardMode { FARMER, TRADER }

/**
 * Bottom sheet tạo phiếu cân mới — ưu tiên nhập nhanh ngoài ruộng:
 * - Nhóm thông tin bắt buộc + giá/cọc + chip chọn nhanh giống lúa & vụ mùa lên trên.
 * - Nhóm thông tin bổ sung (SĐT, CCCD, tạp chất, độ ẩm, GPS) thu gọn thông minh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateCardBottomSheet(
    ownerName: String,
    suggestedVarieties: List<String>,
    onDismiss: () -> Unit,
    onCreate: (
        counterpartyName: String,
        counterpartyPhone: String,
        riceVariety: String,
        seasonLabel: String,
        moisturePercent: Double,
        pricePerKg: Double,
        depositAmount: Double,
        cccd: String?,
        impurityWeight: Double,
        recordLocation: Boolean
    ) -> Unit,
    mode: CreateCardMode = CreateCardMode.FARMER,
    isSubmitting: Boolean = false,
    dismissOnSubmit: Boolean = true
) {
    val context = LocalContext.current
    val appToast = LocalAppToast.current
    val contactsPermissionDeniedMsg = stringResource(R.string.create_card_contacts_permission_denied)
    val ownerLabel = if (mode == CreateCardMode.FARMER) {
        stringResource(R.string.role_farmer)
    } else {
        stringResource(R.string.role_trader)
    }
    val counterpartyLabel = if (mode == CreateCardMode.FARMER) {
        stringResource(R.string.role_trader).lowercase()
    } else {
        stringResource(R.string.role_farmer).lowercase()
    }

    val seasonOptions = remember { SeasonUtil.currentSeasonOptions() }
    val defaultSeasonOption = remember { SeasonUtil.defaultSeasonOption() }
    val initialSeasonLabel = "${stringResource(defaultSeasonOption.nameRes)} ${defaultSeasonOption.year}"

    var counterpartyName by remember { mutableStateOf("") }
    var counterpartyPhone by remember { mutableStateOf("") }
    var riceVariety by remember { mutableStateOf("") }
    var seasonLabel by remember(initialSeasonLabel) { mutableStateOf(initialSeasonLabel) }
    var cccd by remember { mutableStateOf("") }
    var recordLocation by remember { mutableStateOf(false) }

    var moistureRaw by remember { mutableStateOf("") }
    val priceState = rememberTextFieldState()
    val depositState = rememberTextFieldState()
    var impurityWeightRaw by remember { mutableStateOf("") }

    var showOptionalFields by remember { mutableStateOf(false) }
    var showCustomSeasonField by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            recordLocation = true
        } else {
            recordLocation = false
            appToast.warning(context.getString(R.string.card_detail_location_denied))
        }
    }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickContact()
    ) { uri ->
        if (uri != null) {
            val (name, phone) = readContactNameAndPhone(context, uri)
            if (phone.isNotEmpty()) counterpartyPhone = phone
            if (name.isNotEmpty() && counterpartyName.isEmpty()) counterpartyName = name
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            contactPickerLauncher.launch(null)
        } else {
            appToast.warning(contactsPermissionDeniedMsg)
        }
    }

    val launchContactPicker: () -> Unit = {
        HapticUtil.tick(context)
        val hasContactsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasContactsPermission) {
            contactPickerLauncher.launch(null)
        } else {
            permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    val toggleLocation: (Boolean) -> Unit = { checked ->
        HapticUtil.tick(context)
        if (!checked) {
            recordLocation = false
        } else if (hasLocationPermission(context)) {
            recordLocation = true
        } else {
            gpsPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    val combinedSuggestions = remember(suggestedVarieties) {
        buildVarietySuggestions(suggestedVarieties)
    }

    val validation = validateCreateCardForm(counterpartyName, riceVariety, cccd)
    val isVarietyError = showErrors && validation.isVarietyError
    val isNameError = showErrors && validation.isCounterpartyError
    val isCccdError = showErrors && validation.isCccdError
    val optionalFilledCount = countFilledOptionalFields(
        phone = counterpartyPhone,
        cccd = cccd,
        impurity = impurityWeightRaw,
        moisture = moistureRaw,
        recordLocation = recordLocation
    )

    val focusManager = LocalFocusManager.current
    val nextAction = remember(focusManager) {
        KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
    }

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.CardBg,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
        ) {
            CreateCardSheetHeader(
                mode = mode,
                ownerLine = stringResource(R.string.create_card_owner_line, ownerLabel, ownerName),
                onDismiss = onDismiss
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionLabel(stringResource(R.string.create_card_section_essential))

                RiceVarietyDropdown(
                    selected = riceVariety,
                    onSelect = { riceVariety = it },
                    suggestions = combinedSuggestions,
                    isError = isVarietyError,
                    supportingText = if (isVarietyError) {
                        { Text(stringResource(R.string.validation_variety_required)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = nextAction,
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .shake(if (isVarietyError) shakeTrigger else 0)
                )

                VarietyQuickChips(
                    suggestions = combinedSuggestions,
                    selectedVariety = riceVariety,
                    onSelect = {
                        HapticUtil.tick(context)
                        riceVariety = it
                    }
                )

                FormTextField(
                    value = counterpartyName,
                    onValueChange = { counterpartyName = it },
                    label = stringResource(R.string.create_card_counterparty_name_label, counterpartyLabel),
                    modifier = Modifier
                        .fillMaxWidth()
                        .shake(if (isNameError) shakeTrigger else 0),
                    placeholder = stringResource(
                        R.string.create_card_counterparty_name_placeholder,
                        counterpartyLabel
                    ),
                    isError = isNameError,
                    supportingText = if (isNameError) {
                        {
                            Text(
                                stringResource(
                                    R.string.validation_counterparty_required,
                                    counterpartyLabel
                                )
                            )
                        }
                    } else null,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = AppColors.GreenPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = launchContactPicker) {
                            Icon(
                                imageVector = Icons.Default.ContactPhone,
                                contentDescription = stringResource(R.string.create_card_contacts_select),
                                tint = AppColors.GreenPrimary
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = nextAction
                )

                if (counterpartyPhone.isNotBlank() && !showOptionalFields) {
                    Text(
                        text = stringResource(R.string.create_card_contact_phone_captured, counterpartyPhone),
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.GreenPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                PriceAndDepositRow(
                    priceState = priceState,
                    depositState = depositState,
                    onNextPrice = { focusManager.moveFocus(FocusDirection.Right) },
                    onDoneDeposit = { focusManager.clearFocus() }
                )

                SeasonQuickPicker(
                    options = seasonOptions,
                    selectedSeason = seasonLabel,
                    showCustomField = showCustomSeasonField,
                    onSelectOption = {
                        HapticUtil.tick(context)
                        showCustomSeasonField = false
                        seasonLabel = it
                    },
                    onToggleCustom = {
                        HapticUtil.tick(context)
                        showCustomSeasonField = !showCustomSeasonField
                    },
                    onCustomSeasonChange = { seasonLabel = it },
                    nextAction = nextAction
                )

                OptionalDetailsSection(
                    expanded = showOptionalFields,
                    filledCount = optionalFilledCount,
                    onToggleExpand = {
                        HapticUtil.tick(context)
                        showOptionalFields = !showOptionalFields
                    },
                    counterpartyLabel = counterpartyLabel,
                    counterpartyPhone = counterpartyPhone,
                    onPhoneChange = { input ->
                        val filtered = input.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }
                        if (filtered.length <= MAX_PHONE_LENGTH) counterpartyPhone = filtered
                    },
                    onPickContact = launchContactPicker,
                    cccd = cccd,
                    onCccdChange = { input ->
                        val digits = input.filter { it.isDigit() }
                        if (digits.length <= CCCD_LENGTH) cccd = digits
                    },
                    isCccdError = isCccdError,
                    shakeTrigger = shakeTrigger,
                    impurityRaw = impurityWeightRaw,
                    onImpurityChange = { impurityWeightRaw = sanitizeDecimalInput(it, MAX_IMPURITY_LENGTH) },
                    moistureRaw = moistureRaw,
                    onMoistureChange = { moistureRaw = sanitizeDecimalInput(it, MAX_MOISTURE_LENGTH) },
                    recordLocation = recordLocation,
                    onToggleLocation = toggleLocation,
                    nextAction = nextAction
                )
            }

            CreateCardSheetFooter(
                isSubmitting = isSubmitting,
                onDismiss = {
                    if (!isSubmitting) {
                        HapticUtil.tick(context)
                        onDismiss()
                    }
                },
                onSubmit = {
                    if (isSubmitting) return@CreateCardSheetFooter
                    if (!validation.isValid) {
                        showErrors = true
                        shakeTrigger++
                        if (validation.isCccdError) showOptionalFields = true
                        HapticUtil.error(context)
                    } else {
                        HapticUtil.confirm(context)
                        onCreate(
                            counterpartyName.trim(),
                            counterpartyPhone.trim(),
                            riceVariety.trim(),
                            seasonLabel.trim(),
                            moistureRaw.toDoubleOrNull() ?: 0.0,
                            priceState.text.toString().toDoubleOrNull() ?: 0.0,
                            depositState.text.toString().toDoubleOrNull() ?: 0.0,
                            cccd.trim().takeIf { it.isNotEmpty() },
                            impurityWeightRaw.toDoubleOrNull() ?: 0.0,
                            recordLocation
                        )
                        if (dismissOnSubmit) {
                            onDismiss()
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun CreateCardSheetHeader(
    mode: CreateCardMode,
    ownerLine: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.GreenSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (mode == CreateCardMode.FARMER) {
                        Icons.Filled.Agriculture
                    } else {
                        Icons.Filled.Storefront
                    },
                    contentDescription = null,
                    tint = AppColors.GreenPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.create_card_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = ownerLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    HapticUtil.tick(context)
                    onDismiss()
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.popover_close),
                    tint = AppColors.TextSecondary
                )
            }
        }
        HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.5f))
    }
}

@Composable
private fun VarietyQuickChips(
    suggestions: List<String>,
    selectedVariety: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        suggestions.forEach { variety ->
            val isSelected = selectedVariety.equals(variety, ignoreCase = true)
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(variety) },
                label = {
                    Text(
                        text = variety,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    )
                },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null,
                shape = RoundedCornerShape(10.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AppColors.GreenSurface,
                    selectedLabelColor = AppColors.GreenPrimary,
                    selectedLeadingIconColor = AppColors.GreenPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = AppColors.Divider,
                    selectedBorderColor = AppColors.GreenPrimary.copy(alpha = 0.6f)
                )
            )
        }
    }
}

@Composable
private fun PriceAndDepositRow(
    priceState: TextFieldState,
    depositState: TextFieldState,
    onNextPrice: () -> Unit,
    onDoneDeposit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            state = priceState,
            label = { Text(stringResource(R.string.create_card_price_short_label)) },
            placeholder = {
                Text(
                    stringResource(R.string.create_card_price_placeholder),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            suffix = {
                Text(
                    text = stringResource(R.string.create_card_unit_price_suffix),
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.TextHint
                )
            },
            inputTransformation = digitsOnlyInputTransformation(MAX_PRICE_DIGITS),
            outputTransformation = ThousandSeparatorOutputTransformation,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next
            ),
            onKeyboardAction = { onNextPrice() },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 60.dp),
            shape = RoundedCornerShape(12.dp),
            colors = dialogTextFieldColors()
        )

        OutlinedTextField(
            state = depositState,
            label = { Text(stringResource(R.string.create_card_deposit_short_label)) },
            placeholder = {
                Text(
                    stringResource(R.string.create_card_deposit_placeholder),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            suffix = {
                Text(
                    text = stringResource(R.string.create_card_unit_currency_suffix),
                    style = MaterialTheme.typography.labelMedium,
                    color = AppColors.TextHint
                )
            },
            inputTransformation = digitsOnlyInputTransformation(MAX_DEPOSIT_DIGITS),
            outputTransformation = ThousandSeparatorOutputTransformation,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done
            ),
            onKeyboardAction = { onDoneDeposit() },
            lineLimits = TextFieldLineLimits.SingleLine,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 60.dp),
            shape = RoundedCornerShape(12.dp),
            colors = dialogTextFieldColors()
        )
    }
}

@Composable
private fun SeasonQuickPicker(
    options: List<SeasonOption>,
    selectedSeason: String,
    showCustomField: Boolean,
    onSelectOption: (String) -> Unit,
    onToggleCustom: () -> Unit,
    onCustomSeasonChange: (String) -> Unit,
    nextAction: KeyboardActions,
    modifier: Modifier = Modifier
) {
    val optionLabels = options.map { option ->
        "${stringResource(option.nameRes)} ${option.year}"
    }
    val isCustomSelected = showCustomField ||
        (selectedSeason.isNotBlank() && selectedSeason !in optionLabels)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.weight_lot_season_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = AppColors.TextSecondary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            optionLabels.forEach { label ->
                val isSelected = !showCustomField && selectedSeason == label
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectOption(label) },
                    label = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AppColors.GreenSurface,
                        selectedLabelColor = AppColors.GreenPrimary,
                        selectedLeadingIconColor = AppColors.GreenPrimary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = AppColors.Divider,
                        selectedBorderColor = AppColors.GreenPrimary.copy(alpha = 0.6f)
                    )
                )
            }
            FilterChip(
                selected = isCustomSelected,
                onClick = onToggleCustom,
                label = {
                    Text(
                        text = stringResource(R.string.create_card_season_custom),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AppColors.GreenSurface,
                    selectedLabelColor = AppColors.GreenPrimary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isCustomSelected,
                    borderColor = AppColors.Divider,
                    selectedBorderColor = AppColors.GreenPrimary.copy(alpha = 0.6f)
                )
            )
        }

        AnimatedVisibility(
            visible = showCustomField,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            SeasonDropdown(
                selected = selectedSeason,
                onSelect = onCustomSeasonChange,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = nextAction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun OptionalDetailsSection(
    expanded: Boolean,
    filledCount: Int,
    onToggleExpand: () -> Unit,
    counterpartyLabel: String,
    counterpartyPhone: String,
    onPhoneChange: (String) -> Unit,
    onPickContact: () -> Unit,
    cccd: String,
    onCccdChange: (String) -> Unit,
    isCccdError: Boolean,
    shakeTrigger: Int,
    impurityRaw: String,
    onImpurityChange: (String) -> Unit,
    moistureRaw: String,
    onMoistureChange: (String) -> Unit,
    recordLocation: Boolean,
    onToggleLocation: (Boolean) -> Unit,
    nextAction: KeyboardActions,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCccdHelp by remember { mutableStateOf(false) }
    var showImpurityHelp by remember { mutableStateOf(false) }
    var showMoistureHelp by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "optional_chevron"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = AppColors.SurfaceContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, AppColors.Divider.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = AppColors.GreenPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.create_card_optional_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.TextPrimary
                    )
                    Text(
                        text = if (filledCount > 0) {
                            stringResource(R.string.create_card_optional_filled_count, filledCount)
                        } else {
                            stringResource(R.string.create_card_optional_section_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (filledCount > 0) AppColors.GreenPrimary else AppColors.TextHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) {
                        stringResource(R.string.settings_collapse)
                    } else {
                        stringResource(R.string.settings_expand)
                    },
                    tint = AppColors.TextSecondary,
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation }
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.5f))

                    Text(
                        text = stringResource(R.string.create_card_weight_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextHint
                    )

                    OutlinedTextField(
                        value = counterpartyPhone,
                        onValueChange = onPhoneChange,
                        label = {
                            Text(
                                stringResource(
                                    R.string.create_card_counterparty_phone_label,
                                    counterpartyLabel
                                )
                            )
                        },
                        placeholder = {
                            Text(
                                stringResource(R.string.create_card_counterparty_phone_placeholder),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = nextAction,
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = onPickContact) {
                                Icon(
                                    imageVector = Icons.Default.ContactPhone,
                                    contentDescription = stringResource(R.string.create_card_contacts_select),
                                    tint = AppColors.GreenPrimary
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogTextFieldColors()
                    )

                    OutlinedTextField(
                        value = cccd,
                        onValueChange = onCccdChange,
                        label = { Text(stringResource(R.string.create_card_cccd_label)) },
                        placeholder = {
                            Text(
                                stringResource(R.string.create_card_cccd_placeholder),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        isError = isCccdError,
                        supportingText = when {
                            isCccdError -> {
                                { Text(stringResource(R.string.validation_cccd_length)) }
                            }
                            cccd.isNotEmpty() -> {
                                { Text(stringResource(R.string.create_card_cccd_counter, cccd.length)) }
                            }
                            else -> null
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    HapticUtil.tick(context)
                                    showCccdHelp = !showCccdHelp
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = stringResource(R.string.create_card_cccd_help_content_desc),
                                    tint = AppColors.GreenPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = nextAction,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .shake(if (isCccdError) shakeTrigger else 0),
                        shape = RoundedCornerShape(12.dp),
                        colors = dialogTextFieldColors()
                    )

                    InlineFieldHelpHint(
                        visible = showCccdHelp,
                        title = stringResource(R.string.create_card_cccd_help_title),
                        description = stringResource(R.string.create_card_cccd_help_description),
                        onDismiss = { showCccdHelp = false }
                    )

                    ImpurityAndMoistureRow(
                        impurityRaw = impurityRaw,
                        onImpurityChange = onImpurityChange,
                        moistureRaw = moistureRaw,
                        onMoistureChange = onMoistureChange,
                        onToggleImpurityHelp = {
                            HapticUtil.tick(context)
                            showImpurityHelp = !showImpurityHelp
                        },
                        onToggleMoistureHelp = {
                            HapticUtil.tick(context)
                            showMoistureHelp = !showMoistureHelp
                        },
                        nextAction = nextAction
                    )

                    InlineFieldHelpHint(
                        visible = showImpurityHelp,
                        title = stringResource(R.string.create_card_impurity_help_title),
                        description = stringResource(R.string.create_card_impurity_help_description),
                        onDismiss = { showImpurityHelp = false }
                    )

                    InlineFieldHelpHint(
                        visible = showMoistureHelp,
                        title = stringResource(R.string.create_card_moisture_help_title),
                        description = stringResource(R.string.create_card_moisture_help_description),
                        onDismiss = { showMoistureHelp = false }
                    )

                    GpsLocationOptionRow(
                        recordLocation = recordLocation,
                        onToggleLocation = onToggleLocation
                    )
                }
            }
        }
    }
}

@Composable
private fun ImpurityAndMoistureRow(
    impurityRaw: String,
    onImpurityChange: (String) -> Unit,
    moistureRaw: String,
    onMoistureChange: (String) -> Unit,
    onToggleImpurityHelp: () -> Unit,
    onToggleMoistureHelp: () -> Unit,
    nextAction: KeyboardActions,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = impurityRaw,
            onValueChange = onImpurityChange,
            label = {
                Text(
                    stringResource(R.string.create_card_impurity_weight_label),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            placeholder = {
                Text(
                    stringResource(R.string.create_card_impurity_weight_placeholder),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            trailingIcon = {
                IconButton(onClick = onToggleImpurityHelp) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.create_card_impurity_help_content_desc),
                        tint = AppColors.GreenPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next
            ),
            keyboardActions = nextAction,
            singleLine = true,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 60.dp),
            shape = RoundedCornerShape(12.dp),
            colors = dialogTextFieldColors()
        )

        OutlinedTextField(
            value = moistureRaw,
            onValueChange = onMoistureChange,
            label = {
                Text(
                    stringResource(R.string.create_card_moisture_label),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            placeholder = {
                Text(
                    stringResource(R.string.create_card_moisture_placeholder),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            trailingIcon = {
                IconButton(onClick = onToggleMoistureHelp) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.create_card_moisture_help_content_desc),
                        tint = AppColors.GreenPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done
            ),
            singleLine = true,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 60.dp),
            shape = RoundedCornerShape(12.dp),
            colors = dialogTextFieldColors()
        )
    }
}

@Composable
private fun GpsLocationOptionRow(
    recordLocation: Boolean,
    onToggleLocation: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = recordLocation,
                role = Role.Switch,
                onValueChange = onToggleLocation
            ),
        shape = RoundedCornerShape(12.dp),
        color = if (recordLocation) AppColors.GreenSurface.copy(alpha = 0.6f) else AppColors.CardBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (recordLocation) AppColors.GreenPrimary.copy(alpha = 0.5f) else AppColors.Divider
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.LocationOn,
                contentDescription = null,
                tint = if (recordLocation) AppColors.GreenPrimary else AppColors.TextSecondary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.create_card_gps_title),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary
                )
                Text(
                    text = stringResource(R.string.create_card_gps_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
            }
            Switch(
                checked = recordLocation,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppColors.GreenPrimary,
                    uncheckedThumbColor = AppColors.TextHint,
                    uncheckedTrackColor = AppColors.SurfaceContainer
                )
            )
        }
    }
}

@Composable
private fun CreateCardSheetFooter(
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    isSubmitting: Boolean = false
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = AppColors.Divider.copy(alpha = 0.6f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AppColors.Divider)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = AppColors.TextSecondary,
                    fontWeight = FontWeight.Medium
                )
            }
            Button(
                onClick = onSubmit,
                enabled = !isSubmitting,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = AppColors.OnGreenPrimary
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = AppColors.OnGreenPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.create_card_submit),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun InlineFieldHelpHint(
    visible: Boolean,
    title: String,
    description: String,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = AppColors.GreenSurface,
            border = BorderStroke(1.dp, AppColors.GreenPrimary.copy(alpha = 0.25f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.GreenPrimary
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.popover_close),
                        tint = AppColors.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// OutputTransformation: Tự động chèn dấu chấm phân cách phần ngàn
// ─────────────────────────────────────────────────────────────────────────────
object ThousandSeparatorOutputTransformation : OutputTransformation {
    private const val THOUSAND_GROUP_SIZE = 3

    override fun TextFieldBuffer.transformOutput() {
        val len = length
        if (len <= THOUSAND_GROUP_SIZE || !asCharSequence().all { it.isDigit() }) return
        var pos = len - THOUSAND_GROUP_SIZE
        while (pos > 0) {
            insert(pos, ".")
            pos -= THOUSAND_GROUP_SIZE
        }
    }
}

fun digitsOnlyInputTransformation(maxLength: Int? = null): InputTransformation =
    InputTransformation.byValue { current, proposed ->
        val digits = proposed.filter { it.isDigit() }
        if (maxLength != null && digits.length > maxLength) current else digits
    }

// ─────────────────────────────────────────────────────────────────────────────
// Shared Helpers
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = AppColors.GreenPrimary,
        letterSpacing = TextUnit(1f, TextUnitType.Sp)
    )
}

@Composable
private fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
        isError = isError,
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = true,
        modifier = modifier.heightIn(min = 60.dp),
        shape = RoundedCornerShape(12.dp),
        colors = dialogTextFieldColors()
    )
}

@Composable
private fun dialogTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    focusedLabelColor = AppColors.GreenPrimary,
    unfocusedLabelColor = AppColors.TextHint,
    focusedBorderColor = AppColors.GreenPrimary,
    unfocusedBorderColor = AppColors.Divider
)

private fun readContactNameAndPhone(context: Context, uri: Uri): Pair<String, String> {
    val contentResolver = context.contentResolver
    var name = ""
    var phone = ""
    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use
        val idCol = cursor.getColumnIndex(ContactsContract.Contacts._ID)
        val nameCol = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
        val id = if (idCol >= 0) cursor.getString(idCol).orEmpty() else ""
        val contactName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
        if (contactName.isNotEmpty()) name = contactName

        val hasPhoneCol = cursor.getColumnIndex(ContactsContract.Contacts.HAS_PHONE_NUMBER)
        val hasPhone = if (hasPhoneCol >= 0) cursor.getInt(hasPhoneCol) else 0
        if (hasPhone > 0 && id.isNotEmpty()) {
            phone = queryFirstPhoneNumber(contentResolver, id)
        }
    }
    val cleanedPhone = phone.replace(Regex("[^\\d+]"), "")
    return name to cleanedPhone
}

private fun queryFirstPhoneNumber(contentResolver: ContentResolver, contactId: String): String {
    contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        null,
        ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
        arrayOf(contactId),
        null
    )?.use { phoneCursor ->
        if (!phoneCursor.moveToFirst()) return ""
        val numberCol = phoneCursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        return if (numberCol >= 0) phoneCursor.getString(numberCol).orEmpty() else ""
    }
    return ""
}

private fun hasLocationPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
}

private const val MAX_PHONE_LENGTH = 15
private const val CCCD_LENGTH = 12
private const val MAX_IMPURITY_LENGTH = 5
private const val MAX_MOISTURE_LENGTH = 4
private const val MAX_PRICE_DIGITS = 7
private const val MAX_DEPOSIT_DIGITS = 10
