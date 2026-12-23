package com.example.feature.child

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.KidGuardApplication
import com.example.core.domain.DeviceRole
import com.example.core.domain.PairingSession
import com.example.core.security.PinSecurity
import com.example.data.local.AppPolicyEntity
import com.example.data.local.AppUsageEntity
import com.example.data.local.DeviceConfigEntity
import com.example.data.local.InstalledAppEntity
import com.example.data.local.LocalDevicePreferences
import com.example.data.local.ScheduleEntity
import com.example.data.local.SyncStateEntity
import com.example.data.local.TimeRequestEntity
import com.example.services.appmonitor.ChildPermissionHealth
import com.example.services.restriction.RestrictionActivity
import com.example.services.scheduling.ScheduleAlarmCoordinator
import com.example.services.sync.KidGuardSupervisionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChildDashboardUiState(
    val prefs: LocalDevicePreferences = LocalDevicePreferences(),
    val deviceConfig: DeviceConfigEntity? = null,
    val installedApps: List<InstalledAppEntity> = emptyList(),
    val policies: List<AppPolicyEntity> = emptyList(),
    val schedules: List<ScheduleEntity> = emptyList(),
    val timeRequests: List<TimeRequestEntity> = emptyList(),
    val syncState: SyncStateEntity? = null,
    val todayTotalScreenMillis: Long = 0L,
)

