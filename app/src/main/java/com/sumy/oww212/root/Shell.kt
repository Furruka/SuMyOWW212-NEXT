package com.sumy.oww212.root

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Shizuku 通道：拿到和 `adb shell` 等价的权限（uid 2000 / shell 域），
 * 这样 App 自己就能完成临时 ROOT 那条链里「必须 shell 才能做」的部分：
 * 写 /data/local/tmp、触发 vold/installd、跑 pm 和 sm。
 */
object Shell {

    data class Res(val out: String, val code: Int, val ms: Long, val err: String? = null) {
        val ok get() = err == null
    }

    private var appCtx: Context? = null

    /**
     * Shizuku 13.x 把 newProcess 收成了 private，但同包/同类加载器下反射仍可用。
     * 用它拿到的进程是 uid 2000（shell 域），等价 `adb shell`。
     */
    private fun newProcess(cmd: Array<String>): ShizukuRemoteProcess? = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        m.invoke(null, cmd, null, null) as ShizukuRemoteProcess?
    } catch (e: Throwable) {
        null
    }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun available(): Boolean = try {
        Shizuku.pingBinder()
    } catch (e: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        available() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        false
    }

    /** CVE-2024-31317 拉起 uid2000 rootshell 后，不再依赖 Shizuku。 */
    fun hasRootShell(): Boolean = RootDeviceCheck.usesCveBootstrap() && CveBootstrap.isReady()

    fun hasAnyShell(): Boolean = hasPermission() || hasRootShell()

    @Volatile
    private var preferCve = false

    /** 已授权 WRITE_SECURE_SETTINGS 时，本轮强制走 CVE rootshell。 */
    fun preferCveShell() {
        preferCve = RootDeviceCheck.usesCveBootstrap()
        RootBridge.resetTcp()
    }

    private fun shouldUseCve(): Boolean = preferCve && hasRootShell()

    fun requestPermission(code: Int) {
        try {
            Shizuku.requestPermission(code)
        } catch (e: Throwable) {
        }
    }

    fun <T> addPermissionListener(l: Shizuku.OnRequestPermissionResultListener) {
        try {
            Shizuku.addRequestPermissionResultListener(l)
        } catch (e: Throwable) {
        }
    }

    /** 执行一条 shell 命令（等价 adb shell）。 */
    suspend fun exec(cmd: String, timeoutMs: Int = 60_000): Res = withContext(Dispatchers.IO) {
        if (shouldUseCve()) {
            val r = RootBridge.exec(cmd, timeoutMs)
            return@withContext Res(r.out, r.code, r.ms, r.err)
        }
        if (!hasPermission()) {
            if (hasRootShell()) {
                val r = RootBridge.exec(cmd, timeoutMs)
                return@withContext Res(r.out, r.code, r.ms, r.err)
            }
            return@withContext Res("", -1, 0, "Shizuku 未授权，且 CVE Shell 未就绪")
        }
        val t0 = SystemClock.elapsedRealtime()
        var process: ShizukuRemoteProcess? = null
        try {
            val p = newProcess(arrayOf("sh", "-c", cmd))
                ?: return@withContext Res("", -1, 0, "Shizuku 进程接口不可用")
            process = p
            coroutineScope {
                // Drain both pipes concurrently so a full stderr pipe cannot block stdout.
                val stdout = async(Dispatchers.IO) {
                    runCatching { p.inputStream.bufferedReader().use { it.readText() } }.getOrDefault("")
                }
                val stderr = async(Dispatchers.IO) {
                    runCatching { p.errorStream.bufferedReader().use { it.readText() } }.getOrDefault("")
                }
                val finished = p.waitForTimeout(timeoutMs.coerceAtLeast(1).toLong(), TimeUnit.MILLISECONDS)
                if (!finished) {
                    runCatching { p.destroy() }
                    runCatching { p.destroyForcibly() }
                    runCatching { p.inputStream.close() }
                    runCatching { p.errorStream.close() }
                    stdout.cancel()
                    stderr.cancel()
                    return@coroutineScope Res(
                        "", 124, SystemClock.elapsedRealtime() - t0,
                        "命令超时（" + timeoutMs.coerceAtLeast(1) + " ms）",
                    )
                }
                val outResult = withTimeoutOrNull(1_000L) { stdout.await() }
                val errResult = withTimeoutOrNull(1_000L) { stderr.await() }
                if (outResult == null || errResult == null) {
                    runCatching { p.inputStream.close() }
                    runCatching { p.errorStream.close() }
                    stdout.cancel()
                    stderr.cancel()
                }
                val out = outResult.orEmpty()
                val err = errResult.orEmpty()
                val code = p.exitValue()
                Res(out.trim(), code, SystemClock.elapsedRealtime() - t0,
                    if (code != 0 && out.isBlank()) (err.ifBlank { "exit " + code }) else null)
            }
        } catch (e: CancellationException) {
            process?.let { runCatching { it.destroy() }; runCatching { it.destroyForcibly() } }
            throw e
        } catch (e: Throwable) {
            process?.let { runCatching { it.destroy() }; runCatching { it.destroyForcibly() } }
            Res("", -1, SystemClock.elapsedRealtime() - t0, e.message ?: e.javaClass.simpleName)
        }
    }

    /** 把一段字节流写到设备路径（走 shell 的 stdin，不需要存储权限）。 */
    suspend fun writeStream(
        path: String,
        data: InputStream,
        mode: String = "644",
        chunkBytes: Int = ShellFileTransfer.CHUNK_BYTES,
        deadlineMillis: Long = 60_000L,
        size: Long = -1L,
    ): Res =
        withContext(Dispatchers.IO) {
            if (!ShellFileTransfer.validArguments(path, mode)) {
                return@withContext data.use { Res("", -1, 0, "写入路径或文件权限无效") }
            }
            if (shouldUseCve() && size > 0) {
                val t0 = SystemClock.elapsedRealtime()
                val r = data.use { input -> RootBridge.upload(path, input, size, mode, deadlineMillis.toInt()) }
                return@withContext Res(r.out, r.code, SystemClock.elapsedRealtime() - t0, r.err)
            }
            if (shouldUseCve()) {
                val t0 = SystemClock.elapsedRealtime()
                val result = ShellFileTransfer.write(path, data, mode, execute = { command, timeout ->
                    val r = RootBridge.exec(command, timeout)
                    ShellFileTransfer.Result(out = r.out, code = r.code, err = r.err, resultUnknown = r.resultUnknown)
                }, chunkBytes = chunkBytes, deadlineMillis = deadlineMillis)
                return@withContext Res(result.out, result.code, SystemClock.elapsedRealtime() - t0, result.err)
            }
            if (!hasPermission()) {
                if (hasRootShell()) {
                    val t0 = SystemClock.elapsedRealtime()
                    val result = ShellFileTransfer.write(path, data, mode, execute = { command, timeout ->
                        val r = RootBridge.exec(command, timeout)
                        ShellFileTransfer.Result(
                            out = r.out, code = r.code, err = r.err, resultUnknown = r.resultUnknown,
                        )
                    }, chunkBytes = chunkBytes)
                    return@withContext Res(result.out, result.code, SystemClock.elapsedRealtime() - t0, result.err)
                }
                return@withContext data.use { Res("", -1, 0, "Shizuku 未授权，且 CVE Shell 未就绪") }
            }
            val t0 = SystemClock.elapsedRealtime()
            var process: ShizukuRemoteProcess? = null
            try {
                data.use { input ->
                    val quoted = ShellFileTransfer.quote(path)
                    val p = newProcess(arrayOf("sh", "-c", "cat > " + quoted + " && chmod " + mode + " " + quoted))
                        ?: return@withContext Res("", -1, 0, "Shizuku 进程接口不可用")
                    process = p
                    p.outputStream.use { out -> input.copyTo(out, 64 * 1024) }
                    val code = p.waitFor()
                    Res("", code, SystemClock.elapsedRealtime() - t0,
                        if (code == 0) null else "写入失败 exit $code")
                }
            } catch (e: CancellationException) {
                process?.let { runCatching { it.destroy() }; runCatching { it.destroyForcibly() } }
                throw e
            } catch (e: Exception) {
                process?.let { runCatching { it.destroy() }; runCatching { it.destroyForcibly() } }
                Res("", -1, SystemClock.elapsedRealtime() - t0, e.message ?: "写入异常")
            }
        }
}
