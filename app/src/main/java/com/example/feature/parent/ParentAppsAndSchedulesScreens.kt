package com.example.feature.parent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeFormatting
import com.example.core.domain.AppCategory
import com.example.core.domain.AppInventoryItem
import com.example.core.domain.ChildDevice
import com.example.core.domain.ControlPolicy
import com.example.core.domain.RestrictionType
import com.example.core.domain.ScheduleRule
import com.example.core.domain.ScheduleType
import com.example.core.security.EssentialAllowlist
import com.example.ui.components.EmptyIllustrationCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.KidGuardThemeExtras
import kotlin.math.roundToInt

@Composable
fun ParentAppControlTab(
    device: ChildDevice?,
    inventory: List<AppInventoryItem>,
    policies: List<ControlPolicy>,
    isMutating: Boolean,
    onAddChild: () -> Unit,
    onSaveAppPolicy: (
        device: ChildDevice,
        packageName: String,
        appName: String,
        blocked: Boolean,
        alwaysAllowed: Boolean,
        restrictionType: RestrictionType,
        dailyLimitMinutes: Int,
        weeklyLimitMinutes: Int,
        allowedDays: List<Int>,
        allowedWindowStartMin: Int,
        allowedWindowEndMin: Int,
        tempUnlockMinutes: Int,
    ) -> Unit,
) {
    if (device == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyIllustrationCard(
                title = "No Child Device Selected",
                subtitle = "Pair a child device to inspect its installed apps and set individual locks, daily time limits, or always-allowed rules.",
                actionLabel = "Pair Child Device",
                onAction = onAddChild,
                actionTag = "apps_empty_pair_button"
            )
        }
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<AppCategory?>(null) }
    var sortByUsage by remember { mutableStateOf(true) }
    var editingApp by remember { mutableStateOf<AppInventoryItem?>(null) }

    val policyByPkg = remember(policies) { policies.associateBy { it.packageName } }
    val filteredApps = remember(inventory, searchQuery, selectedCategory, sortByUsage) {
        inventory.filter { app ->
            val matchesQuery = searchQuery.isBlank() ||
                app.appName.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)
            val matchesCat = selectedCategory == null || AppCategory.fromRaw(app.category) == selectedCategory
            matchesQuery && matchesCat
        }.let { list ->
            if (sortByUsage) list.sortedWith(compareByDescending<AppInventoryItem> { it.todayUsageMillis }.thenBy { it.appName })
            else list.sortedBy { it.appName.lowercase() }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search ${inventory.size} installed apps…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("app_inventory_search_input")
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${inventory.size})") }
                    )
                }
                items(AppCategory.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${filteredApps.size} apps on ${device.childName}'s device",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { sortByUsage = !sortByUsage }) {
                    Text(if (sortByUsage) "Sorted: Most Used" else "Sorted: A–Z")
                }
            }
        }

        if (filteredApps.isEmpty()) {
            item {
                EmptyIllustrationCard(
                    title = if (inventory.isEmpty()) "Waiting for App Inventory Sync" else "No Matching Apps",
                    subtitle = if (inventory.isEmpty()) {
                        "Open KidGuard Pro on ${device.childName}'s device and tap Sync Now to upload its installed app catalog."
                    } else {
                        "Try clearing the search query or selecting a different category filter."
                    }
                )
            }
        } else {
            items(filteredApps, key = { it.packageName }) { app ->
                val policy = policyByPkg[app.packageName]
                AppInventoryRowCard(
                    app = app,
                    policy = policy,
                    onClick = { editingApp = app }
                )
            }
        }
    }

    editingApp?.let { app ->
        val existingPolicy = policyByPkg[app.packageName]
        AppControlPolicyDialog(
            device = device,
            app = app,
            existingPolicy = existingPolicy,
            isMutating = isMutating,
            onSave = { blocked, alwaysAllowed, type, dailyMin, weeklyMin, days, startMin, endMin, tempUnlockMin ->
                onSaveAppPolicy(
                    device,
                    app.packageName,
                    app.appName,
                    blocked,
                    alwaysAllowed,
                    type,
                    dailyMin,
                    weeklyMin,
                    days,
                    startMin,
                    endMin,
                    tempUnlockMin,
                )
                editingApp = null
            },
            onDismiss = { editingApp = null }
        )
    }
}

