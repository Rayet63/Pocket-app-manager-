package dev.antigem.appmanager

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.os.storage.StorageManager
import android.os.Build
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.TimeUnit

@Immutable
internal data class ManagedProfile(
    val id: Long,
    val label: String,
    val isPersonal: Boolean,
    val user: UserHandle,
)

@Immutable
internal data class StorageBreakdown(
    val app: Long?,
    val data: Long?,
    val cache: Long?,
) {
    val total: Long? get() = if (app != null && data != null && cache != null) app + data + cache else null
}

@Immutable
internal data class AppPermission(
    val name: String,
    val granted: Boolean,
)

@Immutable
internal data class ManagedApp(
    val key: String,
    val packageName: String,
    val activityName: String,
    val label: String,
    val profileId: Long,
    val profileLabel: String,
    val isPersonal: Boolean,
    val isSystem: Boolean,
    val icon: Bitmap?,
    val storage: StorageBreakdown,
    val versionName: String?,
    val versionCode: Long?,
    val installedAt: Long?,
    val updatedAt: Long?,
    val targetSdk: Int?,
    val minSdk: Int?,
    val installer: String?,
    val permissions: List<AppPermission>?,
    val lastUsedAt: Long?,
    val foregroundMillis: Long?,
    val last24Millis: Long?,
    val last7DaysMillis: Long?,
    val dailyUsageMillis: List<Long>?,
    val usedDays: Int?,
    val user: UserHandle,
)

@Immutable
internal data class AppInventory(
    val profiles: List<ManagedProfile>,
    val apps: List<ManagedApp>,
    val usageAccess: Boolean,
)

internal object AppRepository {
    fun hasUsageAccess(context: Context): Boolean = try {
        context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }

