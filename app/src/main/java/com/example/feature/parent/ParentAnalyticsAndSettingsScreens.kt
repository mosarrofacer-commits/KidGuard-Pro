package com.example.feature.parent

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeFormatting
import com.example.core.domain.AppCategory
import com.example.core.domain.AppUsageDaily
import com.example.core.domain.ChildDevice
import com.example.core.domain.CommandStatus
import com.example.core.domain.CommandType
import com.example.core.domain.ParentProfile
import com.example.core.domain.RemoteCommand
import com.example.core.domain.TimeRequest
import com.example.core.domain.TimeRequestStatus
import com.example.ui.components.CategoryDonutChart
import com.example.ui.components.CategorySlice
import com.example.ui.components.ChartBarPoint
import com.example.ui.components.EmptyIllustrationCard
import com.example.ui.components.MetricSummaryTile
import com.example.ui.components.ScreenTimeBarChart
import com.example.ui.components.StatusPill
import com.example.ui.theme.KidGuardThemeExtras
import com.example.ui.theme.ThemePreference
import kotlin.math.roundToInt

private enum class ReportRange(val label: String, val days: Int) {
    DAILY("Daily", 1),
    WEEKLY("Weekly", 7),
    MONTHLY("Monthly", 30),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentAnalyticsAndRequestsTab(
    devices: List<ChildDevice>,
    selectedDevice: ChildDevice?,
    dailyUsage: List<AppUsageDaily>,
    timeRequests: List<TimeRequest>,
    remoteCommands: List<RemoteCommand>,
    isMutating: Boolean,
    onAddChild: () -> Unit,
    onRespondRequest: (ChildDevice, TimeRequest, Boolean, Int, String) -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    var selectedRange by remember { mutableStateOf(ReportRange.WEEKLY) }
    var customApprovalTarget by remember { mutableStateOf<Pair<ChildDevice, TimeRequest>?>(null) }

    val deviceById = remember(devices) { devices.associateBy { it.deviceId } }
    val pendingRequests = remember(timeRequests) {
        timeRequests.filter { TimeRequestStatus.fromRaw(it.status) == TimeRequestStatus.PENDING }
    }

    val cutoffDate = remember(selectedRange) {
        TimeFormatting.isoDateDaysAgo(selectedRange.days - 1)
    }
    val filteredUsage = remember(dailyUsage, cutoffDate) {
        dailyUsage.filter { it.date >= cutoffDate }
    }
    val totalUsageMillis = remember(filteredUsage) { filteredUsage.sumOf { it.usageMillis } }
    val totalRestrictionHits = remember(filteredUsage) { filteredUsage.sumOf { it.restrictionHits } }

    val chartPoints = remember(filteredUsage, selectedRange) {
        when (selectedRange) {
            ReportRange.DAILY -> {
                val topApps = filteredUsage
                    .groupBy { it.appName.ifBlank { it.packageName } }
                    .map { (name, items) ->
                        ChartBarPoint(
                            label = name.take(6),
                            valueMillis = items.sumOf { it.usageMillis },
                            highlight = true
                        )
                    }
                    .sortedByDescending { it.valueMillis }
                    .take(6)
                topApps
            }
            ReportRange.WEEKLY -> {
                (6 downTo 0).map { daysAgo ->
                    val iso = TimeFormatting.isoDateDaysAgo(daysAgo)
                    val sum = filteredUsage.filter { it.date == iso }.sumOf { it.usageMillis }
                    ChartBarPoint(
                        label = if (daysAgo == 0) "Today" else iso.takeLast(2),
                        valueMillis = sum,
                        highlight = daysAgo == 0
                    )
                }
            }
            ReportRange.MONTHLY -> {
                (3 downTo 0).map { weekIdx ->
                    val startDate = TimeFormatting.isoDateDaysAgo((weekIdx + 1) * 7 - 1)
                    val endDate = TimeFormatting.isoDateDaysAgo(weekIdx * 7)
                    val sum = filteredUsage.filter { it.date in startDate..endDate }.sumOf { it.usageMillis }
                    ChartBarPoint(
                        label = if (weekIdx == 0) "This Wk" else "W-${weekIdx}",
                        valueMillis = sum,
                        highlight = weekIdx == 0
                    )
                }
            }
        }
    }

    val categoryColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        statusColors.warning,
        statusColors.success,
        statusColors.restricted,
    )
    val categorySlices = remember(filteredUsage, categoryColors) {
        filteredUsage
            .groupBy { AppCategory.fromRaw(it.category).label }
            .entries
            .sortedByDescending { entry -> entry.value.sumOf { it.usageMillis } }
            .mapIndexed { idx, entry ->
                CategorySlice(
                    label = entry.key,
                    usageMillis = entry.value.sumOf { it.usageMillis },
                    color = categoryColors[idx % categoryColors.size]
                )
            }
    }

