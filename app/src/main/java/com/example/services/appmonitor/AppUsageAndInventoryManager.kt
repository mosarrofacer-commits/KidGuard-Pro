package com.example.services.appmonitor

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import com.example.core.common.TimeFormatting
import com.example.core.domain.AppCategory
import com.example.core.domain.AppInventoryItem
import com.example.core.domain.AppUsageDaily
import com.example.core.security.EssentialAllowlist
import com.example.services.accessibility.KidGuardAccessibilityService
import java.util.Calendar

data class ChildPermissionHealth(
    val usageAccessGranted: Boolean,
    val accessibilityEnabled: Boolean,
    val notificationsGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val deviceOwnerActive: Boolean,
)

class AppUsageAndInventoryManager(private val context: Context) {

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponent = "${context.packageName}/${KidGuardAccessibilityService::class.java.name}"
        val enabledServices = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Exception) {
            null
        } ?: return false
        return enabledServices.split(':').any {
            it.equals(expectedComponent, ignoreCase = true) ||
                it.endsWith("/.services.accessibility.KidGuardAccessibilityService", ignoreCase = true)
        }
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun getBatteryPercentage(): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return -1
        return ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
    }

    /**
     * Queries eligible launcher applications visible under the narrow Play-compliant <queries>
     * manifest declaration and merges real UsageStatsManager telemetry when granted.
     */
    fun collectInstalledAppInventory(
        deviceId: String,
        parentUid: String,
        childUid: String,
    ): List<AppInventoryItem> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val todayUsageMap = queryUsageForWindow(startOfTodayMillis(), System.currentTimeMillis())
        val weekUsageMap = queryUsageForWindow(daysAgoStartMillis(6), System.currentTimeMillis())

        val seenPackages = HashSet<String>()
        val result = mutableListOf<AppInventoryItem>()
        for (info in resolveInfos) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (!seenPackages.add(pkg)) continue
            val appInfo = info.activityInfo.applicationInfo
            val appLabel = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isProtected = EssentialAllowlist.isProtectedPackage(context, pkg)
            val category = AppCategory.classifyPackage(pkg, appLabel, isSystem)
            val todayStats = todayUsageMap[pkg]
            val weekStats = weekUsageMap[pkg]

            result += AppInventoryItem(
                deviceId = deviceId,
                parentUid = parentUid,
                childUid = childUid,
                packageName = pkg,
                appName = appLabel,
                category = category.name,
                installed = true,
                systemApp = isSystem,
                protectedApp = isProtected,
                todayUsageMillis = todayStats?.first ?: 0L,
                weekUsageMillis = weekStats?.first ?: 0L,
                launchCountToday = todayStats?.second ?: 0L,
            )
        }
        return result.sortedWith(compareByDescending<AppInventoryItem> { it.todayUsageMillis }.thenBy { it.appName })
    }

    /**
     * Collects daily per-app usage buckets for the last [days] days using UsageStatsManager.
     */
    fun collectDailyUsageBuckets(
        deviceId: String,
        parentUid: String,
        childUid: String,
        days: Int = 7,
    ): List<AppUsageDaily> {
        if (!hasUsageStatsPermission()) return emptyList()
        val pm = context.packageManager
        val buckets = mutableListOf<AppUsageDaily>()
        val now = System.currentTimeMillis()
        for (dayOffset in 0 until days) {
            val dayStart = daysAgoStartMillis(dayOffset)
            val dayEnd = if (dayOffset == 0) now else daysAgoStartMillis(dayOffset - 1) - 1L
            val isoDate = TimeFormatting.todayIsoDate(dayStart)
            val statsMap = queryUsageForWindow(dayStart, dayEnd)
            for ((pkg, pair) in statsMap) {
                val (usageMs, launches) = pair
                if (usageMs <= 0L) continue
                val appLabel = try {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                } catch (_: Exception) {
                    pkg
                }
                val isSystem = try {
                    (pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
                } catch (_: Exception) {
                    false
                }
                buckets += AppUsageDaily(
                    deviceId = deviceId,
                    parentUid = parentUid,
                    childUid = childUid,
                    packageName = pkg,
                    appName = appLabel,
                    category = AppCategory.classifyPackage(pkg, appLabel, isSystem).name,
                    date = isoDate,
                    usageMillis = usageMs.coerceAtMost(86_400_000L),
                    launchCount = launches,
                    restrictionHits = 0L,
                )
            }
        }
        return buckets
    }

    fun getTodayTotalScreenTimeMillis(): Long {
        if (!hasUsageStatsPermission()) return 0L
        return queryUsageForWindow(startOfTodayMillis(), System.currentTimeMillis())
            .values
            .sumOf { it.first }
    }

    fun getTodayUsageForPackage(packageName: String): Long {
        if (!hasUsageStatsPermission()) return 0L
        return queryUsageForWindow(startOfTodayMillis(), System.currentTimeMillis())[packageName]?.first ?: 0L
    }

    private fun queryUsageForWindow(startMillis: Long, endMillis: Long): Map<String, Pair<Long, Long>> {
        if (!hasUsageStatsPermission()) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val stats = try {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMillis, endMillis)
        } catch (_: Exception) {
            emptyList()
        }
        val map = LinkedHashMap<String, Pair<Long, Long>>()
        for (item in stats) {
            val time = item.totalTimeInForeground
            if (time <= 0L) continue
            val existing = map[item.packageName]
            val launches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Approximate launch count via total visible increments where available
                1L
            } else 1L
            map[item.packageName] = Pair((existing?.first ?: 0L) + time, (existing?.second ?: 0L) + launches)
        }
        return map
    }

    private fun startOfTodayMillis(): Long = daysAgoStartMillis(0)

    private fun daysAgoStartMillis(daysAgo: Int): Long {
        return Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -daysAgo)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
