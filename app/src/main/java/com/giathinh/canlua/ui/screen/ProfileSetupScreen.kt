package com.giathinh.canlua.ui.screen

import com.giathinh.canlua.R

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.giathinh.canlua.ui.motion.AppMotion
import com.giathinh.canlua.ui.motion.LocalReducedMotion
import com.giathinh.canlua.ui.motion.pressScale
import com.giathinh.canlua.ui.theme.AppColors
import com.giathinh.canlua.ui.util.shake
import com.giathinh.canlua.ui.viewmodel.ProfileViewModel
import com.giathinh.canlua.util.HapticUtil
import com.giathinh.canlua.util.TrackScreenRender

private const val CCCD_REQUIRED_LEN = 12

enum class UserRole { FARMER, TRADER, STAFF }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetupScreen(
    navController: NavController,
    viewModel: ProfileViewModel = hiltViewModel(),
    onComplete: (() -> Unit)? = null
) {
    TrackScreenRender("profile_setup")
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var region by rememberSaveable { mutableStateOf("") }
    var cccd by remember { mutableStateOf("") }
    var roleName by rememberSaveable { mutableStateOf(UserRole.FARMER.name) }
    val role = remember(roleName) { UserRole.valueOf(roleName) }
    var showErrors by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var isSaving by remember { mutableStateOf(false) }

    val isNameError = showErrors && name.isBlank()
    val isCccdError = showErrors && cccd.isNotEmpty() && cccd.length != CCCD_REQUIRED_LEN

    val submitProfile: () -> Unit = {
        focusManager.clearFocus()
        if (isSaving) {
            // ignore rapid duplicate taps
        } else if (name.isBlank() || (cccd.isNotEmpty() && cccd.length != CCCD_REQUIRED_LEN)) {
            showErrors = true
            shakeTrigger++
            HapticUtil.error(context)
        } else {
            isSaving = true
            HapticUtil.confirm(context)
            viewModel.saveProfile(
                name = name,
                phone = phone,
                region = region,
                note = "",
                role = role,
                cccd = cccd,
                username = "",
                onSaved = {
                    isSaving = false
                    if (onComplete != null) {
                        onComplete()
                    } else {
                        navController.navigate("main") {
                            popUpTo("login") { inclusive = true }
                        }
                    }
                }
            )
        }
    }

    Scaffold(
        containerColor = Color.Transparent
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            AppColors.GreenSurface,
                            AppColors.Surface,
                            AppColors.WeightSurface
                        )
                    )
                )
                .padding(paddingValues)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(36.dp))
            
            Text(
                text = stringResource(R.string.profile_setup_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = AppColors.TextPrimary
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            Text(
                text = stringResource(R.string.profile_setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            
            Spacer(modifier = Modifier.height(32.dp))
            
            // Role Selection Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                RoleSelectionCard(
                    modifier = Modifier.weight(1f),
                    title = stringResource(R.string.role_farmer),
                    icon = Icons.Default.Agriculture,
                    isSelected = role == UserRole.FARMER,
                    onClick = {
                        HapticUtil.tick(context)
                        roleName = UserRole.FARMER.name
                    }
                )

                RoleSelectionCard(
                    modifier = Modifier.weight(1f),
                    title = stringResource(R.string.role_trader),
                    icon = Icons.Default.Storefront,
                    isSelected = role == UserRole.TRADER,
                    onClick = {
                        HapticUtil.tick(context)
                        roleName = UserRole.TRADER.name
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.profile_setup_role_hint),
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            
            Spacer(modifier = Modifier.height(28.dp))
            
            // Form Fields
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.profile_setup_name_label)) },
                isError = isNameError,
                supportingText = if (isNameError) {
                    { Text(stringResource(R.string.profile_setup_name_required)) }
                } else null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .shake(if (isNameError) shakeTrigger else 0),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                colors = profileSetupTextFieldColors()
            )
            
            Spacer(modifier = Modifier.height(18.dp))
            
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text(stringResource(R.string.profile_setup_phone_label)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                colors = profileSetupTextFieldColors()
            )
            
            Spacer(modifier = Modifier.height(18.dp))
            
            OutlinedTextField(
                value = region,
                onValueChange = { region = it },
                label = { Text(stringResource(R.string.profile_setup_region_label)) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                colors = profileSetupTextFieldColors()
            )
            
            Spacer(modifier = Modifier.height(18.dp))
            
            OutlinedTextField(
                value = cccd,
                onValueChange = { input ->
                    val digits = input.filter { it.isDigit() }
                    if (digits.length <= CCCD_REQUIRED_LEN) cccd = digits
                },
                label = { Text(stringResource(R.string.profile_setup_cccd_label)) },
                isError = isCccdError,
                supportingText = if (isCccdError) {
                    { Text(stringResource(R.string.validation_cccd_length)) }
                } else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { submitProfile() }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .shake(if (isCccdError) shakeTrigger else 0),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                colors = profileSetupTextFieldColors()
            )
            
            Spacer(modifier = Modifier.height(40.dp))
            
            Button(
                onClick = submitProfile,
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.GreenPrimary,
                    contentColor = Color.White,
                    disabledContainerColor = AppColors.GreenPrimary.copy(alpha = 0.55f),
                    disabledContentColor = Color.White.copy(alpha = 0.85f)
                )
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.profile_setup_saving),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.profile_setup_complete),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun profileSetupTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.GreenPrimary,
    unfocusedBorderColor = AppColors.Divider,
    focusedLabelColor = AppColors.GreenPrimary,
    unfocusedLabelColor = AppColors.TextSecondary,
    focusedTextColor = AppColors.TextPrimary,
    unfocusedTextColor = AppColors.TextPrimary,
    cursorColor = AppColors.GreenPrimary,
    focusedContainerColor = AppColors.SurfaceContainer,
    unfocusedContainerColor = AppColors.SurfaceContainer
)

@Composable
fun RoleSelectionCard(
    modifier: Modifier = Modifier,
    title: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    locked: Boolean = false,
    subtitle: String? = null
) {
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val backgroundColor by animateColorAsState(
        targetValue = when {
            locked -> AppColors.SurfaceContainer
            isSelected -> AppColors.GreenPrimary.copy(alpha = 0.12f)
            else -> AppColors.CardBg
        },
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "role_card_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            locked -> AppColors.TextSecondary.copy(alpha = 0.5f)
            isSelected -> AppColors.GreenPrimary
            else -> AppColors.TextPrimary
        },
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "role_card_fg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            locked -> AppColors.Divider
            isSelected -> AppColors.GreenPrimary
            else -> AppColors.Divider
        },
        animationSpec = AppMotion.standardTween(AppMotion.DURATION_SHORT_MS, reducedMotion),
        label = "role_card_border"
    )

    Card(
        modifier = modifier
            .height(140.dp)
            .pressScale(interactionSource = interactionSource, enabled = !locked, pressedScale = 0.97f)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = backgroundColor),
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 4.dp else 0.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    modifier = Modifier.size(44.dp),
                    tint = contentColor
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.7f)
                    )
                }
            }
            if (locked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.profile_setup_locked_content),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(18.dp),
                    tint = contentColor.copy(alpha = 0.7f)
                )
            }
        }
    }
}

