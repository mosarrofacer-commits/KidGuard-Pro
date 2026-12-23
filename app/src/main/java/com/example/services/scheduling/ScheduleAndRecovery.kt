package com.example.services.scheduling

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.KidGuardApplication
import com.example.core.common.TimeFormatting
import com.example.core.domain.DeviceRole
import com.example.core.domain.ScheduleEvaluationInput
import com.example.core.domain.ScheduleEvaluator
import com.example.core.domain.ScheduleType
import com.example.data.local.AppUsageEntity
import com.example.data.local.InstalledAppEntity
import com.example.data.local.SyncStateEntity
import com.example.services.notifications.KidGuardNotificationHelper
import com.example.services.sync.KidGuardSupervisionService
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object ScheduleAlarmCoordinator {
    private const val TAG = "ScheduleAlarmCoord"
    private const val REQUEST_CODE_BOUNDARY = 4401
    private const val HEARTBEAT_WORK_NAME = "kidguard_child_heartbeat_sync"

    suspend fun rescheduleNextBoundaryAlarm(context: Context) {
        val app = context.applicationContext as KidGuardApplication
        val schedules = app.database.dao().getSchedulesOnce().map { entity ->
            ScheduleEvaluationInput(
                scheduleId = entity.scheduleId,
                scheduleName = entity.scheduleName,
                selectedDays = entity.selectedDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() },
                startTimeMinutes = entity.startTimeMinutes,
                endTimeMinutes = entity.endTimeMinutes,
                targetPackages = entity.targetPackagesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                restrictionType = ScheduleType.fromRaw(entity.restrictionType),
                enabled = entity.enabled,
                timeZoneId = entity.timeZone,
                specificDate = entity.specificDate,
            )
        }
        val nextBoundary = ScheduleEvaluator.computeNextBoundaryMillis(schedules, System.currentTimeMillis())
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_BOUNDARY,
            Intent(context, ScheduleAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        alarmManager.cancel(pi)
        if (nextBoundary == null) return

        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundary, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundary, pi)
            }
            Log.d(TAG, "Scheduled next policy boundary alarm at $nextBoundary (exact=$canExact)")
        } catch (e: SecurityException) {
            Log.w(TAG, "Falling back to inexact schedule alarm", e)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextBoundary, pi)
        }
    }

    fun enqueuePeriodicHeartbeat(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<ChildHeartbeatWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            HEARTBEAT_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelPeriodicHeartbeat(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(HEARTBEAT_WORK_NAME)
    }
}

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as KidGuardApplication
                val schedules = app.database.dao().getSchedulesOnce().map { entity ->
                    ScheduleEvaluationInput(
                        scheduleId = entity.scheduleId,
                        scheduleName = entity.scheduleName,
                        selectedDays = entity.selectedDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() },
                        startTimeMinutes = entity.startTimeMinutes,
                        endTimeMinutes = entity.endTimeMinutes,
                        targetPackages = entity.targetPackagesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        restrictionType = ScheduleType.fromRaw(entity.restrictionType),
                        enabled = entity.enabled,
                        timeZoneId = entity.timeZone,
                        specificDate = entity.specificDate,
                    )
                }
                val active = ScheduleEvaluator.findActiveSchedule(schedules, System.currentTimeMillis())
                if (active != null) {
                    KidGuardNotificationHelper.postAlertNotification(
                        context = context,
                        notificationId = 2040,
                        title = "${active.scheduleName} Started",
                        message = "${active.restrictionType.label} schedule is now active until ${TimeFormatting.formatMinuteOfDay(active.endTimeMinutes)}."
                    )
                }
                ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class KidGuardBootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as KidGuardApplication
                val prefs = app.preferencesStore.preferencesFlow.first()
                if (prefs.role == DeviceRole.CHILD && prefs.enrolledParentUid.isNotBlank()) {
                    Log.i("BootRecovery", "Recovering KidGuard Pro supervision after $action")
                    ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(context)
                    ScheduleAlarmCoordinator.enqueuePeriodicHeartbeat(context)
                    try {
                        val svcIntent = Intent(context, KidGuardSupervisionService::class.java)
                        ContextCompat.startForegroundService(context, svcIntent)
                    } catch (e: Exception) {
                        Log.w("BootRecovery", "Deferred foreground start after $action: ${e.message}")
                    }
                    if (!app.usageManager.isAccessibilityServiceEnabled()) {
                        KidGuardNotificationHelper.postAlertNotification(
                            context = context,
                            notificationId = 2050,
                            title = "KidGuard Supervision Needs Attention",
                            message = "Open KidGuard Pro to verify Accessibility supervision is active after device restart."
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class ChildHeartbeatWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as KidGuardApplication
        val prefs = app.preferencesStore.preferencesFlow.first()
        if (prefs.role != DeviceRole.CHILD || prefs.localDeviceId.isBlank() || prefs.enrolledParentUid.isBlank()) {
            return Result.success()
        }
        val uid = Firebase.auth.currentUser?.uid ?: return Result.retry()
        val deviceId = prefs.localDeviceId
        val parentUid = prefs.enrolledParentUid

        return try {
            val inventory = app.usageManager.collectInstalledAppInventory(deviceId, parentUid, uid)
            val dailyBuckets = app.usageManager.collectDailyUsageBuckets(deviceId, parentUid, uid, days = 7)
            val todayTotal = app.usageManager.getTodayTotalScreenTimeMillis()
            val battery = app.usageManager.getBatteryPercentage()
            val accessibilityOn = app.usageManager.isAccessibilityServiceEnabled()
            val usageOn = app.usageManager.hasUsageStatsPermission()
            val deviceOwner = app.managedDeviceController.isDeviceOwner()

            val now = System.currentTimeMillis()
            // Persist locally into Room first (offline-first)
            app.database.dao().upsertInstalledApps(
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
                app.database.dao().upsertUsageRecords(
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

            // Upload to Firestore
            app.firestoreRepository.pushChildHeartbeat(
                deviceId = deviceId,
                deviceOwnerMode = deviceOwner,
                batteryLevel = battery,
                todayScreenTimeMillis = todayTotal,
                accessibilityEnabled = accessibilityOn,
                usageAccessEnabled = usageOn,
            )
            if (inventory.isNotEmpty()) {
                app.firestoreRepository.uploadAppInventoryBatch(deviceId, parentUid, inventory)
            }
            if (dailyBuckets.isNotEmpty()) {
                app.firestoreRepository.uploadDailyUsageBatch(deviceId, parentUid, dailyBuckets)
            }

            val prevSync = app.database.dao().getSyncStateOnce() ?: SyncStateEntity()
            app.database.dao().upsertSyncState(
                prevSync.copy(
                    lastUsageSyncMillis = now,
                    lastInventorySyncMillis = now,
                    lastHeartbeatMillis = now,
                    lastSyncError = null,
                )
            )
            ScheduleAlarmCoordinator.rescheduleNextBoundaryAlarm(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Log.w("ChildHeartbeatWorker", "Heartbeat sync failed", e)
            Result.retry()
        }
    }
}
