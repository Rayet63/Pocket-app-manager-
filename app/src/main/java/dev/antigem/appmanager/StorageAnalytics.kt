package dev.antigem.appmanager

import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URI
import java.text.DecimalFormat

internal enum class AnalyticsProfileFilter(val label: String) {
    PERSONAL("Personal"),
    WORK("Work Profile"),
    SYSTEM("System"),
    DUPLICATES("Duplicates"),
}

internal const val SOURCE_PLAY_STORE = "play_store"
internal const val SOURCE_MOTOROLA = "system:motorola"
internal const val SOURCE_UNKNOWN = "unknown"

private val PLAY_EQUIVALENT_INSTALLERS = setOf(
    "com.android.vending",
    "com.facebook.system",
    "com.facebook.appmanager",
)

internal data class SourceOption(
    val id: String,
    val label: String,
)

internal data class ParsedSourceUrl(
    val normalizedUrl: String,
    val groupId: String,
    val groupLabel: String,
)

internal data class PurposeOption(
    val key: String,
    val label: String,
)

internal val PURPOSE_SUGGESTIONS = listOf(
    "Games",
    "Music",
    "Entertainment",
    "Productivity",
    "Social",
    "Education",
    "AI",
)

private val LEGACY_PURPOSE_NAMES = mapOf(
    "PRODUCTIVITY" to "Productivity & Tools",
    "ENTERTAINMENT" to "Entertainment",
    "MUSIC" to "Music",
    "GAMES" to "Games",
    "AI" to "AI",
    "SOCIAL" to "Social",
    "PHOTOGRAPHY" to "Photography & Creativity",
    "EDUCATION" to "Education",
    "OTHER" to "Other",
)

private val MULTI_PART_TLDS = setOf(
    "co.uk", "org.uk", "net.uk", "ac.uk",
    "com.au", "net.au", "org.au",
    "co.jp", "co.kr", "com.br", "co.in",
)

private val DOMAIN_BRANDS = mapOf(
    "github.com" to ("domain:github.com" to "GitHub"),
    "githubusercontent.com" to ("domain:github.com" to "GitHub"),
    "github.io" to ("domain:github.com" to "GitHub"),
    "f-droid.org" to ("domain:f-droid.org" to "F-Droid"),
    "fdroid.org" to ("domain:f-droid.org" to "F-Droid"),
    "gitlab.com" to ("domain:gitlab.com" to "GitLab"),
    "gitlab.io" to ("domain:gitlab.com" to "GitLab"),
    "codeberg.org" to ("domain:codeberg.org" to "Codeberg"),
    "izzysoft.de" to ("domain:izzysoft.de" to "IzzyOnDroid"),
    "apkmirror.com" to ("domain:apkmirror.com" to "APKMirror"),
    "apkpure.com" to ("domain:apkpure.com" to "APKPure"),
    "uptodown.com" to ("domain:uptodown.com" to "Uptodown"),
    "sourceforge.net" to ("domain:sourceforge.net" to "SourceForge"),
    "itch.io" to ("domain:itch.io" to "itch.io"),
)

internal fun parseAndNormalizeSourceUrl(raw: String): ParsedSourceUrl? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

    val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null

    val rawHost = uri.host?.lowercase()?.trimEnd('.') ?: return null
    if (rawHost.isEmpty() || !rawHost.contains('.')) return null
    val labels = rawHost.split('.')
    val validLabels = labels.all { seg ->
        seg.isNotEmpty() &&
            seg.first().isLetterOrDigit() &&
            seg.last().isLetterOrDigit() &&
            seg.all { ch -> ch.isLetterOrDigit() || ch == '-' }
    }
    if (!validLabels) return null
    val lastLabel = labels.last()
    if (lastLabel.length < 2 && !lastLabel.all { it.isDigit() }) return null

    val strippedHost = when {
        rawHost.startsWith("www.") -> rawHost.removePrefix("www.")
        rawHost.startsWith("m.") -> rawHost.removePrefix("m.")
        rawHost.startsWith("mobile.") -> rawHost.removePrefix("mobile.")
        else -> rawHost
    }
    val hostParts = strippedHost.split('.').filter { it.isNotEmpty() }
    val registrable = when {
        hostParts.size >= 3 && "${hostParts[hostParts.size - 2]}.${hostParts.last()}" in MULTI_PART_TLDS ->
            hostParts.takeLast(3).joinToString(".")
        hostParts.size >= 2 -> hostParts.takeLast(2).joinToString(".")
        else -> strippedHost
    }

    val (groupId, groupLabel) = DOMAIN_BRANDS[registrable] ?: run {
        if (registrable.startsWith("orion") || strippedHost.contains("orionstore")) {
            "domain:$registrable" to "Orion Store"
        } else {
            val baseName = registrable.substringBefore('.')
                .split('-', '_')
                .filter { it.isNotEmpty() }
                .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                .ifBlank { registrable }
            "domain:$registrable" to baseName
        }
    }

    val normalizedUri = runCatching {
        URI(scheme, uri.userInfo, rawHost, uri.port, uri.rawPath, uri.rawQuery, uri.rawFragment).toString()
    }.getOrDefault(candidate)

    return ParsedSourceUrl(
        normalizedUrl = normalizedUri,
        groupId = groupId,
        groupLabel = groupLabel,
    )
}

