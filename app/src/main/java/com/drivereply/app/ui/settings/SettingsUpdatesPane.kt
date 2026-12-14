package com.drivereply.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.drivereply.app.R
import com.drivereply.app.util.UpdateCheckUiState

@Composable
internal fun SettingsUpdatesPane(
    updateState: UpdateCheckUiState,
    onCheckUpdates: () -> Unit,
    onStartDownload: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    PaneHint(stringResource(R.string.settings_updates_hint))
    EntryCard(
        stringResource(R.string.settings_updates_card_title),
        stringResource(R.string.settings_updates_installed, updateState.installedTag),
        Icons.Default.Info,
    )
    Text(
        stringResource(
            R.string.settings_updates_latest,
            updateState.latestTag ?: stringResource(R.string.settings_updates_not_checked),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
    updateState.message?.let {
        Text(it, style = MaterialTheme.typography.bodySmall)
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onCheckUpdates,
            enabled = !updateState.isChecking && !updateState.isDownloading && !updateState.isVerifying,
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                stringResource(
                    if (updateState.isChecking) R.string.updates_check_button_busy
                    else R.string.updates_check_button
                )
            )
        }
        if (updateState.canStartDownload) {
            Button(
                onClick = onStartDownload,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.updates_download_install_button))
            }
        } else if (updateState.canInstallDownloaded) {
            Button(
                onClick = onInstallDownloaded,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.updates_download_install_button))
            }
        }
    }

    if (updateState.isDownloading || updateState.isVerifying) {
        val percent = updateState.downloadPercent.coerceIn(0, 100)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(
                        if (updateState.isVerifying) R.string.updates_install_pending_signature
                        else R.string.updates_install_in_progress
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.updates_progress_label, percent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCancelDownload) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }

    updateState.downloadError?.let { err ->
        Text(
            err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    if (updateState.hasUpdate) {
        val fallback = updateState.releaseUrl
        if (!fallback.isNullOrBlank()) {
            OutlinedButton(
                onClick = { onOpenLink(fallback) },
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.updates_open_release_button))
            }
        }
    }

    EntryCard(
        stringResource(R.string.settings_updates_about_title),
        stringResource(R.string.settings_updates_about_desc, updateState.installedTag),
        Icons.Default.Info,
    )
}
