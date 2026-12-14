package com.drivereply.app.ui.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.drivereply.app.R
import com.drivereply.app.service.SupportedMessagingPackages

@Composable
fun AnalyticsPanel(
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshDate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AnalyticsContent(
        totalReplies = uiState.totalReplies,
        uniqueContacts = uiState.uniqueContacts,
        weeklyData = uiState.weeklyData,
        appDist = uiState.appDistribution,
        modifier = modifier
    )
}

@Composable
fun AnalyticsContent(
    totalReplies: Int,
    uniqueContacts: Int,
    weeklyData: List<Pair<String, Int>>,
    appDist: Map<String, Int>,
    modifier: Modifier = Modifier
) {

    LazyColumn(
        modifier = modifier
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                StatCard(
                    title = stringResource(R.string.analytics_total_replies),
                    value = "$totalReplies",
                    icon = "💬",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = stringResource(R.string.analytics_unique_contacts),
                    value = "$uniqueContacts",
                    icon = "👤",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = stringResource(R.string.analytics_last_7_days),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.analytics_last_7_days_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    if (weeklyData.any { it.second > 0 }) {
                        SplineChart(data = weeklyData)
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.analytics_no_weekly_records),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Text(
                        text = stringResource(R.string.analytics_platform_distribution),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.analytics_platform_distribution_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    if (totalReplies > 0) {
                        DonutChart(distribution = appDist, totalCount = totalReplies)
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.analytics_no_logs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
    icon: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(text = icon, fontSize = 20.sp)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun SplineChart(
    data: List<Pair<String, Int>>,
    modifier: Modifier = Modifier
) {
    val maxVal = remember(data) {
        val raw = (data.maxOfOrNull { it.second } ?: 0).coerceAtLeast(4)
        if (raw % 2 != 0) raw + 1 else raw
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = rememberTextMeasurer()
    val path = remember { Path() }
    val fillPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val labelStyle = TextStyle(color = labelColor, fontSize = 10.sp)
            val maxTickMeasured = textMeasurer.measure(
                text = maxVal.toString(),
                style = labelStyle
            )
            val paddingLeft = maxOf(32.dp.toPx(), maxTickMeasured.size.width + 10.dp.toPx())
            val paddingRight = 14.dp.toPx()
            val paddingTop = 14.dp.toPx()
            val paddingBottom = 26.dp.toPx()

            val chartWidth = (width - paddingLeft - paddingRight).coerceAtLeast(1f)
            val chartHeight = (height - paddingTop - paddingBottom).coerceAtLeast(1f)

            // Draw Gridlines & Y-Axis Labels
            val gridLines = 2
            for (i in 0..gridLines) {
                val ratio = i.toFloat() / gridLines
                val y = paddingTop + ratio * chartHeight
                drawLine(
                    color = gridColor.copy(alpha = 0.4f),
                    start = Offset(paddingLeft, y),
                    end = Offset(width - paddingRight, y),
                    strokeWidth = 1.dp.toPx()
                )
                val tickValue = ((1f - ratio) * maxVal).toInt()
                val measured = textMeasurer.measure(
                    text = tickValue.toString(),
                    style = labelStyle
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        x = (paddingLeft - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                        y = (y - measured.size.height / 2f).coerceIn(0f, height - measured.size.height)
                    )
                )
            }

            // Prepare Spline coordinates
            val stepDivisor = (data.size - 1).coerceAtLeast(1).toFloat()
            val points = data.mapIndexed { idx, pair ->
                val x = paddingLeft + (idx.toFloat() / stepDivisor) * chartWidth
                val y = paddingTop + chartHeight - (pair.second.toFloat() / maxVal) * chartHeight
                Offset(x, y)
            }

            // Draw Spline Line and Gradient Area
            if (points.isNotEmpty()) {
                path.reset()
                fillPath.reset()

                path.moveTo(points.first().x, points.first().y)
                fillPath.moveTo(points.first().x, paddingTop + chartHeight)
                fillPath.lineTo(points.first().x, points.first().y)

                for (i in 1 until points.size) {
                    val current = points[i]
                    val previous = points[i - 1]
                    val control1 = Offset((current.x + previous.x) / 2f, previous.y)
                    val control2 = Offset((current.x + previous.x) / 2f, current.y)

                    path.cubicTo(control1.x, control1.y, control2.x, control2.y, current.x, current.y)
                    fillPath.cubicTo(control1.x, control1.y, control2.x, control2.y, current.x, current.y)
                }

                fillPath.lineTo(points.last().x, paddingTop + chartHeight)
                fillPath.close()

                // Draw Gradient Fill
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.4f),
                            primaryColor.copy(alpha = 0.0f)
                        ),
                        startY = paddingTop,
                        endY = paddingTop + chartHeight
                    )
                )

                // Draw Spline Stroke
                drawPath(
                    path = path,
                    color = primaryColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )

                // Draw Data Dots & Centered X-Axis Labels
                val xLabelY = paddingTop + chartHeight + 6.dp.toPx()
                points.forEachIndexed { idx, pt ->
                    drawCircle(
                        color = primaryColor,
                        radius = 4.dp.toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.dp.toPx(),
                        center = pt
                    )
                    val measuredX = textMeasurer.measure(
                        text = data[idx].first,
                        style = labelStyle
                    )
                    drawText(
                        textLayoutResult = measuredX,
                        topLeft = Offset(
                            x = (pt.x - measuredX.size.width / 2f)
                                .coerceIn(0f, (width - measuredX.size.width).coerceAtLeast(0f)),
                            y = xLabelY.coerceIn(0f, (height - measuredX.size.height).coerceAtLeast(0f))
                        )
                    )
                }
            }
        }
    }
}