class ChildDeviceViewModel(
    private val app: KidGuardApplication,
    private val childUid: String,
) : ViewModel() {

    private val dao = app.database.dao()
    private val repo = app.firestoreRepository
    private val prefsStore = app.preferencesStore
    private val usageManager = app.usageManager
    private val managedController = app.managedDeviceController

    private val _permissionHealth = MutableStateFlow(readPermissionHealth())
    val permissionHealth: StateFlow<ChildPermissionHealth> = _permissionHealth.asStateFlow()

    private val _pendingSession = MutableStateFlow<PairingSession?>(null)
    val pendingSession: StateFlow<PairingSession?> = _pendingSession.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _todayUsageMillis = MutableStateFlow(0L)

    val uiState: StateFlow<ChildDashboardUiState> = combine(
        prefsStore.preferencesFlow,
        dao.observeDeviceConfig(),
        dao.observeInstalledApps(),
        dao.observeAppPolicies(),
        dao.observeSchedules(),
    ) { prefs, config, apps, policies, schedules ->
        ChildDashboardUiState(
            prefs = prefs,
            deviceConfig = config,
            installedApps = apps,
            policies = policies,
            schedules = schedules,
        )
    }.combine(
        combine(
            dao.observeTimeRequests(),
            dao.observeSyncState(),
            _todayUsageMillis,
        ) { reqs, sync, todayMs -> Triple(reqs, sync, todayMs) }
    ) { base, (reqs, sync, todayMs) ->
        base.copy(
            timeRequests = reqs,
            syncState = sync,
            todayTotalScreenMillis = todayMs,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ChildDashboardUiState(),
    )

    init {
        refreshHealthAndLocalUsage()
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun clearPendingSession() {
        _pendingSession.value = null
    }

    fun refreshHealthAndLocalUsage() {
        _permissionHealth.value = readPermissionHealth()
        viewModelScope.launch(Dispatchers.IO) {
            _todayUsageMillis.value = usageManager.getTodayTotalScreenTimeMillis()
            val prefs = prefsStore.preferencesFlow.first()
            if (prefs.role == DeviceRole.CHILD && prefs.enrolledParentUid.isNotBlank()) {
                startSupervisionServices()
            }
        }
    }

    fun setAccessibilityDisclosureAccepted() {
        viewModelScope.launch {
            prefsStore.setAccessibilityConsent(true)
        }
    }

    fun lookupPairingCode(rawCode: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repo.lookupPairingSession(rawCode)
            _isBusy.value = false
            result.fold(
                onSuccess = { session ->
                    _pendingSession.value = session
                    _bannerMessage.value = "Verified Parent: ${session.parentName}. Review permissions to enroll."
                },
                onFailure = { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Invalid or expired pairing code."
                }
            )
        }
    }

    fun completeEnrollment(deviceName: String) {
        val session = _pendingSession.value ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val health = readPermissionHealth()
            _permissionHealth.value = health
            val deviceId = prefsStore.getOrCreateLocalDeviceId()
            val battery = usageManager.getBatteryPercentage()

            val result = repo.completeChildEnrollment(
                session = session,
                deviceId = deviceId,
                deviceName = deviceName,
                deviceOwnerMode = health.deviceOwnerActive,
                accessibilityEnabled = health.accessibilityEnabled,
                usageAccessEnabled = health.usageAccessGranted,
                batteryLevel = battery,
            )

            result.fold(
                onSuccess = { childDevice ->
                    prefsStore.saveChildEnrollment(
                        deviceId = deviceId,
                        parentUid = session.parentUid,
                        parentName = session.parentName,
                        childName = session.childLabel,
                        pinSalt = session.pinSalt,
                        pinHash = session.pinHash,
                    )
                    dao.upsertDeviceConfig(
                        DeviceConfigEntity(
                            deviceId = childDevice.deviceId,
                            parentUid = childDevice.parentUid,
                            parentName = session.parentName,
                            childUid = childUid,
                            childName = childDevice.childName,
                            enrollmentStatus = childDevice.enrollmentStatus,
                            deviceOwnerMode = health.deviceOwnerActive,
                            deviceLocked = childDevice.deviceLocked,
                            deviceLockReason = childDevice.deviceLockReason.orEmpty(),
                            deviceUnlockAtMillis = childDevice.deviceUnlockAtMillis ?: 0L,
                            dailyDeviceLimitMinutes = childDevice.dailyDeviceLimitMinutes,
                            weekendDeviceLimitMinutes = childDevice.weekendDeviceLimitMinutes,
                            weeklyDeviceLimitMinutes = childDevice.weeklyDeviceLimitMinutes,
                            resetHour = childDevice.resetHour,
                            bonusDeviceMinutesToday = childDevice.bonusDeviceMinutesToday,
                            policyVersion = childDevice.policyVersion,
                            parentPinSalt = session.pinSalt,
                            parentPinHash = session.pinHash,
                            updatedAtMillis = System.currentTimeMillis(),
                        )
                    )
                    _pendingSession.value = null
                    startSupervisionServices()
                    syncNowInternal(deviceId, session.parentUid)
                    _bannerMessage.value = "Enrolled under ${session.parentName}. Supervision is active."
                },
                onFailure = { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Enrollment failed. Please verify the pairing code."
                }
            )
            _isBusy.value = false
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _isBusy.value = true
            _permissionHealth.value = readPermissionHealth()
            val prefs = prefsStore.preferencesFlow.first()
            if (prefs.localDeviceId.isNotBlank() && prefs.enrolledParentUid.isNotBlank()) {
                syncNowInternal(prefs.localDeviceId, prefs.enrolledParentUid)
                _bannerMessage.value = "Synced apps, usage, and family policies."
            }
            _isBusy.value = false
        }
    }

    private suspend fun syncNowInternal(deviceId: String, parentUid: String) = withContext(Dispatchers.IO) {
        try {
            val inventory = usageManager.collectInstalledAppInventory(deviceId, parentUid, childUid)
            val dailyBuckets = usageManager.collectDailyUsageBuckets(deviceId, parentUid, childUid, days = 7)
            val todayTotal = usageManager.getTodayTotalScreenTimeMillis()
            val battery = usageManager.getBatteryPercentage()
            val health = readPermissionHealth()
            _permissionHealth.value = health
            _todayUsageMillis.value = todayTotal

            val now = System.currentTimeMillis()
            dao.upsertInstalledApps(
                inventory.map {
                    InstalledAppEntity(
                        packageName = it.packageName,
                        appName = it.appName,
                        category = it.category,
                        installed = it.installed,
                        systemApp = it.systemApp,
                        protectedApp = it.protectedApp,
                        todayUsageMillis = it.todayUsageMillis,
                        weekUsageMillis = it.weekUsageMillis,
                        launchCountToday = it.launchCountToday,
                        lastUpdatedMillis = now,
                    )
                }
            )
            if (dailyBuckets.isNotEmpty()) {
                dao.upsertUsageRecords(
                    dailyBuckets.map {
                        AppUsageEntity(
                            packageName = it.packageName,
                            date = it.date,
                            appName = it.appName,
                            category = it.category,
                            usageMillis = it.usageMillis,
                            launchCount = it.launchCount,
                            restrictionHits = it.restrictionHits,
                            lastUpdatedMillis = now,
                        )
                    }
                )
            }

            repo.pushChildHeartbeat(
                deviceId = deviceId,
                deviceOwnerMode = health.deviceOwnerActive,
                batteryLevel = battery,
                todayScreenTimeMillis = todayTotal,
                accessibilityEnabled = health.accessibilityEnabled,
                usageAccessEnabled = health.usageAccessGranted,
            )
            if (inventory.isNotEmpty()) {
                repo.uploadAppInventoryBatch(deviceId, parentUid, inventory)
            }
            if (dailyBuckets.isNotEmpty()) {
                repo.uploadDailyUsageBatch(deviceId, parentUid, dailyBuckets)
            }

            val prev = dao.getSyncStateOnce() ?: SyncStateEntity()
            dao.upsertSyncState(
                prev.copy(
                    lastUsageSyncMillis = now,
                    lastInventorySyncMillis = now,
                    lastHeartbeatMillis = now,
                    lastSyncError = null,
                )
            )
            ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(app)
        } catch (e: Exception) {
            val prev = dao.getSyncStateOnce() ?: SyncStateEntity()
            dao.upsertSyncState(prev.copy(lastSyncError = e.localizedMessage ?: "Offline mode active"))
        }
    }

    fun submitBonusTimeRequest(
        packageName: String,
        appName: String,
        requestedMinutes: Int,
        reason: String,
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val prefs = prefsStore.preferencesFlow.first()
            if (prefs.localDeviceId.isBlank() || prefs.enrolledParentUid.isBlank()) {
                _bannerMessage.value = "Device is not paired with a parent yet."
                _isBusy.value = false
                return@launch
            }
            val currentUsage = if (packageName.isNotBlank()) {
                usageManager.getTodayUsageForPackage(packageName)
            } else {
                usageManager.getTodayTotalScreenTimeMillis()
            }
            val res = repo.submitTimeRequest(
                deviceId = prefs.localDeviceId,
                parentUid = prefs.enrolledParentUid,
                packageName = packageName,
                appName = appName,
                requestedMinutes = requestedMinutes,
                currentUsageMillis = currentUsage,
                reason = reason,
            )
            _isBusy.value = false
            _bannerMessage.value = res.fold(
                onSuccess = { "Sent +${requestedMinutes}m request for $appName to ${prefs.enrolledParentName}." },
                onFailure = { it.localizedMessage ?: "Could not send request. Check internet connection." }
            )
        }
    }

    fun verifyParentPin(pin: String): Boolean {
        val state = uiState.value
        val salt = state.deviceConfig?.parentPinSalt?.ifBlank { state.prefs.parentPinSalt }.orEmpty()
        val hash = state.deviceConfig?.parentPinHash?.ifBlank { state.prefs.parentPinHash }.orEmpty()
        return PinSecurity.verifyPin(pin, salt, hash)
    }

    fun unenrollDeviceAndSwitchRole(onDone: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            app.stopService(Intent(app, KidGuardSupervisionService::class.java))
            ScheduleAlarmCoordinator.cancelPeriodicHeartbeat(app)
            dao.clearDeviceConfig()
            dao.clearPolicies()
            dao.clearSchedules()
            prefsStore.clearChildEnrollment()
            _isBusy.value = false
            onDone()
        }
    }

    fun launchRestrictionPreview(appName: String, packageName: String) {
        val intent = Intent(app, RestrictionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(RestrictionActivity.EXTRA_PACKAGE_NAME, packageName)
            putExtra(RestrictionActivity.EXTRA_APP_NAME, appName)
            putExtra(RestrictionActivity.EXTRA_REASON_TITLE, "Restricted Under Family Plan")
            putExtra(RestrictionActivity.EXTRA_REASON_DETAIL, "This is the transparent KidGuard Pro restriction screen shown when a blocked app or schedule triggers.")
            putExtra(RestrictionActivity.EXTRA_USAGE_MILLIS, _todayUsageMillis.value)
            putExtra(RestrictionActivity.EXTRA_LIMIT_MILLIS, (uiState.value.deviceConfig?.dailyDeviceLimitMinutes ?: 180L) * 60_000L)
            putExtra(RestrictionActivity.EXTRA_NEXT_AVAILABLE, "Request extra time or wait for schedule end")
        }
        app.startActivity(intent)
    }

    private fun startSupervisionServices() {
        ScheduleAlarmCoordinator.enqueuePeriodicHeartbeat(app)
        try {
            val svc = Intent(app, KidGuardSupervisionService::class.java)
            ContextCompat.startForegroundService(app, svc)
        } catch (_: Exception) {
            // Will retry when app is foregrounded
        }
    }

    private fun readPermissionHealth(): ChildPermissionHealth {
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return ChildPermissionHealth(
            usageAccessGranted = usageManager.hasUsageStatsPermission(),
            accessibilityEnabled = usageManager.isAccessibilityServiceEnabled(),
            notificationsGranted = notifGranted,
            batteryOptimizationIgnored = usageManager.isBatteryOptimizationIgnored(),
            deviceOwnerActive = managedController.isDeviceOwner(),
        )
    }
}
