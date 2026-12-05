package com.sumy.oww212.root

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 首页状态卡要显示的全部信息。 */
data class RootStatus(
    val checking: Boolean = true,
    val online: Boolean = false,
    val permissive: Boolean = false,
    val uid: String = "",
    val selinux: String = "",
    val model: String = "",
    val android: String = "",
    val kernel: String = "",
    val uptime: String = "",
    val latencyMs: Long = 0,
    val moduleLoaded: Boolean = false,
    val rshAlive: Boolean = false,
    val rshPid: String = "",
    val daemonRunning: Boolean = false,
    val transport: String = "",
    val err: String = "",
) {
    val ready: Boolean get() = online && uid == "0"
}

/**
 * 轮询通道状态。只在首页可见时启动，息屏/切页即停，省电。
 */
object RootStatusRepo {

    private val _state = MutableStateFlow(RootStatus())
    val state: StateFlow<RootStatus> = _state

    private var job: Job? = null
    private val refreshMutex = Mutex()
    @Volatile private var refreshGeneration = 0L
    private val daemonKeepAliveScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastDaemonKeepAliveMs = 0L

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val st = refresh()
                // 通道健康时 5 秒一刷；不通时退避到 15 秒。
                // 手表上频繁建连/超时既费电又会让首页反复重组。
                delay(if (st.online) 5_000L else 15_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    suspend fun refresh(): RootStatus = withContext(Dispatchers.IO) {
        // Reuse a refresh that completed while this caller was waiting. Resume
        // and manual checks must not queue duplicate work on the single slot.
        val generation = refreshGeneration
        refreshMutex.withLock {
            if (generation != refreshGeneration) return@withLock _state.value
            refreshNow().also { refreshGeneration++ }
        }
    }

    private suspend fun refreshNow(): RootStatus {
        val pid = RootBridge.readyPid()

        val cmd = buildString {
            append("echo \"M:\$(getprop ro.product.model)\";")
            append("echo \"R:\$(getprop ro.build.version.release)\";")
            append("echo \"K:\$(uname -r)\";")
            append("echo \"S:\$(getenforce 2>/dev/null)\";")
            append("echo \"U:\$(id -u)\";")
            append("echo \"T:\$(cut -d. -f1 /proc/uptime 2>/dev/null)\";")
            append("echo \"L:\$(grep -c dfselperm /proc/modules 2>/dev/null)\";")
            append("echo \"D:\$(${DaemonDeployment.COUNT_COMMAND})\"")
        }

        var res = if (RootBridge.tcpDown) {
            // rootshell 已知不通，别每次白等 3.6 秒 TCP 超时
            RootBridge.Exec("", -1, 0, "tcp 不可用")
        } else {
            RootBridge.exec(cmd, 6000)
        }
        var transport = "tcp:${RootBridge.port}"
        var rootReadyViaShell = false
        // CVE rootshell 在 5565 返回 uid=2000；真正 root 状态在 .dfr/ready。
        if (RootDeviceCheck.usesCveBootstrap() && res.ok &&
            res.out.lineSequence().any { it.trim() == "U:2000" } && Shell.hasAnyShell()
        ) {
            val verify = Shell.exec(
                "cat ${RootBridge.READY} 2>/dev/null; echo __V__; " +
                    "p=\$(cat ${RootBridge.DIR}/pid 2>/dev/null); " +
                    "if [ -n \"\$p\" ] && [ -d /proc/\$p ]; then echo PID_LIVE; fi",
                6_000,
            )
            if (verify.ok && verify.out.contains("uid=0") && verify.out.contains("PID_LIVE")) {
                val viaShell = Shell.exec(cmd, 6_000)
                if (viaShell.ok) {
                    res = RootBridge.Exec(viaShell.out, viaShell.code, viaShell.ms, viaShell.err)
                    transport = "cve:.dfr"
                    rootReadyViaShell = true
                }
            }
        }
        // r.sh 是否活着，只能以「命令真能执行成功」为准；
        // .dfr/ready 是残留文件，r.sh 死后它还在，会误判成"通道可修复"。
        var rshAlive = res.ok
        if (!res.ok && !res.resultUnknown) {
            // TCP 挂了 → 文件通道兜底；execFile 真正成功才算 r.sh 还活着
            if (RootBridge.dirUsable()) {
                val fr = RootBridge.execFile(cmd, 9000)
                if (fr.ok) {
                    res = fr
                    rshAlive = true
                    transport = "file:.dfr"
                }
            }
        }

        val st = if (!res.ok) {
            RootStatus(
                checking = false, online = false, rshAlive = rshAlive, rshPid = pid,
                err = res.err ?: "通道无响应", transport = ""
            )
        } else {
            val map = res.out.lineSequence()
                .mapNotNull { line ->
                    if (line.length > 2 && line[1] == ':') line[0] to line.substring(2).trim() else null
                }
                .toMap()
            val effectiveUid = if (rootReadyViaShell) "0" else (map['U'] ?: "")
            val daemonRunning = (map['D']?.toIntOrNull() ?: 0) > 0
            maybeKeepDaemonAlive(effectiveUid == "0", daemonRunning)
            RootStatus(
                checking = false,
                online = true,
                permissive = map['S'].equals("Permissive", true),
                uid = effectiveUid,
                selinux = map['S'] ?: "",
                model = map['M'] ?: "",
                android = map['R'] ?: "",
                kernel = map['K'] ?: "",
                uptime = map['T'] ?: "",
                latencyMs = res.ms,
                moduleLoaded = map['L'] == "1",
                rshAlive = rshAlive,
                rshPid = pid,
                daemonRunning = daemonRunning,
                transport = transport,
            )
        }
        _state.value = st
        return st
    }

    // Recovery is triggered by foreground/manual refreshes, not a background watchdog.
    // deployDaemon rechecks under its shared deployment lock before staging or starting.
    private fun maybeKeepDaemonAlive(ready: Boolean, daemonRunning: Boolean) {
        if (!ready || daemonRunning) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastDaemonKeepAliveMs < 60_000L) return
        lastDaemonKeepAliveMs = now
        daemonKeepAliveScope.launch {
            runCatching {
                com.sumy.oww212.sumyApp?.let { ctx ->
                    Escalation.deployDaemon(ctx)
                }
            }
        }
    }

    fun humanUptime(sec: String): String {
        val s = sec.trim().toLongOrNull() ?: return "—"
        val d = s / 86400
        val h = (s % 86400) / 3600
        val m = (s % 3600) / 60
        return when {
            d > 0 -> "${d}天${h}小时"
            h > 0 -> "${h}小时${m}分"
            else -> "${m}分"
        }
    }

    fun shortKernel(k: String): String {
        var s = k
        s.indexOf("-perf").takeIf { it > 0 }?.let { s = s.substring(0, it) + s.substring(it + 5) }
        s.indexOf("-g").takeIf { it > 0 }?.let { s = s.substring(0, it) }
        return s.ifEmpty { "—" }
    }
}
