package com.drivereply.app.ui.main

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.R
import com.drivereply.app.data.MessageTemplate
import com.drivereply.app.service.AndroidAutoConnectionMonitor
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.service.ManualDrivingController
import com.drivereply.app.service.SupportedMessagingPackages
import com.drivereply.app.service.WhatsAppNotificationListener
import com.drivereply.app.util.DebugEventLogger
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

data class MainUiState(
    val isServiceEnabled: Boolean = false,
    val isDriving: Boolean = false,
    val isManualOverrideActive: Boolean = false,
    val isAndroidAutoConnected: Boolean = false,
    val activeTemplate: MessageTemplate? = null,
    val templates: List<MessageTemplate> = emptyList(),
    val repliesToday: Int = 0,
    val hasActivityRecognition: Boolean = false,
    val hasNotificationListener: Boolean = false,
    val isNotificationListenerConnected: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val isBatteryOptimized: Boolean = false,
    val hasBluetoothConnect: Boolean = false,
    val hasFineLocation: Boolean = false,
    val hasBackgroundLocation: Boolean = false,
    val supportedAppDetections: List<SupportedAppDetection> = emptyList(),
    val isAutoReplyReady: Boolean = false,
    val readinessBlockers: List<String> = emptyList(),
)

data class SupportedAppDetection(
    val label: String,
    val packageName: String,
    val isInstalled: Boolean
)

private data class MainCoreState(
    val isServiceEnabled: Boolean,
    val isDriving: Boolean,
    val isManualOverrideActive: Boolean,
    val isAndroidAutoConnected: Boolean,
    val isNotificationListenerConnected: Boolean,
    val activeTemplate: MessageTemplate?,
    val repliesToday: Int,
)

class MainScreenViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "MainScreenVM"
    }

    private val app = application as DriveReplyApplication
    private val preferencesManager = app.preferencesManager
    private val messageTemplateDao = app.database.messageTemplateDao()
    private val replyLogDao = app.database.replyLogDao()

    private val _permissionState = MutableStateFlow(PermissionSnapshot())
    val permissionState: StateFlow<PermissionSnapshot> = _permissionState.asStateFlow()
    private val _todayStartMs = MutableStateFlow(computeTodayStartMs())
    private var lastListenerRebindAttemptMs: Long = 0

    private fun computeTodayStartMs(): Long =
        LocalDate.now()
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val coreState: StateFlow<MainCoreState> = combine(
        preferencesManager.isServiceEnabled,
        combine(
            DriveReplyService.isDriving,
            DriveReplyService.isManualOverrideActive,
            DriveReplyService.isAndroidAutoConnected,
        ) { driving, manualOverride, aaConnected -> Triple(driving, manualOverride, aaConnected) },
        WhatsAppNotificationListener.isListenerConnected,
        messageTemplateDao.getActive(),
        _todayStartMs.flatMapLatest { replyLogDao.countSince(it) }
    ) { enabled, drivingState, listenerConnected, activeTemplate, todayCount ->
        MainCoreState(
            isServiceEnabled = enabled,
            isDriving = drivingState.first,
            isManualOverrideActive = drivingState.second,
            isAndroidAutoConnected = drivingState.third,
            isNotificationListenerConnected = listenerConnected,
            activeTemplate = activeTemplate,
            repliesToday = todayCount,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        MainCoreState(
            isServiceEnabled = false,
            isDriving = false,
            isManualOverrideActive = false,
            isAndroidAutoConnected = false,
            isNotificationListenerConnected = false,
            activeTemplate = null,
            repliesToday = 0
        )
    )

    private val allTemplates: StateFlow<List<MessageTemplate>> = messageTemplateDao.getAll().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val uiState: StateFlow<MainUiState> = combine(coreState, _permissionState, allTemplates) { core, permissions, templates ->
        val blockers = buildReadinessBlockers(core, permissions)
        MainUiState(
            isServiceEnabled = core.isServiceEnabled,
            isDriving = core.isDriving,
            isManualOverrideActive = core.isManualOverrideActive,
            isAndroidAutoConnected = core.isAndroidAutoConnected,
            activeTemplate = core.activeTemplate,
            templates = templates,
            repliesToday = core.repliesToday,
            hasActivityRecognition = permissions.activityRecognition,
            hasNotificationListener = permissions.notificationListener,
            isNotificationListenerConnected = core.isNotificationListenerConnected,
            hasNotificationPermission = permissions.notification,
            isBatteryOptimized = permissions.batteryOptimized,
            hasBluetoothConnect = permissions.bluetoothConnect,
            hasFineLocation = permissions.fineLocation,
            hasBackgroundLocation = permissions.backgroundLocation,
            supportedAppDetections = permissions.supportedAppDetections,
            isAutoReplyReady = blockers.isEmpty(),
            readinessBlockers = blockers,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainUiState())

    fun refreshPermissions() {
        _todayStartMs.value = computeTodayStartMs()
        val context = getApplication<Application>()
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                if (!DriveReplyService.isServiceRunning.value) {
                    DriveReplyService.updatePassiveAndroidAutoState(
                        AndroidAutoConnectionMonitor.queryConnectionState(context)
                    )
                }
                PermissionSnapshot(
                    activityRecognition = PermissionHelper.hasActivityRecognitionPermission(context),
                    notificationListener = PermissionHelper.hasNotificationListenerPermission(context),
                    notification = PermissionHelper.hasNotificationPermission(context),
                    batteryOptimized = PermissionHelper.isBatteryOptimizationExempt(context),
                    bluetoothConnect = PermissionHelper.hasBluetoothConnectPermission(context),
                    fineLocation = PermissionHelper.hasFineLocationPermission(context),
                    backgroundLocation = PermissionHelper.hasBackgroundLocationPermission(context),
                    supportedAppDetections = detectSupportedApps(context),
                )
            }
            _permissionState.value = snapshot
            DriveReplyService.requestTriggerSync()
            val listenerConnected = WhatsAppNotificationListener.isListenerConnected.value
            val appDetectionSummary = snapshot.supportedAppDetections.joinToString(",") {
                "${it.label}=${it.isInstalled}"
            }
            DebugEventLogger.log(
                TAG,
                "Permission refresh listenerGranted=${snapshot.notificationListener}, " +
                    "listenerConnected=$listenerConnected, " +
                    "serviceEnabled=${uiState.value.isServiceEnabled}, driving=${uiState.value.isDriving}, " +
                    "supportedApps=$appDetectionSummary"
            )

            if (snapshot.notificationListener && !listenerConnected) {
                attemptNotificationListenerRebind(manual = false)
            }
        }
    }

    fun toggleService(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setServiceEnabledAndClearManualOverride(enabled)
            val context = getApplication<Application>()
            if (enabled) {
                DriveReplyService.start(context)
                DebugEventLogger.log(TAG, "Service toggle ON by user")
            } else {
                DriveReplyService.stop(context)
                DebugEventLogger.log(TAG, "Service toggle OFF by user")
            }
        }
    }

    fun endManualOverride() {
        viewModelScope.launch {
            ManualDrivingController.disableManualOverride(
                context = getApplication(),
                preferencesManager = preferencesManager,
            )
        }
    }

    fun setActiveTemplate(templateId: String) {
        viewModelScope.launch {
            messageTemplateDao.setActive(templateId)
        }
    }

    fun openNotificationListenerSettings() {
        PermissionHelper.openNotificationListenerSettings(getApplication())
    }

    fun rebindNotificationListener() {
        attemptNotificationListenerRebind(manual = true)
    }

    private fun attemptNotificationListenerRebind(manual: Boolean) {
        val now = System.currentTimeMillis()
        if (!manual && (now - lastListenerRebindAttemptMs) < 30_000L) return

        lastListenerRebindAttemptMs = now
        val context = getApplication<Application>()
        PermissionHelper.requestNotificationListenerRebind(context)
        DebugEventLogger.log(TAG, "Requested notification listener rebind (manual=$manual)")
    }

    fun openBatteryOptimizationSettings() {
        PermissionHelper.openBatteryOptimizationSettings(
            getApplication(),
            getApplication<Application>().packageName
        )
    }

    private fun detectSupportedApps(context: Application): List<SupportedAppDetection> {
        val pm = context.packageManager
        return SupportedMessagingPackages.supportedApps.map { app ->
            SupportedAppDetection(
                label = app.label,
                packageName = app.packageName,
                isInstalled = isPackageInstalled(pm, app.packageName)
            )
        }.sortedWith(
            compareByDescending<SupportedAppDetection> { it.isInstalled }
                .thenBy { it.label }
        )
    }

    private fun isPackageInstalled(packageManager: PackageManager, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildReadinessBlockers(
        core: MainCoreState,
        permissions: PermissionSnapshot
    ): List<String> {
        val blockers = mutableListOf<String>()
        if (!core.isServiceEnabled) {
            blockers.add(app.getString(R.string.blocker_enable_service))
        }
        if (!permissions.notificationListener) {
            blockers.add(app.getString(R.string.blocker_grant_listener))
        }
        if (!core.isNotificationListenerConnected) {
            blockers.add(app.getString(R.string.blocker_connect_listener))
        }
        if (core.activeTemplate == null) {
            blockers.add(app.getString(R.string.blocker_no_template))
        }
        val hasInstalledSupportedApp = permissions.supportedAppDetections.any { it.isInstalled }
        if (!hasInstalledSupportedApp) {
            blockers.add(app.getString(R.string.blocker_no_supported_app))
        }
        return blockers
    }
}

data class PermissionSnapshot(
    val activityRecognition: Boolean = false,
    val notificationListener: Boolean = false,
    val notification: Boolean = false,
    val batteryOptimized: Boolean = false,
    val bluetoothConnect: Boolean = false,
    val fineLocation: Boolean = false,
    val backgroundLocation: Boolean = false,
    val supportedAppDetections: List<SupportedAppDetection> = emptyList(),
)
