package com.example.services.sync

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.example.KidGuardApplication
import com.example.core.domain.CommandStatus
import com.example.core.domain.CommandType
import com.example.core.domain.CommandValidationResult
import com.example.core.domain.CommandValidator
import com.example.core.domain.DeviceRole
import com.example.core.domain.RemoteCommand
import com.example.data.local.AppPolicyEntity
import com.example.data.local.DeviceConfigEntity
import com.example.data.local.RemoteCommandEntity
import com.example.data.local.ScheduleEntity
import com.example.data.local.SyncStateEntity
import com.example.data.local.TimeRequestEntity
import com.example.services.notifications.KidGuardNotificationHelper
import com.example.services.restriction.RestrictionActivity
import com.example.services.scheduling.ScheduleAlarmCoordinator
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground dataSync service for Child Mode:
 * - Displays persistent transparent notification indicating parental supervision is active
 * - Syncs Firestore policies, schedules, device config, and remote commands into Room in real time
 * - Validates and executes incoming remote commands across Mode A / Mode B and writes verified acknowledgments
 */
class KidGuardSupervisionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceScope.launch {
            val app = applicationContext as KidGuardApplication
            val prefs = app.preferencesStore.preferencesFlow.first()
            if (prefs.role != DeviceRole.CHILD || prefs.enrolledParentUid.isBlank()) {
                stopSelf()
                return@launch
            }

            val notification = KidGuardNotificationHelper.buildSupervisionForegroundNotification(
                context = this@KidGuardSupervisionService,
                parentName = prefs.enrolledParentName,
                activeModeLabel = app.managedDeviceController.currentEnforcementMode().displayName,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    KidGuardNotificationHelper.NOTIFICATION_ID_SUPERVISION,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(KidGuardNotificationHelper.NOTIFICATION_ID_SUPERVISION, notification)
            }

