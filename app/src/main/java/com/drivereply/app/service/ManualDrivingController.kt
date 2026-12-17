package com.drivereply.app.service

import android.content.Context
import com.drivereply.app.data.PreferencesManager
import com.drivereply.app.util.DebugEventLogger
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.flow.first

/**
 * Coordinates manual driving mode transitions shared between the Quick Settings tile
 * and in-app UI controls, keeping DataStore persistence and service lifecycle in sync.
 */
object ManualDrivingController {
    private const val TAG = "ManualDrivingController"

    suspend fun enableManualOverride(
        context: Context,
        preferencesManager: PreferencesManager,
        startService: (Context) -> Boolean = DriveReplyService::start,
        requestListenerRebind: (Context) -> Unit = PermissionHelper::requestNotificationListenerRebind,
        hasListenerPermission: (Context) -> Boolean = PermissionHelper::hasNotificationListenerPermission,
        isListenerConnected: () -> Boolean = { WhatsAppNotificationListener.isListenerConnected.value },
    ): Boolean {
        val wasServiceEnabled = preferencesManager.isServiceEnabled.first()
        val wasTileStarted = preferencesManager.tileStartedService.first()
        val nextTileStarted = if (!wasServiceEnabled) true else wasTileStarted

        preferencesManager.setManualOverrideSession(
            serviceEnabled = true,
            manualOverride = true,
            tileStartedService = nextTileStarted,
        )

        if (!DriveReplyService.isServiceRunning.value) {
            val started = startService(context)
            if (!started) {
                preferencesManager.setManualOverrideSession(
                    serviceEnabled = wasServiceEnabled,
                    manualOverride = false,
                    tileStartedService = wasTileStarted,
                )
                DebugEventLogger.w(
                    TAG,
                    "Could not start DriveReplyService for manual override; rolled back state",
                )
                return false
            }
        }

        DriveReplyService.setDrivingState(
            true,
            DriveReplyService.DrivingStateSource.MANUAL_OVERRIDE,
        )

        if (hasListenerPermission(context) && !isListenerConnected()) {
            requestListenerRebind(context)
        }

        DebugEventLogger.log(
            TAG,
            "Manual driving override enabled (tileStartedService=$nextTileStarted)",
        )
        return true
    }

    suspend fun disableManualOverride(
        context: Context,
        preferencesManager: PreferencesManager,
        clearSimulationToo: Boolean = false,
        stopService: (Context) -> Unit = DriveReplyService::stop,
    ) {
        val tileStarted = preferencesManager.tileStartedService.first()
        if (clearSimulationToo && DriveReplyService.isManualSimulationActive.value) {
            DriveReplyService.setDrivingState(
                false,
                DriveReplyService.DrivingStateSource.MANUAL_SIMULATION,
            )
        }
        DriveReplyService.setDrivingState(
            false,
            DriveReplyService.DrivingStateSource.MANUAL_OVERRIDE,
        )
        preferencesManager.clearManualOverrideSession(disableService = tileStarted)
        if (tileStarted) {
            stopService(context)
        }
        DebugEventLogger.log(
            TAG,
            "Manual driving override disabled (stoppedService=$tileStarted)",
        )
    }

    suspend fun pauseFromAutoDetected(
        context: Context,
        preferencesManager: PreferencesManager,
        stopService: (Context) -> Unit = DriveReplyService::stop,
    ) {
        preferencesManager.clearManualOverrideSession(disableService = true)
        stopService(context)
        DebugEventLogger.log(
            TAG,
            "Auto-detected driving paused and monitoring stopped via Quick Settings tile",
        )
    }
}
