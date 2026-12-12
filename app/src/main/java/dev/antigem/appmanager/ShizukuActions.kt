package dev.antigem.appmanager

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal enum class PrivilegedAction { CACHE, CACHE_ALL, STORAGE, UNINSTALL }
internal data class ShellCommandResult(val exitCode: Int, val output: String)

private const val SHIZUKU_SERVICE_DESCRIPTOR = "dev.antigem.appmanager.prototype.ShellService"
private const val SHIZUKU_EXEC_TRANSACTION = IBinder.FIRST_CALL_TRANSACTION

internal fun hasShizukuPermission(): Boolean = runCatching {
    Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
}.getOrDefault(false)

internal suspend fun executeShizukuCommands(
    context: Context,
    commands: List<List<String>>,
): List<ShellCommandResult> = withContext(Dispatchers.IO) {
    require(commands.isNotEmpty())
    check(hasShizukuPermission()) { "Start Shizuku and authorize Pocket App Manager in its Settings section." }
    suspendCancellableCoroutine { continuation ->
        val args = Shizuku.UserServiceArgs(ComponentName(context, ShizukuShellUserService::class.java))
            .daemon(false).processNameSuffix("pkg-actions").tag("pocket-app-manager-pkg-actions").version(1)
        var bound = false
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku service returned no binder"))
                    unbind()
                    return
                }
                Thread({
                    try {
                        val data = Parcel.obtain()
                        val reply = Parcel.obtain()
                        try {
                            data.writeInterfaceToken(SHIZUKU_SERVICE_DESCRIPTOR)
                            data.writeInt(commands.size)
                            commands.forEach { command ->
                                data.writeInt(command.size)
                                command.forEach(data::writeString)
                            }
                            check(binder.transact(SHIZUKU_EXEC_TRANSACTION, data, reply, 0)) { "Shizuku command call was not accepted" }
                            reply.readException()
                            val results = List(reply.readInt()) { ShellCommandResult(reply.readInt(), reply.readString().orEmpty()) }
                            if (continuation.isActive) continuation.resume(results)
                        } finally {
                            reply.recycle()
                            data.recycle()
                        }
                    } catch (error: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    } finally {
                        unbind()
                    }
                }, "pam-shizuku-package-action").start()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku service disconnected"))
                unbind()
            }

            private fun unbind() {
                if (bound) {
                    bound = false
                    runCatching { Shizuku.unbindUserService(args, this, true) }
                }
            }
        }
        try {
            bound = true
            Shizuku.bindUserService(args, connection)
            continuation.invokeOnCancellation {
                runCatching { Shizuku.unbindUserService(args, connection, true) }
            }
        } catch (error: Throwable) {
            bound = false
            if (continuation.isActive) continuation.resumeWithException(error)
        }
    }
}

/** Runs only package-manager cache, data-clear, and uninstall operations under Shizuku's shell UID. */
class ShizukuShellUserService : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != SHIZUKU_EXEC_TRANSACTION) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(SHIZUKU_SERVICE_DESCRIPTOR)
        val count = data.readInt().coerceIn(1, 600)
        val results = List(count) {
            val args = List(data.readInt().coerceIn(1, 12)) { data.readString().orEmpty() }
            runPackageCommand(args)
        }
        reply?.writeNoException()
        reply?.writeInt(results.size)
        results.forEach { result ->
            reply?.writeInt(result.exitCode)
            reply?.writeString(result.output.take(3000))
        }
        return true
    }

    private fun runPackageCommand(args: List<String>): ShellCommandResult {
        val packageArgs = args.firstOrNull() == "pam-clear-cache" && args.size == 3 &&
            args[1].matches(Regex("\\d+")) && args[2].matches(Regex("[A-Za-z0-9_.]+"))
        val validPm = args.firstOrNull() == "pm" && when (args.getOrNull(1)) {
            "trim-caches" -> args == listOf("pm", "trim-caches", "1024G")
            "clear" -> (args.size == 5 && args[2] == "--user" && args[3].matches(Regex("\\d+")) ||
                args.size == 6 && args[2] == "--user" && args[3].matches(Regex("\\d+")) && args[4] == "--cache-only") &&
                args.last().matches(Regex("[A-Za-z0-9_.]+"))
            "uninstall" -> args.size == 5 && args[2] == "--user" && args[3].matches(Regex("\\d+")) && args[4].matches(Regex("[A-Za-z0-9_.]+"))
            else -> false
        }
        if (!packageArgs && !validPm) return ShellCommandResult(2, "Rejected unsupported package command")
        return try {
            val processArgs = if (packageArgs) {
                val (userId, packageName) = args.drop(1)
                listOf("sh", "-c", "rm -rf /data/user/$userId/$packageName/cache/* /data/user/$userId/$packageName/code_cache/* 2>/dev/null")
            } else args
            val process = ProcessBuilder(processArgs).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            ShellCommandResult(process.waitFor(), output)
        } catch (error: Throwable) {
            ShellCommandResult(1, error.message ?: "Could not run package command")
        }
    }
}