@Composable
private fun AppInventoryRowCard(
    app: AppInventoryItem,
    policy: ControlPolicy?,
    onClick: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    val now = System.currentTimeMillis()
    val isTempUnlocked = (policy?.tempUnlockUntilMillis ?: 0L) > now

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_row_${app.packageName}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${AppCategory.fromRaw(app.category).label} • Today ${TimeFormatting.formatDurationMillis(app.todayUsageMillis)} • 7d ${TimeFormatting.formatDurationMillis(app.weekUsageMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            when {
                app.protectedApp -> StatusPill(
                    text = "Essential",
                    contentColor = statusColors.success,
                    containerColor = statusColors.successContainer,
                    icon = Icons.Rounded.Shield
                )
                isTempUnlocked -> StatusPill(
                    text = "Temp Open",
                    contentColor = MaterialTheme.colorScheme.secondary,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    icon = Icons.Rounded.LockOpen
                )
                policy?.blocked == true -> StatusPill(
                    text = "Locked",
                    contentColor = statusColors.restricted,
                    containerColor = statusColors.restrictedContainer,
                    icon = Icons.Rounded.Lock
                )
                policy?.alwaysAllowed == true -> StatusPill(
                    text = "Allowed",
                    contentColor = statusColors.success,
                    containerColor = statusColors.successContainer,
                    icon = Icons.Rounded.CheckCircle
                )
                (policy?.dailyLimitMillis ?: 0L) > 0L -> StatusPill(
                    text = "${TimeFormatting.formatDurationMillis(policy!!.dailyLimitMillis)}/d",
                    contentColor = statusColors.warning,
                    containerColor = statusColors.warningContainer,
                    icon = Icons.Rounded.Timer
                )
                else -> StatusPill(
                    text = "Open",
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppControlPolicyDialog(
    device: ChildDevice,
    app: AppInventoryItem,
    existingPolicy: ControlPolicy?,
    isMutating: Boolean,
    onSave: (
        blocked: Boolean,
        alwaysAllowed: Boolean,
        restrictionType: RestrictionType,
        dailyLimitMinutes: Int,
        weeklyLimitMinutes: Int,
        allowedDays: List<Int>,
        allowedWindowStartMin: Int,
        allowedWindowEndMin: Int,
        tempUnlockMinutes: Int,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    val isProtected = app.protectedApp || EssentialAllowlist.isProtectedPackage(app.packageName)

    var blocked by remember { mutableStateOf(existingPolicy?.blocked ?: false) }
    var alwaysAllowed by remember { mutableStateOf(existingPolicy?.alwaysAllowed ?: isProtected) }
    var dailyLimitMin by remember { mutableFloatStateOf(((existingPolicy?.dailyLimitMillis ?: 0L) / 60_000L).toFloat()) }
    var weeklyLimitMin by remember { mutableFloatStateOf(((existingPolicy?.weeklyLimitMillis ?: 0L) / 60_000L).toFloat()) }
    var allowedDays by remember {
        mutableStateOf(existingPolicy?.allowedDays?.takeIf { it.isNotEmpty() } ?: listOf(1, 2, 3, 4, 5, 6, 7))
    }
    var windowStartHour by remember { mutableIntStateOf((existingPolicy?.allowedWindowStartMin ?: 0) / 60) }
    var windowEndHour by remember { mutableIntStateOf((existingPolicy?.allowedWindowEndMin ?: 1439) / 60) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${AppCategory.fromRaw(app.category).label} • Today ${TimeFormatting.formatDurationMillis(app.todayUsageMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isProtected) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = statusColors.successContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = statusColors.success)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = EssentialAllowlist.getProtectionReason(app.packageName),
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColors.success
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Lock App Immediately", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Blocks app on ${device.childName}'s device until unlocked.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = blocked,
                            onCheckedChange = {
                                blocked = it
                                if (it) alwaysAllowed = false
                            },
                            modifier = Modifier.testTag("policy_block_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Always Allow", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Exempts app from schedules and device screen-time caps.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = alwaysAllowed,
                            onCheckedChange = {
                                alwaysAllowed = it
                                if (it) {
                                    blocked = false
                                    dailyLimitMin = 0f
                                    weeklyLimitMin = 0f
                                }
                            },
                            modifier = Modifier.testTag("policy_allow_switch")
                        )
                    }

                    HorizontalDivider()

                    // Daily Limit Slider
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Daily Usage Limit", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (dailyLimitMin < 1f) "Unlimited" else TimeFormatting.formatMinutes(dailyLimitMin.roundToInt()),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = dailyLimitMin,
                            onValueChange = { dailyLimitMin = (it / 5f).roundToInt() * 5f },
                            valueRange = 0f..360f,
                            enabled = !alwaysAllowed
                        )
                    }

                    // Weekly Limit Slider
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Weekly Usage Limit", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (weeklyLimitMin < 1f) "Unlimited" else TimeFormatting.formatMinutes(weeklyLimitMin.roundToInt()),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = weeklyLimitMin,
                            onValueChange = { weeklyLimitMin = (it / 15f).roundToInt() * 15f },
                            valueRange = 0f..1680f,
                            enabled = !alwaysAllowed
                        )
                    }

                    // Allowed Days
                    Text("Allowed Days", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (1..7).forEach { day ->
                            val selected = day in allowedDays
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    allowedDays = if (selected && allowedDays.size > 1) {
                                        allowedDays - day
                                    } else {
                                        (allowedDays + day).distinct().sorted()
                                    }
                                },
                                enabled = !alwaysAllowed,
                                label = { Text(TimeFormatting.dayLabel(day)) }
                            )
                        }
                    }

                    // Allowed Window Hours
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Allowed Time Window: ${TimeFormatting.formatMinuteOfDay(windowStartHour * 60)} – ${TimeFormatting.formatMinuteOfDay(windowEndHour * 60 + 59)}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("From", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = windowStartHour.toFloat(),
                                onValueChange = { windowStartHour = it.roundToInt().coerceIn(0, 23) },
                                valueRange = 0f..23f,
                                enabled = !alwaysAllowed,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Until", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = windowEndHour.toFloat(),
                                onValueChange = { windowEndHour = it.roundToInt().coerceIn(0, 23) },
                                valueRange = 0f..23f,
                                enabled = !alwaysAllowed,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Temporary Unlock shortcuts
                    HorizontalDivider()
                    Text("Quick Temporary Unlock", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60).forEach { mins ->
                            OutlinedButton(
                                onClick = {
                                    onSave(
                                        false,
                                        alwaysAllowed,
                                        RestrictionType.NONE,
                                        dailyLimitMin.roundToInt(),
                                        weeklyLimitMin.roundToInt(),
                                        allowedDays,
                                        windowStartHour * 60,
                                        windowEndHour * 60 + 59,
                                        mins,
                                    )
                                },
                                enabled = !isMutating,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("+${mins}m")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!isProtected) {
                Button(
                    onClick = {
                        val type = when {
                            blocked -> RestrictionType.MANUAL_PARENT_LOCK
                            dailyLimitMin > 0f -> RestrictionType.DAILY_LIMIT
                            weeklyLimitMin > 0f -> RestrictionType.WEEKLY_LIMIT
                            else -> RestrictionType.NONE
                        }
                        onSave(
                            blocked,
                            alwaysAllowed,
                            type,
                            dailyLimitMin.roundToInt(),
                            weeklyLimitMin.roundToInt(),
                            allowedDays,
                            windowStartHour * 60,
                            windowEndHour * 60 + 59,
                            0,
                        )
                    },
                    enabled = !isMutating,
                    modifier = Modifier.testTag("save_app_policy_button")
                ) {
                    Text(if (isMutating) "Saving…" else "Apply Policy")
                }
            } else {
                Button(onClick = onDismiss) { Text("Understood") }
            }
        },
        dismissButton = {
            if (!isProtected) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun ParentSchedulesTab(
    device: ChildDevice?,
    schedules: List<ScheduleRule>,
    installedApps: List<AppInventoryItem>,
    isMutating: Boolean,
    onAddChild: () -> Unit,
    onUpdateDeviceLimits: (ChildDevice, Long, Long, Long, Int) -> Unit,
    onSaveSchedule: (
        device: ChildDevice,
        scheduleId: String?,
        scheduleName: String,
        selectedDays: List<Int>,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        targetPackages: List<String>,
        restrictionType: ScheduleType,
        enabled: Boolean,
        specificDate: String?,
    ) -> Unit,
    onDeleteSchedule: (ChildDevice, String) -> Unit,
) {
    if (device == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyIllustrationCard(
                title = "No Child Device Selected",
                subtitle = "Pair a child device to configure Bedtime, School Hours, Homework schedules, and total daily screen-time allowances.",
                actionLabel = "Pair Child Device",
                onAction = onAddChild,
                actionTag = "schedules_empty_pair_button"
            )
        }
        return
    }

    var weekdayLimit by remember(device.deviceId, device.dailyDeviceLimitMinutes) {
        mutableFloatStateOf(device.dailyDeviceLimitMinutes.toFloat())
    }
    var weekendLimit by remember(device.deviceId, device.weekendDeviceLimitMinutes) {
        mutableFloatStateOf(device.weekendDeviceLimitMinutes.toFloat())
    }
    var weeklyLimit by remember(device.deviceId, device.weeklyDeviceLimitMinutes) {
        mutableFloatStateOf(device.weeklyDeviceLimitMinutes.toFloat())
    }
    var resetHour by remember(device.deviceId, device.resetHour) {
        mutableIntStateOf(device.resetHour)
    }

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<ScheduleRule?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Total Device Screen-Time Controls Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Total Device Screen-Time Limits",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Applies across all non-essential apps on ${device.childName}'s phone and resets automatically each day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Weekday Daily Limit", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (weekdayLimit < 1f) "Unlimited" else TimeFormatting.formatMinutes(weekdayLimit.roundToInt()),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = weekdayLimit,
                        onValueChange = { weekdayLimit = (it / 15f).roundToInt() * 15f },
                        valueRange = 0f..600f
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Weekend Daily Limit", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (weekendLimit < 1f) "Unlimited" else TimeFormatting.formatMinutes(weekendLimit.roundToInt()),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = weekendLimit,
                        onValueChange = { weekendLimit = (it / 15f).roundToInt() * 15f },
                        valueRange = 0f..720f
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Weekly Allowance Cap", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (weeklyLimit < 1f) "Unlimited" else TimeFormatting.formatMinutes(weeklyLimit.roundToInt()),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = weeklyLimit,
                        onValueChange = { weeklyLimit = (it / 30f).roundToInt() * 30f },
                        valueRange = 0f..3600f
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Daily Quota Reset Hour", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = TimeFormatting.formatMinuteOfDay(resetHour * 60),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Slider(
                        value = resetHour.toFloat(),
                        onValueChange = { resetHour = it.roundToInt().coerceIn(0, 23) },
                        valueRange = 0f..23f
                    )

                    Button(
                        onClick = {
                            onUpdateDeviceLimits(
                                device,
                                weekdayLimit.roundToInt().toLong(),
                                weekendLimit.roundToInt().toLong(),
                                weeklyLimit.roundToInt().toLong(),
                                resetHour,
                            )
                        },
                        enabled = !isMutating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_device_limits_button")
                    ) {
                        Text("Save Screen-Time Allowances")
                    }
                }
            }
        }

        // Offline Schedules Section Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Offline-Enforced Schedules", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Synced to child's Room DB & AlarmManager — keeps working without internet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.height(48.dp).testTag("create_schedule_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        if (schedules.isEmpty()) {
            item {
                EmptyIllustrationCard(
                    title = "No Schedules Configured",
                    subtitle = "Create Bedtime, School Hours, or Homework schedules so distractions are paused automatically — even offline.",
                    actionLabel = "Create First Schedule",
                    onAction = { showCreateDialog = true },
                    actionTag = "empty_create_schedule_button"
                )
            }
        } else {
            items(schedules, key = { it.id }) { rule ->
                ScheduleRuleCard(
                    rule = rule,
                    onToggleEnabled = { enabled ->
                        onSaveSchedule(
                            device,
                            rule.id,
                            rule.scheduleName,
                            rule.selectedDays,
                            rule.startTimeMinutes,
                            rule.endTimeMinutes,
                            rule.targetPackages,
                            ScheduleType.fromRaw(rule.restrictionType),
                            enabled,
                            rule.specificDate,
                        )
                    },
                    onEdit = { editingSchedule = rule },
                    onDelete = { onDeleteSchedule(device, rule.id) }
                )
            }
        }
    }

    if (showCreateDialog || editingSchedule != null) {
        ScheduleEditorDialog(
            existing = editingSchedule,
            installedApps = installedApps.filter { !it.protectedApp },
            isMutating = isMutating,
            onSave = { name, days, startMin, endMin, targetPkgs, type, specificDate ->
                onSaveSchedule(
                    device,
                    editingSchedule?.id,
                    name,
                    days,
                    startMin,
                    endMin,
                    targetPkgs,
                    type,
                    editingSchedule?.enabled ?: true,
                    specificDate,
                )
                showCreateDialog = false
                editingSchedule = null
            },
            onDismiss = {
                showCreateDialog = false
                editingSchedule = null
            }
        )
    }
}