/**
 * The phone's own maker, detected from Android's manufacturer/brand strings at runtime.
 * Only that brand's preinstalled (system) apps get a brand section: on a Samsung phone the
 * Source filter gains "Samsung", on a Motorola it gains "Motorola", and so on.
 */
private data class DeviceBrand(
    val key: String,
    val label: String,
    val manufacturers: Set<String>,
    val prefixes: List<String>,
    val tokens: List<String> = emptyList(),
    val manufacturerOnly: Boolean = false,
)

private val DEVICE_BRANDS = listOf(
    DeviceBrand("samsung", "Samsung", setOf("samsung"), listOf("com.samsung.", "com.sec."), listOf("samsung")),
    DeviceBrand("xiaomi", "Xiaomi", setOf("xiaomi"), listOf("com.miui.", "com.xiaomi."), listOf("miui", "xiaomi")),
    DeviceBrand("oppo", "Oppo", setOf("oppo"), listOf("com.coloros.", "com.oppo.", "com.oplus."), listOf("oppo", "coloros", "oplus")),
    DeviceBrand("oneplus", "OnePlus", setOf("oneplus"), listOf("com.oneplus.", "com.oplus."), listOf("oneplus")),
    DeviceBrand("vivo", "Vivo", setOf("vivo", "iqoo"), listOf("com.vivo.", "com.iqoo."), listOf("vivo", "iqoo")),
    DeviceBrand("realme", "Realme", setOf("realme"), listOf("com.realme."), listOf("realme")),
    DeviceBrand("motorola", "Motorola", setOf("motorola"), listOf("com.motorola.", "com.lenovo."), listOf("motorola")),
    DeviceBrand("lenovo", "Lenovo", setOf("lenovo"), listOf("com.lenovo."), listOf("lenovo")),
    // Google system apps ship on every phone, so Google only counts on Google hardware (Pixel).
    DeviceBrand("google", "Google", setOf("google"), listOf("com.google.android."), listOf("google"), manufacturerOnly = true),
    DeviceBrand("huawei", "Huawei", setOf("huawei"), listOf("com.huawei."), listOf("huawei")),
    DeviceBrand("honor", "Honor", setOf("honor", "hihonor"), listOf("com.hihonor.", "com.honor."), listOf("honor", "hihonor")),
    DeviceBrand("asus", "Asus", setOf("asus"), listOf("com.asus."), listOf("asus")),
    DeviceBrand("sony", "Sony", setOf("sony"), listOf("com.sonyericsson.", "com.sonymobile."), listOf("sony")),
    DeviceBrand("zte", "ZTE", setOf("zte"), listOf("com.zte."), listOf("zte")),
    DeviceBrand("meizu", "Meizu", setOf("meizu"), listOf("com.meizu.", "com.flyme."), listOf("meizu", "flyme")),
    DeviceBrand("nokia", "Nokia", setOf("nokia", "hmd"), listOf("com.hmdglobal", "com.hmd."), listOf("hmd", "nokia")),
    DeviceBrand("nothing", "Nothing", setOf("nothing"), listOf("com.nothing."), listOf("nothing")),
    DeviceBrand("transsion", "Transsion", setOf("transsion", "tecno", "infinix", "itel"), listOf("com.transsion.", "com.tecno.", "com.infinix."), listOf("transsion", "tecno", "infinix")),
    DeviceBrand("lg", "LG", setOf("lg", "lge", "l&g"), listOf("com.lge."), listOf("lge")),
)

private fun detectedDeviceBrand(): DeviceBrand? {
    val manufacturer = Build.MANUFACTURER?.lowercase().orEmpty()
    val brand = Build.BRAND?.lowercase().orEmpty()
    return DEVICE_BRANDS.firstOrNull { manufacturer in it.manufacturers || brand in it.manufacturers }
        ?: DEVICE_BRANDS.firstOrNull { manufacturer.contains(it.key) || brand.contains(it.key) }
}

private fun brandMatches(brand: DeviceBrand, pkg: String): Boolean =
    brand.prefixes.any { pkg.startsWith(it) } || brand.tokens.any { pkg.contains(it) }

/**
 * The detected device brand for a preinstalled app, or null. When the manufacturer is known,
 * only that brand matches. When it isn't (custom ROMs, odd strings), fall back to the app's
 * own brand prefix so those apps still group instead of landing in Play Store.
 */
private fun deviceBrandFor(app: ManagedApp): DeviceBrand? {
    if (!app.isSystem) return null
    val pkg = app.packageName.lowercase()
    detectedDeviceBrand()?.let { detected ->
        return if (brandMatches(detected, pkg)) detected else null
    }
    return DEVICE_BRANDS.firstOrNull { !it.manufacturerOnly && brandMatches(it, pkg) }
}

private fun isDeviceBrandSystemApp(app: ManagedApp): Boolean = deviceBrandFor(app) != null

internal fun buildPersonalInstallerMap(apps: List<ManagedApp>): Map<String, String> =
    apps.asSequence()
        .filter { it.isPersonal && !it.installer.isNullOrBlank() }
        .associate { it.packageName to it.installer!! }

