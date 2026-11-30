package com.sumy.oww212.root

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 命令行环境补全器。
 *
 * OPPO Watch 3 自带 toybox 0.8.3，但缺 wget / vi / less / hexdump / xz / ftpget /
 * telnet / nslookup / logger / route / traceroute / ss / netstat / lsof 等一批常用工具。
 * 这里把 APK 内置的静态 BusyBox 1.31.0(armv7l) 释放到 /data/local/tmp/.sumy/bin，
 * 再用 `busybox --install -s` 生成约 398 个 applet 链接，命令执行时把该目录前置到 PATH。
 *
 * 全部落在 /data（用户数据分区），不写 system/vendor，重启后文件仍在、可重复执行。
 */
object TerminalEnv {

    const val BIN = "/data/local/tmp/.sumy/bin"
    private const val BB = "$BIN/busybox"
    private const val ASSET = "busybox"

    data class Env(val ok: Boolean, val message: String, val links: Int = 0)

    /**
     * 首次打开命令行时调用。幂等：已装好就直接返回，不重复写 1.1MB。
     * 只需要 Shizuku 的 shell 权限（等价 adb shell），不依赖 root。
     */
    suspend fun ensure(ctx: Context): Env = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        runCatching {
            // 1. 已装好？以「busybox 可执行 + 链接数量足够」为准，避免残留半个目录
            val probe = Shell.exec(
                "if [ -x '$BB' ]; then echo -n READY; echo -n ' '; ls '$BIN' | wc -l; " +
                    "else echo MISSING; fi",
                10_000,
            )
            val ready = probe.out.trim().split(" ").firstOrNull()
            val links = probe.out.trim().split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            if (ready == "READY" && links > 100) {
                return@withContext Env(true, "环境已就绪 · $links 个可用命令", links)
            }

            // 2. 释放内置 busybox
            val mk = Shell.exec("mkdir -p '$BIN'", 10_000)
            if (!mk.ok) return@withContext Env(false, "创建目录失败：${mk.err}")

            val write = Shell.writeStream(BB, app.assets.open(ASSET), "755")
            if (!write.ok) return@withContext Env(false, "写入 busybox 失败：${write.err}")

            // 3. 生成 applet 链接（必须在目标目录内执行）
            val install = Shell.exec(
                "cd '$BIN' && ./busybox --install -s . >/dev/null 2>&1; " +
                    "echo -n 'LINKS='; ls '$BIN' | wc -l",
                30_000,
            )
            val n = Regex("LINKS=(\\d+)").find(install.out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (n > 100) {
                Env(true, "环境补全完成 · $n 个可用命令", n)
            } else {
                Env(false, "补全失败（链接数 $n），请检查 Shizuku 授权", n)
            }
        }.getOrElse { Env(false, "补全异常：${it.message ?: it.javaClass.simpleName}") }
    }

    /** 执行一条命令：把补全目录前置到 PATH，优先走 root 通道，没 root 时退回 shell。 */
    suspend fun exec(userCmd: String, rootOk: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = "export PATH='$BIN':\$PATH; cd /; $userCmd 2>&1"
        val res = if (rootOk) {
            RootBridge.execSmart(cmd, 30_000).let { it.out.ifEmpty { it.err ?: "" } }
        } else {
            Shell.exec(cmd, 30_000).let { it.out.ifEmpty { it.err ?: "" } }
        }
        res.ifBlank { "(无输出)" }
    }
}
