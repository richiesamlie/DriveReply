package com.drivereply.app.ui.settings

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.service.SupportedMessagingPackages
import com.drivereply.app.service.WhatsAppNotificationListener
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsSupportedAppDetection(
    val label: String,
    val packageName: String,
    val isInstalled: Boolean,
)

data class SetupState(
    val hasActivityRecognition: Boolean = false,
    val hasNotificationListener: Boolean = false,
    val isNotificationListenerConnected: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val isBatteryOptimizationExempt: Boolean = false,
    val hasBluetoothConnect: Boolean = false,
    val hasFineLocation: Boolean = false,
    val hasBackgroundLocation: Boolean = false,
    val supportedApps: List<SettingsSupportedAppDetection> = emptyList(),
    val requirementSummary: SetupRequirementSummary = SetupRequirementSummary(
        totalRequired = 0,
        completedRequired = 0,
        missing = emptyList(),
    ),
)

private data class TriggerSettingsSnapshot(
    val activityRecognitionEnabled: Boolean,
    val speedActivationThreshold: Int,
    val hasSelectedBluetoothDevices: Boolean,
)

class SetupSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DriveReplyApplication
    private val preferencesManager = app.preferencesManager
    private val _setupSnapshot = MutableStateFlow(SetupState())

    private val triggerSettings = combine(
        preferencesManager.activityRecognitionEnabled,
        preferencesManager.speedActivationThreshold,
        preferencesManager.bluetoothDevices,
    ) { activityEnabled, speedThreshold, btDevices ->
        TriggerSettingsSnapshot(
            activityRecognitionEnabled = activityEnabled,
            speedActivationThreshold = speedThreshold,
            hasSelectedBluetoothDevices = btDevices.isNotEmpty(),
        )
    }

    val setupState: StateFlow<SetupState> = combine(
        _setupSnapshot,
        WhatsAppNotificationListener.isListenerConnected,
        triggerSettings,
    ) { snapshot, connected, triggers ->
        val summary = evaluateSetupRequirements(
            hasNotificationListener = snapshot.hasNotificationListener,
            isNotificationListenerConnected = connected,
            requiresPostNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            hasNotificationPermission = snapshot.hasNotificationPermission,
            isBatteryOptimizationExempt = snapshot.isBatteryOptimizationExempt,
            activityRecognitionEnabled = triggers.activityRecognitionEnabled,
            hasActivityRecognition = snapshot.hasActivityRecognition,
            speedActivationThreshold = triggers.speedActivationThreshold,
            hasFineLocation = snapshot.hasFineLocation,
            hasBackgroundLocation = snapshot.hasBackgroundLocation,
            requiresBluetoothConnect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            hasSelectedBluetoothDevices = triggers.hasSelectedBluetoothDevices,
            hasBluetoothConnect = snapshot.hasBluetoothConnect,
        )
        snapshot.copy(
            isNotificationListenerConnected = connected,
            requirementSummary = summary,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SetupState(),
    )

    fun refreshSetupState() {
        viewModelScope.launch {
            val nextSetup = withContext(Dispatchers.IO) {
                SetupState(
                    hasActivityRecognition = PermissionHelper.hasActivityRecognitionPermission(app),
                    hasNotificationListener = PermissionHelper.hasNotificationListenerPermission(app),
                    isNotificationListenerConnected = WhatsAppNotificationListener.isListenerConnected.value,
                    hasNotificationPermission = PermissionHelper.hasNotificationPermission(app),
                    isBatteryOptimizationExempt = PermissionHelper.isBatteryOptimizationExempt(app),
                    hasBluetoothConnect = PermissionHelper.hasBluetoothConnectPermission(app),
                    hasFineLocation = PermissionHelper.hasFineLocationPermission(app),
                    hasBackgroundLocation = PermissionHelper.hasBackgroundLocationPermission(app),
                    supportedApps = detectSupportedApps(),
                )
            }
            _setupSnapshot.value = nextSetup
            DriveReplyService.requestTriggerSync()
        }
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                app.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun detectSupportedApps(): List<SettingsSupportedAppDetection> {
        return SupportedMessagingPackages.supportedApps.map { appDef ->
            SettingsSupportedAppDetection(
                label = appDef.label,
                packageName = appDef.packageName,
                isInstalled = isPackageInstalled(appDef.packageName),
            )
        }.sortedWith(
            compareByDescending<SettingsSupportedAppDetection> { it.isInstalled }
                .thenBy { it.label }
        )
    }
}
