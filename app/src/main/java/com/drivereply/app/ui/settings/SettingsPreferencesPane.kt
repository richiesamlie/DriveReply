package com.drivereply.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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

@Composable
internal fun SettingsPreferencesPane(
    replyInGroups: Boolean,
    retentionDays: Int,
    onSetReplyInGroups: (Boolean) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
) {
    PaneHint(stringResource(R.string.settings_prefs_hint))
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_prefs_group_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.settings_prefs_group_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = replyInGroups, onCheckedChange = onSetReplyInGroups)
        }
    }
    EntryCard(
        stringResource(R.string.settings_prefs_retention_title),
        stringResource(R.string.settings_prefs_retention_desc),
        Icons.Default.Info,
    )
    val options = listOf(
        1 to R.string.settings_prefs_retention_1d,
        7 to R.string.settings_prefs_retention_7d,
        30 to R.string.settings_prefs_retention_30d,
        -1 to R.string.settings_prefs_retention_never,
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (days, labelRes) ->
            FilterChip(
                selected = retentionDays == days,
                onClick = { onSetRetentionDays(days) },
                label = { Text(stringResource(labelRes), fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
