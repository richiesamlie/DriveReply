package com.drivereply.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.annotation.StringRes
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.drivereply.app.R
import com.drivereply.app.util.PermissionHelper

private enum class DetectionMode(
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
) {
    ACTIVITY(R.string.onboarding_mode_activity_label, R.string.onboarding_mode_activity_desc),
    BLUETOOTH(R.string.onboarding_mode_bluetooth_label, R.string.onboarding_mode_bluetooth_desc),
    MANUAL(R.string.onboarding_mode_manual_label, R.string.onboarding_mode_manual_desc)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val defaultTemplateName = stringResource(R.string.onboarding_default_template_name)
    val defaultTemplateBody = stringResource(R.string.onboarding_default_template_body)
    var step by rememberSaveable { mutableIntStateOf(0) }
    var templateName by rememberSaveable { mutableStateOf(defaultTemplateName) }
    var templateBody by rememberSaveable { mutableStateOf(defaultTemplateBody) }
    var detectionMode by rememberSaveable { mutableStateOf(DetectionMode.ACTIVITY) }

    var hasActivityRecognition by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember { mutableStateOf(false) }
    var hasNotificationListener by remember { mutableStateOf(false) }

    fun refreshPermissionStatus() {
        hasActivityRecognition = PermissionHelper.hasActivityRecognitionPermission(context)
        hasNotificationPermission = PermissionHelper.hasNotificationPermission(context)
        hasNotificationListener = PermissionHelper.hasNotificationListenerPermission(context)
    }

    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { refreshPermissionStatus() }
    )
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { refreshPermissionStatus() }
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(step) {
        if (step == 1) {
            refreshPermissionStatus()
        }
    }
    LaunchedEffect(uiState.isCompleted) {
        if (uiState.isCompleted) {
            onCompleted()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.onboarding_title), fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        modifier = modifier
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (step + 1) / 4f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = stringResource(R.string.onboarding_step_progress, step + 1, 4),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (step) {
                0 -> {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("🚗", style = MaterialTheme.typography.displaySmall)
                            Text(
                                stringResource(R.string.onboarding_welcome_headline),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.onboarding_welcome_body),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                1 -> {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                stringResource(R.string.onboarding_permissions_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )

                            PermissionItem(
                                title = stringResource(R.string.onboarding_permission_listener),
                                granted = hasNotificationListener,
                                actionLabel = stringResource(R.string.onboarding_action_open_settings),
                                onAction = { PermissionHelper.openNotificationListenerSettings(context) }
                            )
                            PermissionItem(
                                title = stringResource(R.string.onboarding_permission_activity),
                                granted = hasActivityRecognition,
                                actionLabel = stringResource(R.string.onboarding_action_grant),
                                onAction = {
                                    activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                                }
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                PermissionItem(
                                    title = stringResource(R.string.onboarding_permission_notifications),
                                    granted = hasNotificationPermission,
                                    actionLabel = stringResource(R.string.onboarding_action_grant),
                                    onAction = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                )
                            }
                        }
                    }
                }

                2 -> {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                stringResource(R.string.onboarding_template_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = templateName,
                                onValueChange = { if (it.length <= 80) templateName = it },
                                label = { Text(stringResource(R.string.onboarding_template_name_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = templateBody,
                                onValueChange = { if (it.length <= 1000) templateBody = it },
                                label = { Text(stringResource(R.string.onboarding_template_message_label)) },
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(R.string.onboarding_char_count, templateBody.length),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                else -> {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                stringResource(R.string.onboarding_detection_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            DetectionMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = detectionMode == mode,
                                    onClick = { detectionMode = mode },
                                    label = { Text(stringResource(mode.labelRes)) },
                                    leadingIcon = {
                                        if (detectionMode == mode) {
                                            Text("✓")
                                        }
                                    }
                                )
                                Text(
                                    text = stringResource(mode.descriptionRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (step > 0) {
                    Button(
                        onClick = { step -= 1 },
                        modifier = Modifier.weight(1f),
                        enabled = !uiState.isCompleting
                    ) {
                        Text(stringResource(R.string.action_back))
                    }
                }

                val canContinue = when (step) {
                    2 -> templateName.isNotBlank() && templateBody.isNotBlank()
                    else -> true
                }

                Button(
                    onClick = {
                        if (step < 3) {
                            step += 1
                        } else {
                            viewModel.completeOnboarding(
                                templateName = templateName,
                                templateBody = templateBody,
                                detectionMode = detectionMode.name
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = canContinue && !uiState.isCompleting
                ) {
                    Text(
                        stringResource(
                            if (step == 3) R.string.onboarding_action_finish else R.string.onboarding_action_next
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun PermissionItem(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(
                text = stringResource(if (granted) R.string.onboarding_status_granted else R.string.onboarding_status_required),
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
            )
        }
        if (!granted) {
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
