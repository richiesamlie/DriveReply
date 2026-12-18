package com.drivereply.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivereply.app.R
import com.drivereply.app.data.ContextPersonalizationConfig

@Composable
internal fun SettingsPreferencesPane(
    replyInGroups: Boolean,
    retentionDays: Int,
    contextConfig: ContextPersonalizationConfig,
    contextStatusMessage: String?,
    onSetReplyInGroups: (Boolean) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
    onSetContextPersonalizationEnabled: (Boolean) -> Unit,
    onSaveContextSuffixes: (String, String, String) -> Unit,
    onResetContextSuffixes: () -> Unit,
) {
    var urgentDraft by rememberSaveable { mutableStateOf(contextConfig.urgentSuffix) }
    var etaDraft by rememberSaveable { mutableStateOf(contextConfig.etaSuffix) }
    var questionDraft by rememberSaveable { mutableStateOf(contextConfig.questionSuffix) }

    LaunchedEffect(
        contextConfig.urgentSuffix,
        contextConfig.etaSuffix,
        contextConfig.questionSuffix,
    ) {
        urgentDraft = contextConfig.urgentSuffix
        etaDraft = contextConfig.etaSuffix
        questionDraft = contextConfig.questionSuffix
    }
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
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_prefs_context_title),
                fontWeight = FontWeight.Bold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_prefs_context_toggle_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.settings_prefs_context_toggle_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = contextConfig.enabled,
                    onCheckedChange = onSetContextPersonalizationEnabled,
                )
            }

            if (contextConfig.enabled) {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.settings_prefs_context_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urgentDraft,
                    onValueChange = {
                        if (it.length <= ContextPersonalizationConfig.MAX_SUFFIX_LENGTH) urgentDraft = it
                    },
                    label = { Text(stringResource(R.string.settings_prefs_context_urgent_label)) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = etaDraft,
                    onValueChange = {
                        if (it.length <= ContextPersonalizationConfig.MAX_SUFFIX_LENGTH) etaDraft = it
                    },
                    label = { Text(stringResource(R.string.settings_prefs_context_eta_label)) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = questionDraft,
                    onValueChange = {
                        if (it.length <= ContextPersonalizationConfig.MAX_SUFFIX_LENGTH) questionDraft = it
                    },
                    label = { Text(stringResource(R.string.settings_prefs_context_question_label)) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onSaveContextSuffixes(urgentDraft, etaDraft, questionDraft) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.settings_prefs_context_save))
                    }
                    OutlinedButton(
                        onClick = onResetContextSuffixes,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.settings_prefs_context_reset))
                    }
                }
                if (!contextStatusMessage.isNullOrBlank()) {
                    Text(
                        text = contextStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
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
