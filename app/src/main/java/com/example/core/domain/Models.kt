package com.example.core.domain

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class DeviceRole {
    UNSET, PARENT, CHILD;

    companion object {
        fun fromRaw(raw: String?): DeviceRole =
            entries.firstOrNull { it.name == raw } ?: UNSET
    }
}

enum class EnforcementMode(val displayName: String) {
    STANDARD_CONSUMER("Standard Mode"),
    MANAGED_DEVICE_OWNER("Managed Device Owner");
}

enum class AppCategory(val label: String) {
    SOCIAL_MEDIA("Social Media"),
    VIDEO_ENTERTAINMENT("Video & Entertainment"),
    GAMES("Games"),
    EDUCATION("Education"),
    BROWSERS("Browsers"),
    COMMUNICATION("Communication"),
    PRODUCTIVITY("Productivity"),
    SYSTEM("System Apps"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): AppCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER

        fun classifyPackage(packageName: String, appName: String, isSystem: Boolean): AppCategory {
            val pkg = packageName.lowercase()
            val name = appName.lowercase()
            return when {
                pkg.contains("instagram") || pkg.contains("facebook") || pkg.contains("tiktok") ||
                    pkg.contains("musically") || pkg.contains("snapchat") || pkg.contains("twitter") ||
                    pkg.contains("reddit") || pkg.contains("threads") || pkg.contains("pinterest") -> SOCIAL_MEDIA
                pkg.contains("youtube") || pkg.contains("netflix") || pkg.contains("disney") ||
                    pkg.contains("twitch") || pkg.contains("spotify") || pkg.contains("primevideo") ||
                    pkg.contains("hulu") || name.contains("video") || name.contains("music") -> VIDEO_ENTERTAINMENT
                pkg.contains("roblox") || pkg.contains("minecraft") || pkg.contains("supercell") ||
                    pkg.contains("pubg") || pkg.contains("freefire") || pkg.contains("game") ||
                    pkg.contains("epicgames") || pkg.contains("activision") -> GAMES
                pkg.contains("duolingo") || pkg.contains("khan") || pkg.contains("classroom") ||
                    pkg.contains("quizlet") || pkg.contains("school") || name.contains("learn") ||
                    name.contains("study") -> EDUCATION
                pkg.contains("chrome") || pkg.contains("firefox") || pkg.contains("opera") ||
                    pkg.contains("brave") || pkg.contains("browser") || pkg.contains("edge") -> BROWSERS
                pkg.contains("whatsapp") || pkg.contains("telegram") || pkg.contains("discord") ||
                    pkg.contains("messenger") || pkg.contains("messaging") || pkg.contains("signal") ||
                    pkg.contains("dialer") || pkg.contains("phone") -> COMMUNICATION
                pkg.contains("docs") || pkg.contains("sheets") || pkg.contains("calendar") ||
                    pkg.contains("notes") || pkg.contains("office") || pkg.contains("calculator") ||
                    pkg.contains("drive") -> PRODUCTIVITY
                isSystem -> SYSTEM
                else -> OTHER
            }
        }
    }
}

enum class RestrictionType(val label: String) {
    NONE("Allowed"),
    PERMANENT_BLOCK("Permanent Restriction"),
    TEMPORARY_REMOTE_LOCK("Temporary Remote Lock"),
    SCHEDULED_LOCK("Scheduled Restriction"),
    DAILY_LIMIT("Daily Usage Limit"),
    WEEKLY_LIMIT("Weekly Usage Limit"),
    BEDTIME("Bedtime Restriction"),
    SCHOOL_TIME("School Hours"),
    HOMEWORK("Homework Time"),
    MANUAL_PARENT_LOCK("Locked by Parent"),
    QUOTA_EXCEEDED("Screen-Time Quota Reached");

