package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ActionLogEntry
import com.example.core.HandResult
import com.example.core.PendingConfirmation
import com.example.demo.DemoAppShortcut
import com.example.demo.DemoScreen
import com.example.ui.ConsoleUiState
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonKill
import com.example.ui.theme.CrimsonKillDark
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ConsoleHeader(
    uiState: ConsoleUiState,
    onToggleKill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PanTool,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.console_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                color = if (uiState.demoMode) AmberContainer else MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(
                    1.dp,
                    if (uiState.demoMode) AmberWarn.copy(alpha = 0.45f) else EmeraldOk.copy(alpha = 0.45f),
                ),
            ) {
                Text(
                    text = if (uiState.demoMode) "DEMO" else "LIVE",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (uiState.demoMode) AmberWarn else EmeraldOk,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // Big red KILL toggle — overrides everything
        Button(
            onClick = onToggleKill,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (uiState.isKilled) CrimsonKill else CrimsonKillDark.copy(alpha = 0.35f),
                contentColor = if (uiState.isKilled) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onErrorContainer,
            ),
            border = BorderStroke(
                width = if (uiState.isKilled) 2.dp else 1.dp,
                color = CrimsonKill,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("kill_switch_button"),
        ) {
            Icon(
                imageVector = Icons.Filled.Dangerous,
                contentDescription = stringResource(R.string.cd_kill_switch_icon),
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (uiState.isKilled) R.string.kill_switch_on else R.string.kill_switch_off,
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        if (uiState.isKilled) R.string.kill_switch_hint_on else R.string.kill_switch_hint_off,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.isKilled) {
                        MaterialTheme.colorScheme.onError.copy(alpha = 0.9f)
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f)
                    },
                )
            }
        }
    }
}

