package com.example.core.domain

import com.example.core.common.TimeFormatting
import com.example.core.security.EssentialAllowlist
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ScheduleEvaluationInput(
    val scheduleId: String,
    val scheduleName: String,
    val selectedDays: List<Int>, // ISO 1=Mon .. 7=Sun
    val startTimeMinutes: Int,   // 0..1439
    val endTimeMinutes: Int,     // 0..1439
    val targetPackages: List<String>, // empty = all non-essential apps
    val restrictionType: ScheduleType,
    val enabled: Boolean,
    val timeZoneId: String,
    val specificDate: String? = null, // optional YYYY-MM-DD
)

object ScheduleEvaluator {

    /**
     * Evaluates whether a schedule is active at [nowMillis], supporting:
     * - midnight-crossing windows (e.g. 21:00 -> 07:00)
     * - recurring weekday filters
     * - one-time specific calendar date schedules
     * - device timezone or explicit schedule timezone
     */
    fun isScheduleActive(
        schedule: ScheduleEvaluationInput,
        nowMillis: Long,
        packageName: String? = null
    ): Boolean {
        if (!schedule.enabled) return false
        if (packageName != null && schedule.targetPackages.isNotEmpty() && packageName !in schedule.targetPackages) {
            return false
        }

        val tz = resolveTimeZone(schedule.timeZoneId)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }
        val currentMinute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val currentIsoDay = calendarDayToIso(cal.get(Calendar.DAY_OF_WEEK))
        val prevIsoDay = if (currentIsoDay == 1) 7 else currentIsoDay - 1

        val start = schedule.startTimeMinutes.coerceIn(0, 1439)
        val end = schedule.endTimeMinutes.coerceIn(0, 1439)
        val crossesMidnight = start > end

        // Specific one-time date schedule
        if (!schedule.specificDate.isNullOrBlank()) {
            val todayStr = formatIsoDate(nowMillis, tz)
            val yesterdayCal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_YEAR, -1)
            }
            val yesterdayStr = formatIsoDate(yesterdayCal.timeInMillis, tz)
            return if (!crossesMidnight) {
                todayStr == schedule.specificDate && currentMinute in start until end
            } else {
                (todayStr == schedule.specificDate && currentMinute >= start) ||
                    (yesterdayStr == schedule.specificDate && currentMinute < end)
            }
        }

        if (schedule.selectedDays.isEmpty()) return false

        return if (!crossesMidnight) {
            if (start == end) {
                // Full 24h block on selected days
                currentIsoDay in schedule.selectedDays
            } else {
                currentIsoDay in schedule.selectedDays && currentMinute in start until end
            }
        } else {
            // Midnight-crossing schedule: active after `start` on selectedDay, or before `end` if yesterday was selectedDay
            (currentIsoDay in schedule.selectedDays && currentMinute >= start) ||
                (prevIsoDay in schedule.selectedDays && currentMinute < end)
        }
    }

    /**
     * Finds the highest-priority active schedule when multiple schedules overlap.
     * Priority: BEDTIME > SCHOOL_TIME > HOMEWORK > FAMILY_TIME > CUSTOM
     */
    fun findActiveSchedule(
        schedules: List<ScheduleEvaluationInput>,
        nowMillis: Long,
        packageName: String? = null
    ): ScheduleEvaluationInput? {
        return schedules
            .filter { isScheduleActive(it, nowMillis, packageName) }
            .minByOrNull { schedulePriority(it.restrictionType) }
    }

    /**
     * Computes the next boundary timestamp (in millis) across all enabled schedules
     * for AlarmManager exact wakeups.
     */
    fun computeNextBoundaryMillis(
        schedules: List<ScheduleEvaluationInput>,
        nowMillis: Long
    ): Long? {
        val enabled = schedules.filter { it.enabled }
        if (enabled.isEmpty()) return null
        var earliest: Long? = null

        for (schedule in enabled) {
            val tz = resolveTimeZone(schedule.timeZoneId)
            val boundaries = listOf(schedule.startTimeMinutes, schedule.endTimeMinutes).distinct()
            for (dayOffset in 0..7) {
                for (minute in boundaries) {
                    val cal = Calendar.getInstance(tz).apply {
                        timeInMillis = nowMillis
                        add(Calendar.DAY_OF_YEAR, dayOffset)
                        set(Calendar.HOUR_OF_DAY, minute / 60)
                        set(Calendar.MINUTE, minute % 60)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val candidate = cal.timeInMillis
                    if (candidate > nowMillis + 1000L) {
                        if (earliest == null || candidate < earliest) {
                            earliest = candidate
                        }
                    }
                }
            }
        }
        return earliest
    }

    fun nextAvailableLabel(schedule: ScheduleEvaluationInput): String =
        "Available at ${TimeFormatting.formatMinuteOfDay(schedule.endTimeMinutes)}"

    private fun schedulePriority(type: ScheduleType): Int = when (type) {
        ScheduleType.BEDTIME -> 0
        ScheduleType.SCHOOL_TIME -> 1
        ScheduleType.HOMEWORK -> 2
        ScheduleType.FAMILY_TIME -> 3
        ScheduleType.CUSTOM -> 4
    }

    fun calendarDayToIso(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        Calendar.SUNDAY -> 7
        else -> 1
    }

    private fun resolveTimeZone(id: String): TimeZone =
        if (id.isBlank()) TimeZone.getDefault() else TimeZone.getTimeZone(id)

    private fun formatIsoDate(millis: Long, tz: TimeZone): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = tz
        return sdf.format(Date(millis))
    }
}