    val topApps = remember(filteredUsage) {
        filteredUsage
            .groupBy { it.packageName }
            .values
            .map { records ->
                Triple(
                    records.first().appName.ifBlank { records.first().packageName },
                    AppCategory.fromRaw(records.first().category).label,
                    records.sumOf { it.usageMillis }
                )
            }
            .sortedByDescending { it.third }
            .take(8)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Pending Bonus Time Requests Section
        if (pendingRequests.isNotEmpty()) {
            item {
                Text(
                    text = "Pending Bonus Time Requests (${pendingRequests.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = statusColors.warning
                )
            }
            items(pendingRequests, key = { it.id }) { req ->
                val targetDevice = deviceById[req.deviceId] ?: selectedDevice
                if (targetDevice != null) {
                    PendingTimeRequestCard(
                        device = targetDevice,
                        request = req,
                        isMutating = isMutating,
                        onApproveExact = {
                            onRespondRequest(targetDevice, req, true, req.requestedMinutes, "Approved requested bonus time.")
                        },
                        onApproveCustom = { customApprovalTarget = targetDevice to req },
                        onDecline = {
                            onRespondRequest(targetDevice, req, false, 0, "Not right now.")
                        }
                    )
                }
            }
        }

        if (selectedDevice == null) {
            item {
                EmptyIllustrationCard(
                    title = "No Analytics Data Yet",
                    subtitle = "Pair a child device to inspect real-time daily, weekly, and monthly screen-time analytics and remote command acknowledgments.",
                    actionLabel = "Pair Child Device",
                    onAction = onAddChild,
                    actionTag = "analytics_empty_pair_button"
                )
            }
        } else {
            // Range Segmented Control
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ReportRange.entries.forEachIndexed { index, range ->
                        SegmentedButton(
                            selected = selectedRange == range,
                            onClick = { selectedRange = range },
                            shape = SegmentedButtonDefaults.itemShape(index, ReportRange.entries.size),
                            modifier = Modifier.testTag("report_range_${range.name.lowercase()}")
                        ) {
                            Text(range.label)
                        }
                    }
                }
            }

            // Metrics Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricSummaryTile(
                        label = "${selectedRange.label} Usage",
                        value = TimeFormatting.formatDurationMillis(totalUsageMillis),
                        subtitle = selectedDevice.childName,
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricSummaryTile(
                        label = "Restriction Hits",
                        value = totalRestrictionHits.toString(),
                        subtitle = "Blocked attempts",
                        accentColor = statusColors.restricted,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Bar Chart Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "${selectedRange.label} Screen-Time Trend",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (chartPoints.isEmpty() || totalUsageMillis == 0L) {
                            Text(
                                text = "No synced usage records for this period yet. Usage data updates automatically once Usage Access is enabled on ${selectedDevice.childName}'s device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            ScreenTimeBarChart(points = chartPoints)
                        }
                    }
                }
            }

            // Category Breakdown Card
            if (categorySlices.isNotEmpty() && totalUsageMillis > 0L) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Usage by App Category", style = MaterialTheme.typography.titleMedium)
                            CategoryDonutChart(slices = categorySlices)
                        }
                    }
                }
            }

            // Top Used Apps
            if (topApps.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Most Used Apps (${selectedRange.label})", style = MaterialTheme.typography.titleMedium)
                            topApps.forEachIndexed { index, (appName, catLabel, usageMs) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${index + 1}.",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(24.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(appName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(catLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        text = TimeFormatting.formatDurationMillis(usageMs),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                if (index < topApps.lastIndex) HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }

        // Remote Command Audit Trail
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Remote Command History", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (remoteCommands.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "No remote commands sent yet. Locking apps, updating schedules, or approving bonus time creates verifiable commands tracked here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(remoteCommands.take(20), key = { it.id }) { cmd ->
                RemoteCommandRowCard(cmd = cmd)
            }
        }
    }

    customApprovalTarget?.let { (dev, req) ->
        CustomApproveMinutesDialog(
            request = req,
            onApprove = { minutes, note ->
                onRespondRequest(dev, req, true, minutes, note)
                customApprovalTarget = null
            },
            onDismiss = { customApprovalTarget = null }
        )
    }
}

