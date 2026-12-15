package com.adriantache.antigravitywrapper.ui.components

import android.view.InputDevice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adriantache.antigravitywrapper.bridge.ComposerBridgeProtocol
import com.adriantache.antigravitywrapper.bridge.ComposerState
import com.adriantache.antigravitywrapper.bridge.ModelOption
import com.adriantache.antigravitywrapper.bridge.PermissionOption
import com.adriantache.antigravitywrapper.bridge.SlashCommandOption
import com.adriantache.antigravitywrapper.bridge.UsageQuotaItem
import com.adriantache.antigravitywrapper.bridge.UsageSection

private val ComposerBackdrop = Color(0xFF101010)
private val ComposerCardBg = Color(0xFF1A1A1D)
private val ComposerBorder = Color(0xFF2D2D32)
private val ComposerChipBg = Color(0xFF242429)
private val ComposerMutedText = Color(0xFF9A9AA2)

internal enum class EnterKeyAction {
    SEND,
    CONSUME_ONLY,
    PASS_THROUGH
}

internal fun resolveExternalKeyboardEnterAction(
    isEnterKey: Boolean,
    isHardwareKeyboard: Boolean,
    isShiftPressed: Boolean,
    isKeyDown: Boolean,
    repeatCount: Int,
    canSend: Boolean
): EnterKeyAction {
    if (!isEnterKey || !isHardwareKeyboard || isShiftPressed) {
        return EnterKeyAction.PASS_THROUGH
    }
    return if (isKeyDown && repeatCount == 0 && canSend) {
        EnterKeyAction.SEND
    } else {
        EnterKeyAction.CONSUME_ONLY
    }
}

internal fun shouldConsumeUnconsumedDirectionalKey(key: Key): Boolean =
    key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight

internal fun isDirectionalKeyCode(keyCode: Int): Boolean =
    keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP ||
        keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN ||
        keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
        keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT

/**
 * Compose Foundation's internal `interceptDPadAndMoveFocus` checks
 * `event.source == InputDevice.SOURCE_KEYBOARD` (exact equality == 257) in `onPreviewKeyEvent`.
 * Physical Bluetooth/USB/book-cover keyboards and soft keyboards often emit arrow keys with
 * composite or D-pad sources (e.g. `SOURCE_KEYBOARD or SOURCE_DPAD` = 0x301, or `SOURCE_UNKNOWN` = 0),
 * causing `CoreTextField` to call `focusManager.moveFocus(FocusDirection.Right)` instead of moving
 * the text cursor — which in Compose UI 1.13+ triggers `moveFocusInChildrenViewFocusFix` into the
 * sibling `AndroidView(WebView)` *before* `FocusProperties.Cancel` is checked.
 *
 * Normalizing directional key events to `InputDevice.SOURCE_KEYBOARD` lets `BasicTextField` move
 * the text cursor normally while keeping focus locked inside the native input.
 */
internal fun normalizeDirectionalKeyEventSource(nativeEvent: android.view.KeyEvent) {
    if (isDirectionalKeyCode(nativeEvent.keyCode) &&
        nativeEvent.source != InputDevice.SOURCE_KEYBOARD
    ) {
        nativeEvent.source = InputDevice.SOURCE_KEYBOARD
    }
}