data class RestrictionDecision(
    val restricted: Boolean,
    val restrictionType: RestrictionType = RestrictionType.NONE,
    val reasonTitle: String = "",
    val reasonDetail: String = "",
    val todayUsageMillis: Long = 0L,
    val limitMillis: Long = 0L,
    val nextAvailableText: String = "",
)

data class DevicePolicySnapshot(
    val deviceLocked: Boolean = false,
    val deviceLockReason: String = "",
    val deviceUnlockAtMillis: Long = 0L,
    val dailyDeviceLimitMillis: Long = 0L,
    val weekendDeviceLimitMillis: Long = 0L,
    val weeklyDeviceLimitMillis: Long = 0L,
    val bonusDeviceMillisToday: Long = 0L,
    val resetHour: Int = 0,
    val todayTotalDeviceUsageMillis: Long = 0L,
    val weekTotalDeviceUsageMillis: Long = 0L,
)

data class AppPolicySnapshot(
    val packageName: String,
    val appName: String,
    val blocked: Boolean = false,
    val alwaysAllowed: Boolean = false,
    val restrictionType: RestrictionType = RestrictionType.NONE,
    val dailyLimitMillis: Long = 0L,
    val weeklyLimitMillis: Long = 0L,
    val allowedDays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    val allowedWindowStartMin: Int = 0,
    val allowedWindowEndMin: Int = 1439,
    val bonusTimeMillis: Long = 0L,
    val bonusExpiresAtMillis: Long = 0L,
    val tempUnlockUntilMillis: Long = 0L,
    val todayAppUsageMillis: Long = 0L,
    val weekAppUsageMillis: Long = 0L,
)

object RestrictionPolicyEvaluator {

