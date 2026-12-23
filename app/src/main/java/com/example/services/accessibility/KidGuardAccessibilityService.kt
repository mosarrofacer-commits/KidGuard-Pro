package com.example.services.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.example.KidGuardApplication
import com.example.core.common.TimeFormatting
import com.example.core.domain.AppPolicySnapshot
import com.example.core.domain.DevicePolicySnapshot
import com.example.core.domain.DeviceRole
import com.example.core.domain.RestrictionPolicyEvaluator
import com.example.core.domain.RestrictionType
import com.example.core.domain.ScheduleEvaluationInput
import com.example.core.domain.ScheduleType
import com.example.core.security.EssentialAllowlist
import com.example.services.restriction.RestrictionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Transparently disclosed AccessibilityService for Mode A (Standard Consumer Mode).
 * Reads ONLY the foreground window's packageName (canRetrieveWindowContent = false)
 * and evaluates offline-cached Room parental policies before displaying RestrictionActivity.
 */
class KidGuardAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastBlockedPackage: String = ""
    private var lastBlockTimestamp: Long = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) return
        if (EssentialAllowlist.isProtectedPackage(this, pkg)) return

        val now = System.currentTimeMillis()
        // Debounce repeated window events for same blocked package within 1.5s
        if (pkg == lastBlockedPackage && now - lastBlockTimestamp < 1500L) return

        serviceScope.launch {
            evaluateAndEnforcePackage(pkg, now)
        }
    }

    private suspend fun evaluateAndEnforcePackage(packageName: String, nowMillis: Long) {
        val app = applicationContext as KidGuardApplication
        val prefs = app.preferencesStore.preferencesFlow.first()
        if (prefs.role != DeviceRole.CHILD || prefs.enrolledParentUid.isBlank()) return

        val dao = app.database.dao()
        val config = dao.getDeviceConfigOnce() ?: return
        if (config.enrollmentStatus != "ACTIVE") return

        val todayDate = TimeFormatting.todayIsoDate(nowMillis)
        val weekStartDate = TimeFormatting.isoDateDaysAgo(6, nowMillis)

        val policyEntity = dao.getPolicyForPackage(packageName)
        val installedEntity = dao.getInstalledAppsOnce().firstOrNull { it.packageName == packageName }
        val appName = policyEntity?.appName?.ifBlank { null }
            ?: installedEntity?.appName?.ifBlank { null }
            ?: packageName

        val todayAppUsage = app.usageManager.getTodayUsageForPackage(packageName)
            .coerceAtLeast(installedEntity?.todayUsageMillis ?: 0L)
        val todayTotalDevice = app.usageManager.getTodayTotalScreenTimeMillis()
            .coerceAtLeast(dao.getTotalUsageForDate(todayDate))
        val weekTotalDevice = dao.getTotalUsageSince(weekStartDate)

        val deviceSnapshot = DevicePolicySnapshot(
            deviceLocked = config.deviceLocked,
            deviceLockReason = config.deviceLockReason,
            deviceUnlockAtMillis = config.deviceUnlockAtMillis,
            dailyDeviceLimitMillis = config.dailyDeviceLimitMinutes * 60_000L,
            weekendDeviceLimitMillis = config.weekendDeviceLimitMinutes * 60_000L,
            weeklyDeviceLimitMillis = config.weeklyDeviceLimitMinutes * 60_000L,
            bonusDeviceMillisToday = config.bonusDeviceMinutesToday * 60_000L,
            resetHour = config.resetHour,
            todayTotalDeviceUsageMillis = todayTotalDevice,
            weekTotalDeviceUsageMillis = weekTotalDevice,
        )

        val appSnapshot = policyEntity?.let { p ->
            AppPolicySnapshot(
                packageName = p.packageName,
                appName = appName,
                blocked = p.blocked,
                alwaysAllowed = p.alwaysAllowed,
                restrictionType = RestrictionType.fromRaw(p.restrictionType),
                dailyLimitMillis = p.dailyLimitMillis,
                weeklyLimitMillis = p.weeklyLimitMillis,
                allowedDays = p.allowedDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() },
                allowedWindowStartMin = p.allowedWindowStartMin,
                allowedWindowEndMin = p.allowedWindowEndMin,
                bonusTimeMillis = p.bonusTimeMillis,
                bonusExpiresAtMillis = p.bonusExpiresAtMillis,
                tempUnlockUntilMillis = p.tempUnlockUntilMillis,
                todayAppUsageMillis = todayAppUsage,
                weekAppUsageMillis = installedEntity?.weekUsageMillis ?: todayAppUsage,
            )
        }

        val schedules = dao.getSchedulesOnce().map { s ->
            ScheduleEvaluationInput(
                scheduleId = s.scheduleId,
                scheduleName = s.scheduleName,
                selectedDays = s.selectedDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() },
                startTimeMinutes = s.startTimeMinutes,
                endTimeMinutes = s.endTimeMinutes,
                targetPackages = s.targetPackagesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                restrictionType = ScheduleType.fromRaw(s.restrictionType),
                enabled = s.enabled,
                timeZoneId = s.timeZone,
                specificDate = s.specificDate,
            )
        }

        val decision = RestrictionPolicyEvaluator.evaluate(
            packageName = packageName,
            ownPackageName = this.packageName,
            devicePolicy = deviceSnapshot,
            appPolicy = appSnapshot,
            schedules = schedules,
            nowMillis = nowMillis,
        )

        if (decision.restricted) {
            lastBlockedPackage = packageName
            lastBlockTimestamp = nowMillis
            dao.incrementRestrictionHit(packageName, todayDate)
            Log.i("KidGuardAccessibility", "Restricting $packageName: ${decision.reasonTitle}")

            val intent = Intent(this, RestrictionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(RestrictionActivity.EXTRA_PACKAGE_NAME, packageName)
                putExtra(RestrictionActivity.EXTRA_APP_NAME, appName)
                putExtra(RestrictionActivity.EXTRA_REASON_TITLE, decision.reasonTitle)
                putExtra(RestrictionActivity.EXTRA_REASON_DETAIL, decision.reasonDetail)
                putExtra(RestrictionActivity.EXTRA_USAGE_MILLIS, decision.todayUsageMillis)
                putExtra(RestrictionActivity.EXTRA_LIMIT_MILLIS, decision.limitMillis)
                putExtra(RestrictionActivity.EXTRA_NEXT_AVAILABLE, decision.nextAvailableText)
            }
            startActivity(intent)
        }
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