private fun isHardwareKeyboardEvent(nativeEvent: android.view.KeyEvent): Boolean {
    if (nativeEvent.deviceId <= 0) return false
    val device = InputDevice.getDevice(nativeEvent.deviceId) ?: return false
    return !device.isVirtual &&
        (device.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
}

@Composable
fun NativeComposerBar(
    modifier: Modifier = Modifier,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    composerState: ComposerState,
    attachedFileNames: List<String> = emptyList(),
    isAttaching: Boolean = false,
    isSending: Boolean,
    showVoiceButton: Boolean,
    isVoiceListening: Boolean = false,
    isFloatingOverlay: Boolean = false,
    isUsageOpen: Boolean = false,
    isControlsMenuOpen: Boolean = false,
    isSlashMenuOpen: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onSlashMenuMoveSelection: (Int) -> Unit = {},
    onSlashMenuConfirmSelection: () -> Boolean = { false },
    onSlashMenuDismiss: () -> Unit = {},
    onSend: (fromHardwareKeyboard: Boolean) -> Unit,
    onStop: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenUsage: () -> Unit = {},
    onOpenPermissionsPicker: () -> Unit,
    onAttachClick: () -> Unit,
    onClearAttachments: () -> Unit = {},
    onVoiceClick: () -> Unit,
    onToggleControlsMenu: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isFloatingOverlay) Color.Transparent else ComposerBackdrop,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            // Concentric corner math with uniform 8.dp card padding:
            // Top: 32.dp pill controls (16.dp radius) + 8.dp padding = 24.dp
            // Bottom: 44.dp circular buttons (22.dp radius) + 8.dp padding = 30.dp
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = 24.dp,
                    topEnd = 24.dp,
                    bottomStart = 30.dp,
                    bottomEnd = 30.dp
                ),
                color = ComposerCardBg,
                border = BorderStroke(1.dp, ComposerBorder),
                shadowElevation = if (isFloatingOverlay) 8.dp else 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Top bar: Model selector chip, Permissions chip, and Quick controls menu button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (composerState.currentModel.isNotBlank()) {
                                ComposerSelectorChip(
                                    icon = Icons.Default.AutoAwesome,
                                    label = composerState.currentModel,
                                    onClick = onOpenModelPicker
                                )

                                // Direct 1-tap Usage toggle button next to the model selector
                                Surface(
                                    shape = CircleShape,
                                    color = if (isUsageOpen) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    } else {
                                        ComposerChipBg
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .focusProperties { canFocus = false }
                                        .clickable(onClick = onOpenUsage)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.BarChart,
                                            contentDescription = "View Usage",
                                            tint = if (isUsageOpen) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White.copy(alpha = 0.85f)
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            if (composerState.currentPermissions.isNotBlank()) {
                                ComposerSelectorChip(
                                    icon = Icons.Default.Shield,
                                    label = composerState.currentPermissions,
                                    onClick = onOpenPermissionsPicker
                                )
                            }
                        }

                        // Quick controls & settings floating menu toggle
                        Surface(
                            shape = CircleShape,
                            color = if (isControlsMenuOpen) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            } else {
                                Color.Transparent
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .focusProperties { canFocus = false }
                                .clickable(onClick = onToggleControlsMenu)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = if (isControlsMenuOpen) {
                                        "Close controls menu"
                                    } else {
                                        "Open controls menu"
                                    },
                                    tint = if (isControlsMenuOpen) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        ComposerMutedText
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Attached files preview row
                    if (attachedFileNames.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            attachedFileNames.forEach { fileName ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ComposerChipBg
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AttachFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = fileName,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = ComposerChipBg,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .focusProperties { canFocus = false }
                                    .clickable(onClick = onClearAttachments)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear attachments",
                                        tint = ComposerMutedText,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    val text = value.text
                    val hasContent = text.isNotBlank() || attachedFileNames.isNotEmpty()
                    val showStop = composerState.isGenerating && !hasContent && !isSending
                    val canSend = hasContent && !isSending

                    // Bottom bar: Attach + Native TextField + Optional Voice + Large Send/Stop
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (composerState.hasAttach) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(ComposerChipBg)
                                    .focusProperties { canFocus = false }
                                    .clickable(enabled = !isAttaching, onClick = onAttachClick),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isAttaching) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Attach file",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Native Compose TextField for buttery 120Hz typing
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp, max = 148.dp)
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (text.isEmpty()) {
                                Text(
                                    text = if (isVoiceListening) "Listening…" else "Ask anything…",
                                    style = TextStyle(
                                        color = if (isVoiceListening) Color(0xFFE57373) else ComposerMutedText,
                                        fontSize = 15.sp,
                                        lineHeight = 21.sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = value,
                                onValueChange = onValueChange,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (focusRequester != null) {
                                            Modifier.focusRequester(focusRequester)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .onFocusChanged { focusState ->
                                        onFocusChanged(focusState.isFocused)
                                    }
                                    .focusProperties {
                                        up = FocusRequester.Cancel
                                        down = FocusRequester.Cancel
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                        next = FocusRequester.Cancel
                                        previous = FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (shouldConsumeUnconsumedDirectionalKey(keyEvent.key)) {
                                            normalizeDirectionalKeyEventSource(keyEvent.nativeKeyEvent)
                                        }
                                        val isEnter = keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter
                                        if (isSlashMenuOpen && keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.Escape -> {
                                                    onSlashMenuDismiss()
                                                    return@onPreviewKeyEvent true
                                                }
                                                Key.DirectionDown -> {
                                                    onSlashMenuMoveSelection(1)
                                                    return@onPreviewKeyEvent true
                                                }
                                                Key.DirectionUp -> {
                                                    onSlashMenuMoveSelection(-1)
                                                    return@onPreviewKeyEvent true
                                                }
                                                Key.Tab -> {
                                                    if (onSlashMenuConfirmSelection()) {
                                                        return@onPreviewKeyEvent true
                                                    }
                                                }
                                                else -> {
                                                    if (isEnter &&
                                                        isHardwareKeyboardEvent(keyEvent.nativeKeyEvent) &&
                                                        !keyEvent.isShiftPressed &&
                                                        keyEvent.nativeKeyEvent.repeatCount == 0 &&
                                                        onSlashMenuConfirmSelection()
                                                    ) {
                                                        return@onPreviewKeyEvent true
                                                    }
                                                }
                                            }
                                        }
                                        val action = resolveExternalKeyboardEnterAction(
                                            isEnterKey = isEnter,
                                            isHardwareKeyboard = isHardwareKeyboardEvent(keyEvent.nativeKeyEvent),
                                            isShiftPressed = keyEvent.isShiftPressed,
                                            isKeyDown = keyEvent.type == KeyEventType.KeyDown,
                                            repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                            canSend = canSend
                                        )
                                        when (action) {
                                            EnterKeyAction.SEND -> {
                                                onSend(true)
                                                true
                                            }
                                            EnterKeyAction.CONSUME_ONLY -> true
                                            EnterKeyAction.PASS_THROUGH -> false
                                        }
                                    }
                                    .onKeyEvent { keyEvent ->
                                        shouldConsumeUnconsumedDirectionalKey(keyEvent.key)
                                    },
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences
                                ),
                                maxLines = 6
                            )
                        }

                        // Optional Voice button (off by default, clearly spaced away from Send)
                        if (showVoiceButton) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (isVoiceListening) Color(0xFFD94A4A) else ComposerChipBg)
                                    .focusProperties { canFocus = false }
                                    .clickable(onClick = onVoiceClick),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isVoiceListening) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = if (isVoiceListening) "Stop voice input" else "Start voice input",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        // Large 44dp Send / Stop button (matched to Attach button for concentric symmetry)
                        val buttonColor = when {
                            showStop -> Color(0xFFD94A4A)
                            canSend -> MaterialTheme.colorScheme.primary
                            else -> ComposerChipBg
                        }
                        val iconTint = when {
                            showStop -> Color.White
                            canSend -> MaterialTheme.colorScheme.onPrimary
                            else -> ComposerMutedText
                        }

                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(buttonColor)
                                .focusProperties { canFocus = false }
                                .clickable(enabled = showStop || canSend) {
                                    if (showStop) onStop() else onSend(false)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isSending -> CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                showStop -> Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop generating",
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Default.ArrowUpward,
                                    contentDescription = "Send message",
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerSelectorChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = ComposerChipBg,
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = ComposerMutedText,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerBottomSheet(
    models: List<ModelOption>,
    isLoading: Boolean,
    hasViewUsage: Boolean = false,
    subOptionsTitle: String? = null,
    subOptions: List<ModelOption> = emptyList(),
    onBackFromSubOptions: () -> Unit = {},
    onSelect: (ModelOption) -> Unit,
    onSelectSubOption: (ModelOption) -> Unit = {},
    onOpenUsage: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val showingSubOptions = !subOptionsTitle.isNullOrBlank() && subOptions.isNotEmpty()
    val displayedItems = if (showingSubOptions) subOptions else models

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ComposerCardBg,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showingSubOptions) {
                    IconButton(
                        onClick = onBackFromSubOptions,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to models",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (showingSubOptions) subOptionsTitle.orEmpty() else "Select Model",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
            HorizontalDivider(color = ComposerBorder)

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                displayedItems.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No models available right now.",
                            color = ComposerMutedText,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                    ) {
                        items(displayedItems) { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (option.isDisabled) 0.45f else 1f)
                                    .clickable(enabled = !option.isDisabled) {
                                        if (showingSubOptions) onSelectSubOption(option) else onSelect(option)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    val showEffortInline = option.effort.isNotBlank() && option.effort.length <= 12
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = option.name,
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = if (option.isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (showEffortInline) {
                                            Text(
                                                text = option.effort,
                                                color = ComposerMutedText,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (option.effort.isNotBlank() && !showEffortInline) {
                                        Text(
                                            text = option.effort,
                                            color = ComposerMutedText,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (option.badge.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = ComposerChipBg
                                    ) {
                                        Text(
                                            text = option.badge,
                                            color = if (option.badge.equals("New", ignoreCase = true)) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                ComposerMutedText
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                if (option.isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!showingSubOptions && hasViewUsage) {
                        HorizontalDivider(color = ComposerBorder)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenUsage)
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "View Usage",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = ComposerMutedText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsPickerBottomSheet(
    options: List<PermissionOption>,
    isLoading: Boolean,
    onSelect: (PermissionOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ComposerCardBg,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Agent Permissions",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = ComposerBorder)

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                options.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No permission presets found.",
                            color = ComposerMutedText,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(options) { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(option) }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.label,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = if (option.isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    if (option.description.isNotBlank()) {
                                        Text(
                                            text = option.description,
                                            color = ComposerMutedText,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                                if (option.isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact floating Usage card rendered directly above NativeComposerBar inside the main layout
 * (not a ModalBottomSheet / Dialog window) so opening it never steals focus or dismisses the
 * soft or external keyboard.
 */
@Composable
fun UsageOverlayCard(
    modifier: Modifier = Modifier,
    sections: List<UsageSection>,
    currentModel: String,
    isLoading: Boolean,
    showAllSections: Boolean,
    onToggleShowAll: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWebUsage: () -> Unit,
    onDismiss: () -> Unit
) {
    val displayedSections = if (showAllSections) {
        sections
    } else {
        ComposerBridgeProtocol.filterRelevantUsageSections(sections, currentModel)
    }
    val hasMultipleSections = sections.size > 1
    val headerTitle = when {
        !showAllSections && displayedSections.size == 1 -> displayedSections[0].title
        else -> "Usage"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        shape = RoundedCornerShape(24.dp),
        color = ComposerCardBg,
        border = BorderStroke(1.dp, ComposerBorder),
        shadowElevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.BarChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = headerTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (hasMultipleSections) {
                    Surface(
                        shape = CircleShape,
                        color = ComposerChipBg,
                        modifier = Modifier
                            .height(26.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleShowAll)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (showAllSections) "Current" else "All",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isLoading, onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh usage",
                        tint = ComposerMutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close usage",
                        tint = ComposerMutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                displayedSections.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Couldn't read usage data",
                            color = ComposerMutedText,
                            fontSize = 12.sp
                        )
                        Surface(
                            shape = CircleShape,
                            color = ComposerChipBg,
                            modifier = Modifier
                                .height(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onOpenWebUsage)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Open web view",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        displayedSections.forEachIndexed { secIdx, section ->
                            if (secIdx > 0) {
                                HorizontalDivider(color = ComposerBorder.copy(alpha = 0.7f))
                            }
                            if (displayedSections.size > 1) {
                                Text(
                                    text = section.title,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            // Place short-term (5h) tile first, then Weekly, side-by-side
                            val orderedItems = section.items.sortedBy { item ->
                                when {
                                    item.label.contains("5h", ignoreCase = true) -> 0
                                    item.label.contains("weekly", ignoreCase = true) -> 1
                                    else -> 2
                                }
                            }
                            orderedItems.chunked(2).forEach { rowItems ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { item ->
                                        UsageStatTile(
                                            item = item,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                        )
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageStatTile(
    item: UsageQuotaItem,
    modifier: Modifier = Modifier
) {
    val shortLabel = item.label
        .replace(Regex("\\s*limit$", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifEmpty { item.label }
    val shortReset = item.resetText
        .replace(Regex("^Resets\\s+", RegexOption.IGNORE_CASE), "")
        .trim()
    val percentDisplay = if (item.percentLeft in 0..100) {
        "${item.percentLeft}%"
    } else {
        item.percentText
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ComposerChipBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (item.percentLeft in 0..100) {
                UsageRingGauge(
                    percentLeft = item.percentLeft,
                    sizeDp = 24
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (percentDisplay.isNotBlank()) {
                        Text(
                            text = percentDisplay,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = shortLabel,
                        color = ComposerMutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (shortReset.isNotBlank()) {
                    Text(
                        text = shortReset,
                        color = ComposerMutedText.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageRingGauge(
    percentLeft: Int,
    sizeDp: Int = 24
) {
    val gaugeColor = when {
        percentLeft >= 40 -> Color(0xFF4CAF50)
        percentLeft >= 15 -> Color(0xFFFFB300)
        else -> Color(0xFFE55353)
    }
    val trackColor = Color(0xFF33373E)

    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val strokeWidth = 2.8.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke
        )
        val sweep = (percentLeft / 100f) * 360f
        if (sweep > 0f) {
            drawArc(
                color = gaugeColor,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                style = stroke
            )
        }
    }
}

/**
 * Compact floating slash-command & skills autocomplete card anchored directly above
 * [NativeComposerBar] inside the main layout so typing `/` never steals focus or dismisses the IME.
 */
@Composable
fun SlashCommandsOverlayCard(
    modifier: Modifier = Modifier,
    commands: List<SlashCommandOption>,
    selectedIndex: Int,
    isLoading: Boolean,
    query: String,
    onSelect: (SlashCommandOption) -> Unit,
    onRefresh: () -> Unit,
    onSwitchToWebInput: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        shape = RoundedCornerShape(24.dp),
        color = ComposerCardBg,
        border = BorderStroke(1.dp, ComposerBorder),
        shadowElevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (query.isBlank()) "Commands & Skills" else "Commands & Skills • /$query",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !isLoading, onClick = onRefresh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh commands",
                        tint = ComposerMutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close commands",
                        tint = ComposerMutedText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            when {
                isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Loading commands…",
                            color = ComposerMutedText,
                            fontSize = 13.sp
                        )
                    }
                }
                commands.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No slash commands found",
                            color = ComposerMutedText,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = CircleShape,
                            color = ComposerChipBg,
                            modifier = Modifier
                                .height(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onRefresh)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Retry",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = ComposerChipBg,
                            modifier = Modifier
                                .height(28.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onSwitchToWebInput)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Web input",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(commands) { index, option ->
                            val isSelected = index == selectedIndex
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    ComposerChipBg.copy(alpha = 0.65f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(option) }
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = option.command,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White
                                            },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (option.category.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = ComposerCardBg
                                            ) {
                                                Text(
                                                    text = option.category,
                                                    color = ComposerMutedText,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (option.description.isNotBlank()) {
                                        Text(
                                            text = option.description,
                                            color = ComposerMutedText,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
