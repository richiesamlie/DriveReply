package com.drivereply.app.ui.settings

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.R
import com.drivereply.app.service.DriveReplyService
import com.drivereply.app.service.SupportedMessagingPackages
import com.drivereply.app.service.WhatsAppNotificationListener
import com.drivereply.app.util.AiRewriteAvailability
import com.drivereply.app.util.DebugEventLogger
import com.drivereply.app.util.MlKitTemplateAiRewriter
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DiagnosticsSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DriveReplyApplication
    private val preferencesManager = app.preferencesManager
    private val updateController = app.updateController

    val isServiceEnabled: StateFlow<Boolean> = preferencesManager.isServiceEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val debugLogsEnabled: StateFlow<Boolean> = preferencesManager.debugLogsEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false,
        )

    val debugLogText: StateFlow<String> = DebugEventLogger.entries
        .map { entries ->
            if (entries.isEmpty()) {
                app.getString(R.string.settings_debug_logs_empty)
            } else {
                entries.joinToString(separator = "\n")
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = app.getString(R.string.settings_debug_logs_empty),
        )

    val isManualSimulationActive: StateFlow<Boolean> = DriveReplyService.isManualSimulationActive
    val isAndroidAutoSimulated: StateFlow<Boolean> = DriveReplyService.isAndroidAutoSimulated

    fun setDebugLogsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setDebugLogsEnabled(enabled)
        }
    }

    fun clearDebugLogs() {
        DebugEventLogger.clear()
    }

    fun setManualDrivingSimulation(enabled: Boolean) {
        if (!isServiceEnabled.value && enabled) return
        DriveReplyService.setDrivingState(
            enabled,
            DriveReplyService.DrivingStateSource.MANUAL_SIMULATION,
        )
    }

    fun setAndroidAutoSimulation(enabled: Boolean) {
        if (!isServiceEnabled.value && enabled) return
        DriveReplyService.setAndroidAutoSimulation(enabled)
    }

    suspend fun buildDiagnosticsSnapshot(): String = withContext(Dispatchers.IO) {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val installedApps = SupportedMessagingPackages.supportedApps.joinToString(separator = ",") { supported ->
            "${supported.label}:${isPackageInstalled(supported.packageName)}"
        }

        val contextConfig = preferencesManager.contextPersonalizationConfig.first()
        val aiStatusLabel = try {
            val rewriter = MlKitTemplateAiRewriter(app)
            val availability = withTimeoutOrNull(2_000L) { rewriter.checkAvailability() }
            when (availability) {
                AiRewriteAvailability.Available -> "AVAILABLE"
                AiRewriteAvailability.Downloadable -> "DOWNLOADABLE"
                is AiRewriteAvailability.Downloading -> "DOWNLOADING"
                else -> "UNAVAILABLE"
            }
        } catch (_: Throwable) {
            "UNAVAILABLE"
        }

        buildString {
            appendLine("[DriveReply Diagnostics]")
            appendLine("generatedAt=$generatedAt")
            appendLine("installedTag=${updateController.state.value.installedTag}")
            appendLine("serviceEnabled=${preferencesManager.isServiceEnabled.first()}")
            appendLine("driving=${DriveReplyService.isDriving.value}")
            appendLine("manualOverride=${DriveReplyService.isManualOverrideActive.value}")
            appendLine("manualSimulation=${DriveReplyService.isManualSimulationActive.value}")
            appendLine("activityRecognitionEnabled=${preferencesManager.activityRecognitionEnabled.first()}")
            appendLine("listenerPermission=${PermissionHelper.hasNotificationListenerPermission(app)}")
            appendLine("listenerConnected=${WhatsAppNotificationListener.isListenerConnected.value}")
            appendLine("activityRecognitionPermission=${PermissionHelper.hasActivityRecognitionPermission(app)}")
            appendLine("notificationPermission=${PermissionHelper.hasNotificationPermission(app)}")
            appendLine("batteryOptimizationExempt=${PermissionHelper.isBatteryOptimizationExempt(app)}")
            appendLine("bluetoothConnectPermission=${PermissionHelper.hasBluetoothConnectPermission(app)}")
            appendLine("fineLocationPermission=${PermissionHelper.hasFineLocationPermission(app)}")
            appendLine("backgroundLocationPermission=${PermissionHelper.hasBackgroundLocationPermission(app)}")
            appendLine("replyInGroupChats=${preferencesManager.replyInGroupChats.first()}")
            appendLine("speedThresholdKmh=${preferencesManager.speedActivationThreshold.first()}")
            appendLine("androidAutoConnected=${DriveReplyService.isAndroidAutoConnected.value}")
            appendLine("androidAutoConnectionSource=${DriveReplyService.androidAutoConnectionSource.value}")
            appendLine("androidAutoSimulated=${DriveReplyService.isAndroidAutoSimulated.value}")
            appendLine("androidAutoTriggerEnabled=${preferencesManager.androidAutoTriggerEnabled.first()}")
            appendLine("androidAutoCueMode=${preferencesManager.androidAutoCueMode.first().storageValue}")
            appendLine("androidAutoAnnounceSenderName=${preferencesManager.androidAutoAnnounceSenderName.first()}")
            appendLine("androidAutoTripSummaryEnabled=${preferencesManager.androidAutoTripSummaryEnabled.first()}")
            appendLine("contextPersonalizationEnabled=${contextConfig.enabled}")
            appendLine("onDeviceAiRewriteStatus=$aiStatusLabel")
            appendLine("debugLogsEnabled=${preferencesManager.debugLogsEnabled.first()}")
            appendLine("supportedApps=$installedApps")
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
}
