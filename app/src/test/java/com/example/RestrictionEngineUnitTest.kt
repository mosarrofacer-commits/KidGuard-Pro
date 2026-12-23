package com.example

import com.example.core.domain.AppPolicySnapshot
import com.example.core.domain.CommandStatus
import com.example.core.domain.CommandType
import com.example.core.domain.CommandValidationResult
import com.example.core.domain.CommandValidator
import com.example.core.domain.DevicePolicySnapshot
import com.example.core.domain.RemoteCommand
import com.example.core.domain.RestrictionPolicyEvaluator
import com.example.core.domain.RestrictionType
import com.example.core.domain.ScheduleEvaluationInput
import com.example.core.domain.ScheduleEvaluator
import com.example.core.domain.ScheduleType
import com.example.core.security.EssentialAllowlist
import com.example.core.security.PinSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RestrictionEngineUnitTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcTime(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun essentialSafetyPackages_areNeverBlockedEvenDuringDeviceLock() {
        val now = utcTime(2026, Calendar.DECEMBER, 23, 22, 30)
        val lockedDevice = DevicePolicySnapshot(deviceLocked = true, deviceLockReason = "Bedtime lock")

        val dialerDecision = RestrictionPolicyEvaluator.evaluate(
            packageName = "com.google.android.dialer",
            ownPackageName = "com.aistudio.kidguard.kpxrvm",
            devicePolicy = lockedDevice,
            appPolicy = AppPolicySnapshot(packageName = "com.google.android.dialer", appName = "Phone", blocked = true),
            schedules = emptyList(),
            nowMillis = now,
            timeZone = utc,
        )
        assertFalse("Dialer must never be restricted", dialerDecision.restricted)

        val selfDecision = RestrictionPolicyEvaluator.evaluate(
            packageName = "com.aistudio.kidguard.kpxrvm",
            ownPackageName = "com.aistudio.kidguard.kpxrvm",
            devicePolicy = lockedDevice,
            appPolicy = null,
            schedules = emptyList(),
            nowMillis = now,
            timeZone = utc,
        )
        assertFalse("KidGuard Pro itself must never be restricted", selfDecision.restricted)
        assertTrue(EssentialAllowlist.isProtectedPackage("com.android.emergency", "com.aistudio.kidguard.kpxrvm"))
    }

    @Test
    fun midnightCrossingBedtimeSchedule_isActiveBeforeAndAfterMidnight() {
        val bedtime = ScheduleEvaluationInput(
            scheduleId = "bed_1",
            scheduleName = "Weekday Bedtime",
            selectedDays = listOf(1, 2, 3, 4, 5), // Mon-Fri
            startTimeMinutes = 21 * 60, // 21:00
            endTimeMinutes = 7 * 60,    // 07:00
            targetPackages = emptyList(),
            restrictionType = ScheduleType.BEDTIME,
            enabled = true,
            timeZoneId = "UTC",
        )

        // Wednesday 2026-12-23 at 22:15 UTC -> active
        val wedNight = utcTime(2026, Calendar.DECEMBER, 23, 22, 15)
        assertTrue(ScheduleEvaluator.isScheduleActive(bedtime, wedNight, "com.example.game"))

        // Thursday 2026-12-24 at 06:30 UTC -> still active from Wednesday's bedtime
        val thuEarlyMorning = utcTime(2026, Calendar.DECEMBER, 24, 6, 30)
        assertTrue(ScheduleEvaluator.isScheduleActive(bedtime, thuEarlyMorning, "com.example.game"))

        // Thursday 2026-12-24 at 07:05 UTC -> ended
        val thuMorning = utcTime(2026, Calendar.DECEMBER, 24, 7, 5)
        assertFalse(ScheduleEvaluator.isScheduleActive(bedtime, thuMorning, "com.example.game"))

        // Saturday 2026-12-26 at 22:15 UTC -> not selected day
        val satNight = utcTime(2026, Calendar.DECEMBER, 26, 22, 15)
        assertFalse(ScheduleEvaluator.isScheduleActive(bedtime, satNight, "com.example.game"))
    }

    @Test
    fun overlappingSchedules_pickHighestPriorityBedtimeOverHomework() {
        val now = utcTime(2026, Calendar.DECEMBER, 23, 21, 30) // Wed 21:30 UTC
        val homework = ScheduleEvaluationInput(
            scheduleId = "hw_1",
            scheduleName = "Homework",
            selectedDays = listOf(1, 2, 3, 4, 5),
            startTimeMinutes = 20 * 60,
            endTimeMinutes = 22 * 60,
            targetPackages = emptyList(),
            restrictionType = ScheduleType.HOMEWORK,
            enabled = true,
            timeZoneId = "UTC",
        )
        val bedtime = ScheduleEvaluationInput(
            scheduleId = "bed_1",
            scheduleName = "Bedtime",
            selectedDays = listOf(1, 2, 3, 4, 5),
            startTimeMinutes = 21 * 60,
            endTimeMinutes = 7 * 60,
            targetPackages = emptyList(),
            restrictionType = ScheduleType.BEDTIME,
            enabled = true,
            timeZoneId = "UTC",
        )

        val winner = ScheduleEvaluator.findActiveSchedule(listOf(homework, bedtime), now, "com.example.video")
        assertNotNull(winner)
        assertEquals(ScheduleType.BEDTIME, winner!!.restrictionType)
    }

    @Test
    fun specificCalendarDateSchedule_triggersOnlyOnMatchingDate() {
        val examDay = ScheduleEvaluationInput(
            scheduleId = "exam_1",
            scheduleName = "Exam Study Block",
            selectedDays = emptyList(),
            startTimeMinutes = 14 * 60,
            endTimeMinutes = 17 * 60,
            targetPackages = listOf("com.example.game"),
            restrictionType = ScheduleType.CUSTOM,
            enabled = true,
            timeZoneId = "UTC",
            specificDate = "2026-12-25",
        )

        val onDate = utcTime(2026, Calendar.DECEMBER, 25, 15, 0)
        val otherDate = utcTime(2026, Calendar.DECEMBER, 26, 15, 0)
        assertTrue(ScheduleEvaluator.isScheduleActive(examDay, onDate, "com.example.game"))
        assertFalse(ScheduleEvaluator.isScheduleActive(examDay, onDate, "com.example.other"))
        assertFalse(ScheduleEvaluator.isScheduleActive(examDay, otherDate, "com.example.game"))
    }

    @Test
    fun dailyLimitAndBonusTime_allowUntilBonusConsumedOrExpired() {
        val now = utcTime(2026, Calendar.DECEMBER, 23, 15, 0)
        val device = DevicePolicySnapshot()

        // 30m limit, 35m used, no bonus -> restricted
        val restrictedPolicy = AppPolicySnapshot(
            packageName = "com.example.youtube",
            appName = "YouTube",
            dailyLimitMillis = 30 * 60_000L,
            todayAppUsageMillis = 35 * 60_000L,
        )
        val d1 = RestrictionPolicyEvaluator.evaluate("com.example.youtube", "com.kidguard", device, restrictedPolicy, emptyList(), now, utc)
        assertTrue(d1.restricted)
        assertEquals(RestrictionType.DAILY_LIMIT, d1.restrictionType)

        // +15m active unexpired bonus -> effective 45m > 35m used -> allowed
        val bonusPolicy = restrictedPolicy.copy(
            bonusTimeMillis = 15 * 60_000L,
            bonusExpiresAtMillis = now + 60 * 60_000L,
        )
        val d2 = RestrictionPolicyEvaluator.evaluate("com.example.youtube", "com.kidguard", device, bonusPolicy, emptyList(), now, utc)
        assertFalse(d2.restricted)

        // Bonus expired -> restricted again
        val expiredBonusPolicy = bonusPolicy.copy(bonusExpiresAtMillis = now - 1000L)
        val d3 = RestrictionPolicyEvaluator.evaluate("com.example.youtube", "com.kidguard", device, expiredBonusPolicy, emptyList(), now, utc)
        assertTrue(d3.restricted)
    }

    @Test
    fun temporaryUnlock_overridesManualBlockUntilExpiry() {
        val now = utcTime(2026, Calendar.DECEMBER, 23, 16, 0)
        val blockedWithTempUnlock = AppPolicySnapshot(
            packageName = "com.example.roblox",
            appName = "Roblox",
            blocked = true,
            tempUnlockUntilMillis = now + 15 * 60_000L,
        )
        val activeUnlock = RestrictionPolicyEvaluator.evaluate(
            "com.example.roblox", "com.kidguard", DevicePolicySnapshot(), blockedWithTempUnlock, emptyList(), now, utc
        )
        assertFalse(activeUnlock.restricted)

        val expiredUnlock = RestrictionPolicyEvaluator.evaluate(
            "com.example.roblox", "com.kidguard", DevicePolicySnapshot(),
            blockedWithTempUnlock.copy(tempUnlockUntilMillis = now - 1000L),
            emptyList(), now, utc
        )
        assertTrue(expiredUnlock.restricted)
    }

    @Test
    fun weekendDeviceLimit_appliesOnSaturdayAndSunday() {
        val saturday = utcTime(2026, Calendar.DECEMBER, 26, 14, 0)
        val device = DevicePolicySnapshot(
            dailyDeviceLimitMillis = 120 * 60_000L,    // 2h weekday
            weekendDeviceLimitMillis = 240 * 60_000L,  // 4h weekend
            todayTotalDeviceUsageMillis = 180 * 60_000L, // 3h used
        )
        val decision = RestrictionPolicyEvaluator.evaluate(
            "com.example.game", "com.kidguard", device, null, emptyList(), saturday, utc
        )
        assertFalse("3h used on Saturday should be under 4h weekend limit", decision.restricted)

        val wednesday = utcTime(2026, Calendar.DECEMBER, 23, 14, 0)
        val weekdayDecision = RestrictionPolicyEvaluator.evaluate(
            "com.example.game", "com.kidguard", device, null, emptyList(), wednesday, utc
        )
        assertTrue("3h used on Wednesday should exceed 2h weekday limit", weekdayDecision.restricted)
        assertEquals(RestrictionType.QUOTA_EXCEEDED, weekdayDecision.restrictionType)
    }

    @Test
    fun commandValidator_enforcesOriginExpiryIdempotencyAndPolicyVersion() {
        val now = 1_700_000_000_000L
        val validCmd = RemoteCommand(
            id = "cmd_1",
            parentUid = "parent_1",
            deviceId = "dev_1",
            commandType = CommandType.LOCK_APP.name,
            packageName = "com.example.game",
            idempotencyKey = "idem_1",
            policyVersion = 5L,
            expiresAtMillis = now + 60_000L,
        )

        assertEquals(
            CommandValidationResult.Valid,
            CommandValidator.validate(validCmd, "parent_1", "dev_1", 4L, emptySet(), now)
        )

        // Wrong parent origin
        val wrongOrigin = CommandValidator.validate(validCmd, "parent_other", "dev_1", 4L, emptySet(), now)
        assertTrue(wrongOrigin is CommandValidationResult.Rejected && wrongOrigin.status == CommandStatus.REJECTED)

        // Expired
        val expired = CommandValidator.validate(validCmd.copy(expiresAtMillis = now - 1000L), "parent_1", "dev_1", 4L, emptySet(), now)
        assertTrue(expired is CommandValidationResult.Rejected && expired.status == CommandStatus.EXPIRED)

        // Duplicate idempotency key
        val duplicate = CommandValidator.validate(validCmd, "parent_1", "dev_1", 4L, setOf("idem_1"), now)
        assertTrue(duplicate is CommandValidationResult.Rejected && duplicate.status == CommandStatus.APPLIED)

        // Stale policy version
        val stale = CommandValidator.validate(validCmd.copy(policyVersion = 2L), "parent_1", "dev_1", 5L, emptySet(), now)
        assertTrue(stale is CommandValidationResult.Rejected && stale.status == CommandStatus.REJECTED)
    }

    @Test
    fun pinSecurity_hashesVerifiesAndParsesPairingCodes() {
        val salt = PinSecurity.generateSalt()
        val hash = PinSecurity.hashPin("4829", salt)
        assertTrue(PinSecurity.verifyPin("4829", salt, hash))
        assertFalse(PinSecurity.verifyPin("4820", salt, hash))

        val code = PinSecurity.generatePairingCode()
        assertEquals(6, code.length)
        assertEquals(code, PinSecurity.decodePairingCodeFromQr(code))
        assertNull(PinSecurity.decodePairingCodeFromQr("https://malicious.example.com?code=123456"))
    }
}