    /**
     * Evaluates deterministic parental control policy priority for a foreground package:
     * 1. Immutable Essential Safety Allowlist (Emergency, Dialer, System UI, KidGuard Pro) -> ALWAYS ALLOWED
     * 2. Parent Always-Allowed allowlist -> ALLOWED
     * 3. Active Temporary Remote Unlock -> ALLOWED
     * 4. Full Device Lock -> RESTRICTED
     * 5. Manual / Permanent App Lock -> RESTRICTED
     * 6. Active Schedule (Bedtime / School / Homework / Family / Custom) -> RESTRICTED
     * 7. Per-App Allowed Days / Allowed Time Window -> RESTRICTED
     * 8. Daily App Usage Quota (including active unexpired Bonus Time) -> RESTRICTED
     * 9. Weekly App Usage Quota -> RESTRICTED
     * 10. Total Daily / Weekend Device Screen-Time Quota (including Bonus Time) -> RESTRICTED
     * 11. Total Weekly Device Screen-Time Quota -> RESTRICTED
     */
    fun evaluate(
        packageName: String,
        ownPackageName: String,
        devicePolicy: DevicePolicySnapshot,
        appPolicy: AppPolicySnapshot?,
        schedules: List<ScheduleEvaluationInput>,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): RestrictionDecision {
        // 1. Immutable safety allowlist
        if (EssentialAllowlist.isProtectedPackage(packageName, ownPackageName)) {
            return RestrictionDecision(restricted = false)
        }

        // 2. Parent always-allowed list
        if (appPolicy?.alwaysAllowed == true) {
            return RestrictionDecision(restricted = false)
        }

        // 3. Active temporary unlock override
        if (appPolicy != null && appPolicy.tempUnlockUntilMillis > nowMillis) {
            return RestrictionDecision(restricted = false)
        }

        // 4. Full device lock
        val deviceLockActive = devicePolicy.deviceLocked &&
            (devicePolicy.deviceUnlockAtMillis <= 0L || nowMillis < devicePolicy.deviceUnlockAtMillis)
        if (deviceLockActive) {
            val nextLabel = if (devicePolicy.deviceUnlockAtMillis > nowMillis) {
                val cal = Calendar.getInstance(timeZone).apply { timeInMillis = devicePolicy.deviceUnlockAtMillis }
                val min = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                "Unlocks at ${TimeFormatting.formatMinuteOfDay(min)}"
            } else {
                "Until unlocked by parent"
            }
            return RestrictionDecision(
                restricted = true,
                restrictionType = RestrictionType.MANUAL_PARENT_LOCK,
                reasonTitle = "Device Locked by Parent",
                reasonDetail = devicePolicy.deviceLockReason.ifBlank { "Your parent has temporarily paused this device." },
                todayUsageMillis = devicePolicy.todayTotalDeviceUsageMillis,
                limitMillis = effectiveDailyDeviceLimit(devicePolicy, nowMillis, timeZone),
                nextAvailableText = nextLabel,
            )
        }

        // 5. Permanent / manual app lock
        if (appPolicy != null && appPolicy.blocked) {
            val type = if (appPolicy.restrictionType == RestrictionType.NONE) {
                RestrictionType.MANUAL_PARENT_LOCK
            } else {
                appPolicy.restrictionType
            }
            return RestrictionDecision(
                restricted = true,
                restrictionType = type,
                reasonTitle = type.label,
                reasonDetail = "Access to ${appPolicy.appName.ifBlank { packageName }} is currently paused by your parent.",
                todayUsageMillis = appPolicy.todayAppUsageMillis,
                limitMillis = appPolicy.dailyLimitMillis,
                nextAvailableText = "Ask your parent for access",
            )
        }

        // 6. Active schedule (device-wide or targeting this app)
        val activeSchedule = ScheduleEvaluator.findActiveSchedule(schedules, nowMillis, packageName)
        if (activeSchedule != null) {
            val rType = when (activeSchedule.restrictionType) {
                ScheduleType.BEDTIME -> RestrictionType.BEDTIME
                ScheduleType.SCHOOL_TIME -> RestrictionType.SCHOOL_TIME
                ScheduleType.HOMEWORK -> RestrictionType.HOMEWORK
                else -> RestrictionType.SCHEDULED_LOCK
            }
            return RestrictionDecision(
                restricted = true,
                restrictionType = rType,
                reasonTitle = "${activeSchedule.scheduleName} Active",
                reasonDetail = "${activeSchedule.restrictionType.label} schedule is currently in effect.",
                todayUsageMillis = appPolicy?.todayAppUsageMillis ?: devicePolicy.todayTotalDeviceUsageMillis,
                limitMillis = appPolicy?.dailyLimitMillis ?: 0L,
                nextAvailableText = ScheduleEvaluator.nextAvailableLabel(activeSchedule),
            )
        }

        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val todayIso = ScheduleEvaluator.calendarDayToIso(cal.get(Calendar.DAY_OF_WEEK))
        val currentMinute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        // 7. Per-app allowed days & time window
        if (appPolicy != null) {
            if (appPolicy.allowedDays.isNotEmpty() && todayIso !in appPolicy.allowedDays) {
                return RestrictionDecision(
                    restricted = true,
                    restrictionType = RestrictionType.SCHEDULED_LOCK,
                    reasonTitle = "Not Allowed Today",
                    reasonDetail = "This app is scheduled for ${TimeFormatting.formatDaysSummary(appPolicy.allowedDays)}.",
                    todayUsageMillis = appPolicy.todayAppUsageMillis,
                    limitMillis = appPolicy.dailyLimitMillis,
                    nextAvailableText = "Next allowed day",
                )
            }
            val hasRestrictedWindow = !(appPolicy.allowedWindowStartMin == 0 && appPolicy.allowedWindowEndMin >= 1439)
            if (hasRestrictedWindow) {
                val insideWindow = if (appPolicy.allowedWindowStartMin <= appPolicy.allowedWindowEndMin) {
                    currentMinute in appPolicy.allowedWindowStartMin..appPolicy.allowedWindowEndMin
                } else {
                    currentMinute >= appPolicy.allowedWindowStartMin || currentMinute <= appPolicy.allowedWindowEndMin
                }
                if (!insideWindow) {
                    return RestrictionDecision(
                        restricted = true,
                        restrictionType = RestrictionType.SCHEDULED_LOCK,
                        reasonTitle = "Outside Allowed Hours",
                        reasonDetail = "Allowed between ${TimeFormatting.formatMinuteOfDay(appPolicy.allowedWindowStartMin)} and ${TimeFormatting.formatMinuteOfDay(appPolicy.allowedWindowEndMin)}.",
                        todayUsageMillis = appPolicy.todayAppUsageMillis,
                        limitMillis = appPolicy.dailyLimitMillis,
                        nextAvailableText = "Available at ${TimeFormatting.formatMinuteOfDay(appPolicy.allowedWindowStartMin)}",
                    )
                }
            }

            // 8. Daily per-app usage limit (with active bonus time)
            if (appPolicy.dailyLimitMillis > 0L) {
                val activeBonus = if (appPolicy.bonusTimeMillis > 0L &&
                    (appPolicy.bonusExpiresAtMillis <= 0L || nowMillis < appPolicy.bonusExpiresAtMillis)
                ) {
                    appPolicy.bonusTimeMillis
                } else {
                    0L
                }
                val effectiveDailyLimit = appPolicy.dailyLimitMillis + activeBonus
                if (appPolicy.todayAppUsageMillis >= effectiveDailyLimit) {
                    return RestrictionDecision(
                        restricted = true,
                        restrictionType = RestrictionType.DAILY_LIMIT,
                        reasonTitle = "Daily Usage Limit Reached",
                        reasonDetail = "You have used your daily allowance for ${appPolicy.appName.ifBlank { packageName }}.",
                        todayUsageMillis = appPolicy.todayAppUsageMillis,
                        limitMillis = effectiveDailyLimit,
                        nextAvailableText = "Resets tomorrow at ${TimeFormatting.formatMinuteOfDay(devicePolicy.resetHour * 60)}",
                    )
                }
            }

            // 9. Weekly per-app usage limit
            if (appPolicy.weeklyLimitMillis > 0L && appPolicy.weekAppUsageMillis >= appPolicy.weeklyLimitMillis) {
                return RestrictionDecision(
                    restricted = true,
                    restrictionType = RestrictionType.WEEKLY_LIMIT,
                    reasonTitle = "Weekly App Limit Reached",
                    reasonDetail = "Weekly allowance reached for ${appPolicy.appName.ifBlank { packageName }}.",
                    todayUsageMillis = appPolicy.weekAppUsageMillis,
                    limitMillis = appPolicy.weeklyLimitMillis,
                    nextAvailableText = "Resets next week",
                )
            }
        }

        // 10. Total Daily / Weekend Device Screen-Time Limit
        val effectiveDailyDevice = effectiveDailyDeviceLimit(devicePolicy, nowMillis, timeZone)
        if (effectiveDailyDevice > 0L && devicePolicy.todayTotalDeviceUsageMillis >= effectiveDailyDevice) {
            return RestrictionDecision(
                restricted = true,
                restrictionType = RestrictionType.QUOTA_EXCEEDED,
                reasonTitle = "Daily Screen Time Reached",
                reasonDetail = "You have reached today's total device screen-time allowance.",
                todayUsageMillis = devicePolicy.todayTotalDeviceUsageMillis,
                limitMillis = effectiveDailyDevice,
                nextAvailableText = "Resets tomorrow at ${TimeFormatting.formatMinuteOfDay(devicePolicy.resetHour * 60)}",
            )
        }

        // 11. Total Weekly Device Screen-Time Limit
        if (devicePolicy.weeklyDeviceLimitMillis > 0L &&
            devicePolicy.weekTotalDeviceUsageMillis >= devicePolicy.weeklyDeviceLimitMillis
        ) {
            return RestrictionDecision(
                restricted = true,
                restrictionType = RestrictionType.WEEKLY_LIMIT,
                reasonTitle = "Weekly Screen Time Reached",
                reasonDetail = "You have reached this week's total screen-time allowance.",
                todayUsageMillis = devicePolicy.weekTotalDeviceUsageMillis,
                limitMillis = devicePolicy.weeklyDeviceLimitMillis,
                nextAvailableText = "Resets next week",
            )
        }

        return RestrictionDecision(restricted = false)
    }

