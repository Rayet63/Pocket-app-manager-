package dev.antigem.appmanager

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val VT_API_BASE = "https://www.virustotal.com/api/v3"
private const val VT_WEB_FILE_URL = "https://www.virustotal.com/gui/file/"
private const val VT_KEY_ALIAS = "vt_api_key_master"
private const val VT_SECURE_PREFS = "vt_secure_prefs"
private const val VT_CACHE_PREFS = "vt_scan_cache"
private const val VT_PREF_KEY_CT = "api_key_ct"
private const val VT_PREF_KEY_IV = "api_key_iv"
private const val VT_PREF_REPORTS = "reports_json"
private const val VT_PREF_AUTO_SCAN = "auto_scan_enabled"
private const val VT_PREF_COOLDOWN = "quota_cooldown_until"
private const val VT_DIRECT_UPLOAD_MAX = 32L * 1024L * 1024L
private const val VT_LARGE_UPLOAD_MAX = 650L * 1024L * 1024L
private const val VT_MIN_SPACING_MS = 15_500L
private val VT_OUTDATED_AGE_MS = TimeUnit.DAYS.toMillis(7)
private const val VT_JOB_ID = 4401

internal enum class VtStatus(val label: String) {
    NOT_SCANNED("Not scanned"),
    SCANNING("Scanning"),
    CLEAN_PER_VT("Clean according to available results"),
    SUSPICIOUS("Suspicious"),
    MALICIOUS("Malicious"),
    NO_REPORT("No VirusTotal report"),
    UNAVAILABLE("Scan unavailable"),
}

internal data class ApkFingerprint(
    val baseSha256: String?,
    val apkCount: Int,
    val totalBytes: Long,
    val baseApkFile: File?,
    val baseApkSize: Long,
    val combinedFingerprint: String?,
    val unavailableReason: String?,
)

internal data class VtScanReport(
    val appKey: String,
    val packageName: String,
    val status: VtStatus,
    val malicious: Int = 0,
    val suspicious: Int = 0,
    val harmless: Int = 0,
    val undetected: Int = 0,
    val otherCount: Int = 0,
    val lastAnalysisEpochSec: Long? = null,
    val scannedAtMillis: Long = System.currentTimeMillis(),
    val baseSha256: String? = null,
    val combinedFingerprint: String? = null,
    val apkCount: Int = 1,
    val errorNote: String? = null,
) {
    val cleanTotal: Int get() = harmless + undetected
    val totalEngines: Int get() = malicious + suspicious + harmless + undetected + otherCount

    fun isOutdated(currentFingerprint: String?, now: Long = System.currentTimeMillis()): Boolean {
        if (status == VtStatus.NOT_SCANNED || status == VtStatus.SCANNING) return false
        if (currentFingerprint != null && combinedFingerprint != null && currentFingerprint != combinedFingerprint) return true
        return (now - scannedAtMillis) > VT_OUTDATED_AGE_MS
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("appKey", appKey)
        put("packageName", packageName)
        put("status", status.name)
        put("malicious", malicious)
        put("suspicious", suspicious)
        put("harmless", harmless)
        put("undetected", undetected)
        put("otherCount", otherCount)
        if (lastAnalysisEpochSec != null) put("lastAnalysisEpochSec", lastAnalysisEpochSec)
        put("scannedAtMillis", scannedAtMillis)
        if (baseSha256 != null) put("baseSha256", baseSha256)
        if (combinedFingerprint != null) put("combinedFingerprint", combinedFingerprint)
        put("apkCount", apkCount)
        if (errorNote != null) put("errorNote", errorNote)
    }

    companion object {
        fun fromJson(obj: JSONObject): VtScanReport? = runCatching {
            VtScanReport(
                appKey = obj.getString("appKey"),
                packageName = obj.getString("packageName"),
                status = VtStatus.valueOf(obj.getString("status")).let {
                    if (it == VtStatus.SCANNING) VtStatus.UNAVAILABLE else it
                },
                malicious = obj.optInt("malicious", 0),
                suspicious = obj.optInt("suspicious", 0),
                harmless = obj.optInt("harmless", 0),
                undetected = obj.optInt("undetected", 0),
                otherCount = obj.optInt("otherCount", 0),
                lastAnalysisEpochSec = if (obj.has("lastAnalysisEpochSec") && !obj.isNull("lastAnalysisEpochSec")) obj.getLong("lastAnalysisEpochSec") else null,
                scannedAtMillis = obj.optLong("scannedAtMillis", 0L),
                baseSha256 = obj.optString("baseSha256", "").takeIf { it.isNotEmpty() },
                combinedFingerprint = obj.optString("combinedFingerprint", "").takeIf { it.isNotEmpty() },
                apkCount = obj.optInt("apkCount", 1),
                errorNote = obj.optString("errorNote", "").takeIf { it.isNotEmpty() },
            )
        }.getOrNull()
    }
}