internal fun buildLearnedInstallerSources(
    apps: List<ManagedApp>,
    manualSources: Map<String, String>,
    personalInstallersByPkg: Map<String, String>,
): Map<String, SourceOption> {
    if (manualSources.isEmpty()) return emptyMap()
    val learned = LinkedHashMap<String, SourceOption>()
    apps.forEach { app ->
        if (app.isSystem || isDeviceBrandSystemApp(app)) return@forEach
        val installer = app.installer?.takeIf { it.isNotBlank() } ?: personalInstallersByPkg[app.packageName] ?: return@forEach
        if (installer in PLAY_EQUIVALENT_INSTALLERS) return@forEach
        val manual = manualSources[app.key] ?: manualSources[app.packageName]
        if (!manual.isNullOrBlank()) {
            val parsed = parseAndNormalizeSourceUrl(manual)
            val option = if (parsed != null) SourceOption(parsed.groupId, parsed.groupLabel)
            else SourceOption("custom:${manual.trim().lowercase()}", manual.trim())
            learned[installer] = option
        }
    }
    return learned
}

internal fun resolveAppSource(
    app: ManagedApp,
    manualSources: Map<String, String> = emptyMap(),
    personalInstallersByPkg: Map<String, String> = emptyMap(),
    learnedInstallerSources: Map<String, SourceOption> = emptyMap(),
): SourceOption {
    val manual = manualSources[app.key] ?: manualSources[app.packageName]
    if (!manual.isNullOrBlank()) {
        val parsed = parseAndNormalizeSourceUrl(manual)
        if (parsed != null) return SourceOption(parsed.groupId, parsed.groupLabel)
        return SourceOption("custom:${manual.trim().lowercase()}", manual.trim())
    }
    deviceBrandFor(app)?.let { brand ->
        return SourceOption("system:${brand.key}", brand.label)
    }
    val effectiveInstaller = app.installer?.takeIf { it.isNotBlank() } ?: personalInstallersByPkg[app.packageName]
    if (effectiveInstaller in PLAY_EQUIVALENT_INSTALLERS || app.isSystem) {
        return SourceOption(SOURCE_PLAY_STORE, "Play Store")
    }
    if (effectiveInstaller != null) {
        learnedInstallerSources[effectiveInstaller]?.let { return it }
    }
    return SourceOption(SOURCE_UNKNOWN, "Unknown")
}

internal fun resolveSourceOptions(
    apps: List<ManagedApp>,
    manualSources: Map<String, String> = emptyMap(),
): List<SourceOption> {
    val personalInstallers = buildPersonalInstallerMap(apps)
    val learnedInstallers = buildLearnedInstallerSources(apps, manualSources, personalInstallers)
    val dynamicCustom = LinkedHashMap<String, SourceOption>()
    apps.forEach { app ->
        val resolved = resolveAppSource(app, manualSources, personalInstallers, learnedInstallers)
        if (resolved.id != SOURCE_PLAY_STORE && resolved.id != SOURCE_UNKNOWN) {
            dynamicCustom[resolved.id] = resolved
        }
    }
    return listOf(
        SourceOption(SOURCE_PLAY_STORE, "Play Store"),
        SourceOption(SOURCE_UNKNOWN, "Unknown"),
    ) + dynamicCustom.values.sortedBy { it.label.lowercase() }
}

internal fun resolveAppPurposeLabel(
    app: ManagedApp,
    manualPurposes: Map<String, String> = emptyMap(),
): String? {
    val raw = (manualPurposes[app.key] ?: manualPurposes[app.packageName])?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    return LEGACY_PURPOSE_NAMES[raw] ?: raw
}

internal fun resolveAppPurposeKey(
    app: ManagedApp,
    manualPurposes: Map<String, String> = emptyMap(),
): String? = resolveAppPurposeLabel(app, manualPurposes)?.lowercase()

internal fun resolvePurposeOptions(
    apps: List<ManagedApp>,
    manualPurposes: Map<String, String> = emptyMap(),
): List<PurposeOption> {
    val byKey = LinkedHashMap<String, String>()
    apps.forEach { app ->
        val label = resolveAppPurposeLabel(app, manualPurposes) ?: return@forEach
        val key = label.lowercase()
        if (key !in byKey) byKey[key] = label
    }
    return byKey.entries
        .map { (k, label) -> PurposeOption(k, label) }
        .sortedBy { it.label.lowercase() }
}

internal fun matchesClassificationFilters(
    app: ManagedApp,
    duplicateCount: Int,
    selectedProfiles: Set<AnalyticsProfileFilter>,
    selectedSourceIds: Set<String>,
    selectedPurposeKeys: Set<String>,
    manualSources: Map<String, String> = emptyMap(),
    manualPurposes: Map<String, String> = emptyMap(),
    personalInstallersByPkg: Map<String, String> = emptyMap(),
    learnedInstallerSources: Map<String, SourceOption> = emptyMap(),
): Boolean {
    val profileMatch = selectedProfiles.isEmpty() || selectedProfiles.any { profile ->
        when (profile) {
            AnalyticsProfileFilter.PERSONAL -> app.isPersonal
            AnalyticsProfileFilter.WORK -> !app.isPersonal && app.profileLabel.contains("work", ignoreCase = true)
            AnalyticsProfileFilter.SYSTEM -> app.isSystem
            AnalyticsProfileFilter.DUPLICATES -> duplicateCount > 1
        }
    }
    if (!profileMatch) return false

    val sourceMatch = selectedSourceIds.isEmpty() ||
        resolveAppSource(app, manualSources, personalInstallersByPkg, learnedInstallerSources).id in selectedSourceIds
    if (!sourceMatch) return false

    if (selectedPurposeKeys.isEmpty()) return true
    val appPurposeKey = resolveAppPurposeKey(app, manualPurposes) ?: return false
    return appPurposeKey in selectedPurposeKeys
}

