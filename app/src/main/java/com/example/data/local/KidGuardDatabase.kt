package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface KidGuardDao {
    // Installed Apps
    @Query("SELECT * FROM installed_apps ORDER BY todayUsageMillis DESC, appName ASC")
    fun observeInstalledApps(): Flow<List<InstalledAppEntity>>

    @Query("SELECT * FROM installed_apps")
    suspend fun getInstalledAppsOnce(): List<InstalledAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstalledApps(apps: List<InstalledAppEntity>)

    // App Usage
    @Query("SELECT * FROM app_usage WHERE date = :date ORDER BY usageMillis DESC")
    fun observeDailyUsage(date: String): Flow<List<AppUsageEntity>>

    @Query("SELECT * FROM app_usage WHERE date >= :startDate ORDER BY date DESC, usageMillis DESC")
    suspend fun getUsageSince(startDate: String): List<AppUsageEntity>

    @Query("SELECT COALESCE(SUM(usageMillis), 0) FROM app_usage WHERE date = :date")
    suspend fun getTotalUsageForDate(date: String): Long

    @Query("SELECT COALESCE(SUM(usageMillis), 0) FROM app_usage WHERE date >= :startDate")
    suspend fun getTotalUsageSince(startDate: String): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsageRecords(records: List<AppUsageEntity>)

    @Query("UPDATE app_usage SET restrictionHits = restrictionHits + 1 WHERE packageName = :packageName AND date = :date")
    suspend fun incrementRestrictionHit(packageName: String, date: String)

    // App Policies
    @Query("SELECT * FROM app_policies ORDER BY appName ASC")
    fun observeAppPolicies(): Flow<List<AppPolicyEntity>>

    @Query("SELECT * FROM app_policies")
    suspend fun getAppPoliciesOnce(): List<AppPolicyEntity>

    @Query("SELECT * FROM app_policies WHERE packageName = :packageName LIMIT 1")
    suspend fun getPolicyForPackage(packageName: String): AppPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicies(policies: List<AppPolicyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: AppPolicyEntity)

    @Query("DELETE FROM app_policies")
    suspend fun clearPolicies()

    @Transaction
    suspend fun replaceAllPolicies(policies: List<AppPolicyEntity>) {
        clearPolicies()
        if (policies.isNotEmpty()) upsertPolicies(policies)
    }

    // Schedules
    @Query("SELECT * FROM schedules ORDER BY startTimeMinutes ASC")
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules")
    suspend fun getSchedulesOnce(): List<ScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedules(schedules: List<ScheduleEntity>)

    @Query("DELETE FROM schedules")
    suspend fun clearSchedules()

    @Transaction
    suspend fun replaceAllSchedules(schedules: List<ScheduleEntity>) {
        clearSchedules()
        if (schedules.isNotEmpty()) upsertSchedules(schedules)
    }

    // Remote Commands
    @Query("SELECT * FROM remote_commands ORDER BY issuedAtMillis DESC LIMIT 100")
    fun observeRemoteCommands(): Flow<List<RemoteCommandEntity>>

    @Query("SELECT idempotencyKey FROM remote_commands WHERE status = 'APPLIED'")
    suspend fun getAppliedIdempotencyKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommand(command: RemoteCommandEntity)

    // Device Config
    @Query("SELECT * FROM device_config WHERE id = 1 LIMIT 1")
    fun observeDeviceConfig(): Flow<DeviceConfigEntity?>

    @Query("SELECT * FROM device_config WHERE id = 1 LIMIT 1")
    suspend fun getDeviceConfigOnce(): DeviceConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeviceConfig(config: DeviceConfigEntity)

    @Query("DELETE FROM device_config")
    suspend fun clearDeviceConfig()

    // Time Requests
    @Query("SELECT * FROM time_requests ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeTimeRequests(): Flow<List<TimeRequestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimeRequests(requests: List<TimeRequestEntity>)

    // Sync State
    @Query("SELECT * FROM sync_state WHERE id = 1 LIMIT 1")
    fun observeSyncState(): Flow<SyncStateEntity?>

    @Query("SELECT * FROM sync_state WHERE id = 1 LIMIT 1")
    suspend fun getSyncStateOnce(): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: SyncStateEntity)
}

@Database(
    entities = [
        InstalledAppEntity::class,
        AppUsageEntity::class,
        AppPolicyEntity::class,
        ScheduleEntity::class,
        RemoteCommandEntity::class,
        DeviceConfigEntity::class,
        TimeRequestEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class KidGuardDatabase : RoomDatabase() {
    abstract fun dao(): KidGuardDao

    companion object {
        @Volatile
        private var INSTANCE: KidGuardDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Reserved for future schema upgrades without destructive wipes
            }
        }

        fun getInstance(context: Context): KidGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KidGuardDatabase::class.java,
                    "kidguard_pro_offline.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
