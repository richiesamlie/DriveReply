package com.drivereply.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Link
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.drivereply.app.R

@Composable
internal fun SettingsReliabilityPane(
    batteryExempt: Boolean,
    onOpenBatteryOptimization: () -> Unit,
    onOpenDontKillMyApp: () -> Unit,
) {
    PaneHint(stringResource(R.string.settings_reliability_hint))
    ActionCard(
        title = stringResource(R.string.settings_reliability_battery_title),
        description = stringResource(
            if (batteryExempt) R.string.settings_reliability_battery_exempt
            else R.string.settings_reliability_battery_open
        ),
        icon = Icons.Default.BatteryAlert,
        actionLabel = stringResource(
            if (batteryExempt) R.string.settings_reliability_battery_done
            else R.string.settings_reliability_action_open
        ),
        enabled = !batteryExempt,
        onClick = onOpenBatteryOptimization,
    )
    ActionCard(
        title = stringResource(R.string.settings_reliability_oem_title),
        description = stringResource(R.string.settings_reliability_oem_desc),
        icon = Icons.Default.Link,
        actionLabel = stringResource(R.string.settings_reliability_action_open),
        enabled = true,
        onClick = onOpenDontKillMyApp,
    )
}