internal fun readManualSources(prefs: SharedPreferences): Map<String, String> =
    prefs.all.entries.mapNotNull { (k, v) ->
        if (k.startsWith("app_source_") && v is String && v.isNotBlank()) {
            k.removePrefix("app_source_") to v
        } else null
    }.toMap()

internal fun readManualPurposes(prefs: SharedPreferences): Map<String, String> =
    prefs.all.entries.mapNotNull { (k, v) ->
        if (k.startsWith("app_purpose_") && v is String && v.isNotBlank()) {
            val cleaned = LEGACY_PURPOSE_NAMES[v.trim()] ?: v.trim()
            k.removePrefix("app_purpose_") to cleaned
        } else null
    }.toMap()

@Composable
internal fun CompactFilterChip(
    icon: String,
    label: String?,
    active: Boolean,
    sky: Unit,
    height: Dp = 36.dp,
    shape: RoundedCornerShape = RoundedCornerShape(AppSettings.infoCornerRadius.intValue.dp),
    onClick: () -> Unit,
) {
    GlassSurface(
        sky = sky,
        modifier = Modifier
            .height(height)
            .then(if (label == null) Modifier.width(height) else Modifier)
            .jellyBounce(scaleDown = 0.93f, onClick = onClick),
        shape = shape,
    ) {
        Box(
            modifier = if (label == null) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxHeight().padding(horizontal = 10.dp)
            },
            contentAlignment = Alignment.Center,
        ) {
            if (label == null) {
                Text(
                    text = icon,
                    color = if (active) Green else Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = icon,
                        color = if (active) Green else Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = label,
                        color = if (active) Green else Ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MultiSelectDropdownHeader(
    title: String,
    hasSelection: Boolean,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = Green,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
        if (hasSelection) {
            Text(
                "Clear",
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

internal data class StorageSummary(
    val totalApps: Int,
    val measuredApps: Int,
    val unavailableApps: Int,
    val zeroByteApps: Int,
    val totalBytes: Long,
    val appBytes: Long,
    val dataBytes: Long,
    val cacheBytes: Long,
    val sharedApkDeduplicated: Boolean,
)

private data class PieSlice(
    val label: String,
    val bytes: Long,
    val color: Color,
)

internal fun formatAnalyticsBytes(bytes: Long?): String = when {
    bytes == null -> "Unavailable"
    bytes == 0L -> "0 B"
    else -> formatBytes(bytes)
}

internal fun computeStorageSummary(apps: List<ManagedApp>): StorageSummary {
    var measured = 0
    var unavailable = 0
    var zeroBytes = 0
    var dataSum = 0L
    var cacheSum = 0L
    var rawAppCount = 0
    val maxAppByPackage = HashMap<String, Long>(apps.size)

    apps.forEach { app ->
        val total = app.storage.total
        if (total == null) {
            unavailable++
        } else {
            measured++
            if (total == 0L) zeroBytes++
            val a = app.storage.app ?: 0L
            val d = app.storage.data ?: 0L
            val c = app.storage.cache ?: 0L
            rawAppCount++
            val prev = maxAppByPackage[app.packageName]
            if (prev == null || a > prev) maxAppByPackage[app.packageName] = a
            dataSum += d
            cacheSum += c
        }
    }

    val dedupAppSum = maxAppByPackage.values.sum()
    return StorageSummary(
        totalApps = apps.size,
        measuredApps = measured,
        unavailableApps = unavailable,
        zeroByteApps = zeroBytes,
        totalBytes = dedupAppSum + dataSum + cacheSum,
        appBytes = dedupAppSum,
        dataBytes = dataSum,
        cacheBytes = cacheSum,
        sharedApkDeduplicated = rawAppCount > maxAppByPackage.size,
    )
}

internal fun formatStatsCapsule(summary: StorageSummary): String = when {
    summary.measuredApps == 0 -> "${summary.totalApps} · —"
    else -> "${summary.totalApps} · ${formatAnalyticsBytes(summary.totalBytes)}"
}

@Composable
internal fun StorageAnalyticsScreen(
    inventory: AppInventory,
    duplicateCounts: Map<String, Int>,
    usageDisplay: UsageDisplay,
    manualSources: Map<String, String> = emptyMap(),
    manualPurposes: Map<String, String> = emptyMap(),
    refreshing: Boolean,
    onRefresh: () -> Unit,
    sky: Unit,
    onBack: () -> Unit,
    onAppClick: (ManagedApp) -> Unit,
    onListScrollStateChanged: (Boolean) -> Unit,
    onRequestUsageAccess: () -> Unit,
    onClearAllCache: (List<ManagedApp>) -> Unit,
    onClearAppCache: (ManagedApp) -> Unit,
    onClearAppStorage: (ManagedApp) -> Unit,
    onUninstallApp: (ManagedApp) -> Unit,
    onAppInfoApp: (ManagedApp) -> Unit,
) {
    val context = LocalContext.current
    val analyticsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val currentOnListScrollStateChanged by rememberUpdatedState(onListScrollStateChanged)
    LaunchedEffect(analyticsListState.isScrollInProgress) {
        currentOnListScrollStateChanged(analyticsListState.isScrollInProgress)
    }
    DisposableEffect(Unit) { onDispose { currentOnListScrollStateChanged(false) } }
    BackHandler(onBack = onBack)

    var selectedProfiles by remember { mutableStateOf(emptySet<AnalyticsProfileFilter>()) }
    var selectedSourceIds by remember { mutableStateOf(emptySet<String>()) }
    var selectedPurposeKeys by remember { mutableStateOf(emptySet<String>()) }
    var sortDescending by remember { mutableStateOf(true) }
    var cacheOverlayOpen by remember { mutableStateOf(false) }
    var selectedCacheApp by remember { mutableStateOf<ManagedApp?>(null) }
    LaunchedEffect(inventory.apps) {
        selectedCacheApp = selectedCacheApp?.let { selected -> inventory.apps.firstOrNull { it.key == selected.key } }
    }

    var profileMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }
    var purposeMenu by remember { mutableStateOf(false) }

    val personalInstallersByPkg = remember(inventory.apps) {
        buildPersonalInstallerMap(inventory.apps)
    }
    val learnedInstallerSources = remember(inventory.apps, manualSources, personalInstallersByPkg) {
        buildLearnedInstallerSources(inventory.apps, manualSources, personalInstallersByPkg)
    }
    val sourceOptions = remember(inventory.apps, manualSources) {
        resolveSourceOptions(inventory.apps, manualSources)
    }
    val purposeOptions = remember(inventory.apps, manualPurposes) {
        resolvePurposeOptions(inventory.apps, manualPurposes)
    }

    LaunchedEffect(sourceOptions) {
        val validIds = sourceOptions.mapTo(HashSet()) { it.id }
        if (selectedSourceIds.any { it !in validIds }) {
            selectedSourceIds = selectedSourceIds.intersect(validIds)
        }
    }
    LaunchedEffect(purposeOptions) {
        val validKeys = purposeOptions.mapTo(HashSet()) { it.key }
        if (selectedPurposeKeys.any { it !in validKeys }) {
            selectedPurposeKeys = selectedPurposeKeys.intersect(validKeys)
        }
    }

    val filteredApps = remember(
        inventory.apps,
        duplicateCounts,
        selectedProfiles,
        selectedSourceIds,
        selectedPurposeKeys,
        manualSources,
        manualPurposes,
        personalInstallersByPkg,
        sortDescending,
    ) {
        inventory.apps.asSequence()
            .filter { app ->
                matchesClassificationFilters(
                    app = app,
                    duplicateCount = duplicateCounts[app.packageName] ?: 1,
                    selectedProfiles = selectedProfiles,
                    selectedSourceIds = selectedSourceIds,
                    selectedPurposeKeys = selectedPurposeKeys,
                    manualSources = manualSources,
                    manualPurposes = manualPurposes,
                    personalInstallersByPkg = personalInstallersByPkg,
                    learnedInstallerSources = learnedInstallerSources,
                )
            }
            .toList()
            .sortedWith(
                if (sortDescending) {
                    compareByDescending<ManagedApp> { it.storage.total != null }
                        .thenByDescending { it.storage.total ?: -1L }
                        .thenBy { it.label.lowercase() }
                } else {
                    compareByDescending<ManagedApp> { it.storage.total != null }
                        .thenBy { it.storage.total ?: Long.MAX_VALUE }
                        .thenBy { it.label.lowercase() }
                }
            )
    }

    val summary = remember(filteredApps) { computeStorageSummary(filteredApps) }
    val statsCapsuleLabel = remember(summary) { formatStatsCapsule(summary) }
    val anyFilterActive = selectedProfiles.isNotEmpty() ||
        selectedSourceIds.isNotEmpty() ||
        selectedPurposeKeys.isNotEmpty()

    val pieSlices = remember(filteredApps, Green, SecondaryAccent, Muted) {
        val palette = listOf(
            Green,
            SecondaryAccent,
            Color(0xFF42A5F5),
            Color(0xFFFFCA28),
            Color(0xFFAB47BC),
            Color(0xFFEF5350),
            Muted.copy(alpha = 0.72f),
        )
        val positive = filteredApps
            .filter { (it.storage.total ?: 0L) > 0L }
            .sortedByDescending { it.storage.total ?: 0L }
        if (positive.isEmpty()) {
            emptyList()
        } else if (positive.size <= 6) {
            positive.mapIndexed { idx, app ->
                val sliceLabel = if ((duplicateCounts[app.packageName] ?: 1) > 1) "${app.label} (${app.profileLabel})" else app.label
                PieSlice(sliceLabel, app.storage.total ?: 0L, palette[idx % palette.size])
            }
        } else {
            val top = positive.take(6).mapIndexed { idx, app ->
                val sliceLabel = if ((duplicateCounts[app.packageName] ?: 1) > 1) "${app.label} (${app.profileLabel})" else app.label
                PieSlice(sliceLabel, app.storage.total ?: 0L, palette[idx])
            }
            val rest = positive.drop(6)
            val restBytes = rest.sumOf { it.storage.total ?: 0L }
            top + PieSlice("Other (${rest.size})", restBytes, palette[6])
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 6.dp)) {
            GlassSurface(sky, Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassAction("‹", "Back to app list", sky, onBack)
                    Spacer(Modifier.width(10.dp))
                    Text("Storage", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Box(
                        Modifier.weight(1f).padding(horizontal = 7.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Green.copy(alpha = 0.16f))
                                .border(0.75.dp, Green.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                statsCapsuleLabel,
                                color = Green,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ToolChip(if (sortDescending) "↓ Size" else "↑ Size", sky, shape = RoundedCornerShape(22.dp)) {
                        sortDescending = !sortDescending
                    }
                    Spacer(Modifier.width(6.dp))
                    GlassIconAction(
                        description = "Refresh storage",
                        sky = sky,
                        onClick = { if (!refreshing) onRefresh() },
                    ) {
                        RefreshGlyph(
                            color = Green,
                            modifier = Modifier.size(width = 34.dp, height = 40.dp),
                            spinning = refreshing,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val chipHeight = 36.dp
            val chipShape = AppRoundedCornerShape(14.dp)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    CompactFilterChip(
                        icon = "☷",
                        label = if (selectedProfiles.isEmpty()) "Profile" else "Profile · ${selectedProfiles.size}",
                        active = selectedProfiles.isNotEmpty(),
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) { profileMenu = true }
                    GlassDropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                        MultiSelectDropdownHeader("PROFILE", selectedProfiles.isNotEmpty()) {
                            selectedProfiles = emptySet()
                        }
                        AnalyticsProfileFilter.entries.forEach { option ->
                            val checked = option in selectedProfiles
                            GlassDropdownItem(label = option.label, selected = checked, multiSelect = true) {
                                selectedProfiles = if (checked) selectedProfiles - option else selectedProfiles + option
                            }
                        }
                    }
                }
                Box {
                    CompactFilterChip(
                        icon = "⇩",
                        label = if (selectedSourceIds.isEmpty()) "Source" else "Source · ${selectedSourceIds.size}",
                        active = selectedSourceIds.isNotEmpty(),
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) { sourceMenu = true }
                    GlassDropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                        MultiSelectDropdownHeader("SOURCE", selectedSourceIds.isNotEmpty()) {
                            selectedSourceIds = emptySet()
                        }
                        sourceOptions.forEach { option ->
                            val checked = option.id in selectedSourceIds
                            GlassDropdownItem(label = option.label, selected = checked, multiSelect = true) {
                                selectedSourceIds = if (checked) selectedSourceIds - option.id else selectedSourceIds + option.id
                            }
                        }
                    }
                }
                Box {
                    CompactFilterChip(
                        icon = "◈",
                        label = if (selectedPurposeKeys.isEmpty()) "Purpose" else "Purpose · ${selectedPurposeKeys.size}",
                        active = selectedPurposeKeys.isNotEmpty(),
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) { purposeMenu = true }
                    GlassDropdownMenu(expanded = purposeMenu, onDismissRequest = { purposeMenu = false }) {
                        MultiSelectDropdownHeader("PURPOSE", selectedPurposeKeys.isNotEmpty()) {
                            selectedPurposeKeys = emptySet()
                        }
                        if (purposeOptions.isEmpty()) {
                            Text(
                                "Assign a purpose in app details (ⓘ) to group apps here.",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                color = Muted,
                                fontSize = 11.sp,
                            )
                        } else {
                            purposeOptions.forEach { purpose ->
                                val checked = purpose.key in selectedPurposeKeys
                                GlassDropdownItem(label = purpose.label, selected = checked, multiSelect = true) {
                                    selectedPurposeKeys = if (checked) selectedPurposeKeys - purpose.key else selectedPurposeKeys + purpose.key
                                }
                            }
                        }
                    }
                }
                if (anyFilterActive) {
                    CompactFilterChip(
                        icon = "×",
                        label = null,
                        active = true,
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) {
                        selectedProfiles = emptySet()
                        selectedSourceIds = emptySet()
                        selectedPurposeKeys = emptySet()
                    }
                }
            }
        }

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val pullState = rememberPullToRefreshState()
        @OptIn(ExperimentalMaterial3Api::class)
        PullToRefreshBox(
            state = pullState,
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing) onRefresh() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            indicator = { PullRefreshMark(pullState, refreshing, sky) },
        ) {
            LazyColumn(
                state = analyticsListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 14.dp + navBottom),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            item(key = "overview") {
                StorageOverviewCard(
                    summary = summary,
                    usageAccess = inventory.usageAccess,
                    sky = sky,
                    onRequestUsageAccess = onRequestUsageAccess,
                    onCacheClick = { cacheOverlayOpen = true },
                )
            }

            item(key = "chart") {
                StorageChartCard(
                    slices = pieSlices,
                    summary = summary,
                    sky = sky,
                )
            }

            if (filteredApps.isEmpty()) {
                item(key = "empty") {
                    GlassSurface(sky, Modifier.fillMaxWidth(), AppRoundedCornerShape(18.dp)) {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "No applications match the active filters.",
                                color = Muted,
                                fontSize = 12.sp,
                            )
                            if (anyFilterActive) {
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = {
                                    selectedProfiles = emptySet()
                                    selectedSourceIds = emptySet()
                                    selectedPurposeKeys = emptySet()
                                }) {
                                    Text("Reset filters")
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "list-header") {
                    Text(
                        "APPLICATIONS · ${filteredApps.size}",
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        color = Green,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                    )
                }

                items(filteredApps, key = { "analytics:${it.key}" }, contentType = { "analytics-row" }) { app ->
                    AnalyticsAppRow(
                        app = app,
                        usageDisplay = usageDisplay,
                        duplicateCount = duplicateCounts[app.packageName] ?: 1,
                        sky = sky,
                        onClick = { onAppClick(app) },
                    )
                }
            }
        }
        }
    }

    val cacheApps = remember(inventory.apps) { inventory.apps.filter { it.storage.cache != null }.sortedByDescending { it.storage.cache ?: 0L } }
    if (cacheOverlayOpen) {
        Dialog(onDismissRequest = { cacheOverlayOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ApplyDialogDim()
            GlassSurface(sky, Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f), AppRoundedCornerShape(26.dp), surfaceColor = ModalBackground) {
                Column(Modifier.fillMaxSize().padding(14.dp)) {
                    Column(Modifier.fillMaxWidth().weight(1.25f)) {
                        GlassSurface(sky, Modifier.fillMaxWidth().weight(1.15f), AppRoundedCornerShape(20.dp)) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("CACHE", color = Green, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                    Text(formatAnalyticsBytes(cacheApps.sumOf { it.storage.cache ?: 0L }), color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                                    Text("Total cache reported for visible apps", color = Muted, fontSize = 10.sp)
                                }
                                Text("×", Modifier.clickable { cacheOverlayOpen = false }.padding(8.dp), color = Muted, fontSize = 22.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        CacheOverlayAction(
                            "Clear Cache",
                            sky,
                            Modifier.fillMaxWidth().weight(1f),
                            height = null,
                            accent = true,
                        ) { onClearAllCache(cacheApps.filter { (it.storage.cache ?: 0L) > 0L }) }
                    }
                    Spacer(Modifier.height(8.dp))
                    GlassSurface(sky, Modifier.fillMaxWidth().weight(2f), AppRoundedCornerShape(20.dp)) {
                        LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(cacheApps, key = { "cache:${it.key}" }) { app ->
                                GlassSurface(sky, Modifier.fillMaxWidth().height(48.dp).clickable { selectedCacheApp = app }, AppRoundedCornerShape(13.dp)) {
                                    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AppIconShell(app.icon, app.label, size = 30.dp)
                                        Spacer(Modifier.width(9.dp))
                                        Text(app.label, Modifier.weight(1f), color = Ink, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(formatAnalyticsBytes(app.storage.cache), color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    selectedCacheApp?.let { app ->
        Dialog(onDismissRequest = { selectedCacheApp = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ApplyDialogDim()
            GlassSurface(sky, Modifier.fillMaxWidth(.90f), AppRoundedCornerShape(24.dp), surfaceColor = ModalBackground) {
                Column(Modifier.padding(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CacheMetric("Total Data", app.storage.total, sky)
                        CacheMetric("App Data", app.storage.app, sky)
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CacheMetric("User Data", app.storage.data, sky)
                        CacheMetric("Cache Data", app.storage.cache, sky)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CacheOverlayAction("Clear Cache", sky, Modifier.weight(1f)) { onClearAppCache(app) }
                        CacheOverlayAction("Clear Storage", sky, Modifier.weight(1f)) { onClearAppStorage(app) }
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CacheOverlayAction("App info", sky, Modifier.weight(1f)) { onAppInfoApp(app) }
                        CacheOverlayAction("Uninstall", sky, Modifier.weight(1f)) { onUninstallApp(app) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageOverviewCard(
    summary: StorageSummary,
    usageAccess: Boolean,
    sky: Unit,
    onRequestUsageAccess: () -> Unit,
    onCacheClick: () -> Unit,
) {
    GlassSurface(sky, Modifier.fillMaxWidth(), AppRoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("MEASURED STORAGE", color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            !usageAccess && summary.measuredApps == 0 -> "Unavailable"
                            summary.measuredApps == 0 -> "Unavailable"
                            else -> formatAnalyticsBytes(summary.totalBytes)
                        },
                        color = Ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${summary.totalApps} total", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    val statusText = when {
                        !usageAccess && summary.measuredApps == 0 -> "Usage access required"
                        summary.unavailableApps == 0 -> "All measured"
                        else -> "${summary.measuredApps} measured · ${summary.unavailableApps} unavailable"
                    }
                    Text(statusText, color = Muted, fontSize = 10.sp)
                }
            }
            if (summary.measuredApps > 0) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverviewStatPill("App", formatAnalyticsBytes(summary.appBytes), Modifier.weight(1f))
                    OverviewStatPill("Data", formatAnalyticsBytes(summary.dataBytes), Modifier.weight(1f))
                    OverviewStatPill("Cache", formatAnalyticsBytes(summary.cacheBytes), Modifier.weight(1f), onCacheClick)
                }
                if (summary.zeroByteApps > 0 || summary.sharedApkDeduplicated) {
                    Spacer(Modifier.height(6.dp))
                    val notes = buildList {
                        if (summary.zeroByteApps > 0) add("${summary.zeroByteApps} reported 0 B")
                        if (summary.sharedApkDeduplicated) add("shared APKs counted once across profiles")
                    }.joinToString(" · ")
                    Text(notes, color = Muted, fontSize = 9.sp)
                }
            } else if (!usageAccess) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android requires Usage access to query app, data, and cache sizes.",
                    color = Muted,
                    fontSize = 10.sp,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onRequestUsageAccess,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("Allow Usage access ›", fontSize = 11.sp, color = Green)
                }
            }
        }
    }
}

@Composable
private fun OverviewStatPill(label: String, value: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .clip(AppRoundedCornerShape(12.dp))
            .background(ModalInsetFill)
            .border(0.5.dp, ModalInsetBorder, AppRoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Text(label, color = Muted, fontSize = 9.sp)
        Text(value, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RowScope.CacheMetric(label: String, bytes: Long?, sky: Unit) {
    val accent = when (label) {
        "App Data" -> SecondaryAccent
        "User Data" -> Color(0xFF88A9FF)
        "Cache Data" -> Color(0xFFFFB76E)
        else -> Green
    }
    GlassSurface(sky, Modifier.weight(1f).height(74.dp), AppRoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.width(28.dp).height(3.dp).clip(CircleShape).background(accent))
            Text(label, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Medium)
            Text(formatAnalyticsBytes(bytes), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun CacheOverlayAction(
    label: String,
    sky: Unit,
    modifier: Modifier,
    height: Dp? = 42.dp,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val sized = if (height != null) modifier.height(height) else modifier
    GlassSurface(sky, sized.jellyBounce(scaleDown = .96f, onClick = onClick), AppRoundedCornerShape(14.dp)) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (accent) Modifier.background(Green.copy(alpha = 0.14f)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = if (accent) Green else Ink,
                fontSize = if (height == null) 13.sp else 11.sp,
                fontWeight = if (accent) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun StorageChartCard(
    slices: List<PieSlice>,
    summary: StorageSummary,
    sky: Unit,
) {
    GlassSurface(sky, Modifier.fillMaxWidth(), AppRoundedCornerShape(20.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("STORAGE DISTRIBUTION", color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(10.dp))
            val sliceTotal = remember(slices) { slices.sumOf { it.bytes } }
            if (slices.isEmpty() || sliceTotal <= 0L) {
                Text(
                    when {
                        summary.totalApps == 0 -> "No apps in current view."
                        summary.unavailableApps == summary.totalApps -> "Storage measurements are unavailable for these apps."
                        else -> "All measured apps in this view report 0 B."
                    },
                    color = Muted,
                    fontSize = 11.sp,
                )
            } else {
                val trackColor = if (IsDarkAppearance) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                            val strokeWidth = 18.dp.toPx()
                            drawCircle(
                                color = trackColor,
                                style = Stroke(width = strokeWidth),
                            )
                            var startAngle = -90f
                            slices.forEach { slice ->
                                val rawSweep = (slice.bytes.toDouble() / sliceTotal.toDouble() * 360.0).toFloat()
                                val gap = if (slices.size > 1 && rawSweep > 4f) 1.8f else 0f
                                val sweep = (rawSweep - gap).coerceAtLeast(0.5f)
                                drawArc(
                                    color = slice.color,
                                    startAngle = startAngle + gap * 0.5f,
                                    sweepAngle = sweep,
                                    useCenter = false,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                                )
                                startAngle += rawSweep
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                formatAnalyticsBytes(sliceTotal),
                                color = Ink,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text("measured", color = Muted, fontSize = 8.sp)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val pctFormat = remember { DecimalFormat("0.0") }
                        slices.forEach { slice ->
                            val pct = slice.bytes.toDouble() / sliceTotal.toDouble() * 100.0
                            val pctText = if (pct < 0.1) "<0.1%" else "${pctFormat.format(pct)}%"
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(slice.color, CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    slice.label,
                                    modifier = Modifier.weight(1f),
                                    color = Ink,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${formatAnalyticsBytes(slice.bytes)} · $pctText",
                                    color = Muted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                if (summary.unavailableApps > 0 || summary.zeroByteApps > 0) {
                    Spacer(Modifier.height(8.dp))
                    val excludedNote = buildList {
                        if (summary.unavailableApps > 0) add("${summary.unavailableApps} unavailable excluded")
                        if (summary.zeroByteApps > 0) add("${summary.zeroByteApps} at 0 B")
                    }.joinToString(" · ")
                    Text(excludedNote, color = Muted, fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsAppRow(
    app: ManagedApp,
    usageDisplay: UsageDisplay,
    duplicateCount: Int,
    sky: Unit,
    onClick: () -> Unit,
) {
    GlassSurface(sky, Modifier.fillMaxWidth().jellyBounce(scaleDown = 0.96f, onClick = onClick), AppRoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconShell(app.icon, app.label, size = 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        app.label,
                        color = Ink,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (duplicateCount > 1) {
                        Spacer(Modifier.width(5.dp))
                        TinyBadge(app.profileLabel)
                    }
                }
                Spacer(Modifier.height(2.dp))
                val breakdown = if (app.storage.total != null) {
                    "App ${formatAnalyticsBytes(app.storage.app)} · Data ${formatAnalyticsBytes(app.storage.data)} · Cache ${formatAnalyticsBytes(app.storage.cache)}"
                } else {
                    "${app.profileLabel} · Storage unavailable"
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(breakdown, Modifier.weight(1f), color = Muted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    usageDisplayText(app, usageDisplay)?.let { Text(it, color = Green, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                formatAnalyticsBytes(app.storage.total),
                color = if (app.storage.total != null) Green else Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