    fun load(context: Context): AppInventory {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val userManager = context.getSystemService(UserManager::class.java)
        val currentUser = Process.myUserHandle()
        val packageManager = context.packageManager
        val usageAccess = hasUsageAccess(context)
        val profiles = runCatching { launcherApps.profiles }.getOrDefault(listOf(currentUser))
            .distinctBy { userManager.getSerialNumberForUser(it) }
            .map { user ->
                val personal = user == currentUser
                val serial = userManager.getSerialNumberForUser(user)
                val currentIsWork = personal && runCatching { userManager.isManagedProfile }.getOrDefault(false)
                val systemBadge = runCatching { packageManager.getUserBadgedLabel("App", user).toString().lowercase() }.getOrDefault("")
                val badgeSaysWork = !personal && systemBadge.contains("work")
                val badgeSaysPersonal = !personal && systemBadge.contains("personal")
                val isWork = currentIsWork || badgeSaysWork
                ManagedProfile(
                    id = serial,
                    label = when {
                        isWork -> "Work profile"
                        personal -> "Personal"
                        badgeSaysPersonal -> "Personal profile"
                        else -> "Other profile"
                    },
                    isPersonal = (personal && !currentIsWork) || badgeSaysPersonal,
                    user = user,
                )
            }
            .ifEmpty {
                listOf(ManagedProfile(userManager.getSerialNumberForUser(currentUser), "Personal", true, currentUser))
            }

        val storageStats = context.getSystemService(StorageStatsManager::class.java)
        val usageStats = context.getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val start = end - TimeUnit.DAYS.toMillis(365)
        val usageByPackage = if (usageAccess) runCatching {
            usageStats.queryAndAggregateUsageStats(start, end).orEmpty()
        }.getOrDefault(emptyMap()) else emptyMap()
        val dailyUsage = if (usageAccess) runCatching {
            usageStats.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end).orEmpty()
        }.getOrDefault(emptyList()) else emptyList()
        val recent24Usage = if (usageAccess) runCatching {
            usageStats.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - TimeUnit.HOURS.toMillis(24), end).orEmpty()
        }.getOrDefault(emptyList()) else emptyList()
        val recent7Usage = if (usageAccess) runCatching {
            usageStats.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - TimeUnit.DAYS.toMillis(7), end).orEmpty()
        }.getOrDefault(emptyList()) else emptyList()
        val last24ByPackage = recent24Usage.groupBy { it.packageName }.mapValues { (_, rows) -> rows.sumOf { it.totalTimeInForeground } }
        val last7ByPackage = recent7Usage.groupBy { it.packageName }.mapValues { (_, rows) -> rows.sumOf { it.totalTimeInForeground } }
        val daysByPackage = dailyUsage.asSequence().filter { it.totalTimeInForeground > 0L }
            .groupBy { it.packageName }.mapValues { (_, rows) -> rows.map { it.lastTimeStamp / TimeUnit.DAYS.toMillis(1) }.distinct().size }
        val dayLength = TimeUnit.DAYS.toMillis(1)
        val todayKey = end / dayLength
        val dailyTotalsByPackage = dailyUsage.filter { it.lastTimeStamp >= end - TimeUnit.DAYS.toMillis(7) }
            .groupBy { it.packageName }
            .mapValues { (_, rows) -> rows.groupBy { it.lastTimeStamp / dayLength }.mapValues { (_, dayRows) -> dayRows.sumOf { it.totalTimeInForeground } }
        }

        val apps = profiles.flatMap { profile ->
            val activities = runCatching { launcherApps.getActivityList(null, profile.user) }.getOrDefault(emptyList())
            activities.mapNotNull { activity ->
                val appInfo = activity.applicationInfo ?: return@mapNotNull null
                val packageName = appInfo.packageName ?: return@mapNotNull null
                val appKey = "${profile.id}:$packageName"
                val isCurrent = profile.user == currentUser
                val packageInfo = if (isCurrent) packageInfoOrNull(packageManager, packageName) else null
                val storage = if (usageAccess) runCatching {
                    storageStats.queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, profile.user)
                        .let { StorageBreakdown(it.appBytes, it.dataBytes, it.cacheBytes) }
                }.getOrNull() ?: StorageBreakdown(null, null, null) else StorageBreakdown(null, null, null)
                val usage = if (usageAccess && isCurrent) usageByPackage[packageName] else null
                val permissionList = packageInfo?.let { requestedPermissions(it) }
                val installer = if (isCurrent) installerFor(packageManager, packageName) else null
                ManagedApp(
                    key = appKey,
                    packageName = packageName,
                    activityName = activity.name,
                    label = activity.label?.toString()?.trim().orEmpty().ifBlank { packageName },
                    profileId = profile.id,
                    profileLabel = profile.label,
                    isPersonal = profile.isPersonal,
                    isSystem = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    icon = runCatching { activity.getIcon(0).toBitmap(96, 96) }.getOrNull(),
                    storage = storage,
                    versionName = packageInfo?.versionName,
                    versionCode = packageInfo?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() },
                    installedAt = packageInfo?.firstInstallTime,
                    updatedAt = packageInfo?.lastUpdateTime,
                    targetSdk = appInfo.targetSdkVersion.takeIf { it > 0 },
                    minSdk = appInfo.minSdkVersion.takeIf { it > 0 },
                    installer = installer,
                    permissions = permissionList,
                    lastUsedAt = usage?.lastTimeUsed?.takeIf { it > 0 },
                    foregroundMillis = usage?.totalTimeInForeground,
                    last24Millis = if (usageAccess && isCurrent) last24ByPackage[packageName] ?: 0L else null,
                    last7DaysMillis = if (usageAccess && isCurrent) last7ByPackage[packageName] ?: 0L else null,
                    dailyUsageMillis = if (usageAccess && isCurrent) (6L downTo 0L).map { offset -> dailyTotalsByPackage[packageName]?.get(todayKey - offset) ?: 0L } else null,
                    usedDays = if (usageAccess && isCurrent) daysByPackage[packageName] ?: 0 else null,
                    user = profile.user,
                )
            }
        }.distinctBy { it.key }
            .sortedBy { it.label.lowercase() }

        return AppInventory(profiles, apps, usageAccess)
    }

    /** Re-queries only StorageStatsManager for [targets] so cache/storage clears update the UI immediately. */
    suspend fun refreshStorage(
        context: Context,
        inventory: AppInventory,
        targets: List<ManagedApp>,
        expectChange: Boolean = false,
    ): AppInventory {
        if (!inventory.usageAccess || targets.isEmpty()) return inventory
        val storageStats = context.getSystemService(StorageStatsManager::class.java) ?: return inventory
        val targetMap = targets.associateBy { it.key }
        val updated = HashMap<String, StorageBreakdown>(targetMap.size)
        for ((key, app) in targetMap) {
            var latest = queryStorage(storageStats, app.packageName, app.user)
            if (expectChange && latest != null && latest == app.storage) {
                // installd can lag slightly behind `pm clear` returning
                repeat(2) {
                    kotlinx.coroutines.delay(150)
                    val retry = queryStorage(storageStats, app.packageName, app.user)
                    if (retry != null) {
                        latest = retry
                        if (retry != app.storage) return@repeat
                    }
                }
            }
            if (latest != null) updated[key] = latest
        }
        if (updated.isEmpty()) return inventory
        var changed = false
        val apps = inventory.apps.map { app ->
            val latest = updated[app.key]
            if (latest != null && latest != app.storage) {
                changed = true
                app.copy(storage = latest)
            } else {
                app
            }
        }
        // Reuse the exact same inventory when nothing changed: swapping in an equal-but-new
        // list forces the whole visible LazyColumn to recompose for no reason.
        return if (changed) inventory.copy(apps = apps) else inventory
    }

    private fun queryStorage(
        storageStats: StorageStatsManager,
        packageName: String,
        user: UserHandle,
    ): StorageBreakdown? = runCatching {
        storageStats.queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, user)
            .let { StorageBreakdown(it.appBytes, it.dataBytes, it.cacheBytes) }
    }.getOrNull()

    private fun packageInfoOrNull(packageManager: PackageManager, packageName: String): PackageInfo? = try {
        val flags = PackageManager.GET_PERMISSIONS
        if (Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, flags)
        }
    } catch (_: NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun requestedPermissions(info: PackageInfo): List<AppPermission> = info.requestedPermissions.orEmpty()
        .mapIndexed { index, name ->
            val flags = info.requestedPermissionsFlags?.getOrNull(index) ?: 0
            AppPermission(name, flags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0)
        }

    private fun installerFor(pm: PackageManager, packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            val info = pm.getInstallSourceInfo(packageName)
            info.installingPackageName ?: info.initiatingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }
    } catch (_: Exception) {
        null
    }
}