    companion object {
        fun fromRaw(raw: String?): RestrictionType =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class ScheduleType(val label: String) {
    BEDTIME("Bedtime"),
    SCHOOL_TIME("School Hours"),
    HOMEWORK("Homework"),
    FAMILY_TIME("Family Time"),
    CUSTOM("Custom Schedule");

    companion object {
        fun fromRaw(raw: String?): ScheduleType =
            entries.firstOrNull { it.name == raw } ?: CUSTOM
    }
}

enum class CommandType(val label: String) {
    LOCK_APP("Lock App"),
    UNLOCK_APP("Unlock App"),
    TEMP_UNLOCK_APP("Temporary Unlock"),
    LOCK_DEVICE("Lock Device"),
    UNLOCK_DEVICE("Unlock Device"),
    GRANT_BONUS_TIME("Grant Bonus Time"),
    SYNC_POLICY("Sync Policies"),
    REVOKE_DEVICE("Revoke Device");

    companion object {
        fun fromRaw(raw: String?): CommandType =
            entries.firstOrNull { it.name == raw } ?: SYNC_POLICY
    }
}

enum class CommandStatus(val label: String) {
    PENDING("Pending"),
    DELIVERED("Delivered"),
    RECEIVED("Received"),
    APPLIED("Applied"),
    FAILED("Failed"),
    EXPIRED("Expired"),
    REJECTED("Rejected");

    val isTerminal: Boolean
        get() = this == APPLIED || this == FAILED || this == EXPIRED || this == REJECTED

    companion object {
        fun fromRaw(raw: String?): CommandStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class TimeRequestStatus(val label: String) {
    PENDING("Pending"),
    APPROVED("Approved"),
    REJECTED("Rejected");

    companion object {
        fun fromRaw(raw: String?): TimeRequestStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = DeviceRole.UNSET.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ParentProfile(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val name: String = "",
    val email: String = "",
    val profileImage: String? = null,
    val dailyDeviceLimitMinutes: Int = 180,
    val defaultResetHour: Int = 0,
    val bonusTimeEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val timezoneId: String = "UTC",
    val dataRetentionDays: Int = 90,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PairingSession(
    @DocumentId val id: String = "",
    val code: String = "",
    val parentUid: String = "",
    val parentName: String = "",
    val parentEmail: String = "",
    val childLabel: String = "",
    val pinSalt: String = "",
    val pinHash: String = "",
    val status: String = "ACTIVE",
    val expiresAtMillis: Long = 0L,
    val claimedByChildUid: String? = null,
    val claimedDeviceId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ChildDevice(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val childUid: String = "",
    val parentUid: String = "",
    val pairingCode: String = "",
    val childName: String = "",
    val deviceName: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val appVersion: String = "1.0",
    val fcmToken: String? = null,
    val enrollmentStatus: String = "ACTIVE",
    val deviceOwnerMode: Boolean = false,
    val deviceLocked: Boolean = false,
    val deviceLockReason: String? = null,
    val deviceUnlockAtMillis: Long? = null,
    val dailyDeviceLimitMinutes: Long = 180L,
    val weekendDeviceLimitMinutes: Long = 240L,
    val weeklyDeviceLimitMinutes: Long = 1200L,
    val resetHour: Int = 0,
    val bonusDeviceMinutesToday: Long = 0L,
    val lastSeenMillis: Long = 0L,
    val lastSyncMillis: Long = 0L,
    val todayScreenTimeMillis: Long = 0L,
    val batteryLevel: Int = -1,
    val policyVersion: Long = 1L,
    val accessibilityEnabled: Boolean = false,
    val usageAccessEnabled: Boolean = false,
    val parentPinSalt: String = "",
    val parentPinHash: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AppInventoryItem(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val packageName: String = "",
    val appName: String = "",
    val category: String = AppCategory.OTHER.name,
    val installed: Boolean = true,
    val systemApp: Boolean = false,
    val protectedApp: Boolean = false,
    val todayUsageMillis: Long = 0L,
    val weekUsageMillis: Long = 0L,
    val launchCountToday: Long = 0L,
    @ServerTimestamp val lastUpdated: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AppUsageDaily(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val packageName: String = "",
    val appName: String = "",
    val category: String = AppCategory.OTHER.name,
    val date: String = "",
    val usageMillis: Long = 0L,
    val launchCount: Long = 0L,
    val restrictionHits: Long = 0L,
    @ServerTimestamp val lastUpdated: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class ControlPolicy(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val deviceId: String = "",
    val packageName: String = "",
    val appName: String = "",
    val restrictionType: String = RestrictionType.NONE.name,
    val dailyLimitMillis: Long = 0L,
    val weeklyLimitMillis: Long = 0L,
    val allowedDays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    val allowedWindowStartMin: Int = 0,
    val allowedWindowEndMin: Int = 1439,
    val blocked: Boolean = false,
    val alwaysAllowed: Boolean = false,
    val resetTime: String = "00:00",
    val bonusTimeMillis: Long = 0L,
    val bonusExpiresAtMillis: Long = 0L,
    val tempUnlockUntilMillis: Long = 0L,
    val policyVersion: Long = 1L,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class RemoteCommand(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val deviceId: String = "",
    val commandType: String = CommandType.SYNC_POLICY.name,
    val packageName: String = "",
    val payload: String = "",
    val idempotencyKey: String = "",
    val policyVersion: Long = 1L,
    @ServerTimestamp val issuedAt: Timestamp? = null,
    val expiresAtMillis: Long = 0L,
    val status: String = CommandStatus.PENDING.name,
    @ServerTimestamp val acknowledgedAt: Timestamp? = null,
    @ServerTimestamp val appliedAt: Timestamp? = null,
    val errorMessage: String? = null,
)

@Keep
@IgnoreExtraProperties
data class DeviceActivity(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val activityType: String = "",
    val packageName: String = "",
    val title: String = "",
    val metadata: String = "",
    @ServerTimestamp val timestamp: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class TimeRequest(
    @DocumentId val id: String = "",
    val deviceId: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val packageName: String = "",
    val appName: String = "",
    val requestedMinutes: Int = 15,
    val currentUsageMillis: Long = 0L,
    val reason: String = "",
    val status: String = TimeRequestStatus.PENDING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val approvedAt: Timestamp? = null,
    val approvedMinutes: Int = 0,
    val parentNote: String? = null,
)

@Keep
@IgnoreExtraProperties
data class ScheduleRule(
    @DocumentId val id: String = "",
    val parentUid: String = "",
    val childUid: String = "",
    val deviceId: String = "",
    val scheduleName: String = "",
    val selectedDays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    val startTimeMinutes: Int = 21 * 60,
    val endTimeMinutes: Int = 7 * 60,
    val targetPackages: List<String> = emptyList(),
    val restrictionType: String = ScheduleType.BEDTIME.name,
    val enabled: Boolean = true,
    val timeZone: String = "UTC",
    val specificDate: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)