            startRealtimeSyncIfNeeded(prefs.localDeviceId, prefs.enrolledParentUid, prefs.enrolledParentName)
        }
        return START_STICKY
    }

    private fun startRealtimeSyncIfNeeded(deviceId: String, parentUid: String, parentName: String) {
        if (syncJob?.isActive == true) return
        val uid = Firebase.auth.currentUser?.uid ?: return
        val app = applicationContext as KidGuardApplication
        val repo = app.firestoreRepository
        val dao = app.database.dao()

        syncJob = serviceScope.launch {
            // 1. Observe ChildDevice config
            launch {
                repo.observeChildDeviceById(deviceId)
                    .catch { Log.w("SupervisionSync", "Device listener error: ${it.message}") }
                    .collect { device ->
                        if (device == null) return@collect
                        val now = System.currentTimeMillis()
                        dao.upsertDeviceConfig(
                            DeviceConfigEntity(
                                deviceId = device.deviceId,
                                parentUid = device.parentUid,
                                parentName = parentName,
                                childUid = device.childUid,
                                childName = device.childName,
                                enrollmentStatus = device.enrollmentStatus,
                                deviceOwnerMode = app.managedDeviceController.isDeviceOwner(),
                                deviceLocked = device.deviceLocked,
                                deviceLockReason = device.deviceLockReason.orEmpty(),
                                deviceUnlockAtMillis = device.deviceUnlockAtMillis ?: 0L,
                                dailyDeviceLimitMinutes = device.dailyDeviceLimitMinutes,
                                weekendDeviceLimitMinutes = device.weekendDeviceLimitMinutes,
                                weeklyDeviceLimitMinutes = device.weeklyDeviceLimitMinutes,
                                resetHour = device.resetHour,
                                bonusDeviceMinutesToday = device.bonusDeviceMinutesToday,
                                policyVersion = device.policyVersion,
                                parentPinSalt = device.parentPinSalt,
                                parentPinHash = device.parentPinHash,
                                updatedAtMillis = now,
                            )
                        )
                        if (device.enrollmentStatus == "REVOKED") {
                            app.preferencesStore.clearChildEnrollment()
                            ScheduleAlarmCoordinator.cancelPeriodicHeartbeat(applicationContext)
                            stopSelf()
                        }
                    }
            }

            // 2. Observe Control Policies -> Room + Mode B package suspension sync
            launch {
                repo.observePolicies("childUid", uid, deviceId)
                    .catch { Log.w("SupervisionSync", "Policies listener error: ${it.message}") }
                    .collect { policies ->
                        val now = System.currentTimeMillis()
                        val entities = policies.map { p ->
                            AppPolicyEntity(
                                packageName = p.packageName,
                                policyId = p.id,
                                appName = p.appName,
                                restrictionType = p.restrictionType,
                                dailyLimitMillis = p.dailyLimitMillis,
                                weeklyLimitMillis = p.weeklyLimitMillis,
                                allowedDaysCsv = p.allowedDays.joinToString(","),
                                allowedWindowStartMin = p.allowedWindowStartMin,
                                allowedWindowEndMin = p.allowedWindowEndMin,
                                blocked = p.blocked,
                                alwaysAllowed = p.alwaysAllowed,
                                resetTime = p.resetTime,
                                bonusTimeMillis = p.bonusTimeMillis,
                                bonusExpiresAtMillis = p.bonusExpiresAtMillis,
                                tempUnlockUntilMillis = p.tempUnlockUntilMillis,
                                policyVersion = p.policyVersion,
                                updatedAtMillis = now,
                            )
                        }
                        dao.replaceAllPolicies(entities)
                        val prev = dao.getSyncStateOnce() ?: SyncStateEntity()
                        dao.upsertSyncState(
                            prev.copy(
                                lastPolicySyncMillis = now,
                                lastKnownPolicyVersion = policies.maxOfOrNull { it.policyVersion } ?: prev.lastKnownPolicyVersion,
                                lastSyncError = null,
                            )
                        )
                        // If Device Owner mode is active, synchronize native package suspension
                        if (app.managedDeviceController.isDeviceOwner()) {
                            policies.forEach { p ->
                                val shouldSuspend = p.blocked && !p.alwaysAllowed && p.tempUnlockUntilMillis <= now
                                app.managedDeviceController.setPackageSuspended(p.packageName, shouldSuspend)
                            }
                        }
                    }
            }

            // 3. Observe Schedules -> Room + AlarmManager reschedule
            launch {
                repo.observeSchedules("childUid", uid, deviceId)
                    .catch { Log.w("SupervisionSync", "Schedules listener error: ${it.message}") }
                    .collect { schedules ->
                        val now = System.currentTimeMillis()
                        dao.replaceAllSchedules(
                            schedules.map { s ->
                                ScheduleEntity(
                                    scheduleId = s.id,
                                    scheduleName = s.scheduleName,
                                    selectedDaysCsv = s.selectedDays.joinToString(","),
                                    startTimeMinutes = s.startTimeMinutes,
                                    endTimeMinutes = s.endTimeMinutes,
                                    targetPackagesCsv = s.targetPackages.joinToString(","),
                                    restrictionType = s.restrictionType,
                                    enabled = s.enabled,
                                    timeZone = s.timeZone,
                                    specificDate = s.specificDate,
                                    updatedAtMillis = now,
                                )
                            }
                        )
                        ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(applicationContext)
                    }
            }

            // 4. Observe Time Requests -> Room + Bonus Approval Notification
            launch {
                repo.observeTimeRequests("childUid", uid, deviceId)
                    .catch { Log.w("SupervisionSync", "Time requests listener error: ${it.message}") }
                    .collect { requests ->
                        dao.upsertTimeRequests(
                            requests.map { r ->
                                TimeRequestEntity(
                                    requestId = r.id,
                                    deviceId = r.deviceId,
                                    packageName = r.packageName,
                                    appName = r.appName,
                                    requestedMinutes = r.requestedMinutes,
                                    reason = r.reason,
                                    status = r.status,
                                    approvedMinutes = r.approvedMinutes,
                                    createdAtMillis = (r.createdAt?.seconds ?: 0L) * 1000L,
                                )
                            }
                        )
                    }
            }

            // 5. Observe Remote Commands -> Validate, Execute, Acknowledge
            launch {
                repo.observeRemoteCommands("childUid", uid, deviceId)
                    .catch { Log.w("SupervisionSync", "Commands listener error: ${it.message}") }
                    .collect { commands ->
                        val pending = commands.filter {
                            val st = CommandStatus.fromRaw(it.status)
                            !st.isTerminal
                        }
                        for (cmd in pending) {
                            processRemoteCommand(cmd, parentUid, deviceId)
                        }
                    }
            }
        }
    }

    private suspend fun processRemoteCommand(
        cmd: RemoteCommand,
        expectedParentUid: String,
        expectedDeviceId: String,
    ) {
        val app = applicationContext as KidGuardApplication
        val dao = app.database.dao()
        val repo = app.firestoreRepository
        val now = System.currentTimeMillis()
        val currentVersion = dao.getSyncStateOnce()?.lastKnownPolicyVersion ?: 0L
        val appliedKeys = dao.getAppliedIdempotencyKeys().toSet()

        val validation = CommandValidator.validate(
            command = cmd,
            expectedParentUid = expectedParentUid,
            expectedDeviceId = expectedDeviceId,
            currentPolicyVersion = currentVersion,
            alreadyProcessedKeys = appliedKeys,
            nowMillis = now,
        )

        if (validation is CommandValidationResult.Rejected) {
            repo.acknowledgeCommand(cmd.id, validation.status, validation.reason)
            saveLocalCommand(cmd, validation.status, validation.reason, now)
            return
        }

        val type = CommandType.fromRaw(cmd.commandType)
        var finalStatus = CommandStatus.APPLIED
        var detail: String? = null

        when (type) {
            CommandType.LOCK_APP -> {
                if (app.managedDeviceController.isDeviceOwner() && cmd.packageName.isNotBlank()) {
                    val res = app.managedDeviceController.setPackageSuspended(cmd.packageName, true)
                    if (!res.succeeded) {
                        finalStatus = CommandStatus.FAILED
                    }
                    detail = res.detail
                } else {
                    detail = if (app.usageManager.isAccessibilityServiceEnabled()) {
                        "Enforced via Standard Mode Accessibility Engine."
                    } else {
                        "Policy cached locally; enable Accessibility supervision on child device for active blocking."
                    }
                }
                KidGuardNotificationHelper.postAlertNotification(
                    this, 2101, "App Restricted", cmd.payload.ifBlank { "Parent locked ${cmd.packageName}" }
                )
            }

            CommandType.UNLOCK_APP, CommandType.TEMP_UNLOCK_APP -> {
                if (app.managedDeviceController.isDeviceOwner() && cmd.packageName.isNotBlank()) {
                    val res = app.managedDeviceController.setPackageSuspended(cmd.packageName, false)
                    detail = res.detail
                } else {
                    detail = "App restriction lifted in local policy engine."
                }
            }

            CommandType.LOCK_DEVICE -> {
                val managedRes = app.managedDeviceController.lockDeviceScreenNow()
                detail = managedRes.detail
                // Also display transparent full-screen restriction activity in Standard Mode
                val intent = Intent(this, RestrictionActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(RestrictionActivity.EXTRA_PACKAGE_NAME, "")
                    putExtra(RestrictionActivity.EXTRA_APP_NAME, "This Device")
                    putExtra(RestrictionActivity.EXTRA_REASON_TITLE, "Device Locked by Parent")
                    putExtra(RestrictionActivity.EXTRA_REASON_DETAIL, cmd.payload.ifBlank { "Your parent paused device access." })
                    putExtra(RestrictionActivity.EXTRA_NEXT_AVAILABLE, "Until unlocked by parent")
                }
                try {
                    startActivity(intent)
                } catch (e: Exception) {
                    Log.w("SupervisionSync", "Could not foreground restriction activity from background: ${e.message}")
                }
            }

            CommandType.UNLOCK_DEVICE -> {
                detail = "Remote device lock cleared."
                KidGuardNotificationHelper.postAlertNotification(
                    this, 2102, "Device Unlocked", "Your parent has unlocked this device."
                )
            }

            CommandType.GRANT_BONUS_TIME -> {
                detail = cmd.payload
                KidGuardNotificationHelper.postAlertNotification(
                    this, 2103, "Bonus Time Approved!", cmd.payload.ifBlank { "Your parent approved extra screen time." }
                )
            }

            CommandType.SYNC_POLICY -> {
                ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(applicationContext)
                detail = "Policies and offline alarms synchronized."
            }

            CommandType.REVOKE_DEVICE -> {
                app.preferencesStore.clearChildEnrollment()
                ScheduleAlarmCoordinator.cancelPeriodicHeartbeat(applicationContext)
                detail = "Enrollment revoked and local supervision stopped."
            }
        }

        repo.acknowledgeCommand(cmd.id, finalStatus, detail)
        saveLocalCommand(cmd, finalStatus, detail, now)
    }

    private suspend fun saveLocalCommand(
        cmd: RemoteCommand,
        status: CommandStatus,
        errorMessage: String?,
        nowMillis: Long,
    ) {
        val app = applicationContext as KidGuardApplication
        app.database.dao().upsertCommand(
            RemoteCommandEntity(
                commandId = cmd.id,
                parentUid = cmd.parentUid,
                deviceId = cmd.deviceId,
                commandType = cmd.commandType,
                packageName = cmd.packageName,
                payload = cmd.payload,
                idempotencyKey = cmd.idempotencyKey,
                policyVersion = cmd.policyVersion,
                issuedAtMillis = (cmd.issuedAt?.seconds ?: (nowMillis / 1000L)) * 1000L,
                expiresAtMillis = cmd.expiresAtMillis,
                status = status.name,
                appliedAtMillis = if (status == CommandStatus.APPLIED) nowMillis else null,
                errorMessage = errorMessage,
            )
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        syncJob?.cancel()
        serviceScope.cancel()
    }
}
