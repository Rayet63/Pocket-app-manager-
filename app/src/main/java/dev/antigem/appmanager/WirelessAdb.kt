package dev.antigem.appmanager

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** Localhost ADB client. mDNS discovers both ephemeral ports; only the pairing code is user-entered. */
internal object WirelessAdb {
    private const val HOST = "127.0.0.1"
    private const val PREFS = "wireless_adb"
    private const val ADB_WIFI = "adb_wifi_enabled"
    private const val EXIT_MARKER = "__PAM_EXIT__"
    private const val CONNECTION_TIMEOUT_MS = 10_000L
    private const val PROBE_TIMEOUT_MS = 2_000L
    private const val PAIR_OPERATION_TIMEOUT_MS = 90_000L
    private const val TEST_OPERATION_TIMEOUT_MS = 60_000L
    private const val TAG = "PAM-WirelessAdb"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val operationMutex = Mutex()

    internal enum class Phase {
        NOT_PAIRED, PAIRING, PAIRED_NOT_CONNECTED, CONNECTING,
        CONNECTED_READY, PAIRING_FAILED, CONNECTION_FAILED,
    }

    internal data class UiState(
        val phase: Phase = Phase.NOT_PAIRED,
        val pairingSaved: Boolean = false,
        val message: String = "Not paired",
    ) {
        val isBusy: Boolean get() = phase == Phase.PAIRING || phase == Phase.CONNECTING
    }

    private val mutableUiState = MutableStateFlow(UiState())
    private val discoveryDenied = java.util.concurrent.atomic.AtomicBoolean(false)
    val uiState: StateFlow<UiState> = mutableUiState.asStateFlow()

    fun lastVerifiedAt(context: Context): Long = prefs(context).getLong("last_verified_at", 0L)

    private fun markVerified(context: Context): Long =
        System.currentTimeMillis().also { prefs(context).edit().putLong("last_verified_at", it).apply() }

