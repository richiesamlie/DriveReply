package com.drivereply.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompassCalibration
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drivereply.app.R

@Composable
internal fun SettingsDebuggingPane(
    debugLogsEnabled: Boolean,
    isServiceEnabled: Boolean,
    isDriving: Boolean,
    isAndroidAutoSimulated: Boolean,
    debugLogText: String,
    diagnosticsSnapshot: String,
    onSetDebugLogs: (Boolean) -> Unit,
    onSetDrivingSimulation: (Boolean) -> Unit,
    onSetAndroidAutoSimulation: (Boolean) -> Unit,
    onCopyLogs: () -> Unit,
    onClearLogs: () -> Unit,
    onCopySnapshot: () -> Unit,
) {
    PaneHint(stringResource(R.string.settings_debug_hint))
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_debug_logs_toggle_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.settings_debug_logs_toggle_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = debugLogsEnabled, onCheckedChange = onSetDebugLogs, colors = SwitchDefaults.colors())
        }
    }
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_debug_sim_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(
                        if (isServiceEnabled) R.string.settings_debug_sim_desc_enabled
                        else R.string.settings_debug_sim_desc_disabled
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = isDriving,
                onCheckedChange = onSetDrivingSimulation,
                enabled = isServiceEnabled,
            )
        }
    }
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_debug_aa_sim_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(
                        if (isServiceEnabled) R.string.settings_debug_aa_sim_desc_enabled
                        else R.string.settings_debug_aa_sim_desc_disabled
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = isAndroidAutoSimulated,
                onCheckedChange = onSetAndroidAutoSimulation,
                enabled = isServiceEnabled,
            )
        }
    }
    EntryCard(
        stringResource(R.string.settings_debug_snapshot_title),
        stringResource(R.string.settings_debug_snapshot_desc),
        Icons.Default.CompassCalibration,
    )
    Text(
        diagnosticsSnapshot,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp, max = 160.dp)
            .verticalScroll(rememberScrollState()),
    )
    Button(onClick = onCopySnapshot, shape = RoundedCornerShape(12.dp)) {
        Text(stringResource(R.string.settings_debug_copy_snapshot))
    }

    EntryCard(
        stringResource(R.string.settings_debug_logs_title),
        stringResource(R.string.settings_debug_logs_desc),
        Icons.Default.Notifications,
    )
    Text(
        debugLogText,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 220.dp)
            .verticalScroll(rememberScrollState()),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onCopyLogs, enabled = debugLogsEnabled, shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(R.string.settings_debug_copy_logs))
        }
        OutlinedButton(onClick = onClearLogs, shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(R.string.settings_debug_clear_logs))
        }
    }
}
