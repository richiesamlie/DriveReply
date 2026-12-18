package com.drivereply.app.ui.main

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.drivereply.app.R
import com.drivereply.app.Settings
import com.drivereply.app.Templates

@Composable
fun MainScreen(
    onItemClick: (Any) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Trigger permission check on resume (also fires once when entering RESUMED state)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MainScreenContent(
        uiState = uiState,
        modifier = modifier,
        onToggleService = { viewModel.toggleService(it) },
        onEndManualOverride = { viewModel.endManualOverride() },
        onItemClick = onItemClick,
        onSelectTemplate = { viewModel.setActiveTemplate(it) },
        onGrantListenerAccess = { viewModel.openNotificationListenerSettings() },
        onRebindListener = { viewModel.rebindNotificationListener() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreenContent(
    uiState: MainUiState,
    modifier: Modifier = Modifier,
    onToggleService: (Boolean) -> Unit = {},
    onEndManualOverride: () -> Unit = {},
    onItemClick: (Any) -> Unit = {},
    onSelectTemplate: (String) -> Unit = {},
    onGrantListenerAccess: () -> Unit = {},
    onRebindListener: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                actions = {
                    IconButton(onClick = { onItemClick(Settings) }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.action_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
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
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Status Card
            StatusCard(
                isServiceEnabled = uiState.isServiceEnabled,
                isDriving = uiState.isDriving,
                isManualOverrideActive = uiState.isManualOverrideActive,
                isAndroidAutoConnected = uiState.isAndroidAutoConnected,
                onToggleService = onToggleService,
                onEndManualOverride = onEndManualOverride,
            )

            // Quick Stats
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StatCard(
                    title = stringResource(R.string.main_stat_replies_today),
                    value = uiState.repliesToday.toString(),
                    icon = Icons.AutoMirrored.Filled.Chat,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = stringResource(R.string.main_stat_active_reply),
                    value = uiState.activeTemplate?.name ?: stringResource(R.string.main_stat_none),
                    icon = Icons.Default.Description,
                    modifier = Modifier.weight(1f)
                )
            }

            if (uiState.templates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.main_quick_template_switch),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        uiState.templates.forEach { template ->
                            FilterChip(
                                selected = uiState.activeTemplate?.id == template.id,
                                onClick = { onSelectTemplate(template.id) },
                                label = { Text(template.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }

            if (!uiState.isAutoReplyReady) {
                ReadinessCard(
                    isReady = uiState.isAutoReplyReady,
                    blockers = uiState.readinessBlockers,
                    showEnableService = !uiState.isServiceEnabled,
                    showGrantListenerAccess = !uiState.hasNotificationListener,
                    showRebindListener = uiState.hasNotificationListener && !uiState.isNotificationListenerConnected,
                    showOpenTemplates = uiState.activeTemplate == null,
                    onEnableService = { onToggleService(true) },
                    onGrantListenerAccess = onGrantListenerAccess,
                    onRebindListener = onRebindListener,
                    onOpenTemplates = { onItemClick(Templates) }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ReadinessCard(
    isReady: Boolean,
    blockers: List<String>,
    showEnableService: Boolean,
    showGrantListenerAccess: Boolean,
    showRebindListener: Boolean,
    showOpenTemplates: Boolean,
    onEnableService: () -> Unit,
    onGrantListenerAccess: () -> Unit,
    onRebindListener: () -> Unit,
    onOpenTemplates: () -> Unit
) {
    val containerColor = if (isReady) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
    }
    val contentColor = if (isReady) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = stringResource(
                        if (isReady) R.string.main_readiness_ready_cd else R.string.main_readiness_not_ready_cd
                    ),
                    tint = contentColor
                )
                Text(
                    text = stringResource(
                        if (isReady) R.string.main_readiness_ready else R.string.main_readiness_not_ready
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }

            if (isReady) {
                Text(
                    text = stringResource(R.string.main_readiness_all_satisfied),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor
                )
            } else {
                blockers.forEach { blocker ->
                    Text(
                        text = "- $blocker",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showEnableService) {
                        OutlinedButton(onClick = onEnableService, shape = RoundedCornerShape(12.dp)) {
                            Text(stringResource(R.string.main_action_enable_service), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showGrantListenerAccess) {
                        OutlinedButton(onClick = onGrantListenerAccess, shape = RoundedCornerShape(12.dp)) {
                            Text(stringResource(R.string.main_action_grant_listener), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showRebindListener) {
                        OutlinedButton(onClick = onRebindListener, shape = RoundedCornerShape(12.dp)) {
                            Text(stringResource(R.string.main_action_rebind_listener), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showOpenTemplates) {
                        OutlinedButton(onClick = onOpenTemplates, shape = RoundedCornerShape(12.dp)) {
                            Text(stringResource(R.string.main_action_open_templates), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusCard(
    isServiceEnabled: Boolean,
    isDriving: Boolean,
    onToggleService: (Boolean) -> Unit,
    isManualOverrideActive: Boolean = false,
    isAndroidAutoConnected: Boolean = false,
    onEndManualOverride: () -> Unit = {},
) {
    // Only pulse the inner status icon while actively driving so interactive card controls stay steady
    val pulseScaleState: State<Float>? = if (isServiceEnabled && isDriving) {
        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        )
    } else {
        null
    }

    val backgroundBrush = when {
        !isServiceEnabled -> {
            Brush.linearGradient(
                colors = listOf(Color(0xFF616161), Color(0xFF424242))
            )
        }
        isDriving -> {
            Brush.linearGradient(
                colors = listOf(Color(0xFF00796B), Color(0xFF2E7D32))
            )
        }
        else -> {
            Brush.linearGradient(
                colors = listOf(Color(0xFFD84315), Color(0xFFEF6C00))
            )
        }
    }

    val statusIcon = when {
        !isServiceEnabled -> Icons.Default.PlayDisabled
        isDriving -> Icons.Default.DirectionsCar
        else -> Icons.Default.CompassCalibration
    }

    val statusText = when {
        !isServiceEnabled -> stringResource(R.string.main_status_offline)
        isManualOverrideActive -> stringResource(R.string.main_status_manual_driving)
        isDriving -> stringResource(R.string.main_status_driving)
        else -> stringResource(R.string.main_status_monitoring)
    }

    val subtitleText = when {
        !isServiceEnabled -> stringResource(R.string.main_subtitle_offline)
        isManualOverrideActive -> stringResource(R.string.main_subtitle_manual_driving)
        isDriving -> stringResource(R.string.main_subtitle_driving)
        else -> stringResource(R.string.main_subtitle_monitoring)
    }
    val toggleDescription = stringResource(
        if (isServiceEnabled) R.string.main_toggle_service_on_cd else R.string.main_toggle_service_off_cd
    )

    Card(
        shape = RoundedCornerShape(32.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp)
                .background(backgroundBrush)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .graphicsLayer {
                            val s = pulseScaleState?.value ?: 1f
                            scaleX = s
                            scaleY = s
                        }
                        .background(Color.White.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = stringResource(R.string.main_status_icon_cd),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = statusText,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    fontSize = 24.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitleText,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                if (isAndroidAutoConnected) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.22f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DirectionsCar,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.main_android_auto_connected_badge),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Switch(
                    checked = isServiceEnabled,
                    onCheckedChange = onToggleService,
                    modifier = Modifier.semantics { contentDescription = toggleDescription },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color.White.copy(alpha = 0.45f),
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.35f)
                    )
                )
                if (isServiceEnabled && isManualOverrideActive) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onEndManualOverride,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) {
                        Text(
                            text = stringResource(R.string.main_action_end_manual_mode),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
        ),
        modifier = modifier.heightIn(min = 130.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 130.dp)
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = value,
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleLarge,
                fontSize = 22.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
