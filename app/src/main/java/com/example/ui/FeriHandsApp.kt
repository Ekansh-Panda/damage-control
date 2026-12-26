package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.ActionLogPanel
import com.example.ui.components.CommandDeckCard
import com.example.ui.components.ConsoleHeader
import com.example.ui.components.DemoQuickJumpRow
import com.example.ui.components.LastResultBanner
import com.example.ui.components.NodesSnapshotPanel
import com.example.ui.components.SafetyPanel
import com.example.ui.components.SensitiveConfirmDialog
import com.example.ui.components.ServiceStatusCard
import kotlinx.coroutines.launch

@Composable
fun FeriHandsApp(
    viewModel: ConsoleViewModel,
    onOpenAccessibilitySettings: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tapTextInput by viewModel.tapTextInput.collectAsStateWithLifecycle()
    val typeInput by viewModel.typeInput.collectAsStateWithLifecycle()
    val openAppInput by viewModel.openAppInput.collectAsStateWithLifecycle()
    val nodeFilter by viewModel.nodeFilter.collectAsStateWithLifecycle()
    val newPatternInput by viewModel.newPatternInput.collectAsStateWithLifecycle()
    val gesturesExpanded by viewModel.gesturesExpanded.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pending = uiState.pendingConfirmation
    if (pending != null) {
        SensitiveConfirmDialog(
            pending = pending,
            onConfirm = { viewModel.approveConfirmation() },
            onCancel = { viewModel.cancelConfirmation() },
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isExpanded) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        NavigationBarItem(
                            selected = uiState.selectedTab == ConsoleTab.CONSOLE,
                            onClick = { viewModel.selectTab(ConsoleTab.CONSOLE) },
                            icon = { Icon(Icons.Filled.Dashboard, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_console)) },
                            modifier = Modifier.testTag("nav_tab_console"),
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == ConsoleTab.NODES,
                            onClick = { viewModel.selectTab(ConsoleTab.NODES) },
                            icon = { Icon(Icons.Filled.Code, contentDescription = null) },
                            label = { Text("${stringResource(R.string.tab_nodes)} (${uiState.snapshot.nodes.size})") },
                            modifier = Modifier.testTag("nav_tab_nodes"),
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == ConsoleTab.LOG,
                            onClick = { viewModel.selectTab(ConsoleTab.LOG) },
                            icon = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                            label = { Text("${stringResource(R.string.tab_log)} (${uiState.logs.size})") },
                            modifier = Modifier.testTag("nav_tab_log"),
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == ConsoleTab.SAFETY,
                            onClick = { viewModel.selectTab(ConsoleTab.SAFETY) },
                            icon = { Icon(Icons.Filled.Shield, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_safety)) },
                            modifier = Modifier.testTag("nav_tab_safety"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        NavigationRailItem(
                            selected = uiState.selectedTab == ConsoleTab.CONSOLE,
                            onClick = { viewModel.selectTab(ConsoleTab.CONSOLE) },
                            icon = { Icon(Icons.Filled.Dashboard, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_console)) },
                        )
                        NavigationRailItem(
                            selected = uiState.selectedTab == ConsoleTab.NODES,
                            onClick = { viewModel.selectTab(ConsoleTab.NODES) },
                            icon = { Icon(Icons.Filled.Code, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_nodes)) },
                        )
                        NavigationRailItem(
                            selected = uiState.selectedTab == ConsoleTab.LOG,
                            onClick = { viewModel.selectTab(ConsoleTab.LOG) },
                            icon = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_log)) },
                        )
                        NavigationRailItem(
                            selected = uiState.selectedTab == ConsoleTab.SAFETY,
                            onClick = { viewModel.selectTab(ConsoleTab.SAFETY) },
                            icon = { Icon(Icons.Filled.Shield, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_safety)) },
                        )
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ConsoleHeader(
                        uiState = uiState,
                        onToggleKill = { viewModel.toggleKillSwitch() },
                        modifier = Modifier.widthIn(max = if (isExpanded) 1200.dp else 640.dp),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (isExpanded && uiState.selectedTab == ConsoleTab.CONSOLE) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 1200.dp),
                        ) {
                            ConsoleControlFeed(
                                uiState = uiState,
                                viewModel = viewModel,
                                tapTextInput = tapTextInput,
                                typeInput = typeInput,
                                openAppInput = openAppInput,
                                gesturesExpanded = gesturesExpanded,
                                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NodesSnapshotPanel(
                                snapshot = uiState.snapshot,
                                filter = nodeFilter,
                                onFilterChange = viewModel::setNodeFilter,
                                onDumpScreen = viewModel::dumpScreen,
                                onNodeClick = { node ->
                                    val label = node.text ?: node.contentDescription ?: return@NodesSnapshotPanel
                                    viewModel.setTapTextInput(label)
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Copied \"$label\" to tap_text")
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 12.dp),
                            )
                        }
                    } else {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 640.dp)
                            .padding(top = 12.dp)

                        when (uiState.selectedTab) {
                            ConsoleTab.CONSOLE -> ConsoleControlFeed(
                                uiState = uiState,
                                viewModel = viewModel,
                                tapTextInput = tapTextInput,
                                typeInput = typeInput,
                                openAppInput = openAppInput,
                                gesturesExpanded = gesturesExpanded,
                                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 640.dp),
                            )
                            ConsoleTab.NODES -> NodesSnapshotPanel(
                                snapshot = uiState.snapshot,
                                filter = nodeFilter,
                                onFilterChange = viewModel::setNodeFilter,
                                onDumpScreen = viewModel::dumpScreen,
                                onNodeClick = { node ->
                                    val label = node.text ?: node.contentDescription ?: return@NodesSnapshotPanel
                                    viewModel.setTapTextInput(label)
                                    viewModel.selectTab(ConsoleTab.CONSOLE)
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Loaded \"$label\" into tap_text")
                                    }
                                },
                                modifier = contentModifier,
                            )
                            ConsoleTab.LOG -> ActionLogPanel(
                                logs = uiState.logs,
                                onClear = viewModel::clearLogs,
                                modifier = contentModifier,
                            )
                            ConsoleTab.SAFETY -> SafetyPanel(
                                patterns = uiState.sensitivePatterns,
                                newPatternInput = newPatternInput,
                                onNewPatternChange = viewModel::setNewPatternInput,
                                onAddPattern = viewModel::addSensitivePattern,
                                onRemovePattern = viewModel::removeSensitivePattern,
                                onResetPatterns = viewModel::resetSensitivePatterns,
                                modifier = contentModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleControlFeed(
    uiState: ConsoleUiState,
    viewModel: ConsoleViewModel,
    tapTextInput: String,
    typeInput: String,
    openAppInput: String,
    gesturesExpanded: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ServiceStatusCard(
                uiState = uiState,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onDemoModeChange = viewModel::setDemoMode,
            )
        }

        if (uiState.demoMode) {
            item {
                DemoQuickJumpRow(
                    shortcuts = viewModel.controller.demoDriver.quickShortcuts,
                    activeScreen = uiState.currentDemoScreen,
                    onJump = viewModel::jumpDemoScreen,
                )
            }
        }

        item {
            CommandDeckCard(
                tapTextInput = tapTextInput,
                typeInput = typeInput,
                openAppInput = openAppInput,
                gesturesExpanded = gesturesExpanded,
                onTapTextInputChange = viewModel::setTapTextInput,
                onTypeInputChange = viewModel::setTypeInput,
                onOpenAppInputChange = viewModel::setOpenAppInput,
                onToggleGestures = viewModel::toggleGesturesExpanded,
                onDumpScreen = viewModel::dumpScreen,
                onBack = viewModel::runBack,
                onHome = viewModel::runHome,
                onTapText = { viewModel.runTapText() },
                onType = viewModel::runType,
                onOpenApp = viewModel::runOpenApp,
                onTapXY = viewModel::runTapXY,
                onSwipe = viewModel::runSwipe,
            )
        }

        item {
            LastResultBanner(
                result = uiState.lastResult,
                recentLogs = uiState.logs,
                onViewAllLogs = { viewModel.selectTab(ConsoleTab.LOG) },
            )
        }
    }
}