    fun effectiveDailyDeviceLimit(
        devicePolicy: DevicePolicySnapshot,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val isoDay = ScheduleEvaluator.calendarDayToIso(cal.get(Calendar.DAY_OF_WEEK))
        val isWeekend = isoDay == 6 || isoDay == 7
        val baseLimit = if (isWeekend && devicePolicy.weekendDeviceLimitMillis > 0L) {
            devicePolicy.weekendDeviceLimitMillis
        } else {
            devicePolicy.dailyDeviceLimitMillis
        }
        if (baseLimit <= 0L) return 0L
        return baseLimit + devicePolicy.bonusDeviceMillisToday.coerceAtLeast(0L)
    }
}

sealed interface CommandValidationResult {
    data object Valid : CommandValidationResult
    data class Rejected(val status: CommandStatus, val reason: String) : CommandValidationResult
}

object CommandValidator {
    fun validate(
        command: RemoteCommand,
        expectedParentUid: String,
        expectedDeviceId: String,
        currentPolicyVersion: Long,
        alreadyProcessedKeys: Set<String>,
        nowMillis: Long,
    ): CommandValidationResult {
        if (command.parentUid != expectedParentUid || command.deviceId != expectedDeviceId) {
            return CommandValidationResult.Rejected(
                CommandStatus.REJECTED,
                "Unauthorized command origin or target device mismatch."
            )
        }
        if (command.expiresAtMillis > 0L && nowMillis > command.expiresAtMillis) {
            return CommandValidationResult.Rejected(
                CommandStatus.EXPIRED,
                "Command expired before delivery."
            )
        }
        if (command.idempotencyKey in alreadyProcessedKeys) {
            return CommandValidationResult.Rejected(
                CommandStatus.APPLIED,
                "Duplicate command already processed."
            )
        }
        if (command.policyVersion < currentPolicyVersion && command.commandType != CommandType.SYNC_POLICY.name) {
            return CommandValidationResult.Rejected(
                CommandStatus.REJECTED,
                "Stale policy version (${command.policyVersion} < $currentPolicyVersion)."
            )
        }
        return CommandValidationResult.Valid
    }
}
