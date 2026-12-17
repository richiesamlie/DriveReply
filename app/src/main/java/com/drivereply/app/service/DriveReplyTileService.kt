package com.drivereply.app.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.StringRes
import com.drivereply.app.DriveReplyApplication
import com.drivereply.app.MainActivity
import com.drivereply.app.R
import com.drivereply.app.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal data class TilePresentation(
    val state: Int,
    @StringRes val subtitleRes: Int,
)

internal enum class TileClickAction {
    OPEN_SETUP,
    DISABLE_MANUAL,
    PAUSE_AUTO_DRIVING,
    ENABLE_MANUAL,
}

internal fun resolveTilePresentation(
    hasListenerPermission: Boolean,
    isServiceEnabled: Boolean,
    isDriving: Boolean,
    isManualOverride: Boolean,
    isManualSimulation: Boolean,
): TilePresentation {
    return when {
        !hasListenerPermission && !isDriving -> TilePresentation(
            state = Tile.STATE_INACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_setup_required,
        )
        isManualOverride -> TilePresentation(
            state = Tile.STATE_ACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_manual_override,
        )
        isManualSimulation -> TilePresentation(
            state = Tile.STATE_ACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_simulation,
        )
        isDriving -> TilePresentation(
            state = Tile.STATE_ACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_auto_detected,
        )
        isServiceEnabled -> TilePresentation(
            state = Tile.STATE_INACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_monitoring,
        )
        else -> TilePresentation(
            state = Tile.STATE_INACTIVE,
            subtitleRes = R.string.qs_tile_subtitle_off,
        )
    }
}

internal fun resolveTileClickAction(
    hasListenerPermission: Boolean,
    isDriving: Boolean,
    isManualOverride: Boolean,
    isManualSimulation: Boolean,
): TileClickAction = when {
    !hasListenerPermission && !isDriving -> TileClickAction.OPEN_SETUP
    isManualOverride || isManualSimulation -> TileClickAction.DISABLE_MANUAL
    isDriving -> TileClickAction.PAUSE_AUTO_DRIVING
    else -> TileClickAction.ENABLE_MANUAL
}

class DriveReplyTileService : TileService() {

    companion object {
        private const val REQUEST_CODE_OPEN_APP = 2001
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listeningJob: Job? = null
    private var clickJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val app = application as DriveReplyApplication
        val prefs = app.preferencesManager

        listeningJob?.cancel()
        listeningJob = serviceScope.launch {
            combine(
                prefs.isServiceEnabled,
                DriveReplyService.isDriving,
                DriveReplyService.isManualOverrideActive,
                DriveReplyService.isManualSimulationActive,
            ) { isServiceEnabled, isDriving, isManualOverride, isManualSimulation ->
                resolveTilePresentation(
                    hasListenerPermission = PermissionHelper.hasNotificationListenerPermission(
                        this@DriveReplyTileService,
                    ),
                    isServiceEnabled = isServiceEnabled,
                    isDriving = isDriving,
                    isManualOverride = isManualOverride,
                    isManualSimulation = isManualSimulation,
                )
            }.collect { presentation ->
                applyTilePresentation(presentation)
            }
        }
    }

    override fun onStopListening() {
        listeningJob?.cancel()
        listeningJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (clickJob?.isActive == true) return

        val app = application as DriveReplyApplication
        val action = resolveTileClickAction(
            hasListenerPermission = PermissionHelper.hasNotificationListenerPermission(this),
            isDriving = DriveReplyService.isDriving.value,
            isManualOverride = DriveReplyService.isManualOverrideActive.value,
            isManualSimulation = DriveReplyService.isManualSimulationActive.value,
        )

        if (action == TileClickAction.OPEN_SETUP) {
            if (isLocked) {
                unlockAndRun { launchMainApp() }
            } else {
                launchMainApp()
            }
            return
        }

        clickJob = serviceScope.launch {
            when (action) {
                TileClickAction.DISABLE_MANUAL -> {
                    ManualDrivingController.disableManualOverride(
                        context = this@DriveReplyTileService,
                        preferencesManager = app.preferencesManager,
                        clearSimulationToo = true,
                    )
                }
                TileClickAction.PAUSE_AUTO_DRIVING -> {
                    ManualDrivingController.pauseFromAutoDetected(
                        context = this@DriveReplyTileService,
                        preferencesManager = app.preferencesManager,
                    )
                }
                TileClickAction.ENABLE_MANUAL -> {
                    val started = ManualDrivingController.enableManualOverride(
                        context = this@DriveReplyTileService,
                        preferencesManager = app.preferencesManager,
                    )
                    if (!started) {
                        if (isLocked) {
                            unlockAndRun { launchMainApp() }
                        } else {
                            launchMainApp()
                        }
                    }
                }
                TileClickAction.OPEN_SETUP -> Unit
            }

            val isServiceEnabled = app.preferencesManager.isServiceEnabled.first()
            applyTilePresentation(
                resolveTilePresentation(
                    hasListenerPermission = PermissionHelper.hasNotificationListenerPermission(
                        this@DriveReplyTileService,
                    ),
                    isServiceEnabled = isServiceEnabled,
                    isDriving = DriveReplyService.isDriving.value,
                    isManualOverride = DriveReplyService.isManualOverrideActive.value,
                    isManualSimulation = DriveReplyService.isManualSimulationActive.value,
                ),
            )
        }
    }

    override fun onDestroy() {
        listeningJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun applyTilePresentation(presentation: TilePresentation) {
        val tile = qsTile ?: return
        val label = getString(R.string.qs_tile_label)
        val subtitle = getString(presentation.subtitleRes)
        tile.label = label
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_drive_reply)
        tile.state = presentation.state
        tile.subtitle = subtitle
        tile.contentDescription = "$label, $subtitle"
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_OPEN_APP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