internal object VtKeyStore {
    private fun prefs(context: Context) = context.getSharedPreferences(VT_SECURE_PREFS, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(VT_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            VT_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun hasKey(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(VT_PREF_KEY_CT, null).isNullOrBlank() && !p.getString(VT_PREF_KEY_IV, null).isNullOrBlank()
    }

    fun saveKey(context: Context, rawKey: String): Boolean = runCatching {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs(context).edit()
            .putString(VT_PREF_KEY_CT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .putString(VT_PREF_KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
        true
    }.getOrDefault(false)

    fun loadKey(context: Context): String? = runCatching {
        val p = prefs(context)
        val ctB64 = p.getString(VT_PREF_KEY_CT, null) ?: return null
        val ivB64 = p.getString(VT_PREF_KEY_IV, null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun clearKey(context: Context) {
        prefs(context).edit().remove(VT_PREF_KEY_CT).remove(VT_PREF_KEY_IV).apply()
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(VT_KEY_ALIAS)) ks.deleteEntry(VT_KEY_ALIAS)
        }
    }
}

internal object VtCacheStore {
    private val ioLock = Any()

    private fun prefs(context: Context) = context.getSharedPreferences(VT_CACHE_PREFS, Context.MODE_PRIVATE)

    fun loadReports(context: Context): Map<String, VtScanReport> = synchronized(ioLock) {
        val raw = prefs(context).getString(VT_PREF_REPORTS, null) ?: return emptyMap()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, VtScanReport>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            obj.optJSONObject(k)?.let { VtScanReport.fromJson(it) }?.let { report ->
                out[k] = report
            }
        }
        out
    }

    fun saveReport(context: Context, report: VtScanReport): Map<String, VtScanReport> = synchronized(ioLock) {
        val current = loadReports(context).toMutableMap()
        current[report.appKey] = report
        writeReportsLocked(context, current)
        current
    }

    fun clearReports(context: Context) = synchronized(ioLock) {
        prefs(context).edit().remove(VT_PREF_REPORTS).apply()
    }

    private fun writeReportsLocked(context: Context, reports: Map<String, VtScanReport>) {
        val root = JSONObject()
        reports.forEach { (key, report) -> root.put(key, report.toJson()) }
        prefs(context).edit().putString(VT_PREF_REPORTS, root.toString()).apply()
    }

    fun isAutoScanEnabled(context: Context): Boolean = prefs(context).getBoolean(VT_PREF_AUTO_SCAN, false)

    fun setAutoScanEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(VT_PREF_AUTO_SCAN, enabled).apply()
    }

    fun cooldownUntil(context: Context): Long = prefs(context).getLong(VT_PREF_COOLDOWN, 0L)

    fun setCooldown(context: Context, untilMs: Long) {
        prefs(context).edit().putLong(VT_PREF_COOLDOWN, untilMs).apply()
    }
}

internal data class VtKeyValidationResult(val valid: Boolean, val message: String)

internal object VtEngine {
    private val rateMutex = Mutex()
    @Volatile
    private var lastRequestAtMs: Long = 0L

    fun isNetworkOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    fun inspectApkFiles(context: Context, app: ManagedApp): ApkFingerprint {
        if (app.permissions == null && !app.isPersonal) {
            return ApkFingerprint(null, 0, 0L, null, 0L, null, "APK paths restricted for ${app.profileLabel}")
        }
        val info = runCatching { context.packageManager.getApplicationInfo(app.packageName, 0) }.getOrNull()
            ?: return ApkFingerprint(null, 0, 0L, null, 0L, null, "Package info unavailable from Android")

        val basePath = info.sourceDir
        if (basePath.isNullOrBlank()) {
            return ApkFingerprint(null, 0, 0L, null, 0L, null, "Base APK location unavailable")
        }
        val baseFile = File(basePath)
        if (!baseFile.exists() || !baseFile.canRead()) {
            return ApkFingerprint(null, 0, 0L, null, 0L, null, "Base APK cannot be read by this profile")
        }

        val allFiles = buildList {
            add(baseFile)
            info.splitSourceDirs.orEmpty().map(::File).filter { it.exists() && it.canRead() }.forEach(::add)
        }
        val baseHash = runCatching { sha256File(baseFile) }.getOrNull()
            ?: return ApkFingerprint(null, allFiles.size, baseFile.length(), baseFile, baseFile.length(), null, "Failed to hash base APK")

        val splitHashes = allFiles.drop(1).mapNotNull { runCatching { sha256File(it) }.getOrNull() }.sorted()
        val combined = if (splitHashes.isEmpty()) baseHash else sha256String((listOf(baseHash) + splitHashes).joinToString(":"))
        val totalBytes = allFiles.sumOf { it.length() }

        return ApkFingerprint(
            baseSha256 = baseHash,
            apkCount = allFiles.size,
            totalBytes = totalBytes,
            baseApkFile = baseFile,
            baseApkSize = baseFile.length(),
            combinedFingerprint = combined,
            unavailableReason = null,
        )
    }

    suspend fun validateApiKey(context: Context, candidateKey: String): VtKeyValidationResult = withContext(Dispatchers.IO) {
        val key = candidateKey.trim()
        if (key.isEmpty()) return@withContext VtKeyValidationResult(false, "Enter a VirusTotal API key first.")
        if (!isNetworkOnline(context)) return@withContext VtKeyValidationResult(false, "Offline: connect to internet to validate key.")
        val response = executeGet("$VT_API_BASE/popular_threat_categories", key)
        when (response.code) {
            200 -> VtKeyValidationResult(true, "Connected — VirusTotal API key is valid.")
            401, 403 -> VtKeyValidationResult(false, "Rejected (${response.code}) — check your VirusTotal API key.")
            429 -> VtKeyValidationResult(false, "Rate limit exceeded (429). Wait a minute and try again.")
            -1 -> VtKeyValidationResult(false, response.error ?: "Network error reaching VirusTotal.")
            else -> VtKeyValidationResult(false, "VirusTotal returned HTTP ${response.code}.")
        }
    }

    suspend fun scanApp(
        context: Context,
        app: ManagedApp,
        enforceRateSpacing: Boolean = false,
        onWaitingQuota: ((String) -> Unit)? = null,
    ): VtScanReport = withContext(Dispatchers.IO) {
        val fingerprint = inspectApkFiles(context, app)
        if (fingerprint.baseSha256 == null) {
            return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                apkCount = fingerprint.apkCount,
                errorNote = fingerprint.unavailableReason ?: "APK unavailable",
            )
        }

        val apiKey = VtKeyStore.loadKey(context)
            ?: return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                baseSha256 = fingerprint.baseSha256,
                combinedFingerprint = fingerprint.combinedFingerprint,
                apkCount = fingerprint.apkCount,
                errorNote = "Configure your VirusTotal API key in Settings.",
            )

        if (!isNetworkOnline(context)) {
            return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                baseSha256 = fingerprint.baseSha256,
                combinedFingerprint = fingerprint.combinedFingerprint,
                apkCount = fingerprint.apkCount,
                errorNote = "Offline — cached results stay visible until back online.",
            )
        }

