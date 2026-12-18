package com.drivereply.app.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivereply.app.R
import com.drivereply.app.data.AndroidAutoCueMode

@Composable
internal fun SettingsAutomationPane(
    activityRecognitionEnabled: Boolean,
    onSetActivityRecognition: (Boolean) -> Unit,
    speedThreshold: Int,
    onSetSpeedThreshold: (Int) -> Unit,
    hasFineLocation: Boolean,
    hasBackgroundLocation: Boolean,
    onRequestFineLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    hasBluetoothConnect: Boolean,
    onRequestBluetooth: () -> Unit,
    activeBluetoothDevices: Set<String>,
    pairedDevices: List<Pair<String, String>>,
    onToggleBluetooth: (String) -> Unit,
    isBatteryOptimizationExempt: Boolean,
    isAndroidAutoConnected: Boolean,
    androidAutoTriggerEnabled: Boolean,
    onSetAndroidAutoTriggerEnabled: (Boolean) -> Unit,
    androidAutoCueMode: AndroidAutoCueMode,
    onSetAndroidAutoCueMode: (AndroidAutoCueMode) -> Unit,
    androidAutoAnnounceSenderName: Boolean,
    onSetAndroidAutoAnnounceSenderName: (Boolean) -> Unit,
    androidAutoTripSummaryEnabled: Boolean,
    onSetAndroidAutoTripSummaryEnabled: (Boolean) -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    testCueStatusMessage: String?,
    onTestAndroidAutoCue: () -> Unit,
    canRequestAddTile: Boolean,
    tileAddStatusMessage: String?,
    onRequestAddQuickSettingsTile: () -> Unit,
) {
    PaneHint(stringResource(R.string.settings_auto_hint))
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_auto_activity_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.settings_auto_activity_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = activityRecognitionEnabled, onCheckedChange = onSetActivityRecognition)
        }
    }
    val thresholdDescription = if (speedThreshold == 0) {
        stringResource(R.string.settings_auto_speed_off)
    } else {
        stringResource(R.string.settings_auto_speed_kmh, speedThreshold)
    }
    EntryCard(stringResource(R.string.settings_auto_speed_title), thresholdDescription, Icons.Default.DirectionsCar)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 15, 30, 50).forEach { value ->
            val label = if (value == 0) {
                stringResource(R.string.settings_auto_speed_chip_off)
            } else {
                stringResource(R.string.settings_auto_speed_chip_kmh, value)
            }
            FilterChip(
                selected = speedThreshold == value,
                onClick = { onSetSpeedThreshold(value) },
                label = { Text(label, fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (speedThreshold > 0 && (!hasFineLocation || !hasBackgroundLocation)) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_auto_speed_perm_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                OutlinedButton(
                    onClick = if (!hasFineLocation) onRequestFineLocation else onRequestBackgroundLocation,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        stringResource(
                            if (!hasFineLocation) R.string.settings_auto_speed_grant_fine
                            else R.string.settings_auto_speed_grant_bg
                        )
                    )
                }
            }
        }
    }
    EntryCard(
        stringResource(R.string.settings_auto_bt_title),
        stringResource(R.string.settings_auto_bt_desc),
        Icons.Default.Bluetooth,
    )
    if (!hasBluetoothConnect && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Text(
            stringResource(R.string.settings_auto_bt_perm_required),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = onRequestBluetooth, shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(R.string.settings_auto_bt_perm_button))
        }
    } else if (pairedDevices.isEmpty()) {
        Text(
            stringResource(R.string.settings_auto_bt_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        pairedDevices.forEach { (name, address) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleBluetooth(address) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(name, fontWeight = FontWeight.SemiBold)
                    Text(address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Checkbox(
                    checked = activeBluetoothDevices.contains(address),
                    onCheckedChange = null,
                )
            }
        }
        if (activeBluetoothDevices.isNotEmpty() && !isBatteryOptimizationExempt) {
            Text(
                text = stringResource(R.string.settings_auto_bt_battery_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.settings_auto_aa_title),
                        fontWeight = FontWeight.Bold,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isAndroidAutoConnected) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Text(
                        text = stringResource(
                            if (isAndroidAutoConnected) R.string.settings_auto_aa_status_connected
                            else R.string.settings_auto_aa_status_disconnected
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isAndroidAutoConnected) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_auto_aa_trigger_title), fontWeight = FontWeight.SemiBold)
                    Text(
                        text = stringResource(R.string.settings_auto_aa_trigger_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = androidAutoTriggerEnabled,
                    onCheckedChange = onSetAndroidAutoTriggerEnabled,
                )
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_auto_aa_cue_title), fontWeight = FontWeight.SemiBold)
                Text(
                    text = stringResource(R.string.settings_auto_aa_cue_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val cueOptions = listOf(
                    AndroidAutoCueMode.OFF to R.string.settings_auto_aa_cue_off,
                    AndroidAutoCueMode.CHIME to R.string.settings_auto_aa_cue_chime,
                    AndroidAutoCueMode.VOICE to R.string.settings_auto_aa_cue_voice,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    cueOptions.forEach { (mode, labelRes) ->
                        FilterChip(
                            selected = androidAutoCueMode == mode,
                            onClick = { onSetAndroidAutoCueMode(mode) },
                            label = { Text(stringResource(labelRes), fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (androidAutoCueMode == AndroidAutoCueMode.VOICE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_auto_aa_sender_title), fontWeight = FontWeight.SemiBold)
                        Text(
                            text = stringResource(R.string.settings_auto_aa_sender_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = androidAutoAnnounceSenderName,
                        onCheckedChange = onSetAndroidAutoAnnounceSenderName,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onTestAndroidAutoCue,
                    enabled = androidAutoCueMode != AndroidAutoCueMode.OFF,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.settings_auto_aa_test_cue_button))
                }
                if (!testCueStatusMessage.isNullOrBlank()) {
                    Text(
                        text = testCueStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_auto_aa_summary_title), fontWeight = FontWeight.SemiBold)
                    Text(
                        text = stringResource(R.string.settings_auto_aa_summary_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = androidAutoTripSummaryEnabled,
                    onCheckedChange = onSetAndroidAutoTripSummaryEnabled,
                )
            }

            if (androidAutoTripSummaryEnabled && !hasNotificationPermission) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_auto_aa_summary_perm_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(
                            onClick = onRequestNotificationPermission,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.settings_auto_aa_summary_grant_perm))
                        }
                    }
                }
            }
        }
    }
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_auto_qs_tile_title),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(
                    if (canRequestAddTile) R.string.settings_auto_qs_tile_desc
                    else R.string.settings_auto_qs_tile_legacy_desc
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canRequestAddTile) {
                Button(
                    onClick = onRequestAddQuickSettingsTile,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.settings_auto_qs_tile_add_button))
                }
            }
            if (!tileAddStatusMessage.isNullOrBlank()) {
                Text(
                    text = tileAddStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}
