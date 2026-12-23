package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.PinSecurity
import com.example.data.local.AppPolicyEntity
import com.example.data.local.AppUsageEntity
import com.example.data.local.DeviceConfigEntity
import com.example.data.local.KidGuardDatabase
import com.example.data.local.ScheduleEntity
import com.example.data.local.SyncStateEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KidGuardRoomRobolectricTest {

    private lateinit var db: KidGuardDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KidGuardDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun offlineRoomDatabase_replacesPoliciesSchedulesAndTracksRestrictionHits() = runBlocking {
        val dao = db.dao()

        // 1. Device config persistence
        dao.upsertDeviceConfig(
            DeviceConfigEntity(
                deviceId = "kgd_test_1",
                parentUid = "parent_abc",
                parentName = "Alex Parent",
                childUid = "child_xyz",
                childName = "Maya",
                enrollmentStatus = "ACTIVE",
                deviceOwnerMode = false,
                deviceLocked = false,
                deviceLockReason = "",
                deviceUnlockAtMillis = 0L,
                dailyDeviceLimitMinutes = 120L,
                weekendDeviceLimitMinutes = 240L,
                weeklyDeviceLimitMinutes = 900L,
                resetHour = 0,
                bonusDeviceMinutesToday = 0L,
                policyVersion = 3L,
                parentPinSalt = "salt123",
                parentPinHash = "hash123",
                updatedAtMillis = 1000L,
            )
        )
        val config = dao.getDeviceConfigOnce()
        assertNotNull(config)
        assertEquals("Maya", config!!.childName)
        assertEquals(3L, config.policyVersion)

        // 2. Transactional policy replacement
        dao.replaceAllPolicies(
            listOf(
                AppPolicyEntity(
                    packageName = "com.example.game",
                    policyId = "p1",
                    appName = "Space Game",
                    restrictionType = "MANUAL_PARENT_LOCK",
                    dailyLimitMillis = 30 * 60_000L,
                    weeklyLimitMillis = 0L,
                    allowedDaysCsv = "1,2,3,4,5,6,7",
                    allowedWindowStartMin = 0,
                    allowedWindowEndMin = 1439,
                    blocked = true,
                    alwaysAllowed = false,
                    resetTime = "00:00",
                    bonusTimeMillis = 0L,
                    bonusExpiresAtMillis = 0L,
                    tempUnlockUntilMillis = 0L,
                    policyVersion = 3L,
                    updatedAtMillis = 1000L,
                )
            )
        )
        assertEquals(1, dao.getAppPoliciesOnce().size)
        assertNotNull(dao.getPolicyForPackage("com.example.game"))

        // Replace with updated list removes stale policy cleanly
        dao.replaceAllPolicies(
            listOf(
                AppPolicyEntity(
                    packageName = "com.example.video",
                    policyId = "p2",
                    appName = "Video Stream",
                    restrictionType = "DAILY_LIMIT",
                    dailyLimitMillis = 60 * 60_000L,
                    weeklyLimitMillis = 0L,
                    allowedDaysCsv = "1,2,3,4,5,6,7",
                    allowedWindowStartMin = 0,
                    allowedWindowEndMin = 1439,
                    blocked = false,
                    alwaysAllowed = false,
                    resetTime = "00:00",
                    bonusTimeMillis = 0L,
                    bonusExpiresAtMillis = 0L,
                    tempUnlockUntilMillis = 0L,
                    policyVersion = 4L,
                    updatedAtMillis = 2000L,
                )
            )
        )
        assertNull(dao.getPolicyForPackage("com.example.game"))
        assertNotNull(dao.getPolicyForPackage("com.example.video"))

        // 3. Offline schedules persistence
        dao.replaceAllSchedules(
            listOf(
                ScheduleEntity(
                    scheduleId = "sch_bedtime",
                    scheduleName = "Bedtime",
                    selectedDaysCsv = "1,2,3,4,5,6,7",
                    startTimeMinutes = 21 * 60,
                    endTimeMinutes = 7 * 60,
                    targetPackagesCsv = "",
                    restrictionType = "BEDTIME",
                    enabled = true,
                    timeZone = "UTC",
                    specificDate = null,
                    updatedAtMillis = 2000L,
                )
            )
        )
        assertEquals(1, dao.getSchedulesOnce().size)

        // 4. Usage tracking & restriction hit increment
        dao.upsertUsageRecords(
            listOf(
                AppUsageEntity(
                    packageName = "com.example.video",
                    date = "2026-12-23",
                    appName = "Video Stream",
                    category = "VIDEO_ENTERTAINMENT",
                    usageMillis = 25 * 60_000L,
                    launchCount = 4L,
                    restrictionHits = 1L,
                    lastUpdatedMillis = 2000L,
                )
            )
        )
        dao.incrementRestrictionHit("com.example.video", "2026-12-23")
        val usage = dao.getUsageSince("2026-12-23")
        assertEquals(2L, usage.first().restrictionHits)
        assertEquals(25 * 60_000L, dao.getTotalUsageForDate("2026-12-23"))

        // 5. Sync state persistence
        dao.upsertSyncState(SyncStateEntity(lastPolicySyncMillis = 3000L, lastKnownPolicyVersion = 4L))
        assertEquals(4L, dao.getSyncStateOnce()?.lastKnownPolicyVersion)

        // 6. QR URI decode via Android Uri (requires Robolectric)
        val encodedQr = PinSecurity.encodePairingQrPayload("K7M4P9")
        assertEquals("K7M4P9", PinSecurity.decodePairingCodeFromQr(encodedQr))
    }
}