@Composable
private fun PendingTimeRequestCard(
    device: ChildDevice,
    request: TimeRequest,
    isMutating: Boolean,
    onApproveExact: () -> Unit,
    onApproveCustom: () -> Unit,
    onDecline: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    Card(
        modifier = Modifier.fillMaxWidth().testTag("time_request_card_${request.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, statusColors.warning)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AccessTime, contentDescription = null, tint = statusColors.warning)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${device.childName} requested +${request.requestedMinutes}m",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "App: ${request.appName} • Used today: ${TimeFormatting.formatDurationMillis(request.currentUsageMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (request.reason.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "\"${request.reason}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onApproveExact,
                    enabled = !isMutating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = statusColors.success,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("approve_request_${request.id}")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+${request.requestedMinutes}m")
                }
                OutlinedButton(
                    onClick = onApproveCustom,
                    enabled = !isMutating,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Custom")
                }
                OutlinedButton(
                    onClick = onDecline,
                    enabled = !isMutating,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.restricted),
                    modifier = Modifier.height(48.dp).testTag("decline_request_${request.id}")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Decline", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun CustomApproveMinutesDialog(
    request: TimeRequest,
    onApprove: (Int, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var minutes by remember { mutableIntStateOf(request.requestedMinutes.coerceIn(5, 120)) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Approve Custom Bonus Time") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Grant extra time for ${request.appName}: +${minutes}m", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = (it / 5f).roundToInt() * 5 },
                    valueRange = 5f..180f
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 160) note = it },
                    label = { Text("Note to child (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onApprove(minutes.coerceAtLeast(5), note) }) {
                Text("Grant +${minutes}m")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun RemoteCommandRowCard(cmd: RemoteCommand) {
    val statusColors = KidGuardThemeExtras.statusColors
    val status = CommandStatus.fromRaw(cmd.status)
    val type = CommandType.fromRaw(cmd.commandType)

    val (fg, bg) = when (status) {
        CommandStatus.APPLIED -> statusColors.success to statusColors.successContainer
        CommandStatus.PENDING, CommandStatus.DELIVERED, CommandStatus.RECEIVED ->
            statusColors.warning to statusColors.warningContainer
        CommandStatus.FAILED, CommandStatus.EXPIRED, CommandStatus.REJECTED ->
            statusColors.restricted to statusColors.restrictedContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = type.label, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = cmd.payload.ifBlank { cmd.packageName.ifBlank { "Policy v${cmd.policyVersion}" } },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!cmd.errorMessage.isNullOrBlank()) {
                    Text(
                        text = cmd.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (status == CommandStatus.APPLIED) MaterialTheme.colorScheme.onSurfaceVariant else statusColors.restricted
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            StatusPill(text = status.label, contentColor = fg, containerColor = bg)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentSettingsScreen(
    profile: ParentProfile?,
    devices: List<ChildDevice>,
    userDisplayName: String,
    userEmail: String,
    themePreference: ThemePreference,
    isMutating: Boolean,
    onBack: () -> Unit,
    onSaveSettings: (Int, Int, Boolean, Boolean, Int) -> Unit,
    onChangeTheme: (ThemePreference) -> Unit,
    onRevokeDevice: (ChildDevice) -> Unit,
    onSwitchRole: () -> Unit,
    onSignOut: () -> Unit,
) {
    BackHandler { onBack() }

    val statusColors = KidGuardThemeExtras.statusColors
    var dailyLimit by remember(profile) { mutableFloatStateOf((profile?.dailyDeviceLimitMinutes ?: 180).toFloat()) }
    var resetHour by remember(profile) { mutableIntStateOf(profile?.defaultResetHour ?: 0) }
    var bonusEnabled by remember(profile) { mutableStateOf(profile?.bonusTimeEnabled ?: true) }
    var notifEnabled by remember(profile) { mutableStateOf(profile?.notificationsEnabled ?: true) }
    var retentionDays by remember(profile) { mutableIntStateOf(profile?.dataRetentionDays ?: 90) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var revokeTarget by remember { mutableStateOf<ChildDevice?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Parent Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Account Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(userDisplayName.ifBlank { "Parent Guardian" }, style = MaterialTheme.typography.titleLarge)
                        Text(userEmail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StatusPill(
                            text = "Verified Google Account",
                            contentColor = statusColors.success,
                            containerColor = statusColors.successContainer,
                            icon = Icons.Rounded.Security
                        )
                    }
                }
            }

            // Theme Mode
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Appearance", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemePreference.entries.forEach { pref ->
                                FilterChip(
                                    selected = themePreference == pref,
                                    onClick = { onChangeTheme(pref) },
                                    label = { Text(pref.name.lowercase().replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }
                    }
                }
            }

            // Family Defaults Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Default Family Policy Preferences", style = MaterialTheme.typography.titleMedium)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Default Daily Device Cap", style = MaterialTheme.typography.bodyMedium)
                            Text(TimeFormatting.formatMinutes(dailyLimit.roundToInt()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = dailyLimit,
                            onValueChange = { dailyLimit = (it / 15f).roundToInt() * 15f },
                            valueRange = 30f..480f
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Default Reset Time", style = MaterialTheme.typography.bodyMedium)
                            Text(TimeFormatting.formatMinuteOfDay(resetHour * 60), style = MaterialTheme.typography.labelLarge)
                        }
                        Slider(
                            value = resetHour.toFloat(),
                            onValueChange = { resetHour = it.roundToInt().coerceIn(0, 23) },
                            valueRange = 0f..23f
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Allow Bonus Time Requests", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = bonusEnabled, onCheckedChange = { bonusEnabled = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Parent Alert Notifications", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = notifEnabled, onCheckedChange = { notifEnabled = it })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Log Retention:", style = MaterialTheme.typography.bodyMedium)
                            listOf(30, 90, 180).forEach { days ->
                                FilterChip(
                                    selected = retentionDays == days,
                                    onClick = { retentionDays = days },
                                    label = { Text("${days}d") }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                onSaveSettings(dailyLimit.roundToInt(), resetHour, bonusEnabled, notifEnabled, retentionDays)
                            },
                            enabled = !isMutating,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_parent_settings_button")
                        ) {
                            Text("Save Preferences")
                        }
                    }
                }
            }

            // Paired Devices & Revocation
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Enrolled Child Devices (${devices.size})", style = MaterialTheme.typography.titleMedium)
                        if (devices.isEmpty()) {
                            Text(
                                "No active child devices linked to your account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            devices.forEach { dev ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(dev.childName, style = MaterialTheme.typography.titleSmall)
                                        Text("${dev.deviceName} • ${dev.deviceModel}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { revokeTarget = dev }) {
                                        Icon(
                                            Icons.Rounded.DeleteForever,
                                            contentDescription = "Revoke ${dev.childName}",
                                            tint = statusColors.restricted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Safety, Role & Sign Out Controls
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Privacy, Safety Allowlist & Transparency")
                    }
                    OutlinedButton(
                        onClick = onSwitchRole,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("parent_switch_role_button")
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Switch Device Role (Parent / Child)")
                    }
                    Button(
                        onClick = onSignOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = statusColors.restricted,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("parent_sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out")
                    }
                }
            }
        }
    }

    revokeTarget?.let { dev ->
        AlertDialog(
            onDismissRequest = { revokeTarget = null },
            title = { Text("Revoke ${dev.childName}'s Device?") },
            text = {
                Text("This ends supervision and removes remote management for ${dev.deviceName}. You can re-pair it later with a new QR or 6-digit code.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRevokeDevice(dev)
                        revokeTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = statusColors.restricted, contentColor = Color.White)
                ) {
                    Text("Revoke Device")
                }
            },
            dismissButton = {
                TextButton(onClick = { revokeTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("KidGuard Pro Transparency & Safety") },
            text = {
                Text(
                    "KidGuard Pro uses authorized Android APIs with transparent parental disclosure. " +
                        "Emergency dialers, System UI, Settings, Accessibility services, and KidGuard Pro itself are permanently protected and can never be blocked. " +
                        "AccessibilityService monitors foreground package names solely to enforce family app rules (canRetrieveWindowContent is disabled; screen text, messages, and passwords are never read)."
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Got It") }
            }
        )
    }
}