    /** Short relative label ("just now", "5 min ago", …), or null if never verified. */
    fun lastVerifiedLabel(context: Context): String? {
        val at = lastVerifiedAt(context)
        if (at <= 0L) return null
        val diffMs = (System.currentTimeMillis() - at).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            diffMs < 45_000L -> "just now"
            minutes < 1L -> "just now"
            minutes < 60L -> "$minutes min ago"
            hours < 24L -> "$hours hr ago"
            else -> "$days day${if (days == 1L) "" else "s"} ago"
        }
    }

    fun refreshUiState(context: Context) {
        val current = mutableUiState.value
        if (current.isBusy || current.phase == Phase.PAIRING_FAILED || current.phase == Phase.CONNECTION_FAILED) return
        val saved = paired(context)
        mutableUiState.value = when {
            !saved -> UiState(Phase.NOT_PAIRED, false, "Not paired")
            current.phase == Phase.CONNECTED_READY && manager?.isConnected == true -> current.copy(pairingSaved = true)
            else -> {
                val label = lastVerifiedLabel(context)
                UiState(
                    Phase.PAIRED_NOT_CONNECTED, true,
                    if (label != null) "Paired · last verified $label — tap Test connection to recheck"
                    else "Paired but not connected",
                )
            }
        }
    }

    private class Manager(context: Context) : AbsAdbConnectionManager() {
        private val privateKey: PrivateKey
        private val certificate: Certificate

        init {
            setApi(Build.VERSION.SDK_INT)
            setTimeout(10, TimeUnit.SECONDS)
            val directory = File(context.noBackupFilesDir, "wireless-adb").apply { mkdirs() }
            val keyFile = File(directory, "identity.key")
            val certificateFile = File(directory, "identity.cer")
            if (keyFile.exists() && certificateFile.exists()) {
                privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                certificate = certificateFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            } else {
                val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val name = X500Name("CN=Pocket App Manager")
                val now = System.currentTimeMillis()
                certificate = JcaX509CertificateConverter().getCertificate(
                    JcaX509v3CertificateBuilder(
                        name, BigInteger.valueOf(now), Date(now - 60_000), Date(now + 3_650L * 86_400_000), name, keyPair.public,
                    ).build(JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)),
                )
                privateKey = keyPair.private
                keyFile.writeBytes(privateKey.encoded)
                certificateFile.writeBytes(certificate.encoded)
            }
        }

        override fun getPrivateKey() = privateKey
        override fun getCertificate() = certificate
        override fun getDeviceName() = "Pocket App Manager"
    }

    @Volatile private var manager: Manager? = null
    private fun manager(context: Context) = manager ?: synchronized(this) {
        manager ?: Manager(context.applicationContext).also { manager = it }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun paired(context: Context) = prefs(context).getBoolean("paired", false)

    fun developerOptionsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * NSD discovery without libadb's loopback filter: that library drops a resolved port unless it can bind
     * 127.0.0.1:port, but adbd on many devices listens only on the Wi-Fi address. We only need the port;
     * hosts() supplies the address to connect to.
     */
    private suspend fun discover(context: Context, service: String, timeoutMs: Long): Int? {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return null
        val found = CompletableDeferred<Int>()
        val stage = if (service == AdbMdns.SERVICE_TYPE_TLS_PAIRING) "pairing" else "connection"
        discoveryDenied.set(false)
        Log.i(TAG, "event=mdns_discovery_started service=$stage")
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                Log.i(TAG, "event=mdns_discovery_ack service=$stage")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (errorCode == 7) discoveryDenied.set(true)
                Log.w(TAG, "event=mdns_discovery_failed service=$stage code=$errorCode")
                found.completeExceptionally(IOException("Android's mDNS discovery failed (code $errorCode)"))
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(info: NsdServiceInfo) {
                Log.i(TAG, "event=mdns_service_found service=$stage name=${info.serviceName}")
                runCatching {
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            Log.w(TAG, "event=mdns_resolve_failed service=$stage code=$errorCode")
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val port = info.port
                            Log.i(TAG, "event=mdns_service_resolved service=$stage port=$port")
                            if (port in 1..65535) found.complete(port)
                        }
                    })
                }.onFailure { Log.w(TAG, "event=mdns_resolve_error service=$stage error=${it.javaClass.simpleName}") }
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        return try {
            nsd.discoverServices("_${service}._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
            withTimeoutOrNull(timeoutMs) { found.await() }.also {
                if (it == null) Log.w(TAG, "event=mdns_discovery_timeout service=$stage timeout_ms=$timeoutMs")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w(TAG, "event=mdns_discovery_error service=$stage error=${error.javaClass.simpleName}")
            null
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    data class PairResult(val connected: Boolean, val message: String)

    /** Starts pairing in an application-owned scope, independent of the settings dialog lifecycle. */
    fun startPairing(context: Context, code: String): Boolean {
        Log.i(TAG, "event=pair_button_callback")
        if (!operationMutex.tryLock()) {
            Log.i(TAG, "event=operation_rejected reason=busy")
            return false
        }
        val app = context.applicationContext
        mutableUiState.value = UiState(Phase.PAIRING, paired(app), "Pairing in progress · keep Android’s code dialog open")
        scope.launch {
            var stage = "pairing_validation"
            Log.i(TAG, "event=pairing_operation_started")
            try {
                val result = withTimeout(PAIR_OPERATION_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { "Wireless debugging pairing requires Android 11 or newer" }
                        val normalizedCode = code.mapNotNull { char ->
                            Character.digit(char, 10).takeIf { it >= 0 }?.let { ('0'.code + it).toChar() }
                        }.joinToString("")
                        require(normalizedCode.matches(Regex("\\d{6}"))) { "Enter the six-digit code shown by Android" }
                        val mg = manager(app)
                        stage = "pairing_service_discovery"
                        if (!onWifi(app)) {
                            throw IOException("Wireless debugging needs Wi-Fi or a hotspot. Turn one on, reopen Android's pairing dialog, then pair again.")
                        }
                        stage = "pairing_service_discovery"
                        val mayToggle = canToggleSettings(app)
                        if (mayToggle) keepWirelessDebuggingEnabled(app)
                        val discoveredPort = discover(app, AdbMdns.SERVICE_TYPE_TLS_PAIRING, 8_000)
                        if (discoveredPort == null) {
                            throw IOException(
                                if (discoveryDenied.get()) {
                                    "Allow this app to find and connect to devices on your local network (App info → Permissions), then tap Pair again with Android's pairing dialog open."
                                } else {
                                    "Android's pairing port wasn't found. Keep the “Pair device with pairing code” dialog open and tap Pair again."
                                },
                            )
                        }
                        stage = "pairing_handshake"
                        Log.i(TAG, "event=pairing_handshake_started discovered=${discoveredPort != null}")
                        var pairedNow = try {
                            pairAny(mg, app, discoveredPort, normalizedCode)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            Log.w(TAG, "event=pairing_handshake_failed source=discovered")
                            false
                        }
                        if (!pairedNow && !mayToggle && !discoveryDenied.get()) {
                            stage = "pairing_port_scan"
                            mutableUiState.value = UiState(Phase.PAIRING, paired(app), "Pairing · searching for Android's pairing port…")
                            Log.i(TAG, "event=pairing_port_scan_started")
                            for (port in scanOpenPorts(app)) {
                                pairedNow = runCatching { pairAny(mg, app, port, normalizedCode) }.getOrDefault(false)
                                if (pairedNow) break
                            }
                        }
                        Log.i(TAG, "event=pairing_handshake_completed accepted=$pairedNow")
                        check(pairedNow) { "Pairing didn't complete. Keep Android's pairing dialog open and try again." }
                        prefs(app).edit().putBoolean("paired", true).apply()
                        mutableUiState.value = UiState(Phase.CONNECTING, true, "Paired · establishing authenticated ADB session…")

                        stage = "adb_connection"
                        var connected = runCatching { connect(app) }
                        if (connected.isFailure) {
                            if (connected.exceptionOrNull() is CancellationException) throw connected.exceptionOrNull()!!
                            Log.w(TAG, "event=adb_connection_retry stage=pairing")
                            delay(500)
                            connected = runCatching { connect(app, forceReconnect = true) }
                        }
                        val session = connected.getOrElse { cause ->
                            if (cause is CancellationException) throw cause
                            Log.e(TAG, "event=operation_failed stage=$stage exception=${cause.javaClass.simpleName}")
                            return@withContext PairResult(false, "Paired, but connection failed: ${cause.localizedMessage ?: "tap Test connection to retry"}")
                        }
                        check(session.isConnected) { "ADB manager did not report an established session" }
                        stage = "shell_verification"
                        Log.i(TAG, "event=shell_verification_started command=id")
                        val output = runCatching { runCommand(session, "id") }.getOrElse { first ->
                            if (first is CancellationException) throw first
                            Log.w(TAG, "event=shell_verification_retry reason=${first.javaClass.simpleName}")
                            delay(300)
                            runCommand(connect(app, forceReconnect = true), "id")
                        }
                        val exitCode = Regex("${EXIT_MARKER}(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
                            ?: throw IOException("Android did not return an ADB connection status")
                        check(exitCode == 0) { "ADB connected, but shell verification failed" }
                        Log.i(TAG, "event=shell_verification_completed success=true")
                        PairResult(true, "Connected and ready")
                    }
                }
                if (result.connected) {
                    markVerified(app)
                    mutableUiState.value = UiState(Phase.CONNECTED_READY, true, result.message)
                } else {
                    mutableUiState.value = UiState(Phase.CONNECTION_FAILED, true, result.message)
                }
            } catch (cancel: CancellationException) {
                val saved = paired(app)
                mutableUiState.value = UiState(
                    if (saved) Phase.PAIRED_NOT_CONNECTED else Phase.NOT_PAIRED,
                    saved,
                    "Pairing operation cancelled",
                )
                Log.w(TAG, "event=operation_cancelled stage=$stage")
                if (cancel !is TimeoutCancellationException) throw cancel
                mutableUiState.value = UiState(
                    if (stage == "adb_connection" || stage == "shell_verification") Phase.CONNECTION_FAILED else Phase.PAIRING_FAILED,
                    paired(app),
                    if (stage == "adb_connection" || stage == "shell_verification") "Paired, but connection timed out. Try Test connection." else "Pairing timed out. Keep Android’s pairing dialog open and try again.",
                )
            } catch (error: Exception) {
                val saved = paired(app)
                val connectionStage = stage == "adb_connection" || stage == "shell_verification"
                mutableUiState.value = UiState(
                    if (connectionStage) Phase.CONNECTION_FAILED else Phase.PAIRING_FAILED,
                    saved,
                    (if (connectionStage) "Paired, but connection failed: " else "Pairing failed: ") +
                        (error.localizedMessage?.takeIf(String::isNotBlank) ?: error.javaClass.simpleName),
                )
                Log.e(TAG, "event=operation_failed stage=$stage exception=${error.javaClass.simpleName}")
            } finally {
                operationMutex.unlock()
            }
        }
        return true
    }

    fun startConnectionTest(context: Context): Boolean {
        val app = context.applicationContext
        Log.i(TAG, "event=test_connection_callback")
        if (!paired(app)) {
            mutableUiState.value = UiState(Phase.NOT_PAIRED, false, "Not paired. Pair with Android Wireless debugging first.")
            return false
        }
        if (!operationMutex.tryLock()) {
            Log.i(TAG, "event=operation_rejected reason=busy")
            return false
        }
        mutableUiState.value = UiState(Phase.CONNECTING, true, "Checking ADB connection…")
        scope.launch {
            var stage = "adb_connection"
            Log.i(TAG, "event=connection_test_started")
            try {
                withTimeout(TEST_OPERATION_TIMEOUT_MS) {
                    val mg = connect(app)
                    check(mg.isConnected) { "ADB manager did not report an established session" }
                    stage = "shell_verification"
                    Log.i(TAG, "event=shell_verification_started command=id")
                    val output = runCommand(mg, "id")
                    val exitCode = Regex("${EXIT_MARKER}(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
                        ?: throw IOException("Android did not return an ADB connection status")
                    check(exitCode == 0) { "ADB connected, but shell verification failed" }
                    Log.i(TAG, "event=shell_verification_completed success=true")
                    true
                }
                markVerified(app)
                mutableUiState.value = UiState(Phase.CONNECTED_READY, true, "Connected and ready")
            } catch (cancel: CancellationException) {
                if (cancel is TimeoutCancellationException) {
                    mutableUiState.value = UiState(Phase.CONNECTION_FAILED, true, "Connection timed out. Check Wireless debugging and try again.")
                    Log.e(TAG, "event=operation_failed stage=$stage exception=TimeoutCancellationException")
                } else {
                    mutableUiState.value = UiState(Phase.PAIRED_NOT_CONNECTED, true, "Connection test cancelled")
                    Log.w(TAG, "event=operation_cancelled stage=$stage")
                    throw cancel
                }
            } catch (error: Exception) {
                mutableUiState.value = UiState(
                    Phase.CONNECTION_FAILED,
                    paired(app),
                    "Connection failed: ${error.localizedMessage?.takeIf(String::isNotBlank) ?: error.javaClass.simpleName}",
                )
                Log.e(TAG, "event=operation_failed stage=$stage exception=${error.javaClass.simpleName}")
            } finally {
                operationMutex.unlock()
            }
        }
        return true
    }

    private fun onWifi(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java).let { manager ->
        manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun wirelessDebuggingEnabled(context: Context) = runCatching {
        Settings.Global.getInt(context.contentResolver, ADB_WIFI, 0) == 1
    }.getOrDefault(false)

    private fun canToggleSettings(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun developerOptionsEnabled(context: Context) = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)

    private fun keepWirelessDebuggingEnabled(context: Context) {
        if (!canToggleSettings(context)) return
        runCatching {
            val resolver = context.contentResolver
            Settings.Global.putInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
            Settings.Global.putLong(resolver, "adb_allowed_connection_time", 0L)
            Settings.Global.putInt(resolver, ADB_WIFI, 1)
        }
    }

    private suspend fun restartWirelessDebugging(context: Context) = runCatching {
        val resolver = context.contentResolver
        Settings.Global.putInt(resolver, ADB_WIFI, 0)
        delay(1_500)
        Settings.Global.putInt(resolver, ADB_WIFI, 1)
        delay(1_500)
    }

    /** Paired ADB endpoints on this device: the Wi-Fi address first, then loopback for ROMs that bind only there. */
    private fun hosts(context: Context): List<String> {
        val wifi = runCatching {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager.getLinkProperties(manager.activeNetwork)?.linkAddresses
                ?.mapNotNull { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
        return listOfNotNull(wifi, HOST).distinct()
    }

    private fun connectAny(manager: Manager, context: Context, port: Int): Boolean =
        hosts(context).any { host ->
            val attempt = runCatching { manager.connect(host, port) }
            Log.i(
                TAG,
                "event=connect_attempt host=$host port=$port result=${attempt.getOrNull()} " +
                    "connected=${manager.isConnected} error=${attempt.exceptionOrNull()?.javaClass?.simpleName}",
            )
            attempt.getOrDefault(false)
        }

    private fun pairAny(manager: Manager, context: Context, port: Int, code: String): Boolean =
        hosts(context).any { host -> runCatching { manager.pair(host, port, code) }.getOrDefault(false) }

    private fun probePort(host: String, port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 120)
            true
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Fallback for ROMs where mDNS never resolves the ADB services: probe the ephemeral port range on this
     * device's own addresses and let the caller try pairing/connecting on whatever answers.
     */
    private suspend fun scanOpenPorts(context: Context, timeoutMs: Long = 6_000): List<Int> = withContext(Dispatchers.IO) {
        val targets = hosts(context)
        val found = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
        val pool = java.util.concurrent.Executors.newFixedThreadPool(256)
        Log.i(TAG, "event=port_scan_started targets=${targets.size}")
        try {
            for (port in 30000..50000) {
                for (target in targets) {
                    pool.execute {
                        if (probePort(target, port)) found.add(port)
                    }
                }
            }
        } finally {
            pool.shutdown()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!pool.awaitTermination(200, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < deadline) Unit
            pool.shutdownNow()
        }
        found.sorted().also { Log.i(TAG, "event=port_scan_completed candidates=${it.size}") }
    }

    /** One port, tried twice: adbd sometimes tears down the first stream right after the TLS handshake. */
    private suspend fun probeCandidate(manager: Manager, context: Context, port: Int): Boolean {
        if (!connectAny(manager, context, port)) return false
        if (manager.isConnected && isResponsive(manager)) return true
        Log.w(TAG, "event=connect_retry port=$port reason=stale_stream")
        runCatching { manager.disconnect() }
        delay(250)
        if (!connectAny(manager, context, port)) return false
        return manager.isConnected && isResponsive(manager)
    }

    private suspend fun isResponsive(manager: Manager): Boolean {
        val reply = scope.async { runCatching { exec(manager, "echo $EXIT_MARKER") } }
        val text = withTimeoutOrNull(PROBE_TIMEOUT_MS) { reply.await().getOrNull() }
        if (text != null && EXIT_MARKER in text) return true
        Log.w(TAG, "event=probe_unresponsive reply=${text?.take(40)}")
        reply.cancel()
        return false
    }

    private suspend fun connect(context: Context, forceReconnect: Boolean = false): Manager = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        mutex.withLock {
            val mg = manager(app)
            if (!forceReconnect && mg.isConnected) {
                if (isResponsive(mg)) {
                    Log.i(TAG, "event=adb_connection_established source=existing_session")
                    return@withLock mg
                }
                Log.w(TAG, "event=adb_session_stale source=existing_session")
                runCatching { mg.disconnect() }
            }
            val preferences = prefs(app)
            val cachedPort = preferences.getInt("port", 0)
            if (cachedPort > 0) Log.i(TAG, "event=adb_connection_attempted source=saved_connection_port")
            if (cachedPort > 0 && probeCandidate(mg, app, cachedPort)) {
                if (canToggleSettings(app)) keepWirelessDebuggingEnabled(app)
                else runCatching { exec(mg, "pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
                Log.i(TAG, "event=adb_connection_established source=saved_connection_port")
                return@withLock mg
            }
            runCatching { mg.disconnect() }
            if (!onWifi(app)) throw IOException("Connect this phone to Wi-Fi and turn on Wireless debugging first")
            val wasEnabled = wirelessDebuggingEnabled(app)
            val mayToggle = canToggleSettings(app)
            if (mayToggle) runCatching {
                if (!developerOptionsEnabled(app)) Settings.Global.putInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                Settings.Global.putLong(app.contentResolver, "adb_allowed_connection_time", 0L)
                if (!wasEnabled) Settings.Global.putInt(app.contentResolver, ADB_WIFI, 1)
            }
            var discovered = discover(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT, if (wasEnabled) 10_000 else 20_000)
            if (discovered == null && mayToggle && wasEnabled) {
                Log.i(TAG, "event=wireless_debugging_restart stage=connection")
                restartWirelessDebugging(app)
                discovered = discover(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15_000)
            }
            if (discovered != null) {
                Log.i(TAG, "event=adb_connection_attempted source=mdns_connection_service")
                if (probeCandidate(mg, app, discovered)) {
                    preferences.edit().putInt("port", discovered).apply()
                    if (!mayToggle) runCatching { exec(mg, "pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
                    keepWirelessDebuggingEnabled(app)
                    Log.i(TAG, "event=adb_connection_established source=mdns_connection_service")
                    return@withLock mg
                }
                runCatching { mg.disconnect() }
            }
            Log.i(TAG, "event=adb_connection_attempted source=port_scan")
            for (candidate in scanOpenPorts(app)) {
                if (probeCandidate(mg, app, candidate)) {
                    preferences.edit().putInt("port", candidate).apply()
                    keepWirelessDebuggingEnabled(app)
                    Log.i(TAG, "event=adb_connection_established source=port_scan")
                    return@withLock mg
                }
                runCatching { mg.disconnect() }
            }
            // Last resort: do exactly what a user does by hand — toggle Wireless debugging off and on once, then retry.
            if (mayToggle) {
                Log.i(TAG, "event=wireless_debugging_restart stage=after_scan")
                restartWirelessDebugging(app)
                val retry = discover(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15_000)
                if (retry != null && probeCandidate(mg, app, retry)) {
                    preferences.edit().putInt("port", retry).apply()
                    keepWirelessDebuggingEnabled(app)
                    Log.i(TAG, "event=adb_connection_established source=restart_retry")
                    return@withLock mg
                }
                runCatching { mg.disconnect() }
            }
            throw IOException("Wireless debugging isn't reachable yet. Turn it off and on in Developer options, then try again.")
        }
    }

    private fun exec(manager: Manager, command: String): String = manager.openStream("exec:$command").use { stream ->
        stream.openInputStream().bufferedReader().readText()
    }

    private suspend fun runCommand(manager: Manager, command: String): String {
        val reply = scope.async { runCatching { exec(manager, "$command; echo $EXIT_MARKER\$?") } }
        return withTimeoutOrNull(CONNECTION_TIMEOUT_MS) { reply.await().getOrThrow() }
            ?: run {
                runCatching { manager.disconnect() }
                reply.cancel()
                throw IOException("Wireless debugging stopped answering; reconnect and try again")
            }
    }

    suspend fun commands(context: Context, commands: List<List<String>>): List<ShellCommandResult> = withContext(Dispatchers.IO) {
        require(commands.isNotEmpty())
        var mg = connect(context)
        commands.map { parts ->
            require(parts.isNotEmpty() && parts.all { it.matches(Regex("[A-Za-z0-9_.-]+")) }) { "Rejected an invalid package command" }
            val cmd = parts.joinToString(" ")
            val output = try {
                runCommand(mg, cmd)
            } catch (firstError: IOException) {
                Log.w(TAG, "event=adb_command_retry reason=${firstError.javaClass.simpleName}")
                mg = connect(context, forceReconnect = true)
                runCommand(mg, cmd)
            }
            val exitCode = Regex("${EXIT_MARKER}(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
                ?: throw IOException("Android did not return an ADB command status")
            val text = output.substringBefore(EXIT_MARKER).trim()
            ShellCommandResult(exitCode, text.ifBlank { if (exitCode == 0) "Success" else "Android command failed" }.take(3000))
        }
    }

}