@Composable
fun ServiceStatusCard(
    uiState: ConsoleUiState,
    onOpenAccessibilitySettings: () -> Unit,
    onDemoModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (uiState.serviceConnected) EmeraldOk else MaterialTheme.colorScheme.error,
                            ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.status_service_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (uiState.serviceConnected) {
                                    R.string.status_service_active
                                } else {
                                    R.string.status_service_inactive
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (uiState.serviceConnected) EmeraldOk else MaterialTheme.colorScheme.error,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("open_accessibility_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.status_open_settings),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.status_demo_mode_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            if (uiState.demoMode) {
                                R.string.status_demo_mode_active_hint
                            } else {
                                R.string.status_demo_mode_real_hint
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.demoMode,
                    onCheckedChange = onDemoModeChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("demo_mode_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${stringResource(R.string.status_current_package_prefix)}: ${
                        uiState.snapshot.packageName.ifBlank { "—" }
                    }",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.status_node_count_format, uiState.snapshot.nodes.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun DemoQuickJumpRow(
    shortcuts: List<DemoAppShortcut>,
    activeScreen: DemoScreen,
    onJump: (DemoScreen) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.demo_apps_header),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            shortcuts.forEach { shortcut ->
                val screen = shortcut.screen ?: return@forEach
                val selected = screen == activeScreen
                FilterChip(
                    selected = selected,
                    onClick = { onJump(screen) },
                    label = {
                        Text(
                            text = shortcut.label,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("demo_jump_${screen.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
fun CommandDeckCard(
    tapTextInput: String,
    typeInput: String,
    openAppInput: String,
    gesturesExpanded: Boolean,
    onTapTextInputChange: (String) -> Unit,
    onTypeInputChange: (String) -> Unit,
    onOpenAppInputChange: (String) -> Unit,
    onToggleGestures: () -> Unit,
    onDumpScreen: () -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onTapText: () -> Unit,
    onType: () -> Unit,
    onOpenApp: () -> Unit,
    onTapXY: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var xInput by remember { mutableStateOf("240") }
    var yInput by remember { mutableStateOf("540") }
    var x2Input by remember { mutableStateOf("240") }
    var y2Input by remember { mutableStateOf("1400") }
    var msInput by remember { mutableStateOf("300") }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.section_controls),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // Primary Eyes + Global Actions row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onDumpScreen,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("dump_screen_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.RemoveRedEye,
                        contentDescription = stringResource(R.string.cd_dump_screen),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.btn_dump_screen),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onBack,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(0.8f)
                        .testTag("back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(text = stringResource(R.string.btn_back), maxLines = 1)
                }

                OutlinedButton(
                    onClick = onHome,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(0.8f)
                        .testTag("home_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = stringResource(R.string.cd_home_button),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(text = stringResource(R.string.btn_home), maxLines = 1)
                }
            }

            // tap_text
            CommandInputRow(
                value = tapTextInput,
                onValueChange = onTapTextInputChange,
                label = stringResource(R.string.label_tap_text_input),
                buttonLabel = stringResource(R.string.btn_tap_text),
                icon = Icons.Filled.TouchApp,
                onExecute = onTapText,
                inputTag = "tap_text_input",
                buttonTag = "tap_text_button",
            )

            // type
            CommandInputRow(
                value = typeInput,
                onValueChange = onTypeInputChange,
                label = stringResource(R.string.label_type_input),
                buttonLabel = stringResource(R.string.btn_type),
                icon = Icons.Filled.Keyboard,
                onExecute = onType,
                inputTag = "type_input",
                buttonTag = "type_button",
            )

            // open_app
            CommandInputRow(
                value = openAppInput,
                onValueChange = onOpenAppInputChange,
                label = stringResource(R.string.label_open_app_input),
                buttonLabel = stringResource(R.string.btn_open_app),
                icon = Icons.Filled.OpenInNew,
                onExecute = onOpenApp,
                inputTag = "open_app_input",
                buttonTag = "open_app_button",
            )

            // Expandable XY gesture controls
            TextButton(
                onClick = onToggleGestures,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_gestures_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Swipe,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (gesturesExpanded) R.string.gestures_toggle_collapse else R.string.gestures_toggle_expand,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = if (gesturesExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            }

            AnimatedVisibility(visible = gesturesExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NumberField(xInput, { xInput = it }, R.string.label_x_input, Modifier.weight(1f))
                        NumberField(yInput, { yInput = it }, R.string.label_y_input, Modifier.weight(1f))
                        Button(
                            onClick = {
                                onTapXY(xInput.toFloatOrNull() ?: 0f, yInput.toFloatOrNull() ?: 0f)
                            },
                            modifier = Modifier.testTag("tap_xy_button"),
                        ) {
                            Text(stringResource(R.string.btn_tap_xy))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NumberField(x2Input, { x2Input = it }, R.string.label_x2_input, Modifier.weight(1f))
                        NumberField(y2Input, { y2Input = it }, R.string.label_y2_input, Modifier.weight(1f))
                        NumberField(msInput, { msInput = it }, R.string.label_ms_input, Modifier.weight(1f))
                        Button(
                            onClick = {
                                onSwipe(
                                    xInput.toFloatOrNull() ?: 0f,
                                    yInput.toFloatOrNull() ?: 0f,
                                    x2Input.toFloatOrNull() ?: 0f,
                                    y2Input.toFloatOrNull() ?: 0f,
                                    msInput.toLongOrNull() ?: 300L,
                                )
                            },
                            modifier = Modifier.testTag("swipe_button"),
                        ) {
                            Text(stringResource(R.string.btn_swipe))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandInputRow(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    buttonLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onExecute: () -> Unit,
    inputTag: String,
    buttonTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            label = {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .weight(1f)
                .testTag(inputTag),
        )
        Button(
            onClick = onExecute,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            modifier = Modifier.testTag(buttonTag),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = buttonLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    labelRes: Int,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(stringResource(labelRes), style = MaterialTheme.typography.labelSmall) },
        textStyle = MaterialTheme.typography.bodySmall,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
fun LastResultBanner(
    result: HandResult?,
    recentLogs: List<ActionLogEntry>,
    onViewAllLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result == null && recentLogs.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (result != null) {
                val color = when {
                    result.isSuccess -> EmeraldOk
                    result.code == "confirm_required" -> AmberWarn
                    else -> CrimsonKill
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("last_result_banner"),
                ) {
                    Icon(
                        imageVector = if (result.isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = result.code.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                    )
                    if (!result.detail.isNullOrBlank()) {
                        Text(
                            text = result.detail.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (recentLogs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.section_log),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onViewAllLogs,
                        modifier = Modifier.testTag("view_all_logs_button"),
                    ) {
                        Text(
                            text = "All (${recentLogs.size})",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                recentLogs.take(3).forEach { entry ->
                    Text(
                        text = "[${formatTimestamp(entry.timestampMs)}] ${entry.command} → ${entry.resultCode}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.ok) {
                            EmeraldOk.copy(alpha = 0.9f)
                        } else if (entry.resultCode == "confirm_required") {
                            AmberWarn
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun SensitiveConfirmDialog(
    pending: PendingConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = stringResource(R.string.cd_sensitive_badge),
                tint = AmberWarn,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.confirm_dialog_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.confirm_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = AmberContainer,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.45f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${stringResource(R.string.confirm_dialog_package)}: ${pending.packageName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberWarn,
                        )
                        Text(
                            text = "${stringResource(R.string.confirm_dialog_action)}: ${pending.command.summary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Matched rule: \"${pending.matchedPattern}\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AmberWarn,
                    contentColor = MaterialTheme.colorScheme.background,
                ),
                modifier = Modifier.testTag("confirm_dialog_allow_button"),
            ) {
                Text(stringResource(R.string.confirm_dialog_allow))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("confirm_dialog_cancel_button"),
            ) {
                Text(stringResource(R.string.confirm_dialog_cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("sensitive_confirm_dialog"),
    )
}