@Composable
private fun ScheduleRuleCard(
    rule: ScheduleRule,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val type = ScheduleType.fromRaw(rule.restrictionType)
    val crossesMidnight = rule.startTimeMinutes > rule.endTimeMinutes

    Card(
        modifier = Modifier.fillMaxWidth().testTag("schedule_card_${rule.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (type == ScheduleType.BEDTIME) Icons.Rounded.Bedtime else Icons.Rounded.School,
                    contentDescription = null,
                    tint = if (rule.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = rule.scheduleName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${TimeFormatting.formatMinuteOfDay(rule.startTimeMinutes)} – ${TimeFormatting.formatMinuteOfDay(rule.endTimeMinutes)}" +
                            if (crossesMidnight) " (overnight)" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (!rule.specificDate.isNullOrBlank()) "Date: ${rule.specificDate}" else TimeFormatting.formatDaysSummary(rule.selectedDays),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (rule.targetPackages.isEmpty()) "Scope: All non-essential apps" else "Scope: ${rule.targetPackages.size} selected app(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit schedule")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = "Delete schedule",
                            tint = KidGuardThemeExtras.statusColors.restricted
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorDialog(
    existing: ScheduleRule?,
    installedApps: List<AppInventoryItem>,
    isMutating: Boolean,
    onSave: (
        name: String,
        days: List<Int>,
        startMin: Int,
        endMin: Int,
        targetPackages: List<String>,
        type: ScheduleType,
        specificDate: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedType by remember {
        mutableStateOf(ScheduleType.fromRaw(existing?.restrictionType ?: ScheduleType.BEDTIME.name))
    }
    var name by remember { mutableStateOf(existing?.scheduleName ?: "Bedtime") }
    var days by remember { mutableStateOf(existing?.selectedDays?.takeIf { it.isNotEmpty() } ?: listOf(1, 2, 3, 4, 5, 6, 7)) }
    var startHour by remember { mutableIntStateOf((existing?.startTimeMinutes ?: (21 * 60)) / 60) }
    var endHour by remember { mutableIntStateOf((existing?.endTimeMinutes ?: (7 * 60)) / 60) }
    var specificDate by remember { mutableStateOf(existing?.specificDate.orEmpty()) }
    var selectedPackages by remember { mutableStateOf(existing?.targetPackages?.toSet() ?: emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Create Schedule" else "Edit Schedule") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Schedule Preset", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ScheduleType.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedType == preset,
                            onClick = {
                                selectedType = preset
                                if (existing == null) {
                                    name = preset.label
                                    when (preset) {
                                        ScheduleType.BEDTIME -> {
                                            startHour = 21
                                            endHour = 7
                                            days = listOf(1, 2, 3, 4, 5, 6, 7)
                                        }
                                        ScheduleType.SCHOOL_TIME -> {
                                            startHour = 8
                                            endHour = 15
                                            days = listOf(1, 2, 3, 4, 5)
                                        }
                                        ScheduleType.HOMEWORK -> {
                                            startHour = 16
                                            endHour = 18
                                            days = listOf(1, 2, 3, 4, 5)
                                        }
                                        ScheduleType.FAMILY_TIME -> {
                                            startHour = 18
                                            endHour = 20
                                            days = listOf(1, 2, 3, 4, 5, 6, 7)
                                        }
                                        ScheduleType.CUSTOM -> Unit
                                    }
                                }
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("Schedule Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("schedule_name_input")
                )

                Text("Active Days", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (1..7).forEach { day ->
                        val active = day in days
                        FilterChip(
                            selected = active,
                            onClick = {
                                days = if (active && days.size > 1) days - day else (days + day).distinct().sorted()
                            },
                            label = { Text(TimeFormatting.dayLabel(day)) }
                        )
                    }
                }

                Column {
                    Text(
                        text = "Start: ${TimeFormatting.formatMinuteOfDay(startHour * 60)}",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = startHour.toFloat(),
                        onValueChange = { startHour = it.roundToInt().coerceIn(0, 23) },
                        valueRange = 0f..23f
                    )
                    Text(
                        text = "End: ${TimeFormatting.formatMinuteOfDay(endHour * 60)}" +
                            if (startHour > endHour) " (crosses midnight)" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = endHour.toFloat(),
                        onValueChange = { endHour = it.roundToInt().coerceIn(0, 23) },
                        valueRange = 0f..23f
                    )
                }

                OutlinedTextField(
                    value = specificDate,
                    onValueChange = { if (it.length <= 10) specificDate = it },
                    label = { Text("Specific Date Override (optional)") },
                    placeholder = { Text("YYYY-MM-DD (e.g. 2026-12-25)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (installedApps.isNotEmpty()) {
                    Text(
                        text = if (selectedPackages.isEmpty()) "Applies to: All non-essential apps" else "Applies to: ${selectedPackages.size} selected app(s)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        installedApps.take(12).forEach { app ->
                            val picked = app.packageName in selectedPackages
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    selectedPackages = if (picked) selectedPackages - app.packageName
                                    else selectedPackages + app.packageName
                                },
                                label = { Text(app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanDate = specificDate.trim().takeIf { it.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) }
                    onSave(
                        name.trim().ifBlank { selectedType.label },
                        days,
                        startHour * 60,
                        endHour * 60,
                        selectedPackages.toList(),
                        selectedType,
                        cleanDate,
                    )
                },
                enabled = !isMutating,
                modifier = Modifier.testTag("save_schedule_dialog_button")
            ) {
                Text(if (isMutating) "Saving…" else "Save Schedule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