        val cooldownRemaining = VtCacheStore.cooldownUntil(context) - System.currentTimeMillis()
        if (cooldownRemaining > 0L) {
            if (!enforceRateSpacing) {
                val secs = (cooldownRemaining / 1000L).coerceAtLeast(1L)
                return@withContext VtScanReport(
                    appKey = app.key,
                    packageName = app.packageName,
                    status = VtStatus.UNAVAILABLE,
                    baseSha256 = fingerprint.baseSha256,
                    combinedFingerprint = fingerprint.combinedFingerprint,
                    apkCount = fingerprint.apkCount,
                    errorNote = "API quota cooldown (${secs}s remaining).",
                )
            }
            onWaitingQuota?.invoke("Waiting ${(cooldownRemaining / 1000L).coerceAtLeast(1L)}s for API quota...")
            delay(cooldownRemaining)
        }

        awaitQuotaSlot(enforceRateSpacing, onWaitingQuota)

        val res = executeGet("$VT_API_BASE/files/${fingerprint.baseSha256}", apiKey)
        parseFileResponse(context, app, fingerprint, res)
    }

    suspend fun uploadBaseApkWithConsent(
        context: Context,
        app: ManagedApp,
        fingerprint: ApkFingerprint,
        onStage: (String) -> Unit,
    ): VtScanReport = withContext(Dispatchers.IO) {
        val file = fingerprint.baseApkFile
        val sha = fingerprint.baseSha256
        if (file == null || sha == null || !file.canRead()) {
            return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                errorNote = "Base APK is unavailable for upload.",
            )
        }
        val size = file.length()
        if (size > VT_LARGE_UPLOAD_MAX) {
            return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                baseSha256 = sha,
                combinedFingerprint = fingerprint.combinedFingerprint,
                apkCount = fingerprint.apkCount,
                errorNote = "APK exceeds VirusTotal API v3 650 MB limit (${formatBytes(size)}).",
            )
        }
        val apiKey = VtKeyStore.loadKey(context)
            ?: return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                baseSha256 = sha,
                errorNote = "VirusTotal API key not configured.",
            )
        if (!isNetworkOnline(context)) {
            return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.UNAVAILABLE,
                baseSha256 = sha,
                errorNote = "Offline — upload requires an active internet connection.",
            )
        }

        val uploadUrl = if (size <= VT_DIRECT_UPLOAD_MAX) {
            "$VT_API_BASE/files"
        } else {
            onStage("Requesting large-file upload slot...")
            awaitQuotaSlot(true) { onStage(it) }
            val slotRes = executeGet("$VT_API_BASE/files/upload_url", apiKey)
            if (slotRes.code != 200 || slotRes.body == null) {
                return@withContext errorReportFromHttp(context, app, fingerprint, slotRes, "Failed to obtain upload URL")
            }
            val parsedUrl = runCatching { JSONObject(slotRes.body).optString("data") }.getOrNull()
            if (parsedUrl.isNullOrBlank()) {
                return@withContext VtScanReport(
                    appKey = app.key,
                    packageName = app.packageName,
                    status = VtStatus.UNAVAILABLE,
                    baseSha256 = sha,
                    combinedFingerprint = fingerprint.combinedFingerprint,
                    apkCount = fingerprint.apkCount,
                    errorNote = "VirusTotal did not return a valid upload URL.",
                )
            }
            parsedUrl
        }

        onStage("Uploading ${file.name} (${formatBytes(size)})...")
        awaitQuotaSlot(true) { onStage(it) }
        val uploadRes = executeMultipartUpload(uploadUrl, apiKey, file)
        if (uploadRes.code !in 200..299 || uploadRes.body == null) {
            return@withContext errorReportFromHttp(context, app, fingerprint, uploadRes, "APK upload failed")
        }

        val analysisId = runCatching { JSONObject(uploadRes.body).getJSONObject("data").getString("id") }.getOrNull()
            ?: return@withContext VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.NO_REPORT,
                baseSha256 = sha,
                combinedFingerprint = fingerprint.combinedFingerprint,
                apkCount = fingerprint.apkCount,
                errorNote = "Uploaded, but analysis ID was missing. Tap Recheck shortly.",
            )

        for (attempt in 1..4) {
            onStage("Waiting for VirusTotal analysis ($attempt/4)...")
            awaitQuotaSlot(true) { onStage(it) }
            val analysisRes = executeGet("$VT_API_BASE/analyses/$analysisId", apiKey)
            if (analysisRes.code == 429) {
                return@withContext errorReportFromHttp(context, app, fingerprint, analysisRes, "Uploaded; rate limit hit while polling")
            }
            if (analysisRes.code == 200 && analysisRes.body != null) {
                val attrs = runCatching { JSONObject(analysisRes.body).getJSONObject("data").getJSONObject("attributes") }.getOrNull()
                if (attrs?.optString("status") == "completed") {
                    awaitQuotaSlot(true) { onStage(it) }
                    val finalRes = executeGet("$VT_API_BASE/files/$sha", apiKey)
                    if (finalRes.code == 200) {
                        return@withContext parseFileResponse(context, app, fingerprint, finalRes)
                    }
                    val stats = attrs.optJSONObject("stats")
                    if (stats != null) {
                        return@withContext reportFromStats(app, fingerprint, stats, attrs.optLong("date").takeIf { it > 0L })
                    }
                }
            }
        }

        VtScanReport(
            appKey = app.key,
            packageName = app.packageName,
            status = VtStatus.NO_REPORT,
            baseSha256 = sha,
            combinedFingerprint = fingerprint.combinedFingerprint,
            apkCount = fingerprint.apkCount,
            errorNote = "APK uploaded and queued on VirusTotal. Tap Recheck in a minute for engine results.",
        )
    }

    private suspend fun awaitQuotaSlot(enforceSpacing: Boolean, onWait: ((String) -> Unit)?) {
        rateMutex.withLock {
            val elapsed = System.currentTimeMillis() - lastRequestAtMs
            if (enforceSpacing && lastRequestAtMs > 0L && elapsed < VT_MIN_SPACING_MS) {
                val waitMs = VT_MIN_SPACING_MS - elapsed
                onWait?.invoke("Rate-limit spacing: waiting ${(waitMs / 1000L).coerceAtLeast(1L)}s...")
                delay(waitMs)
            }
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private fun parseFileResponse(
        context: Context,
        app: ManagedApp,
        fingerprint: ApkFingerprint,
        res: HttpResult,
    ): VtScanReport {
        val sha = fingerprint.baseSha256
        return when (res.code) {
            200 -> {
                val body = res.body ?: return errorReportFromHttp(context, app, fingerprint, res, "Empty VirusTotal response")
                val attrs = runCatching { JSONObject(body).getJSONObject("data").getJSONObject("attributes") }.getOrNull()
                    ?: return VtScanReport(
                        appKey = app.key,
                        packageName = app.packageName,
                        status = VtStatus.UNAVAILABLE,
                        baseSha256 = sha,
                        combinedFingerprint = fingerprint.combinedFingerprint,
                        apkCount = fingerprint.apkCount,
                        errorNote = "Unexpected VirusTotal response format.",
                    )
                val stats = attrs.optJSONObject("last_analysis_stats")
                    ?: return VtScanReport(
                        appKey = app.key,
                        packageName = app.packageName,
                        status = VtStatus.NO_REPORT,
                        baseSha256 = sha,
                        combinedFingerprint = fingerprint.combinedFingerprint,
                        apkCount = fingerprint.apkCount,
                        errorNote = "VirusTotal has metadata but no analysis stats yet.",
                    )
                val epoch = attrs.optLong("last_analysis_date", -1L).takeIf { it > 0L }
                reportFromStats(app, fingerprint, stats, epoch)
            }
            404 -> VtScanReport(
                appKey = app.key,
                packageName = app.packageName,
                status = VtStatus.NO_REPORT,
                baseSha256 = sha,
                combinedFingerprint = fingerprint.combinedFingerprint,
                apkCount = fingerprint.apkCount,
                errorNote = "No existing VirusTotal report for this APK hash.",
            )
            else -> errorReportFromHttp(context, app, fingerprint, res, "VirusTotal request failed")
        }
    }

    private fun reportFromStats(
        app: ManagedApp,
        fingerprint: ApkFingerprint,
        stats: JSONObject,
        epochSec: Long?,
    ): VtScanReport {
        val malicious = stats.optInt("malicious", 0)
        val suspicious = stats.optInt("suspicious", 0)
        val harmless = stats.optInt("harmless", 0)
        val undetected = stats.optInt("undetected", 0)
        val other = stats.optInt("timeout", 0) +
            stats.optInt("confirmed-timeout", 0) +
            stats.optInt("failure", 0) +
            stats.optInt("type-unsupported", 0)

        val status = when {
            malicious > 0 -> VtStatus.MALICIOUS
            suspicious > 0 -> VtStatus.SUSPICIOUS
            else -> VtStatus.CLEAN_PER_VT
        }
        val note = if (fingerprint.apkCount > 1) "Checked base APK SHA-256 (${fingerprint.apkCount} APK splits on device)." else null
        return VtScanReport(
            appKey = app.key,
            packageName = app.packageName,
            status = status,
            malicious = malicious,
            suspicious = suspicious,
            harmless = harmless,
            undetected = undetected,
            otherCount = other,
            lastAnalysisEpochSec = epochSec,
            scannedAtMillis = System.currentTimeMillis(),
            baseSha256 = fingerprint.baseSha256,
            combinedFingerprint = fingerprint.combinedFingerprint,
            apkCount = fingerprint.apkCount,
            errorNote = note,
        )
    }

    private fun errorReportFromHttp(
        context: Context,
        app: ManagedApp,
        fingerprint: ApkFingerprint,
        res: HttpResult,
        fallback: String,
    ): VtScanReport {
        val note = when (res.code) {
            401, 403 -> "Invalid or unauthorized VirusTotal API key (${res.code})."
            429 -> {
                val cooldownSec = (res.retryAfterSec ?: 60L).coerceIn(15L, 300L)
                VtCacheStore.setCooldown(context, System.currentTimeMillis() + cooldownSec * 1000L)
                "VirusTotal API rate limit hit (429). Cooling down ${cooldownSec}s."
            }
            in 500..599 -> "VirusTotal service temporarily unavailable (${res.code})."
            -1 -> res.error ?: "Network error contacting VirusTotal."
            else -> "$fallback (HTTP ${res.code})."
        }
        return VtScanReport(
            appKey = app.key,
            packageName = app.packageName,
            status = VtStatus.UNAVAILABLE,
            baseSha256 = fingerprint.baseSha256,
            combinedFingerprint = fingerprint.combinedFingerprint,
            apkCount = fingerprint.apkCount,
            errorNote = note,
        )
    }

    private data class HttpResult(val code: Int, val body: String?, val retryAfterSec: Long? = null, val error: String? = null)

    private fun executeGet(url: String, apiKey: String): HttpResult = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("x-apikey", apiKey)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }
            val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull()
            HttpResult(code, body, retryAfter)
        } finally {
            conn.disconnect()
        }
    }.getOrElse { ex ->
        HttpResult(-1, null, error = if (ex is IOException) "Network connection failed or timed out." else "Request error.")
    }

    private fun executeMultipartUpload(url: String, apiKey: String, file: File): HttpResult = runCatching {
        val boundary = "----PocketAppManagerVt${System.currentTimeMillis()}"
        val head = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name.replace("\"", "")}\"\r\nContent-Type: application/vnd.android.package-archive\r\n\r\n".toByteArray()
        val tail = "\r\n--$boundary--\r\n".toByteArray()
        val totalLen = head.size + file.length() + tail.size

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 120_000
            setFixedLengthStreamingMode(totalLen)
            setRequestProperty("x-apikey", apiKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            DataOutputStream(conn.outputStream).use { out ->
                out.write(head)
                BufferedInputStream(FileInputStream(file), 65_536).use { input ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                }
                out.write(tail)
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }
            val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull()
            HttpResult(code, body, retryAfter)
        } finally {
            conn.disconnect()
        }
    }.getOrElse { ex ->
        HttpResult(-1, null, error = if (ex is IOException) "Upload connection interrupted." else "Upload failed.")
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file), 65_536).use { input ->
            val buf = ByteArray(65_536)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256String(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

internal object VtScheduler {
    fun sync(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val enabled = VtCacheStore.isAutoScanEnabled(context) && VtKeyStore.hasKey(context)
        if (!enabled) {
            scheduler.cancel(VT_JOB_ID)
            return
        }
        val alreadyScheduled = scheduler.allPendingJobs.any { it.id == VT_JOB_ID }
        if (alreadyScheduled) return
        val info = JobInfo.Builder(VT_JOB_ID, ComponentName(context, VtScanJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(true)
            .setPeriodic(TimeUnit.HOURS.toMillis(6))
            // shortcut: not persisted across reboot because Manifest has no RECEIVE_BOOT_COMPLETED permission.
            .setPersisted(false)
            .build()
        scheduler.schedule(info)
    }
}

class VtScanJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!VtCacheStore.isAutoScanEnabled(applicationContext) || !VtKeyStore.hasKey(applicationContext)) {
            jobFinished(params, false)
            return false
        }
        activeJob = serviceScope.launch {
            try {
                if (!VtEngine.isNetworkOnline(applicationContext)) return@launch
                if (VtCacheStore.cooldownUntil(applicationContext) > System.currentTimeMillis()) return@launch

                val inventory = AppRepository.load(applicationContext)
                val cached = VtCacheStore.loadReports(applicationContext)
                val now = System.currentTimeMillis()
                // Hash-only background scan of up to 4 stale/unscanned personal apps to respect 4 req/min quota.
                val candidates = inventory.apps.asSequence()
                    .filter { it.isPersonal }
                    .mapNotNull { app ->
                        val fp = VtEngine.inspectApkFiles(applicationContext, app)
                        val old = cached[app.key]
                        val needsCheck = fp.baseSha256 != null && (old == null || old.status == VtStatus.NOT_SCANNED || old.isOutdated(fp.combinedFingerprint, now))
                        if (needsCheck) app else null
                    }
                    .take(4)
                    .toList()

                for (app in candidates) {
                    if (!isActive || !VtEngine.isNetworkOnline(applicationContext)) break
                    val result = VtEngine.scanApp(applicationContext, app, enforceRateSpacing = true)
                    VtCacheStore.saveReport(applicationContext, result)
                    if (result.status == VtStatus.UNAVAILABLE) break
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        return true
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}

private enum class VtFilter(val label: String) {
    ALL("All"),
    FLAGGED("Flagged"),
    CLEAN("Clean"),
    UNSCANNED("Unscanned"),
    NO_REPORT("No Report"),
    OUTDATED("Outdated"),
    UNAVAILABLE("Unavailable"),
}

@Composable
internal fun vtStatusAccent(status: VtStatus): Color = when (status) {
    VtStatus.MALICIOUS -> Color(0xFFFF5A5F)
    VtStatus.SUSPICIOUS -> Color(0xFFFFB74D)
    VtStatus.CLEAN_PER_VT -> Green
    VtStatus.NO_REPORT -> Color(0xFF7CB8FF)
    VtStatus.SCANNING -> Green
    VtStatus.UNAVAILABLE -> Muted
    VtStatus.NOT_SCANNED -> Muted
}

@Composable
internal fun VtSettingsSection(
    sky: Unit,
    onOpenScanner: () -> Unit,
    onConfigChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasStoredKey by remember { mutableStateOf(VtKeyStore.hasKey(context)) }
    var editingKey by remember { mutableStateOf(!hasStoredKey) }
    var keyInput by remember { mutableStateOf("") }
    var revealKey by remember { mutableStateOf(false) }
    var autoScan by remember { mutableStateOf(VtCacheStore.isAutoScanEnabled(context)) }
    var validating by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<VtKeyValidationResult?>(null) }

    Spacer(Modifier.height(12.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ModalInsetFill)
            .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(18.dp)),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VirusTotal malware scanner", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        if (hasStoredKey) "API key encrypted via Android Keystore (AES-GCM)"
                        else "Provide your own VirusTotal API v3 key to scan app APKs",
                        color = if (hasStoredKey) Green else Muted,
                        fontSize = 10.sp,
                    )
                }
                OutlinedButton(
                    onClick = onOpenScanner,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Open ›", fontSize = 11.sp, color = Green)
                }
            }

            if (editingKey || !hasStoredKey) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(ModalInsetFill)
                            .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it; feedback = null },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 12.sp),
                            cursorBrush = SolidColor(Green),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (keyInput.isEmpty()) Text("Paste VirusTotal API key", color = Muted, fontSize = 11.sp)
                                    inner()
                                }
                            },
                        )
                    }
                    TextButton(onClick = { revealKey = !revealKey }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(if (revealKey) "Hide" else "Show", fontSize = 11.sp, color = Muted)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        enabled = keyInput.isNotBlank() && !validating,
                        onClick = {
                            if (VtKeyStore.saveKey(context, keyInput)) {
                                hasStoredKey = true
                                editingKey = false
                                keyInput = ""
                                onConfigChanged()
                                validating = true
                                scope.launch {
                                    val saved = VtKeyStore.loadKey(context).orEmpty()
                                    feedback = VtEngine.validateApiKey(context, saved)
                                    validating = false
                                }
                            } else {
                                feedback = VtKeyValidationResult(false, "Could not encrypt key with Android Keystore.")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text(if (validating) "Testing..." else "Save & Validate", fontSize = 11.sp, maxLines = 1)
                    }
                    if (hasStoredKey) {
                        OutlinedButton(
                            onClick = { editingKey = false; keyInput = "" },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text("Cancel", fontSize = 11.sp)
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        enabled = !validating,
                        onClick = {
                            validating = true
                            feedback = null
                            scope.launch {
                                val saved = VtKeyStore.loadKey(context).orEmpty()
                                feedback = VtEngine.validateApiKey(context, saved)
                                validating = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text(if (validating) "Checking..." else "Test key", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { editingKey = true; feedback = null },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text("Update", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            VtKeyStore.clearKey(context)
                            hasStoredKey = false
                            editingKey = true
                            autoScan = false
                            VtCacheStore.setAutoScanEnabled(context, false)
                            feedback = VtKeyValidationResult(true, "API key removed from device.")
                            onConfigChanged()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Text("Remove", fontSize = 11.sp, color = Color(0xFFE57373), maxLines = 1)
                    }
                }
            }

            feedback?.let { res ->
                Spacer(Modifier.height(6.dp))
                Text(
                    res.message,
                    color = if (res.valid) Green else Color(0xFFFFB74D),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (hasStoredKey) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Background hash checks", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Checks up to 4 stale/unscanned hashes per scheduled run. Never auto-uploads APKs.", color = Muted, fontSize = 9.sp)
                    }
                    Switch(
                        checked = autoScan,
                        onCheckedChange = { enabled ->
                            autoScan = enabled
                            VtCacheStore.setAutoScanEnabled(context, enabled)
                            onConfigChanged()
                        },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Encrypted with Android Keystore AES-GCM and never written in plaintext logs. Hardware-backed storage cannot prevent access on a rooted/compromised OS. Public API limit: 4 lookups/min.",
                color = Muted,
                fontSize = 9.sp,
            )
        }
    }
}

@Composable
internal fun VtAppDetailsSection(
    app: ManagedApp,
    report: VtScanReport?,
    isScanning: Boolean,
    scanStatusNote: String?,
    onScanNow: () -> Unit,
    onUploadConfirm: (ApkFingerprint) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val hasKey = remember(report, isScanning) { VtKeyStore.hasKey(context) }
    var fingerprint by remember(app.key) { mutableStateOf<ApkFingerprint?>(null) }
    var pendingUploadConfirm by remember(app.key) { mutableStateOf(false) }

    LaunchedEffect(app.key) {
        fingerprint = withContext(Dispatchers.IO) { VtEngine.inspectApkFiles(context, app) }
    }

    val effectiveStatus = if (isScanning) VtStatus.SCANNING else (report?.status ?: VtStatus.NOT_SCANNED)
    val accent = vtStatusAccent(effectiveStatus)
    val outdated = report?.isOutdated(fingerprint?.combinedFingerprint) == true

    DetailGroup("VIRUSTOTAL SECURITY") {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ModalInsetFill)
                .border(0.75.dp, if (effectiveStatus == VtStatus.MALICIOUS || effectiveStatus == VtStatus.SUSPICIOUS) accent else ModalInsetBorder, RoundedCornerShape(14.dp))
                .padding(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(accent, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(effectiveStatus.label, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (outdated && !isScanning) {
                        Text("Outdated", color = Color(0xFFFFB74D), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (isScanning && !scanStatusNote.isNullOrBlank()) {
                    Text(scanStatusNote, color = Muted, fontSize = 10.sp)
                }
                if (report != null && report.totalEngines > 0) {
                    DetailLine("Detections", "${report.malicious} malicious · ${report.suspicious} suspicious")
                    DetailLine("No detections", "${report.cleanTotal} engines (of ${report.totalEngines})")
                    if (report.otherCount > 0) DetailLine("Unsupported / timeout", "${report.otherCount} engines")
                }
                report?.lastAnalysisEpochSec?.let { epoch ->
                    DetailLine("Last VT analysis", formatDate(epoch * 1000L))
                }
                if (report != null && report.scannedAtMillis > 0L) {
                    DetailLine("Checked on device", formatDate(report.scannedAtMillis))
                }
                val hashDisplay = report?.baseSha256 ?: fingerprint?.baseSha256
                if (hashDisplay != null) {
                    val fp = fingerprint
                    val apkSummary = if (fp != null && fp.apkCount > 1) {
                        "${hashDisplay.take(12)}…${hashDisplay.takeLast(8)} (${fp.apkCount} APKs)"
                    } else {
                        "${hashDisplay.take(12)}…${hashDisplay.takeLast(8)}"
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("APK SHA-256", Modifier.weight(.85f), color = Muted, fontSize = 11.sp)
                        Text(
                            "$apkSummary (Copy)",
                            Modifier.weight(1.15f).clickable {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm.setPrimaryClip(ClipData.newPlainText("APK SHA-256", hashDisplay))
                            },
                            color = Green,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                } else if (fingerprint?.unavailableReason != null) {
                    DetailLine("APK file", fingerprint?.unavailableReason ?: "Unavailable")
                }
                report?.errorNote?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(note, color = Muted, fontSize = 10.sp)
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!hasKey) {
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                    Text("Set VirusTotal API key", fontSize = 11.sp)
                }
            } else {
                OutlinedButton(
                    enabled = !isScanning && fingerprint?.baseSha256 != null,
                    onClick = onScanNow,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            isScanning -> "Scanning..."
                            report == null || report.status == VtStatus.NOT_SCANNED -> "Scan APK hash"
                            else -> "Recheck VT"
                        },
                        fontSize = 11.sp,
                    )
                }
            }
            val shaForLink = report?.baseSha256 ?: fingerprint?.baseSha256
            if (shaForLink != null && report != null && (report.totalEngines > 0 || report.status == VtStatus.NO_REPORT)) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$VT_WEB_FILE_URL$shaForLink")))
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Open VT report", fontSize = 11.sp)
                }
            }
        }

        val fp = fingerprint
        if (hasKey && !isScanning && report?.status == VtStatus.NO_REPORT && fp?.baseApkFile != null && fp.baseApkFile.canRead()) {
            Spacer(Modifier.height(5.dp))
            OutlinedButton(
                onClick = { pendingUploadConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Upload APK to VirusTotal (${formatBytes(fp.baseApkSize)})", fontSize = 11.sp, color = Color(0xFF7CB8FF))
            }
        }
    }

    if (pendingUploadConfirm && fingerprint?.baseApkFile != null) {
        val fp = fingerprint!!
        val splitWarning = if (fp.apkCount > 1) "\n\nNote: this app uses ${fp.apkCount} split APKs; only the base APK (${fp.baseApkFile?.name}) is uploaded." else ""
        AlertDialog(
            onDismissRequest = { pendingUploadConfirm = false },
            title = { Text("Upload APK externally?") },
            text = {
                Text(
                    "File: ${fp.baseApkFile?.name} (${formatBytes(fp.baseApkSize)})\n\n" +
                        "This uploads the actual APK file to VirusTotal's external servers. Submitted files and metadata may be shared with security researchers and VirusTotal partners.\n\n" +
                        "Never upload private, unreleased, or sensitive APKs unless intended.$splitWarning",
                    fontSize = 12.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingUploadConfirm = false
                    onUploadConfirm(fp)
                }) { Text("Upload APK") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUploadConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun VtSecurityScreen(
    inventory: AppInventory,
    duplicateCounts: Map<String, Int>,
    manualSources: Map<String, String>,
    manualPurposes: Map<String, String>,
    personalInstallersByPkg: Map<String, String>,
    reports: Map<String, VtScanReport>,
    scanningKeys: Set<String>,
    batchRunning: Boolean,
    batchProgressText: String?,
    sky: Unit,
    onBack: () -> Unit,
    onAppClick: (ManagedApp) -> Unit,
    onScanApps: (List<ManagedApp>) -> Unit,
    onCancelBatch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val apps = inventory.apps
    val hasKey = remember { mutableStateOf(VtKeyStore.hasKey(context)) }
    LaunchedEffect(Unit) { hasKey.value = VtKeyStore.hasKey(context) }

    var activeFilter by remember { mutableStateOf(VtFilter.ALL) }
    var selectedProfiles by remember { mutableStateOf<Set<AnalyticsProfileFilter>>(emptySet()) }
    var selectedSourceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedPurposeKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sort by remember { mutableStateOf(AppSort.NAME) }
    var filter by remember { mutableStateOf(AppFilter.ALL) }
    var statusMenu by remember { mutableStateOf(false) }
    var profileMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }
    var purposeMenu by remember { mutableStateOf(false) }
    var filterSortOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val selectedKeys = remember { mutableStateListOf<String>() }

    val sourceOptions = remember(apps, manualSources) { resolveSourceOptions(apps, manualSources) }
    val purposeOptions = remember(apps, manualPurposes) { resolvePurposeOptions(apps, manualPurposes) }

    BackHandler(onBack = onBack)

    val filteredApps = remember(
        apps,
        inventory.usageAccess,
        duplicateCounts,
        selectedProfiles,
        selectedSourceIds,
        selectedPurposeKeys,
        manualSources,
        manualPurposes,
        personalInstallersByPkg,
        reports,
        activeFilter,
        sort,
        filter,
        search,
    ) {
        val now = System.currentTimeMillis()
        apps.asSequence()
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
                )
            }
            .filter { app ->
                when (filter) {
                    AppFilter.ALL -> true
                    AppFilter.USER -> !app.isSystem
                    AppFilter.SYSTEM -> app.isSystem
                    AppFilter.LARGE -> (app.storage.total ?: -1L) >= 100_000_000L
                    AppFilter.RECENT_INSTALL -> app.installedAt?.let { now - it <= TimeUnit.DAYS.toMillis(30) } == true
                    AppFilter.RECENT_UPDATE -> app.updatedAt?.let { now - it <= TimeUnit.DAYS.toMillis(30) } == true
                    AppFilter.NEVER_USED -> isUnused(app, inventory.usageAccess, now)
                    AppFilter.SENSITIVE -> app.permissions?.any { it.granted && it.name in SENSITIVE_PERMISSIONS } == true
                    AppFilter.DUPLICATES -> (duplicateCounts[app.packageName] ?: 0) > 1
                }
            }
            .filter { search.isBlank() || it.label.contains(search, true) || it.packageName.contains(search, true) }
            .filter { app ->
                val r = reports[app.key]
                val status = r?.status ?: VtStatus.NOT_SCANNED
                when (activeFilter) {
                    VtFilter.ALL -> true
                    VtFilter.FLAGGED -> status == VtStatus.MALICIOUS || status == VtStatus.SUSPICIOUS
                    VtFilter.CLEAN -> status == VtStatus.CLEAN_PER_VT
                    VtFilter.UNSCANNED -> status == VtStatus.NOT_SCANNED
                    VtFilter.NO_REPORT -> status == VtStatus.NO_REPORT
                    VtFilter.OUTDATED -> r?.isOutdated(null, now) == true
                    VtFilter.UNAVAILABLE -> status == VtStatus.UNAVAILABLE
                }
            }
            .toList()
            .sortedWith(sortComparator(sort))
    }

    val flaggedCount = remember(apps, reports) {
        apps.count { (reports[it.key]?.status) in setOf(VtStatus.MALICIOUS, VtStatus.SUSPICIOUS) }
    }
    val scannedCount = remember(apps, reports) {
        apps.count { (reports[it.key]?.status ?: VtStatus.NOT_SCANNED) != VtStatus.NOT_SCANNED }
    }
    val unscannedApps = remember(filteredApps, reports) {
        filteredApps.filter { (reports[it.key]?.status ?: VtStatus.NOT_SCANNED) == VtStatus.NOT_SCANNED }
    }
    val outdatedApps = remember(filteredApps, reports) {
        val now = System.currentTimeMillis()
        filteredApps.filter { reports[it.key]?.isOutdated(null, now) == true }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp, bottom = 6.dp)) {
            GlassSurface(sky, Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassAction("‹", "Back", sky, onBack)
                    Spacer(Modifier.width(10.dp))
                    Text("Security", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Box(Modifier.weight(1f).padding(horizontal = 7.dp), contentAlignment = Alignment.CenterStart) {
                        val badgeAccent = if (flaggedCount > 0) Color(0xFFFF5A5F) else Green
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(badgeAccent.copy(alpha = 0.16f))
                                .border(0.75.dp, badgeAccent.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                if (flaggedCount > 0) "$flaggedCount flagged · $scannedCount scanned" else "$scannedCount/${apps.size} checked",
                                color = badgeAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ToolChip("⚙ Key", sky) { onOpenSettings() }
                }
            }

            Spacer(Modifier.height(8.dp))

            val chipHeight = 34.dp
            val chipShape = RoundedCornerShape(13.dp)
            val anyFilterActive = activeFilter != VtFilter.ALL ||
                selectedProfiles.isNotEmpty() ||
                selectedSourceIds.isNotEmpty() ||
                selectedPurposeKeys.isNotEmpty() ||
                filter != AppFilter.ALL ||
                search.isNotEmpty()

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    CompactFilterChip(
                        icon = "◈",
                        label = if (activeFilter == VtFilter.ALL) "Status" else "Status · ${activeFilter.label}",
                        active = activeFilter != VtFilter.ALL,
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) { statusMenu = true }
                    GlassDropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                        VtFilter.entries.forEach { f ->
                            GlassDropdownItem(label = f.label, selected = activeFilter == f) {
                                activeFilter = f
                                statusMenu = false
                            }
                        }
                    }
                }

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
                        MultiSelectDropdownHeader("PROFILE", selectedProfiles.isNotEmpty()) { selectedProfiles = emptySet() }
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
                        icon = "✦",
                        label = if (selectedSourceIds.isEmpty()) "Source" else "Source · ${selectedSourceIds.size}",
                        active = selectedSourceIds.isNotEmpty(),
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) { sourceMenu = true }
                    GlassDropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                        MultiSelectDropdownHeader("SOURCE", selectedSourceIds.isNotEmpty()) { selectedSourceIds = emptySet() }
                        sourceOptions.forEach { src ->
                            val checked = src.id in selectedSourceIds
                            GlassDropdownItem(label = src.label, selected = checked, multiSelect = true) {
                                selectedSourceIds = if (checked) selectedSourceIds - src.id else selectedSourceIds + src.id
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
                        MultiSelectDropdownHeader("PURPOSE", selectedPurposeKeys.isNotEmpty()) { selectedPurposeKeys = emptySet() }
                        if (purposeOptions.isEmpty()) {
                            Text(
                                "Assign a purpose in any app's details (ⓘ) to group apps here.",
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

                CompactFilterChip(
                    icon = "⇅",
                    label = if (filter == AppFilter.ALL && sort == AppSort.NAME) "Filter & Sort" else "Filter & Sort · ●",
                    active = filter != AppFilter.ALL || sort != AppSort.NAME,
                    sky = sky,
                    height = chipHeight,
                    shape = chipShape,
                ) { filterSortOpen = true }

                if (anyFilterActive) {
                    CompactFilterChip(
                        icon = "×",
                        label = null,
                        active = true,
                        sky = sky,
                        height = chipHeight,
                        shape = chipShape,
                    ) {
                        activeFilter = VtFilter.ALL
                        selectedProfiles = emptySet()
                        selectedSourceIds = emptySet()
                        selectedPurposeKeys = emptySet()
                        filter = AppFilter.ALL
                        search = ""
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ModalInsetFill)
                        .border(0.75.dp, ModalInsetBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 12.sp),
                        cursorBrush = SolidColor(Green),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (search.isEmpty()) Text("Filter apps...", color = Muted, fontSize = 11.sp)
                                inner()
                            }
                        },
                    )
                }
                if (batchRunning) {
                    ToolChip("Stop", sky, height = 34.dp, shape = RoundedCornerShape(12.dp), onClick = onCancelBatch)
                } else {
                    if (selectedKeys.isNotEmpty()) {
                        val toScan = apps.filter { it.key in selectedKeys }
                        ToolChip("Scan (${toScan.size})", sky, height = 34.dp, shape = RoundedCornerShape(12.dp)) {
                            onScanApps(toScan)
                        }
                    } else if (unscannedApps.isNotEmpty()) {
                        ToolChip("Scan unscanned", sky, height = 34.dp, shape = RoundedCornerShape(12.dp)) {
                            onScanApps(unscannedApps)
                        }
                    } else if (outdatedApps.isNotEmpty()) {
                        ToolChip("Recheck outdated", sky, height = 34.dp, shape = RoundedCornerShape(12.dp)) {
                            onScanApps(outdatedApps)
                        }
                    }
                }
            }
        }

        if (!VtKeyStore.hasKey(context)) {
            GlassSurface(sky, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("VirusTotal API key needed", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Cached scan results still show offline. Add your API key in Settings to scan apps.", color = Muted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    ToolChip("Configure", sky, height = 32.dp, shape = RoundedCornerShape(11.dp), onClick = onOpenSettings)
                }
            }
        }

        if (batchRunning || !batchProgressText.isNullOrBlank()) {
            GlassSurface(sky, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    if (batchRunning) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green)
                    Spacer(Modifier.height(4.dp))
                    Text(batchProgressText ?: "Scanning...", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 6.dp,
                end = 16.dp,
                bottom = (if (selectedKeys.isNotEmpty()) 76.dp else 14.dp) + navBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filteredApps, key = { it.key }) { app ->
                val report = reports[app.key]
                val scanning = app.key in scanningKeys
                val status = if (scanning) VtStatus.SCANNING else (report?.status ?: VtStatus.NOT_SCANNED)
                val accent = vtStatusAccent(status)
                val selected = app.key in selectedKeys
                GlassSurface(
                    sky,
                    Modifier.fillMaxWidth().jellyBounce(scaleDown = 0.97f) { onAppClick(app) },
                    RoundedCornerShape(19.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { checked ->
                                if (checked) { if (app.key !in selectedKeys) selectedKeys.add(app.key) }
                                else selectedKeys.remove(app.key)
                            },
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        AppIconShell(app.icon, app.label, size = 42.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.packageName, color = Muted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).background(accent, CircleShape))
                                Spacer(Modifier.width(5.dp))
                                val summary = when {
                                    scanning -> "Scanning..."
                                    report != null && report.totalEngines > 0 ->
                                        "${status.label} · ${report.malicious}M / ${report.suspicious}S / ${report.cleanTotal} clean"
                                    report != null -> "${status.label}${report.errorNote?.let { " · $it" }.orEmpty()}"
                                    else -> "Not scanned"
                                }
                                Text(summary, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        ToolChip(if (scanning) "..." else "Scan", sky, height = 32.dp, shape = RoundedCornerShape(11.dp)) {
                            if (!scanning) onScanApps(listOf(app))
                        }
                    }
                }
            }
        }
    }

    if (filterSortOpen) {
        FilterSortDialog(
            sort = sort,
            filter = filter,
            usageAccess = inventory.usageAccess,
            sky = sky,
            onSortSelected = { sort = it },
            onFilterSelected = { option ->
                if (option != AppFilter.NEVER_USED || inventory.usageAccess) filter = option
            },
            onReset = {
                sort = AppSort.NAME
                filter = AppFilter.ALL
            },
            onDismiss = { filterSortOpen = false },
        )
    }
}
