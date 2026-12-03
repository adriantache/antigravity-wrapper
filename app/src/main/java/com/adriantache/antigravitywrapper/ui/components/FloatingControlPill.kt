package com.adriantache.antigravitywrapper.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val QuickMenuCardBg = Color(0xFF1A1A1D)
private val QuickMenuBorder = Color(0xFF2D2D32)

@Composable
private fun ControlPillActionButtons(
    showComposerToggle: Boolean,
    isNativeComposerEnabled: Boolean,
    onToggleNativeComposer: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showComposerToggle) {
            IconButton(
                onClick = onToggleNativeComposer,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (isNativeComposerEnabled) Icons.Default.Web else Icons.Default.Keyboard,
                    contentDescription = if (isNativeComposerEnabled) {
                        "Switch to Web Input"
                    } else {
                        "Switch to Native Input"
                    },
                    modifier = Modifier.size(20.dp),
                    tint = if (isNativeComposerEnabled) {
                        iconTint
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        }

        IconButton(
            onClick = onRefresh,
            modifier = Modifier.size(38.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "Refresh Web Interface",
                modifier = Modifier.size(20.dp),
                tint = iconTint
            )
        }

        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.size(38.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "Settings",
                modifier = Modifier.size(20.dp),
                tint = iconTint
            )
        }
    }
}

/**
 * Floating quick-controls pill anchored above [NativeComposerBar] when opened from the composer's
 * controls button, replacing the top-right [FloatingControlPill] while the native input bar is active.
 */
@Composable
fun FloatingControlsMenuPill(
    modifier: Modifier = Modifier,
    onSwitchToWebComposer: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    // Auto-collapse after 5 seconds of inactivity, matching FloatingControlPill
    LaunchedEffect(Unit) {
        delay(5000L)
        onDismiss()
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = QuickMenuCardBg.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, QuickMenuBorder),
        shadowElevation = 10.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            ControlPillActionButtons(
                showComposerToggle = true,
                isNativeComposerEnabled = true,
                onToggleNativeComposer = {
                    onDismiss()
                    onSwitchToWebComposer()
                },
                onRefresh = {
                    onDismiss()
                    onRefresh()
                },
                onOpenSettings = {
                    onDismiss()
                    onOpenSettings()
                },
                iconTint = Color.White
            )

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close controls menu",
                    modifier = Modifier.size(18.dp),
                    tint = Color.White.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun FloatingControlPill(
    modifier: Modifier = Modifier,
    showComposerToggle: Boolean = false,
    isNativeComposerEnabled: Boolean = true,
    onToggleNativeComposer: () -> Unit = {},
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var isExpanded by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(60f) }

    // Auto-collapse after 5 seconds of inactivity
    LaunchedEffect(isExpanded) {
        if (isExpanded) {
            delay(5000L)
            isExpanded = false
        }
    }

    Box(
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount.x
                    offsetY += dragAmount.y
                }
            }
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (isExpanded) 0.92f else 0.55f),
            shadowElevation = if (isExpanded) 8.dp else 3.dp,
            modifier = Modifier
                .shadow(if (isExpanded) 8.dp else 2.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                AnimatedVisibility(
                    visible = isExpanded,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    ControlPillActionButtons(
                        showComposerToggle = showComposerToggle,
                        isNativeComposerEnabled = isNativeComposerEnabled,
                        onToggleNativeComposer = {
                            onToggleNativeComposer()
                            isExpanded = false
                        },
                        onRefresh = {
                            onRefresh()
                            isExpanded = false
                        },
                        onOpenSettings = {
                            onOpenSettings()
                            isExpanded = false
                        }
                    )
                }

                // Toggle pill button
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { isExpanded = !isExpanded },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.Close else Icons.Default.MoreVert,
                        contentDescription = "Expand controls",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}
