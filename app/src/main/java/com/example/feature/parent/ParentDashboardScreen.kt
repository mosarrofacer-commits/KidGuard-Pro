package com.example.feature.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.common.TimeFormatting
import com.example.core.common.UiState
import com.example.core.domain.ChildDevice
import com.example.core.domain.PairingSession
import com.example.core.domain.TimeRequestStatus
import com.example.core.security.PinSecurity
import com.example.feature.pairing.PairingQrCodeCard
import com.example.ui.components.EmptyIllustrationCard
import com.example.ui.components.MetricSummaryTile
import com.example.ui.components.StatusPill
import com.example.ui.theme.KidGuardThemeExtras
import com.example.ui.theme.ThemePreference

enum class ParentTab(val label: String, val icon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Rounded.Dashboard),
    APPS("Apps", Icons.Rounded.Apps),
    SCHEDULES("Schedules", Icons.Rounded.Schedule),
    ANALYTICS("Reports", Icons.Rounded.BarChart),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParentDashboardScreen(
    viewModel: ParentDashboardViewModel,
    userDisplayName: String,
    userEmail: String,
    themePreference: ThemePreference,
    onChangeTheme: (ThemePreference) -> Unit,
    onSwitchRole: () -> Unit,
    onSignOut: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pairingSession by viewModel.activePairingSession.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val actionBanner by viewModel.actionBanner.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(ParentTab.DASHBOARD) }
    var showAddDeviceDialog by remember { mutableStateOf(false) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showAlertsDialog by remember { mutableStateOf(false) }
    var lockDialogDevice by remember { mutableStateOf<ChildDevice?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(actionBanner) {
        actionBanner?.let { banner ->
            snackbarHostState.showSnackbar(banner.message)
            viewModel.clearBanner()
        }
    }

    val dashboardData = (uiState as? UiState.Success)?.data
    val pendingRequestCount = dashboardData?.timeRequests?.count {
        TimeRequestStatus.fromRaw(it.status) == TimeRequestStatus.PENDING
    } ?: 0

    if (showSettingsScreen && dashboardData != null) {
        ParentSettingsScreen(
            profile = dashboardData.profile,
            devices = dashboardData.devices,
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            themePreference = themePreference,
            isMutating = isMutating,
            onBack = { showSettingsScreen = false },
            onSaveSettings = { dailyLimit, resetHour, bonusEnabled, notifEnabled, retentionDays ->
                viewModel.updateParentSettings(dailyLimit, resetHour, bonusEnabled, notifEnabled, retentionDays)
            },
            onChangeTheme = onChangeTheme,
            onRevokeDevice = { device -> viewModel.revokeChildDevice(device) },
            onSwitchRole = onSwitchRole,
            onSignOut = onSignOut,
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "KidGuard Pro",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "KidGuard Pro",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Parent Command Center",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showAlertsDialog = true },
                            modifier = Modifier.testTag("parent_alerts_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (pendingRequestCount > 0) {
                                        Badge { Text(pendingRequestCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Notifications,
                                    contentDescription = "Alerts and time requests"
                                )
                            }
                        }
                        IconButton(
                            onClick = { showSettingsScreen = true },
                            modifier = Modifier.testTag("parent_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Parent settings"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        ParentTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (tab == ParentTab.ANALYTICS && pendingRequestCount > 0) {
                                                Badge { Text(pendingRequestCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag("parent_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentTab == ParentTab.DASHBOARD) {
                    ExtendedFloatingActionButton(
                        onClick = { showAddDeviceDialog = true },
                        icon = { Icon(Icons.Rounded.QrCode2, contentDescription = null) },
                        text = { Text("Pair Child") },
                        modifier = Modifier.testTag("parent_add_child_fab")
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(12.dp))
                        ParentTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (tab == ParentTab.ANALYTICS && pendingRequestCount > 0) {
                                                Badge { Text(pendingRequestCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("parent_rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    when (val state = uiState) {
                        is UiState.Loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = "Syncing family devices…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        is UiState.Error -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                EmptyIllustrationCard(
                                    title = "Sync Interrupted",
                                    subtitle = state.message,
                                    actionLabel = "Pair Child Device",
                                    onAction = { showAddDeviceDialog = true },
                                    actionTag = "error_pair_child_button"
                                )
                            }
                        }

                        is UiState.Success -> {
                            val data = state.data
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 880.dp)
                                    .fillMaxSize()
                            ) {
                                // Multi-child device selector bar when multiple devices exist
                                if (data.devices.size > 1 && currentTab != ParentTab.DASHBOARD) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(data.devices, key = { it.deviceId }) { dev ->
                                            FilterChip(
                                                selected = dev.deviceId == data.selectedDevice?.deviceId,
                                                onClick = { viewModel.selectDevice(dev.deviceId) },
                                                label = { Text("${dev.childName} (${dev.deviceName})") },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.PhoneAndroid,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }

                                when (currentTab) {
                                    ParentTab.DASHBOARD -> ParentOverviewTab(
                                        userDisplayName = userDisplayName,
                                        data = data,
                                        isMutating = isMutating,
                                        onSelectDevice = { viewModel.selectDevice(it.deviceId) },
                                        onAddChild = { showAddDeviceDialog = true },
                                        onOpenApps = { dev ->
                                            viewModel.selectDevice(dev.deviceId)
                                            currentTab = ParentTab.APPS
                                        },
                                        onOpenSchedules = { dev ->
                                            viewModel.selectDevice(dev.deviceId)
                                            currentTab = ParentTab.SCHEDULES
                                        },
                                        onOpenReports = { dev ->
                                            viewModel.selectDevice(dev.deviceId)
                                            currentTab = ParentTab.ANALYTICS
                                        },
                                        onRequestLockToggle = { dev ->
                                            if (dev.deviceLocked) {
                                                viewModel.toggleFullDeviceLock(dev, lock = false, reason = "Unlocked by parent")
                                            } else {
                                                lockDialogDevice = dev
                                            }
                                        },
                                    )

                                    ParentTab.APPS -> ParentAppControlTab(
                                        device = data.selectedDevice,
                                        inventory = data.appInventory,
                                        policies = data.policies,
                                        isMutating = isMutating,
                                        onAddChild = { showAddDeviceDialog = true },
                                        onSaveAppPolicy = { dev, pkg, appName, blocked, alwaysAllowed, type, dailyMin, weeklyMin, days, startMin, endMin, tempUnlockMin ->
                                            viewModel.saveAppPolicy(
                                                device = dev,
                                                packageName = pkg,
                                                appName = appName,
                                                blocked = blocked,
                                                alwaysAllowed = alwaysAllowed,
                                                restrictionType = type,
                                                dailyLimitMinutes = dailyMin,
                                                weeklyLimitMinutes = weeklyMin,
                                                allowedDays = days,
                                                allowedWindowStartMin = startMin,
                                                allowedWindowEndMin = endMin,
                                                tempUnlockMinutes = tempUnlockMin,
                                            )
                                        }
                                    )

                                    ParentTab.SCHEDULES -> ParentSchedulesTab(
                                        device = data.selectedDevice,
                                        schedules = data.schedules,
                                        installedApps = data.appInventory,
                                        isMutating = isMutating,
                                        onAddChild = { showAddDeviceDialog = true },
                                        onUpdateDeviceLimits = { dev, daily, weekend, weekly, resetHr ->
                                            viewModel.updateDeviceScreenTimeLimits(dev, daily, weekend, weekly, resetHr)
                                        },
                                        onSaveSchedule = { dev, schId, name, days, startMin, endMin, pkgs, type, enabled, specificDate ->
                                            viewModel.saveSchedule(
                                                device = dev,
                                                scheduleId = schId,
                                                scheduleName = name,
                                                selectedDays = days,
                                                startTimeMinutes = startMin,
                                                endTimeMinutes = endMin,
                                                targetPackages = pkgs,
                                                restrictionType = type,
                                                enabled = enabled,
                                                specificDate = specificDate,
                                            )
                                        },
                                        onDeleteSchedule = { dev, schId ->
                                            viewModel.deleteSchedule(dev, schId)
                                        }
                                    )

                                    ParentTab.ANALYTICS -> ParentAnalyticsAndRequestsTab(
                                        devices = data.devices,
                                        selectedDevice = data.selectedDevice,
                                        dailyUsage = data.dailyUsage,
                                        timeRequests = data.timeRequests,
                                        remoteCommands = data.remoteCommands,
                                        isMutating = isMutating,
                                        onAddChild = { showAddDeviceDialog = true },
                                        onRespondRequest = { dev, req, approved, mins, note ->
                                            viewModel.respondToTimeRequest(dev, req, approved, mins, note)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDeviceDialog) {
        PairChildDeviceDialog(
            activeSession = pairingSession,
            isMutating = isMutating,
            onGenerateCode = { childName, pin -> viewModel.createPairingSession(childName, pin) },
            onDismiss = {
                showAddDeviceDialog = false
                viewModel.clearPairingSession()
            }
        )
    }

    lockDialogDevice?.let { dev ->
        RemoteLockDeviceDialog(
            device = dev,
            onConfirmLock = { reason, durationMins ->
                viewModel.toggleFullDeviceLock(dev, lock = true, reason = reason, unlockAfterMinutes = durationMins)
                lockDialogDevice = null
            },
            onDismiss = { lockDialogDevice = null }
        )
    }

    if (showAlertsDialog && dashboardData != null) {
        ParentActivityAlertsDialog(
            activities = dashboardData.activityLogs,
            pendingRequestsCount = pendingRequestCount,
            onOpenRequests = {
                showAlertsDialog = false
                currentTab = ParentTab.ANALYTICS
            },
            onDismiss = { showAlertsDialog = false }
        )
    }
}

@Composable
private fun ParentOverviewTab(
    userDisplayName: String,
    data: ParentDashboardData,
    isMutating: Boolean,
    onSelectDevice: (ChildDevice) -> Unit,
    onAddChild: () -> Unit,
    onOpenApps: (ChildDevice) -> Unit,
    onOpenSchedules: (ChildDevice) -> Unit,
    onOpenReports: (ChildDevice) -> Unit,
    onRequestLockToggle: (ChildDevice) -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    val onlineCount = data.devices.count { TimeFormatting.isDeviceOnline(it.lastSeenMillis) }
    val totalTodayScreenMillis = data.devices.sumOf { it.todayScreenTimeMillis }
    val pendingReqs = data.timeRequests.count { TimeRequestStatus.fromRaw(it.status) == TimeRequestStatus.PENDING }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Greeting & Family Status Banner
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(statusColors.heroGradientStart, statusColors.heroGradientEnd)
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Hello, ${userDisplayName.ifBlank { "Guardian" }}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = if (data.devices.isEmpty()) {
                                "Pair your child's Android device using a secure QR code or 6-digit code to begin real-time supervision."
                            } else {
                                "${data.devices.size} paired device${if (data.devices.size == 1) "" else "s"} • $onlineCount online • Policies sync automatically."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                        if (pendingReqs > 0) {
                            Spacer(Modifier.height(4.dp))
                            StatusPill(
                                text = "$pendingReqs pending bonus-time request${if (pendingReqs == 1) "" else "s"}",
                                contentColor = Color(0xFFFEF3C7),
                                containerColor = Color.Black.copy(alpha = 0.28f),
                                icon = Icons.Rounded.Notifications
                            )
                        }
                    }
                }
            }
        }

        // Empty State when no real paired devices exist
        if (data.devices.isEmpty()) {
            item {
                EmptyIllustrationCard(
                    title = "No Child Devices Paired Yet",
                    subtitle = "KidGuard Pro never displays fake demo data. Tap below to generate a single-use QR & 6-digit pairing code and enroll a child device.",
                    drawableRes = R.drawable.img_empty_devices_1797984918036,
                    actionLabel = "Pair Your First Child Device",
                    onAction = onAddChild,
                    actionTag = "empty_pair_first_child_button"
                )
            }
        } else {
            // Summary Metrics Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricSummaryTile(
                        label = "Screen Time Today",
                        value = TimeFormatting.formatDurationMillis(totalTodayScreenMillis),
                        subtitle = "${data.devices.size} active device${if (data.devices.size == 1) "" else "s"}",
                        accentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricSummaryTile(
                        label = "Restricted Apps",
                        value = data.policies.count { it.blocked || it.dailyLimitMillis > 0L }.toString(),
                        subtitle = data.selectedDevice?.childName ?: "Selected",
                        accentColor = statusColors.warning,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Managed Child Devices",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        onClick = onAddChild,
                        modifier = Modifier.testTag("overview_add_device_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Device")
                    }
                }
            }

            items(data.devices, key = { it.deviceId }) { device ->
                val isSelected = device.deviceId == data.selectedDevice?.deviceId
                ChildDeviceSummaryCard(
                    device = device,
                    isSelected = isSelected,
                    restrictedCount = if (isSelected) data.policies.count { it.blocked || it.dailyLimitMillis > 0L } else null,
                    activeSchedulesCount = if (isSelected) data.schedules.count { it.enabled } else null,
                    isMutating = isMutating,
                    onSelect = { onSelectDevice(device) },
                    onLockToggle = { onRequestLockToggle(device) },
                    onManageApps = { onOpenApps(device) },
                    onOpenSchedules = { onOpenSchedules(device) },
                    onOpenReports = { onOpenReports(device) },
                )
            }
        }
    }
}

@Composable
private fun ChildDeviceSummaryCard(
    device: ChildDevice,
    isSelected: Boolean,
    restrictedCount: Int?,
    activeSchedulesCount: Int?,
    isMutating: Boolean,
    onSelect: () -> Unit,
    onLockToggle: () -> Unit,
    onManageApps: () -> Unit,
    onOpenSchedules: () -> Unit,
    onOpenReports: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    val online = TimeFormatting.isDeviceOnline(device.lastSeenMillis)
    val needsPermissions = !device.accessibilityEnabled || !device.usageAccessEnabled

    Card(
        onClick = onSelect,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("child_device_card_${device.deviceId}"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 4.dp else 1.dp)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (device.deviceLocked) statusColors.restrictedContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (device.deviceLocked) Icons.Rounded.Lock else Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = if (device.deviceLocked) statusColors.restricted else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.childName.ifBlank { "Child Device" },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${device.deviceName} • ${device.androidVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    text = if (online) "Online" else "Offline",
                    contentColor = if (online) statusColors.success else statusColors.offline,
                    containerColor = if (online) statusColors.successContainer else statusColors.offlineContainer,
                )
            }

            // Telemetry Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = if (device.deviceOwnerMode) "Managed Owner" else "Standard Mode",
                    contentColor = MaterialTheme.colorScheme.secondary,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                )
                if (device.batteryLevel >= 0) {
                    StatusPill(
                        text = "${device.batteryLevel}%",
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        icon = Icons.Rounded.BatteryStd
                    )
                }
                StatusPill(
                    text = "Sync ${TimeFormatting.formatRelativeTime(device.lastSyncMillis)}",
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    icon = Icons.Rounded.Sync
                )
            }

            if (device.deviceLocked) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = statusColors.restrictedContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = statusColors.restricted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Device Locked: ${device.deviceLockReason.orEmpty().ifBlank { "Paused by parent" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.restricted,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (needsPermissions) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = statusColors.warningContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = statusColors.warning, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Attention: Child device needs ${if (!device.accessibilityEnabled) "Accessibility" else "Usage Access"} enabled for active enforcement.",
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.warning
                        )
                    }
                }
            }

            // Screen-time progress strip
            val dailyLimitMillis = (device.dailyDeviceLimitMinutes + device.bonusDeviceMinutesToday) * 60_000L
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Today: ${TimeFormatting.formatDurationMillis(device.todayScreenTimeMillis)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (dailyLimitMillis > 0L) "Limit: ${TimeFormatting.formatDurationMillis(dailyLimitMillis)}" else "No daily cap",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (restrictedCount != null && activeSchedulesCount != null) {
                Text(
                    text = "$restrictedCount restricted/limited apps • $activeSchedulesCount active schedules • Policy v${device.policyVersion}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Quick Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onLockToggle,
                    enabled = !isMutating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (device.deviceLocked) statusColors.success else statusColors.restricted,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_lock_device_${device.deviceId}")
                ) {
                    Icon(
                        imageVector = if (device.deviceLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (device.deviceLocked) "Unlock" else "Lock Now", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onManageApps,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("manage_apps_device_${device.deviceId}")
                ) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apps", maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenSchedules,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Schedules", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenReports,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.BarChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Activity", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PairChildDeviceDialog(
    activeSession: PairingSession?,
    isMutating: Boolean,
    onGenerateCode: (childName: String, parentPin: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var childName by remember { mutableStateOf("") }
    var parentPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (activeSession == null) "Pair Child Device" else "Scan QR or Enter Code")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (activeSession == null) {
                    Text(
                        text = "Enter your child's profile name and a 4–6 digit Parent PIN. The PIN protects settings and unenrollment on the child's device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = childName,
                        onValueChange = { if (it.length <= 40) childName = it },
                        label = { Text("Child Name (e.g. Maya)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pair_child_name_input")
                    )
                    OutlinedTextField(
                        value = parentPin,
                        onValueChange = { v -> if (v.length <= 6 && v.all { it.isDigit() }) parentPin = v },
                        label = { Text("Parent PIN (4–6 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pair_parent_pin_input")
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { v -> if (v.length <= 6 && v.all { it.isDigit() }) confirmPin = v },
                        label = { Text("Confirm Parent PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pair_confirm_pin_input")
                    )
                    if (localError != null) {
                        Text(
                            text = localError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    Text(
                        text = "Open KidGuard Pro on ${activeSession.childLabel}'s phone, choose Child Device, and scan this QR code or type the 6-digit code below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PairingQrCodeCard(
                        payload = PinSecurity.encodePairingQrPayload(activeSession.code)
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "6-DIGIT PAIRING CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = activeSession.code.chunked(3).joinToString(" "),
                                style = MaterialTheme.typography.headlineLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("generated_pairing_code_text")
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Single-use • Expires in 10 minutes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (activeSession == null) {
                Button(
                    onClick = {
                        when {
                            childName.trim().isEmpty() -> localError = "Enter a child name."
                            parentPin.length !in 4..6 -> localError = "Parent PIN must be 4–6 digits."
                            parentPin != confirmPin -> localError = "PIN entries do not match."
                            else -> {
                                localError = null
                                onGenerateCode(childName.trim(), parentPin)
                            }
                        }
                    },
                    enabled = !isMutating,
                    modifier = Modifier.testTag("generate_pairing_code_button")
                ) {
                    Text(if (isMutating) "Generating…" else "Generate QR & Code")
                }
            } else {
                Button(onClick = onDismiss, modifier = Modifier.testTag("done_pairing_dialog_button")) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Done")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (activeSession == null) "Cancel" else "Close") }
        }
    )
}

@Composable
private fun RemoteLockDeviceDialog(
    device: ChildDevice,
    onConfirmLock: (reason: String, durationMins: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var reason by remember { mutableStateOf("Time for a break — device paused by parent") }
    var durationMins by remember { mutableStateOf(0) } // 0 = until parent unlocks

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lock ${device.childName}'s Device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Emergency calling remains available at all times. Choose a lock duration or lock until you unlock manually.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { if (it.length <= 160) reason = it },
                    label = { Text("Message shown to child") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Manual", 30 to "30m", 60 to "1h", 120 to "2h").forEach { (mins, label) ->
                        FilterChip(
                            selected = durationMins == mins,
                            onClick = { durationMins = mins },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmLock(reason.ifBlank { "Locked by parent" }, durationMins) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = KidGuardThemeExtras.statusColors.restricted,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_remote_lock_button")
            ) {
                Text("Lock Device Now")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ParentActivityAlertsDialog(
    activities: List<com.example.core.domain.DeviceActivity>,
    pendingRequestsCount: Int,
    onOpenRequests: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Family Activity & Alerts") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pendingRequestsCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = KidGuardThemeExtras.statusColors.warningContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$pendingRequestsCount pending time request(s)",
                                style = MaterialTheme.typography.labelLarge,
                                color = KidGuardThemeExtras.statusColors.warning
                            )
                            TextButton(onClick = onOpenRequests) { Text("Review") }
                        }
                    }
                }

                if (activities.isEmpty()) {
                    Text(
                        text = "No family activity logged yet. Pairing events, policy updates, and approvals will appear here in real time.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    activities.take(15).forEach { act ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = act.title.ifBlank { act.activityType },
                                    style = MaterialTheme.typography.titleSmall
                                )
                                if (act.metadata.isNotBlank()) {
                                    Text(
                                        text = act.metadata,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                act.timestamp?.let { ts ->
                                    Text(
                                        text = TimeFormatting.formatRelativeTime(ts.seconds * 1000L),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
