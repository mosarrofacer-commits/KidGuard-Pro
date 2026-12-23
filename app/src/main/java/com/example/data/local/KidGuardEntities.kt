package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "installed_apps")
data class InstalledAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val category: String,
    val installed: Boolean,
    val systemApp: Boolean,
    val protectedApp: Boolean,
    val todayUsageMillis: Long = 0L,
    val weekUsageMillis: Long = 0L,
    val launchCountToday: Long = 0L,
    val lastUpdatedMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "app_usage", primaryKeys = ["packageName", "date"])
data class AppUsageEntity(
    val packageName: String,
    val date: String,
    val appName: String,
    val category: String,
    val usageMillis: Long,
    val launchCount: Long = 0L,
    val restrictionHits: Long = 0L,
    val lastUpdatedMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "app_policies")
data class AppPolicyEntity(
    @PrimaryKey val packageName: String,
    val policyId: String,
    val appName: String,
    val restrictionType: String,
    val dailyLimitMillis: Long,
    val weeklyLimitMillis: Long,
    val allowedDaysCsv: String,
    val allowedWindowStartMin: Int,
    val allowedWindowEndMin: Int,
    val blocked: Boolean,
    val alwaysAllowed: Boolean,
    val resetTime: String,
    val bonusTimeMillis: Long,
    val bonusExpiresAtMillis: Long,
    val tempUnlockUntilMillis: Long,
    val policyVersion: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey val scheduleId: String,
    val scheduleName: String,
    val selectedDaysCsv: String,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val targetPackagesCsv: String,
    val restrictionType: String,
    val enabled: Boolean,
    val timeZone: String,
    val specificDate: String?,
    val updatedAtMillis: Long,
)

@Entity(tableName = "remote_commands")
data class RemoteCommandEntity(
    @PrimaryKey val commandId: String,
    val parentUid: String,
    val deviceId: String,
    val commandType: String,
    val packageName: String,
    val payload: String,
    val idempotencyKey: String,
    val policyVersion: Long,
    val issuedAtMillis: Long,
    val expiresAtMillis: Long,
    val status: String,
    val appliedAtMillis: Long?,
    val errorMessage: String?,
)

@Entity(tableName = "device_config")
data class DeviceConfigEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String,
    val parentUid: String,
    val parentName: String,
    val childUid: String,
    val childName: String,
    val enrollmentStatus: String,
    val deviceOwnerMode: Boolean,
    val deviceLocked: Boolean,
    val deviceLockReason: String,
    val deviceUnlockAtMillis: Long,
    val dailyDeviceLimitMinutes: Long,
    val weekendDeviceLimitMinutes: Long,
    val weeklyDeviceLimitMinutes: Long,
    val resetHour: Int,
    val bonusDeviceMinutesToday: Long,
    val policyVersion: Long,
    val parentPinSalt: String,
    val parentPinHash: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "time_requests")
data class TimeRequestEntity(
    @PrimaryKey val requestId: String,
    val deviceId: String,
    val packageName: String,
    val appName: String,
    val requestedMinutes: Int,
    val reason: String,
    val status: String,
    val approvedMinutes: Int,
    val createdAtMillis: Long,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    val lastPolicySyncMillis: Long = 0L,
    val lastUsageSyncMillis: Long = 0L,
    val lastInventorySyncMillis: Long = 0L,
    val lastHeartbeatMillis: Long = 0L,
    val lastKnownPolicyVersion: Long = 0L,
    val pendingOfflineEvents: Int = 0,
    val lastSyncError: String? = null,
)
