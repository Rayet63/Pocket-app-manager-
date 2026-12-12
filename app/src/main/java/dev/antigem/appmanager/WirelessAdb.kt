package dev.antigem.appmanager

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import java.io.File
import java.io.IOException
import java.math.BigInteger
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
    val uiState: StateFlow<UiState> = mutableUiState.asStateFlow()

    fun refreshUiState(context: Context) {
        val current = mutableUiState.value
        if (current.isBusy || current.phase == Phase.PAIRING_FAILED || current.phase == Phase.CONNECTION_FAILED) return
        val saved = paired(context)
        mutableUiState.value = when {
            !saved -> UiState(Phase.NOT_PAIRED, false, "Not paired")
            current.phase == Phase.CONNECTED_READY && manager?.isConnected == true -> current.copy(pairingSaved = true)
            else -> UiState(Phase.PAIRED_NOT_CONNECTED, true, "Paired but not connected")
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
                val name = X500Name("CN=Pocket App Manager Prototype")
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
        override fun getDeviceName() = "Pocket App Manager Prototype"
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

    private suspend fun discover(context: Context, service: String, timeoutMs: Long): Int? {
        val found = CompletableDeferred<Int>()
        val stage = if (service == AdbMdns.SERVICE_TYPE_TLS_PAIRING) "pairing" else "connection"
        Log.i(TAG, "event=mdns_discovery_started service=$stage")
        val discovery = AdbMdns(context.applicationContext, service) { host, port ->
            if (host != null && port > 0 && found.complete(port)) {
                // libadb's mDNS callback supplies the service endpoint, while the library's
                // own working Orion flow connects to adbd through loopback.
                Log.i(TAG, "event=mdns_service_discovered service=$stage endpoint=loopback")
            }
        }
        discovery.start()
        return try {
            withTimeoutOrNull(timeoutMs) { found.await() }.also {
                if (it == null) Log.w(TAG, "event=mdns_discovery_timeout service=$stage timeout_ms=$timeoutMs")
            }
        } finally {
            runCatching { discovery.stop() }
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
                        val pairingPort = discover(app, AdbMdns.SERVICE_TYPE_TLS_PAIRING, 10_000)
                            ?: throw IOException("Android's pairing port wasn't found. Keep its pairing-code dialog open and try again.")
                        stage = "pairing_handshake"
                        Log.i(TAG, "event=pairing_handshake_started")
                        val pairedNow = try {
                            mg.pair(HOST, pairingPort, normalizedCode)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            throw IOException(error.message ?: "Android rejected the pairing code or pairing port", error)
                        }
                        Log.i(TAG, "event=pairing_handshake_completed accepted=$pairedNow")
                        check(pairedNow) { "Android rejected the pairing code" }
                        prefs(app).edit().putBoolean("paired", true).apply()
                        mutableUiState.value = UiState(Phase.CONNECTING, true, "Paired · establishing authenticated ADB session…")

                        stage = "adb_connection"
                        val connected = runCatching { connect(app) }
                        if (connected.isFailure) {
                            val cause = connected.exceptionOrNull()!!
                            if (cause is CancellationException) throw cause
                            Log.e(TAG, "event=operation_failed stage=$stage exception=${cause.javaClass.simpleName}")
                            return@withContext PairResult(false, "Paired, but connection failed: ${cause.localizedMessage ?: "tap Test connection to retry"}")
                        }
                        check(mg.isConnected) { "ADB manager did not report an established session" }
                        stage = "shell_verification"
                        Log.i(TAG, "event=shell_verification_started command=id")
                        val output = runCommand(mg, "id")
                        val exitCode = Regex("${EXIT_MARKER}(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
                            ?: throw IOException("Android did not return an ADB connection status")
                        check(exitCode == 0) { "ADB connected, but shell verification failed" }
                        Log.i(TAG, "event=shell_verification_completed success=true")
                        PairResult(true, "Connected and ready")
                    }
                }
                if (result.connected) {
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

    private fun canToggleSettings(context: Context) = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun onWifi(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java).let { manager ->
        manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun developerOptionsEnabled(context: Context) = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)

    private fun wirelessDebuggingEnabled(context: Context) = runCatching {
        Settings.Global.getInt(context.contentResolver, ADB_WIFI, 0) == 1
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

    private suspend fun isResponsive(manager: Manager): Boolean {
        val reply = scope.async { runCatching { exec(manager, "echo $EXIT_MARKER") } }
        val text = withTimeoutOrNull(PROBE_TIMEOUT_MS) { reply.await().getOrNull() }
        if (text != null && EXIT_MARKER in text) return true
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
            val cachedPort = if (forceReconnect) 0 else preferences.getInt("port", 0)
            if (cachedPort > 0) Log.i(TAG, "event=adb_connection_attempted source=saved_connection_port")
            if (cachedPort > 0 && runCatching { mg.connect(HOST, cachedPort) }.getOrDefault(false) && mg.isConnected && isResponsive(mg)) {
                Log.i(TAG, "event=adb_connection_established source=saved_connection_port")
                keepWirelessDebuggingEnabled(app)
                if (!canToggleSettings(app)) runCatching { exec(mg, "pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
                return@withLock mg
            }
            runCatching { mg.disconnect() }
            if (!onWifi(app)) throw IOException("Connect this phone to Wi-Fi and turn on Wireless debugging first")
            val resolver = app.contentResolver
            val mayToggle = canToggleSettings(app)
            val wasEnabled = wirelessDebuggingEnabled(app)
            if (mayToggle) runCatching {
                if (!developerOptionsEnabled(app)) Settings.Global.putInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                Settings.Global.putLong(resolver, "adb_allowed_connection_time", 0L)
                if (!wasEnabled) Settings.Global.putInt(resolver, ADB_WIFI, 1)
            }
            var port = discover(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT, if (wasEnabled) 15_000 else 30_000)
            if (port == null && mayToggle && wasEnabled) {
                runCatching {
                    Settings.Global.putInt(resolver, ADB_WIFI, 0)
                    delay(1_500)
                    Settings.Global.putInt(resolver, ADB_WIFI, 1)
                }
                port = discover(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT, 15_000)
            }
            val foundPort = port ?: throw IOException(
                if (mayToggle) "Wireless debugging did not advertise a connection port on this Wi-Fi network"
                else "Wireless debugging is off or not discoverable. Turn it on in Android Developer options and retry.",
            )
            Log.i(TAG, "event=adb_connection_attempted source=mdns_connection_service endpoint=loopback")
            check(mg.connect(HOST, foundPort) || mg.isConnected) { "Android refused the Wireless debugging connection" }
            check(mg.isConnected) { "ADB manager did not report an established session" }
            preferences.edit().putInt("port", foundPort).apply()
            Log.i(TAG, "event=adb_connection_established source=mdns_connection_service")
            if (!canToggleSettings(app)) runCatching { exec(mg, "pm grant ${app.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
            keepWirelessDebuggingEnabled(app)
            mg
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
