package com.drivereply.app.ui.settings

import android.Manifest
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CompassCalibration
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.drivereply.app.R
import com.drivereply.app.service.CueSuppressionReason
import com.drivereply.app.service.DriveReplyTileService
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class SettingsPane(@StringRes val titleRes: Int) {
    HOME(R.string.settings_title),
    SETUP(R.string.settings_pane_setup_title),
    PREFERENCES(R.string.settings_pane_preferences_title),
    AUTOMATION(R.string.settings_pane_automation_title),
    RELIABILITY(R.string.settings_pane_reliability_title),
    DEBUGGING(R.string.settings_pane_debugging_title),
    UPDATES_ABOUT(R.string.settings_pane_updates_title),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialPane: SettingsPane = SettingsPane.HOME,
    onInitialPaneConsumed: () -> Unit = {},
    setupViewModel: SetupSettingsViewModel = viewModel(),
    automationViewModel: AutomationPreferencesViewModel = viewModel(),
    diagnosticsViewModel: DiagnosticsSettingsViewModel = viewModel(),
    updatesViewModel: UpdatesSettingsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val setupState by setupViewModel.setupState.collectAsStateWithLifecycle()
    val pairedBluetoothDevices by automationViewModel.pairedBluetoothDevices.collectAsStateWithLifecycle()
    val replyInGroups by automationViewModel.replyInGroupChats.collectAsStateWithLifecycle()
    val retentionDays by automationViewModel.logRetentionDays.collectAsStateWithLifecycle()
    val activeBluetoothDevices by automationViewModel.bluetoothDevices.collectAsStateWithLifecycle()
    val speedThreshold by automationViewModel.speedActivationThreshold.collectAsStateWithLifecycle()
    val activityRecognitionEnabled by automationViewModel.activityRecognitionEnabled.collectAsStateWithLifecycle()
    val isAndroidAutoConnected by automationViewModel.isAndroidAutoConnected.collectAsStateWithLifecycle()
    val androidAutoTriggerEnabled by automationViewModel.androidAutoTriggerEnabled.collectAsStateWithLifecycle()
    val androidAutoCueMode by automationViewModel.androidAutoCueMode.collectAsStateWithLifecycle()
    val androidAutoAnnounceSenderName by automationViewModel.androidAutoAnnounceSenderName.collectAsStateWithLifecycle()
    val androidAutoTripSummaryEnabled by automationViewModel.androidAutoTripSummaryEnabled.collectAsStateWithLifecycle()
    val contextPersonalizationConfig by automationViewModel.contextPersonalizationConfig.collectAsStateWithLifecycle()
    val isServiceEnabled by diagnosticsViewModel.isServiceEnabled.collectAsStateWithLifecycle()
    val debugLogText by diagnosticsViewModel.debugLogText.collectAsStateWithLifecycle()
    val debugLogsEnabled by diagnosticsViewModel.debugLogsEnabled.collectAsStateWithLifecycle()
    val isManualSimulation by diagnosticsViewModel.isManualSimulationActive.collectAsStateWithLifecycle()
    val isAndroidAutoSimulated by diagnosticsViewModel.isAndroidAutoSimulated.collectAsStateWithLifecycle()
    val updateState by updatesViewModel.updateCheckState.collectAsStateWithLifecycle()

    val defaultSnapshotHint = stringResource(R.string.settings_debug_snapshot_placeholder)
    val copiedLogsNotice = stringResource(R.string.settings_debug_copied_logs)
    val copiedSnapshotNotice = stringResource(R.string.settings_debug_copied_snapshot)
    val noBrowserNotice = stringResource(R.string.settings_no_browser_notice)
    val qsTileLabel = stringResource(R.string.qs_tile_label)
    val qsTileAddedNotice = stringResource(R.string.settings_auto_qs_tile_added)
    val qsTileAlreadyAddedNotice = stringResource(R.string.settings_auto_qs_tile_already_added)
    val qsTileNotAddedNotice = stringResource(R.string.settings_auto_qs_tile_not_added)
    val qsTileErrorNotice = stringResource(R.string.settings_auto_qs_tile_error)
    val testCuePlayedNotice = stringResource(R.string.settings_auto_aa_test_cue_played)
    val testCueCallNotice = stringResource(R.string.settings_auto_aa_test_cue_suppressed_call)
    val contextSavedNotice = stringResource(R.string.settings_prefs_context_saved)
    val contextResetNotice = stringResource(R.string.settings_prefs_context_reset_notice)

    var pane by rememberSaveable { mutableStateOf(initialPane) }
    var copiedNotice by remember { mutableStateOf<String?>(null) }
    var diagnosticsSnapshot by remember { mutableStateOf(defaultSnapshotHint) }
    var pendingStartDownload by rememberSaveable { mutableStateOf(false) }
    var tileAddStatusMessage by remember { mutableStateOf<String?>(null) }
    var testCueStatusMessage by remember { mutableStateOf<String?>(null) }
    var contextStatusMessage by remember { mutableStateOf<String?>(null) }

    fun refreshAll() {
        setupViewModel.refreshSetupState()
        automationViewModel.refreshPairedBluetoothDevices()
        automationViewModel.refreshAndroidAutoConnection()
    }

    LaunchedEffect(initialPane) {
        if (initialPane != SettingsPane.HOME) {
            pane = initialPane
            onInitialPaneConsumed()
        }
    }

    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { refreshAll() },
    )
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {
            refreshAll()
            if (pendingStartDownload) {
                pendingStartDownload = false
                updatesViewModel.startDownloadAndInstall()
            }
        },
    )
    val fineLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { refreshAll() },
    )
    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { refreshAll() },
    )
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { refreshAll() },
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(pane) {
        if (pane == SettingsPane.SETUP || pane == SettingsPane.AUTOMATION) {
            refreshAll()
        }
    }
    copiedNotice?.let { notice ->
        LaunchedEffect(notice) {
            delay(1400)
            copiedNotice = null
        }
    }
    BackHandler(enabled = pane != SettingsPane.HOME) {
        pane = SettingsPane.HOME
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(pane.titleRes), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (pane == SettingsPane.HOME) onBack() else pane = SettingsPane.HOME
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        modifier = modifier,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            when (pane) {
                SettingsPane.HOME -> SettingsHome(
                    setupState = setupState,
                    onSelect = { pane = it },
                )
                SettingsPane.SETUP -> SettingsSetupPane(
                    setupState = setupState,
                    onRefresh = ::refreshAll,
                    onOpenListenerSettings = { PermissionHelper.openNotificationListenerSettings(context) },
                    onRebindListener = { PermissionHelper.requestNotificationListenerRebind(context) },
                    onRequestActivityRecognition = {
                        activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    },
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onRequestFineLocation = {
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        )
                    },
                    onRequestBackgroundLocation = {
                        if (setupState.hasFineLocation) {
                            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            fineLocationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                )
                            )
                        }
                    },
                    onRequestBluetooth = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                    onOpenBatteryOptimization = {
                        PermissionHelper.openBatteryOptimizationSettings(context, context.packageName)
                    },
                )
                SettingsPane.PREFERENCES -> SettingsPreferencesPane(
                    replyInGroups = replyInGroups,
                    retentionDays = retentionDays,
                    contextConfig = contextPersonalizationConfig,
                    contextStatusMessage = contextStatusMessage,
                    onSetReplyInGroups = automationViewModel::setReplyInGroupChats,
                    onSetRetentionDays = automationViewModel::setLogRetentionDays,
                    onSetContextPersonalizationEnabled = { enabled ->
                        contextStatusMessage = null
                        automationViewModel.setContextPersonalizationEnabled(enabled)
                    },
                    onSaveContextSuffixes = { urgent, eta, question ->
                        automationViewModel.setContextIntentSuffixes(urgent, eta, question)
                        contextStatusMessage = contextSavedNotice
                    },
                    onResetContextSuffixes = {
                        automationViewModel.resetContextIntentSuffixes()
                        contextStatusMessage = contextResetNotice
                    },
                )
                SettingsPane.AUTOMATION -> SettingsAutomationPane(
                    activityRecognitionEnabled = activityRecognitionEnabled,
                    onSetActivityRecognition = automationViewModel::setActivityRecognitionEnabled,
                    speedThreshold = speedThreshold,
                    onSetSpeedThreshold = automationViewModel::setSpeedActivationThreshold,
                    hasFineLocation = setupState.hasFineLocation,
                    hasBackgroundLocation = setupState.hasBackgroundLocation,
                    onRequestFineLocation = {
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        )
                    },
                    onRequestBackgroundLocation = {
                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    },
                    hasBluetoothConnect = setupState.hasBluetoothConnect,
                    onRequestBluetooth = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                    activeBluetoothDevices = activeBluetoothDevices,
                    pairedDevices = pairedBluetoothDevices,
                    onToggleBluetooth = automationViewModel::toggleBluetoothDevice,
                    isBatteryOptimizationExempt = setupState.isBatteryOptimizationExempt,
                    isAndroidAutoConnected = isAndroidAutoConnected,
                    androidAutoTriggerEnabled = androidAutoTriggerEnabled,
                    onSetAndroidAutoTriggerEnabled = automationViewModel::setAndroidAutoTriggerEnabled,
                    androidAutoCueMode = androidAutoCueMode,
                    onSetAndroidAutoCueMode = { mode ->
                        testCueStatusMessage = null
                        automationViewModel.setAndroidAutoCueMode(mode)
                    },
                    androidAutoAnnounceSenderName = androidAutoAnnounceSenderName,
                    onSetAndroidAutoAnnounceSenderName = automationViewModel::setAndroidAutoAnnounceSenderName,
                    androidAutoTripSummaryEnabled = androidAutoTripSummaryEnabled,
                    onSetAndroidAutoTripSummaryEnabled = automationViewModel::setAndroidAutoTripSummaryEnabled,
                    hasNotificationPermission = setupState.hasNotificationPermission,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    testCueStatusMessage = testCueStatusMessage,
                    onTestAndroidAutoCue = {
                        testCueStatusMessage = when (automationViewModel.testAndroidAutoCue()) {
                            null -> testCuePlayedNotice
                            CueSuppressionReason.IN_CALL -> testCueCallNotice
                            else -> null
                        }
                    },
                    canRequestAddTile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                    tileAddStatusMessage = tileAddStatusMessage,
                    onRequestAddQuickSettingsTile = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
                            if (statusBarManager == null) {
                                tileAddStatusMessage = qsTileErrorNotice
                            } else {
                                statusBarManager.requestAddTileService(
                                    ComponentName(context, DriveReplyTileService::class.java),
                                    qsTileLabel,
                                    Icon.createWithResource(context, R.drawable.ic_qs_drive_reply),
                                    ContextCompat.getMainExecutor(context),
                                ) { resultCode ->
                                    tileAddStatusMessage = when (resultCode) {
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                            qsTileAddedNotice
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                            qsTileAlreadyAddedNotice
                                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED ->
                                            qsTileNotAddedNotice
                                        else ->
                                            qsTileErrorNotice
                                    }
                                }
                            }
                        }
                    },
                )
                SettingsPane.RELIABILITY -> SettingsReliabilityPane(
                    batteryExempt = setupState.isBatteryOptimizationExempt,
                    onOpenBatteryOptimization = {
                        PermissionHelper.openBatteryOptimizationSettings(context, context.packageName)
                    },
                    onOpenDontKillMyApp = {
                        val intent = Intent(Intent.ACTION_VIEW, "https://dontkillmyapp.com".toUri()).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            copiedNotice = noBrowserNotice
                        }
                    },
                )
                SettingsPane.DEBUGGING -> SettingsDebuggingPane(
                    debugLogsEnabled = debugLogsEnabled,
                    isServiceEnabled = isServiceEnabled,
                    isDriving = isManualSimulation,
                    isAndroidAutoSimulated = isAndroidAutoSimulated,
                    debugLogText = debugLogText,
                    diagnosticsSnapshot = diagnosticsSnapshot,
                    onSetDebugLogs = diagnosticsViewModel::setDebugLogsEnabled,
                    onSetDrivingSimulation = diagnosticsViewModel::setManualDrivingSimulation,
                    onSetAndroidAutoSimulation = diagnosticsViewModel::setAndroidAutoSimulation,
                    onCopyLogs = {
                        copyTextToClipboard(context, "DriveReply Logs", debugLogText)
                        copiedNotice = copiedLogsNotice
                    },
                    onClearLogs = diagnosticsViewModel::clearDebugLogs,
                    onCopySnapshot = {
                        coroutineScope.launch {
                            val snapshot = diagnosticsViewModel.buildDiagnosticsSnapshot()
                            diagnosticsSnapshot = snapshot
                            copyTextToClipboard(context, "DriveReply Diagnostics", snapshot)
                            copiedNotice = copiedSnapshotNotice
                        }
                    },
                )
                SettingsPane.UPDATES_ABOUT -> SettingsUpdatesPane(
                    updateState = updateState,
                    onCheckUpdates = updatesViewModel::checkForUpdates,
                    onStartDownload = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingStartDownload = true
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            updatesViewModel.startDownloadAndInstall()
                        }
                    },
                    onInstallDownloaded = updatesViewModel::installDownloadedApk,
                    onCancelDownload = updatesViewModel::cancelDownload,
                    onOpenLink = { url ->
                        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            copiedNotice = noBrowserNotice
                        }
                    },
                )
            }
            copiedNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsHome(
    setupState: SetupState,
    onSelect: (SettingsPane) -> Unit,
) {
    PaneHint(stringResource(R.string.settings_home_hint))
    val summary = setupState.requirementSummary
    EntryCard(
        stringResource(R.string.settings_pane_setup_title),
        stringResource(R.string.settings_home_setup_summary, summary.completedRequired, summary.totalRequired),
        Icons.Default.Security,
    ) { onSelect(SettingsPane.SETUP) }
    EntryCard(
        stringResource(R.string.settings_pane_preferences_title),
        stringResource(R.string.settings_home_preferences_desc),
        Icons.AutoMirrored.Filled.Chat,
    ) { onSelect(SettingsPane.PREFERENCES) }
    EntryCard(
        stringResource(R.string.settings_pane_automation_title),
        stringResource(R.string.settings_home_automation_desc),
        Icons.Default.Speed,
    ) { onSelect(SettingsPane.AUTOMATION) }
    EntryCard(
        stringResource(R.string.settings_pane_reliability_title),
        stringResource(R.string.settings_home_reliability_desc),
        Icons.Default.Build,
    ) { onSelect(SettingsPane.RELIABILITY) }
    EntryCard(
        stringResource(R.string.settings_pane_debugging_title),
        stringResource(R.string.settings_home_debugging_desc),
        Icons.Default.CompassCalibration,
    ) { onSelect(SettingsPane.DEBUGGING) }
    EntryCard(
        stringResource(R.string.settings_pane_updates_title),
        stringResource(R.string.settings_home_updates_desc),
        Icons.Default.Info,
    ) { onSelect(SettingsPane.UPDATES_ABOUT) }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
