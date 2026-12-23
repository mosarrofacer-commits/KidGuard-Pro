package com.example.feature.child

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.TimeFormatting
import com.example.core.domain.PairingSession
import com.example.core.domain.TimeRequestStatus
import com.example.feature.pairing.QrCodeScannerPanel
import com.example.services.appmonitor.ChildPermissionHealth
import com.example.ui.components.MetricSummaryTile
import com.example.ui.components.ParentPinDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.KidGuardThemeExtras

@Composable
fun ChildFlowScreen(
    viewModel: ChildDeviceViewModel,
    onSwitchToRoleSelection: () -> Unit,
    onSignOut: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val health by viewModel.permissionHealth.collectAsStateWithLifecycle()
    val pendingSession by viewModel.pendingSession.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val banner by viewModel.bannerMessage.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHealthAndLocalUsage()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(banner) {
        banner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    val isEnrolled = state.prefs.enrolledParentUid.isNotBlank()

    if (!isEnrolled) {
        ChildEnrollmentWizardScreen(
            pendingSession = pendingSession,
            health = health,
            accessibilityDisclosed = state.prefs.accessibilityDisclosedAndConsented,
            isBusy = isBusy,
            snackbarHostState = snackbarHostState,
            onLookupCode = { viewModel.lookupPairingCode(it) },
            onCancelSession = { viewModel.clearPendingSession() },
            onAcceptAccessibilityDisclosure = { viewModel.setAccessibilityDisclosureAccepted() },
            onConfirmEnrollment = { deviceName -> viewModel.completeEnrollment(deviceName) },
            onBackToRolePicker = onSwitchToRoleSelection,
        )
    } else {
        SupervisedChildHomeScreen(
            state = state,
            health = health,
            isBusy = isBusy,
            snackbarHostState = snackbarHostState,
            onSyncNow = { viewModel.syncNow() },
            onSubmitTimeRequest = { pkg, appName, mins, reason ->
                viewModel.submitBonusTimeRequest(pkg, appName, mins, reason)
            },
            onVerifyPin = { pin -> viewModel.verifyParentPin(pin) },
            onUnenrollAndExit = {
                viewModel.unenrollDeviceAndSwitchRole(onSwitchToRoleSelection)
            },
            onPreviewRestriction = { appName, pkg ->
                viewModel.launchRestrictionPreview(appName, pkg)
            },
            onSignOut = onSignOut,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChildEnrollmentWizardScreen(
    pendingSession: PairingSession?,
    health: ChildPermissionHealth,
    accessibilityDisclosed: Boolean,
    isBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    onLookupCode: (String) -> Unit,
    onCancelSession: () -> Unit,
    onAcceptAccessibilityDisclosure: () -> Unit,
    onConfirmEnrollment: (String) -> Unit,
    onBackToRolePicker: () -> Unit,
) {
    BackHandler { onBackToRolePicker() }

    val context = LocalContext.current
    var showQrScanner by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var deviceNameInput by remember { mutableStateOf(Build.MODEL ?: "Child Phone") }
    var showAccessibilityDisclosureDialog by remember { mutableStateOf(false) }
    var showDeviceOwnerGuide by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Health refreshes on resume */ }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Enroll Child Device") },
                navigationIcon = {
                    IconButton(onClick = onBackToRolePicker, modifier = Modifier.testTag("child_enroll_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to role selection")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (pendingSession == null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Link with Parent Device", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "On the Parent phone, open KidGuard Pro → Pair Child Device to display a QR code and 6-digit pairing code.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (showQrScanner) {
                                QrCodeScannerPanel(
                                    onCodeDetected = { detectedCode ->
                                        showQrScanner = false
                                        codeInput = detectedCode
                                        onLookupCode(detectedCode)
                                    },
                                    onClose = { showQrScanner = false }
                                )
                            } else {
                                OutlinedButton(
                                    onClick = { showQrScanner = true },
                                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("open_qr_scanner_button")
                                ) {
                                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Scan Parent QR Code")
                                }
                            }

                            HorizontalDivider()

                            OutlinedTextField(
                                value = codeInput,
                                onValueChange = { raw ->
                                    val cleaned = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                                    codeInput = cleaned
                                },
                                label = { Text("Or enter 6-character pairing code") },
                                placeholder = { Text("e.g. K7M4P9") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("child_pairing_code_input")
                            )

                            Button(
                                onClick = { onLookupCode(codeInput) },
                                enabled = codeInput.length == 6 && !isBusy,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("verify_pairing_code_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Text("Verify Pairing Code")
                                }
                            }
                        }
                    }
                } else {
                    // Step 2: Verified Parent & Guided Permission Setup Checklist
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Parent Verified",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Managed by ${pendingSession.parentName}",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "${pendingSession.parentEmail} • Child Profile: ${pendingSession.childLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = deviceNameInput,
                        onValueChange = { if (it.length <= 60) deviceNameInput = it },
                        label = { Text("Device Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    PermissionChecklistCard(
                        health = health,
                        onRequestUsageAccess = { openUsageAccessSettings(context) },
                        onRequestAccessibility = {
                            if (accessibilityDisclosed) {
                                openAccessibilitySettings(context)
                            } else {
                                showAccessibilityDisclosureDialog = true
                            }
                        },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestBatteryExemption = { openBatteryOptimizationSettings(context) },
                        onOpenDeviceOwnerGuide = { showDeviceOwnerGuide = true }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onCancelSession,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).height(50.dp)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = { onConfirmEnrollment(deviceNameInput) },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1.5f).height(50.dp).testTag("confirm_child_enrollment_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Text("Confirm & Enroll")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAccessibilityDisclosureDialog) {
        ProminentAccessibilityDisclosureDialog(
            onAccept = {
                showAccessibilityDisclosureDialog = false
                onAcceptAccessibilityDisclosure()
                openAccessibilitySettings(context)
            },
            onDecline = { showAccessibilityDisclosureDialog = false }
        )
    }

    if (showDeviceOwnerGuide) {
        ManagedDeviceOwnerGuideDialog(
            isDeviceOwner = health.deviceOwnerActive,
            onDismiss = { showDeviceOwnerGuide = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SupervisedChildHomeScreen(
    state: ChildDashboardUiState,
    health: ChildPermissionHealth,
    isBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    onSyncNow: () -> Unit,
    onSubmitTimeRequest: (String, String, Int, String) -> Unit,
    onVerifyPin: (String) -> Boolean,
    onUnenrollAndExit: () -> Unit,
    onPreviewRestriction: (String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val statusColors = KidGuardThemeExtras.statusColors

    var showRequestTimeDialog by remember { mutableStateOf(false) }
    var showPinPromptForSettings by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf<String?>(null) }
    var showChildSettingsDialog by remember { mutableStateOf(false) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showDeviceOwnerGuide by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val dailyCapMins = (state.deviceConfig?.dailyDeviceLimitMinutes ?: 180L) +
        (state.deviceConfig?.bonusDeviceMinutesToday ?: 0L)
    val dailyCapMillis = dailyCapMins * 60_000L
    val progress = if (dailyCapMillis > 0L) {
        (state.todayTotalScreenMillis.toFloat() / dailyCapMillis.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val missingCorePermissions = !health.accessibilityEnabled || !health.usageAccessGranted

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("KidGuard Pro", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "Supervised by ${state.prefs.enrolledParentName.ifBlank { "Parent" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onSyncNow, enabled = !isBusy, modifier = Modifier.testTag("child_sync_now_button")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync now")
                    }
                    IconButton(
                        onClick = {
                            pinError = null
                            showPinPromptForSettings = true
                        },
                        modifier = Modifier.testTag("child_pin_settings_button")
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Parent PIN protected settings")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Transparent Supervision Banner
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
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusPill(
                                        text = if (health.deviceOwnerActive) "Managed Device Owner" else "Standard Mode",
                                        contentColor = Color.White,
                                        containerColor = Color.White.copy(alpha = 0.2f),
                                        icon = Icons.Rounded.AdminPanelSettings
                                    )
                                    StatusPill(
                                        text = "Offline Ready",
                                        contentColor = Color(0xFFD1FAE5),
                                        containerColor = Color.Black.copy(alpha = 0.25f),
                                        icon = Icons.Rounded.CheckCircle
                                    )
                                }
                                Text(
                                    text = "Hi, ${state.prefs.enrolledChildName.ifBlank { "there" }}!",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                                Text(
                                    text = "Parental controls are transparently active. Emergency calls and essential system apps are always accessible.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                                val lastSync = state.syncState?.lastHeartbeatMillis ?: 0L
                                Text(
                                    text = "Last sync: ${TimeFormatting.formatRelativeTime(lastSync)} • Policy v${state.deviceConfig?.policyVersion ?: 1L}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                }

                // Missing Permission Recovery Banner
                if (missingCorePermissions) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = statusColors.warningContainer),
                            border = BorderStroke(1.dp, statusColors.warning)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = statusColors.warning)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Supervision Permissions Needed",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = statusColors.warning
                                    )
                                }
                                Text(
                                    text = "Enable Usage Access and Accessibility Supervision so daily limits and schedules work accurately.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!health.usageAccessGranted) {
                                        Button(
                                            onClick = { openUsageAccessSettings(context) },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Usage Access")
                                        }
                                    }
                                    if (!health.accessibilityEnabled) {
                                        Button(
                                            onClick = { showAccessibilityDisclosure = true },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Accessibility")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Screen-Time Progress Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Today's Screen Time", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = TimeFormatting.formatDurationMillis(state.todayTotalScreenMillis),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(10.dp),
                                color = if (progress >= 0.9f) statusColors.restricted else MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            )
                            Text(
                                text = if (dailyCapMillis > 0L) {
                                    val bonus = state.deviceConfig?.bonusDeviceMinutesToday ?: 0L
                                    "Daily allowance: ${TimeFormatting.formatDurationMillis(dailyCapMillis)}" +
                                        if (bonus > 0L) " (includes +${bonus}m bonus)" else ""
                                } else {
                                    "No total device cap set"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { showRequestTimeDialog = true },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("child_request_time_button")
                                ) {
                                    Icon(Icons.Rounded.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Request More Time")
                                }
                                OutlinedButton(
                                    onClick = onSyncNow,
                                    enabled = !isBusy,
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sync")
                                }
                            }
                        }
                    }
                }

                // Summary Metrics
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricSummaryTile(
                            label = "Active Rules",
                            value = state.policies.count { it.blocked || it.dailyLimitMillis > 0L }.toString(),
                            subtitle = "Cached offline",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricSummaryTile(
                            label = "Schedules",
                            value = state.schedules.count { it.enabled }.toString(),
                            subtitle = "Alarm-backed",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Active Schedules
                if (state.schedules.isNotEmpty()) {
                    item { Text("Active Family Schedules", style = MaterialTheme.typography.titleMedium) }
                    items(state.schedules.filter { it.enabled }, key = { it.scheduleId }) { sch ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sch.scheduleName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${TimeFormatting.formatMinuteOfDay(sch.startTimeMinutes)} – ${TimeFormatting.formatMinuteOfDay(sch.endTimeMinutes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Recent Time Requests Status
                if (state.timeRequests.isNotEmpty()) {
                    item { Text("My Bonus Time Requests", style = MaterialTheme.typography.titleMedium) }
                    items(state.timeRequests.take(5), key = { it.requestId }) { req ->
                        val st = TimeRequestStatus.fromRaw(req.status)
                        val (fg, bg) = when (st) {
                            TimeRequestStatus.APPROVED -> statusColors.success to statusColors.successContainer
                            TimeRequestStatus.PENDING -> statusColors.warning to statusColors.warningContainer
                            TimeRequestStatus.REJECTED -> statusColors.restricted to statusColors.restrictedContainer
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${req.appName} (+${req.requestedMinutes}m)", style = MaterialTheme.typography.titleSmall)
                                    if (st == TimeRequestStatus.APPROVED && req.approvedMinutes > 0) {
                                        Text(
                                            "Parent granted +${req.approvedMinutes}m",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = statusColors.success
                                        )
                                    }
                                }
                                StatusPill(text = st.label, contentColor = fg, containerColor = bg)
                            }
                        }
                    }
                }

                // Restricted Apps List
                val restrictedPolicies = state.policies.filter { it.blocked || it.dailyLimitMillis > 0L }
                if (restrictedPolicies.isNotEmpty()) {
                    item { Text("App Limits & Restrictions", style = MaterialTheme.typography.titleMedium) }
                    items(restrictedPolicies, key = { it.packageName }) { policy ->
                        Card(
                            onClick = { onPreviewRestriction(policy.appName, policy.packageName) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = statusColors.restricted)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(policy.appName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (policy.blocked) "Locked by parent" else "Limit: ${TimeFormatting.formatDurationMillis(policy.dailyLimitMillis)}/day",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { onPreviewRestriction(policy.appName, policy.packageName) }) {
                                    Text("Details")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRequestTimeDialog) {
        ChildBonusTimeRequestDialog(
            apps = state.installedApps.filter { !it.protectedApp },
            onSubmit = { pkg, appName, mins, reason ->
                onSubmitTimeRequest(pkg, appName, mins, reason)
                showRequestTimeDialog = false
            },
            onDismiss = { showRequestTimeDialog = false }
        )
    }

    if (showPinPromptForSettings) {
        ParentPinDialog(
            title = "Parent PIN Required",
            subtitle = "Enter the 4–6 digit Parent PIN configured during enrollment to access child supervision settings or unenroll.",
            errorText = pinError,
            onDismiss = { showPinPromptForSettings = false },
            onSubmitPin = { enteredPin ->
                if (onVerifyPin(enteredPin)) {
                    pinError = null
                    showPinPromptForSettings = false
                    showChildSettingsDialog = true
                } else {
                    pinError = "Incorrect Parent PIN. Please try again."
                }
            }
        )
    }

    if (showChildSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showChildSettingsDialog = false },
            title = { Text("Parent-Protected Child Settings") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PermissionChecklistCard(
                        health = health,
                        onRequestUsageAccess = { openUsageAccessSettings(context) },
                        onRequestAccessibility = { showAccessibilityDisclosure = true },
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestBatteryExemption = { openBatteryOptimizationSettings(context) },
                        onOpenDeviceOwnerGuide = { showDeviceOwnerGuide = true }
                    )
                    OutlinedButton(
                        onClick = {
                            showChildSettingsDialog = false
                            onUnenrollAndExit()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.restricted),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("unenroll_child_device_button")
                    ) {
                        Text("Unenroll Device & Switch Role")
                    }
                    TextButton(
                        onClick = {
                            showChildSettingsDialog = false
                            onSignOut()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sign Out Google Account")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChildSettingsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showAccessibilityDisclosure) {
        ProminentAccessibilityDisclosureDialog(
            onAccept = {
                showAccessibilityDisclosure = false
                openAccessibilitySettings(context)
            },
            onDecline = { showAccessibilityDisclosure = false }
        )
    }

    if (showDeviceOwnerGuide) {
        ManagedDeviceOwnerGuideDialog(
            isDeviceOwner = health.deviceOwnerActive,
            onDismiss = { showDeviceOwnerGuide = false }
        )
    }
}

@Composable
private fun PermissionChecklistCard(
    health: ChildPermissionHealth,
    onRequestUsageAccess: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenDeviceOwnerGuide: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Permission & Setup Checklist", style = MaterialTheme.typography.titleMedium)

            PermissionRow(
                title = "Usage Access (Screen Time)",
                subtitle = "Reads app foreground duration via UsageStatsManager.",
                granted = health.usageAccessGranted,
                onAction = onRequestUsageAccess,
                testTag = "perm_usage_access_btn"
            )
            HorizontalDivider()
            PermissionRow(
                title = "Accessibility Supervision",
                subtitle = "Detects restricted app launches (cannot read screen text).",
                granted = health.accessibilityEnabled,
                onAction = onRequestAccessibility,
                testTag = "perm_accessibility_btn"
            )
            HorizontalDivider()
            PermissionRow(
                title = "Supervision Notifications",
                subtitle = "Shows transparent supervision status and parent alerts.",
                granted = health.notificationsGranted,
                onAction = onRequestNotifications,
                testTag = "perm_notifications_btn"
            )
            HorizontalDivider()
            PermissionRow(
                title = "Background Reliability",
                subtitle = "Prevents OS from pausing offline schedule alarms.",
                granted = health.batteryOptimizationIgnored,
                onAction = onRequestBatteryExemption,
                testTag = "perm_battery_btn"
            )
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Managed Device Owner (Optional Mode B)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (health.deviceOwnerActive) "Active — native package suspension unlocked"
                        else "Not provisioned — using Standard Mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (health.deviceOwnerActive) statusColors.success else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onOpenDeviceOwnerGuide) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Guide")
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit,
    testTag: String,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        if (granted) {
            StatusPill(
                text = "Active",
                contentColor = statusColors.success,
                containerColor = statusColors.successContainer,
                icon = Icons.Rounded.CheckCircle
            )
        } else {
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier.height(48.dp).testTag(testTag)
            ) {
                Text("Enable")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChildBonusTimeRequestDialog(
    apps: List<com.example.data.local.InstalledAppEntity>,
    onSubmit: (packageName: String, appName: String, minutes: Int, reason: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedPkg by remember { mutableStateOf("") }
    var selectedAppName by remember { mutableStateOf("Total Device Time") }
    var minutes by remember { mutableIntStateOf(15) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Request Bonus Time") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("What needs more time?", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedPkg.isEmpty(),
                        onClick = {
                            selectedPkg = ""
                            selectedAppName = "Total Device Time"
                        },
                        label = { Text("All Screen Time") }
                    )
                    apps.take(8).forEach { app ->
                        FilterChip(
                            selected = selectedPkg == app.packageName,
                            onClick = {
                                selectedPkg = app.packageName
                                selectedAppName = app.appName
                            },
                            label = { Text(app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
                Text("Extra time needed", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30, 60).forEach { m ->
                        FilterChip(
                            selected = minutes == m,
                            onClick = { minutes = m },
                            label = { Text("+${m}m") }
                        )
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { if (it.length <= 200) reason = it },
                    label = { Text("Reason for parent") },
                    placeholder = { Text("e.g. Finishing study assignment") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("child_request_reason_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(selectedPkg, selectedAppName, minutes, reason) },
                modifier = Modifier.testTag("submit_child_time_request_button")
            ) {
                Text("Send Request")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ProminentAccessibilityDisclosureDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Accessibility Service Disclosure") },
        text = {
            Text(
                "KidGuard Pro uses Android's AccessibilityService API solely to detect which app package is opened in the foreground so parent-approved schedules, daily usage limits, and app locks can be enforced transparently.\n\n" +
                    "• Window content reading is strictly disabled (canRetrieveWindowContent = false).\n" +
                    "• KidGuard Pro never reads messages, keystrokes, passwords, or screen text.\n" +
                    "• Emergency calling, Settings, and core system components are never blocked.\n\n" +
                    "Tap Continue to open Android Accessibility Settings and enable KidGuard Pro."
            )
        },
        confirmButton = {
            Button(onClick = onAccept, modifier = Modifier.testTag("accept_accessibility_disclosure_button")) {
                Text("Continue to Settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text("Not Now") }
        }
    )
}

@Composable
private fun ManagedDeviceOwnerGuideDialog(
    isDeviceOwner: Boolean,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Managed Device Owner Mode (Mode B)") },
        text = {
            Text(
                if (isDeviceOwner) {
                    "This device is actively provisioned in Managed Device Owner Mode. KidGuard Pro uses Android's native DevicePolicyManager.setPackagesSuspended() and lockNow() for hardware-level enforcement.\n\n" +
                        "To remove Device Owner management, a parent can unenroll the device in KidGuard Pro settings or perform a factory reset from Android Settings."
                } else {
                    "Standard Consumer Mode (Mode A) is currently active and works on any regular Android device.\n\n" +
                        "Managed Device Owner Mode (Mode B) is an optional Android Enterprise mode for dedicated child devices provisioned at initial device setup (via Android Enterprise QR or DPC provisioning). It unlocks native OS app suspension and immediate hardware screen lock. Standard consumer installs cannot self-elevate to Device Owner."
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Understood") }
        }
    )
}

private fun openUsageAccessSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openAccessibilitySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openBatteryOptimizationSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // Fallback silently if OEM hides battery intent
        }
    }
}
