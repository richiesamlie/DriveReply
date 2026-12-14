package com.drivereply.app.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drivereply.app.R

@Composable
internal fun SettingsSetupPane(
    setupState: SetupState,
    onRefresh: () -> Unit,
    onOpenListenerSettings: () -> Unit,
    onRebindListener: () -> Unit,
    onRequestActivityRecognition: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestFineLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestBluetooth: () -> Unit,
    onOpenBatteryOptimization: () -> Unit,
) {
    PaneHint(stringResource(R.string.settings_setup_hint))
    val missingRequirements = setupState.requirementSummary.missing.map { requirement ->
        stringResource(requirementLabelRes(requirement))
    }
    SetupSummaryCard(missingRequirements)
    SectionHeader(stringResource(R.string.settings_setup_quick_actions))

    EntryCard(
        stringResource(R.string.settings_setup_listener_health_title),
        stringResource(
            R.string.settings_setup_listener_health_desc,
            setupState.hasNotificationListener,
            setupState.isNotificationListenerConnected,
        ),
        Icons.Default.Notifications,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onRebindListener, shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(R.string.settings_setup_action_rebind))
        }
        TextButton(onClick = onOpenListenerSettings) {
            Text(stringResource(R.string.settings_setup_action_open_settings))
        }
        TextButton(onClick = onRefresh) {
            Text(stringResource(R.string.settings_setup_action_refresh))
        }
    }

    SectionHeader(stringResource(R.string.settings_setup_permissions))
    PermissionRow(
        title = stringResource(R.string.settings_perm_activity_title),
        description = stringResource(R.string.settings_perm_activity_desc),
        granted = setupState.hasActivityRecognition,
        onGrantClick = onRequestActivityRecognition,
    )
    PermissionRow(
        title = stringResource(R.string.settings_perm_listener_title),
        description = stringResource(R.string.settings_perm_listener_desc),
        granted = setupState.hasNotificationListener,
        onGrantClick = onOpenListenerSettings,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        PermissionRow(
            title = stringResource(R.string.settings_perm_notification_title),
            description = stringResource(R.string.settings_perm_notification_desc),
            granted = setupState.hasNotificationPermission,
            onGrantClick = onRequestNotificationPermission,
        )
    }
    PermissionRow(
        title = stringResource(R.string.settings_perm_battery_title),
        description = stringResource(R.string.settings_perm_battery_desc),
        granted = setupState.isBatteryOptimizationExempt,
        onGrantClick = onOpenBatteryOptimization,
    )
    PermissionRow(
        title = stringResource(R.string.settings_perm_fine_location_title),
        description = stringResource(R.string.settings_perm_fine_location_desc),
        granted = setupState.hasFineLocation,
        onGrantClick = onRequestFineLocation,
    )
    PermissionRow(
        title = stringResource(R.string.settings_perm_bg_location_title),
        description = stringResource(R.string.settings_perm_bg_location_desc),
        granted = setupState.hasBackgroundLocation,
        onGrantClick = onRequestBackgroundLocation,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        PermissionRow(
            title = stringResource(R.string.settings_perm_bt_title),
            description = stringResource(R.string.settings_perm_bt_desc),
            granted = setupState.hasBluetoothConnect,
            onGrantClick = onRequestBluetooth,
        )
    }

    val installedCount = setupState.supportedApps.count { it.isInstalled }
    SectionHeader(stringResource(R.string.settings_supported_apps_title))
    EntryCard(
        stringResource(R.string.settings_supported_apps_title),
        stringResource(R.string.settings_supported_apps_count, installedCount, setupState.supportedApps.size),
        Icons.AutoMirrored.Filled.Chat,
    )
    if (installedCount == 0) {
        Text(
            stringResource(R.string.settings_supported_apps_none),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    setupState.supportedApps.forEach { app ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                imageVector = if (app.isInstalled) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = stringResource(
                    if (app.isInstalled) R.string.settings_supported_app_installed_cd
                    else R.string.settings_supported_app_not_installed_cd
                ),
                tint = if (app.isInstalled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

private fun requirementLabelRes(requirement: SetupRequirement): Int = when (requirement) {
    SetupRequirement.NOTIFICATION_LISTENER_PERMISSION -> R.string.settings_req_listener_perm
    SetupRequirement.NOTIFICATION_LISTENER_CONNECTED -> R.string.settings_req_listener_conn
    SetupRequirement.NOTIFICATION_PERMISSION -> R.string.settings_req_notifications
    SetupRequirement.BATTERY_OPTIMIZATION -> R.string.settings_req_battery
    SetupRequirement.ACTIVITY_RECOGNITION -> R.string.settings_req_activity
    SetupRequirement.FINE_LOCATION -> R.string.settings_req_fine_location
    SetupRequirement.BACKGROUND_LOCATION -> R.string.settings_req_bg_location
    SetupRequirement.BLUETOOTH_CONNECT -> R.string.settings_req_bt_connect
}
