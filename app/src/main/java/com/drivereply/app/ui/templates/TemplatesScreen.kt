package com.drivereply.app.ui.templates

import android.content.Context
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.drivereply.app.R
import com.drivereply.app.data.MessageTemplate
import com.drivereply.app.data.TemplateRule

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplatesScreen(
    onAddEditTemplate: (String?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TemplatesViewModel = viewModel()
) {
    val context = LocalContext.current
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val templateRules by viewModel.templateRules.collectAsStateWithLifecycle()
    var deleteTemplateId by rememberSaveable { mutableStateOf<String?>(null) }
    val templateToDelete = remember(deleteTemplateId, templates) {
        deleteTemplateId?.let { id -> templates.firstOrNull { it.id == id } }
    }
    val rulesByTemplate = remember(templateRules) { templateRules.groupBy { it.templateId } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_title), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.action_settings)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onAddEditTemplate(null) },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = stringResource(R.string.templates_add_cd))
            }
        },
        modifier = modifier
    ) { paddingValues ->
        if (templates.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = "💬",
                        fontSize = 48.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.templates_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.templates_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { onAddEditTemplate(null) }) {
                        Text(stringResource(R.string.templates_empty_cta))
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(templates, key = { it.id }) { template ->
                    val isSelected = template.isActive
                    val rulesForTemplate = rulesByTemplate[template.id].orEmpty()
                    val summaries = remember(template.id, rulesForTemplate, context) {
                        buildRuleSummary(context, rulesForTemplate)
                    }

                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        onClick = { viewModel.setActiveTemplate(template.id) }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = template.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = stringResource(R.string.templates_active_cd),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onAddEditTemplate(template.id) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = stringResource(R.string.action_edit)
                                        )
                                    }
                                    IconButton(
                                        onClick = { deleteTemplateId = template.id }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.action_delete),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Text(
                                text = template.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (summaries.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    summaries.forEach { summary ->
                                        AssistChip(
                                            onClick = { onAddEditTemplate(template.id) },
                                            label = { Text(summary, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog
    if (templateToDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteTemplateId = null },
            title = { Text(stringResource(R.string.templates_delete_title)) },
            text = { Text(stringResource(R.string.templates_delete_message, templateToDelete.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteTemplate(templateToDelete)
                        deleteTemplateId = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTemplateId = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

private fun buildRuleSummary(context: Context, rules: List<TemplateRule>): List<String> {
    if (rules.isEmpty()) {
        return listOf(
            context.getString(R.string.templates_rule_any_time),
            context.getString(R.string.templates_rule_all_contacts)
        )
    }

    if (rules.size == 1) {
        val rule = rules.first()
        val summaries = mutableListOf<String>()
        if (!rule.daysOfWeek.isNullOrBlank()) {
            summaries.add(formatDays(context, rule.daysOfWeek))
        }
        if (rule.startTime != null && rule.endTime != null) {
            summaries.add("${formatTime(rule.startTime)}-${formatTime(rule.endTime)}")
        }
        val contact = rule.contactName?.trim()?.takeIf { it.isNotEmpty() }
        summaries.add(contact ?: context.getString(R.string.templates_rule_all_contacts))
        return summaries
    }

    val summaries = mutableListOf(context.getString(R.string.templates_rule_count, rules.size))
    val distinctContacts = rules
        .mapNotNull { it.contactName?.trim()?.takeIf { name -> name.isNotEmpty() } }
        .distinctBy { it.lowercase(Locale.ROOT) }
    val hasGeneralRule = rules.any { it.contactName.isNullOrBlank() }
    val hasScheduledRule = rules.any { !it.daysOfWeek.isNullOrBlank() || (it.startTime != null && it.endTime != null) }

    when {
        distinctContacts.isNotEmpty() && hasGeneralRule ->
            summaries.add(context.getString(R.string.templates_rule_contacts_plus_all, distinctContacts.size))
        distinctContacts.isNotEmpty() ->
            summaries.add(context.getString(R.string.templates_rule_contacts_only, distinctContacts.size))
        else ->
            summaries.add(context.getString(R.string.templates_rule_all_contacts))
    }
    if (hasScheduledRule) {
        summaries.add(context.getString(R.string.templates_rule_scheduled))
    }
    return summaries
}

private fun formatDays(context: Context, daysValue: String): String {
    val dayMap = mapOf(
        1 to "Mon",
        2 to "Tue",
        3 to "Wed",
        4 to "Thu",
        5 to "Fri",
        6 to "Sat",
        7 to "Sun"
    )
    val labels = daysValue.split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .mapNotNull { dayMap[it] }

    return if (labels.isEmpty()) context.getString(R.string.templates_rule_any_day) else labels.joinToString(", ")
}

private fun formatTime(msFromMidnight: Long): String {
    val totalMinutes = (msFromMidnight / 60_000L).toInt().coerceIn(0, 23 * 60 + 59)
    val hour = totalMinutes / 60
    val minute = totalMinutes % 60
    return String.format(Locale.US, "%02d:%02d", hour, minute)
}