private val PACKAGE_COLORS = mapOf(
    "com.whatsapp" to Color(0xFF25D366),
    "com.whatsapp.w4b" to Color(0xFF128C7E),
    "org.telegram.messenger" to Color(0xFF0088CC),
    "org.thunderdog.challegram" to Color(0xFF29B6F6),
    "org.thoughtcrime.securesms" to Color(0xFF3A76F0),
    "com.facebook.orca" to Color(0xFFA200FF),
    "com.google.android.apps.messaging" to Color(0xFF1A73E8),
    "com.samsung.android.messaging" to Color(0xFF0072DE),
    "com.android.messaging" to Color(0xFF4CAF50)
)

private val FALLBACK_COLORS = listOf(
    Color(0xFF26A69A),
    Color(0xFFFFA000),
    Color(0xFF7E57C2),
    Color(0xFF9E9E9E)
)

@Composable
fun DonutChart(
    distribution: Map<String, Int>,
    totalCount: Int,
    modifier: Modifier = Modifier
) {
    val appNames = remember {
        SupportedMessagingPackages.supportedApps.associate { it.packageName to it.label }
    }

    val sliceList = remember(distribution, totalCount) {
        var runningAngle = 0f
        distribution.entries.sortedByDescending { it.value }.mapIndexed { index, entry ->
            val angle = if (totalCount > 0) (entry.value.toFloat() / totalCount) * 360f else 0f
            val color = PACKAGE_COLORS[entry.key] ?: FALLBACK_COLORS[index % FALLBACK_COLORS.size]
            val segment = DonutSegment(
                packageName = entry.key,
                appName = appNames[entry.key] ?: entry.key,
                count = entry.value,
                startAngle = runningAngle,
                sweepAngle = angle,
                color = color
            )
            runningAngle += angle
            segment
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Donut Canvas
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(120.dp)
        ) {
            Canvas(modifier = Modifier.size(120.dp)) {
                val strokeWidth = 14.dp.toPx()
                sliceList.forEach { slice ->
                    drawArc(
                        color = slice.color,
                        startAngle = slice.startAngle - 90f,
                        sweepAngle = slice.sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$totalCount",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.analytics_donut_total),
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Legends
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            sliceList.forEach { slice ->
                val percentage = if (totalCount > 0) ((slice.count.toFloat() / totalCount) * 100).toInt() else 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(slice.color, RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = stringResource(R.string.analytics_platform_entry, slice.appName, percentage),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

data class DonutSegment(
    val packageName: String,
    val appName: String,
    val count: Int,
    val startAngle: Float,
    val sweepAngle: Float,
    val color: Color
)
