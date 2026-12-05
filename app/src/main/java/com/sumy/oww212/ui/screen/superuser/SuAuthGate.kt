package com.sumy.oww212.ui.screen.superuser

import android.content.Context
import android.os.FileObserver
import android.system.Os
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.sumy.oww212.root.AppAuditStore
import com.sumy.oww212.root.RootBridge
import com.sumy.oww212.root.RootManager
import com.sumy.oww212.root.SuRequestFiles
import com.sumy.oww212.root.SuCallerPolicy
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import com.sumy.oww212.ui.component.dialog.AppAlertDialog
import com.sumy.oww212.ui.component.dialog.AppWindowDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/** 一次 root 授权请求。 */
data class SuRequest(val uid: Int, val pkg: String, val requestPath: String)

private const val REQ_DIR_PATH = "/data/local/tmp/.dfr/requests"

/**
 * 监听 su 授权请求，结合 Inotify/FileObserver 实时事件与低频轮询，
 * 并按当前 UI 主题显示授权弹窗，支持触觉反馈和审计日志。
 */
@Composable
fun SuAuthGate() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiMode = LocalUiMode.current
    val haptic = LocalHapticFeedback.current
    var request by remember { mutableStateOf<SuRequest?>(null) }
    val eventSignal = remember { Channel<Unit>(Channel.CONFLATED) }

    val watcher = remember(eventSignal) { SuRequestWatcher { eventSignal.trySend(Unit) } }
    DisposableEffect(watcher) {
        onDispose { watcher.close() }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            val req = withContext(Dispatchers.IO) {
                // The root bootstrap can delete/recreate .dfr after this UI mounts.
                watcher.refresh()
                File(REQ_DIR_PATH).listFiles()
                    ?.asSequence()
                    ?.filter { it.isFile && SuRequestFiles.isPublished(it.name) }
                    ?.sortedBy { it.lastModified() }
                    ?.mapNotNull { file ->
                        val parts = runCatching { file.readText().trim().split("|") }.getOrNull()
                            ?: return@mapNotNull null
                        val uid = parts.getOrNull(0)?.trim()?.toIntOrNull()
                            ?: return@mapNotNull null
                        val owner = runCatching { Os.stat(file.absolutePath).st_uid }.getOrNull()
                        // 校验内核所有者，防止提权伪造
                        if (!SuCallerPolicy.acceptsRequest(uid, owner)) return@mapNotNull null
                        SuRequest(uid, parts.getOrNull(1)?.trim().orEmpty(), file.absolutePath)
                    }
                    ?.firstOrNull()
            }
            if (req != null && request == null) {
                request = req
            }

            // 优先等待 FileObserver 事件，同时设置 3 秒兜底超时
            kotlinx.coroutines.withTimeoutOrNull(3000L) {
                eventSignal.receive()
            }
        }
    }

    val req = request
    if (req != null) {
        var decided by remember(req) { mutableStateOf(false) }
        val (packageName, appName) = remember(req) {
            if (req.uid == SuCallerPolicy.SHELL_UID) {
                SuCallerPolicy.SHELL_PACKAGE to SuCallerPolicy.SHELL_LABEL
            } else {
                val packages = runCatching { ctx.packageManager.getPackagesForUid(req.uid)?.toList().orEmpty() }
                    .getOrDefault(emptyList())
                val pkgName = req.pkg.takeIf { it.isNotBlank() && it in packages }
                    ?: packages.firstOrNull()
                    ?: ("UID " + req.uid)
                pkgName to resolveAppName(ctx, pkgName)
            }
        }

        fun decide(allow: Boolean) {
            if (decided) return
            decided = true
            // 触觉反馈增强：确认操作时给轻微震动
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (allow) grant(ctx, scope, req, packageName) else {
                AppAuditStore.record(ctx, req.uid, packageName, false)
                deny(ctx, scope, req)
            }
            if (uiMode != UiMode.Miuix) request = null
        }

        val identity = if (appName == packageName) packageName else appName + "\n" + packageName
        val message = identity + "\nUID: " + req.uid + "\n\n请求 ROOT 权限，是否允许？"

        if (uiMode == UiMode.Miuix) {
            AppWindowDialog(
                show = !decided,
                title = "ROOT 授权请求",
                onDismissRequest = { decide(false) },
                onDismissFinished = {
                    if (decided && request === req) request = null
                },
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MiuixText(
                        modifier = Modifier.weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        text = message,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MiuixTextButton(
                            text = "拒绝",
                            onClick = { decide(false) },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(16.dp))
                        MiuixTextButton(
                            text = "允许",
                            onClick = { decide(true) },
                            modifier = Modifier.weight(1f),
                            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            }
        } else if (!decided) {
            AppAlertDialog(
                onDismissRequest = { decide(false) },
                title = { Text("ROOT 授权请求") },
                text = { Text(message, modifier = Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = {
                    TextButton(onClick = { decide(true) }) { Text("允许") }
                },
                dismissButton = {
                    TextButton(onClick = { decide(false) }) { Text("拒绝") }
                },
            )
        }
    }
}

private fun resolveAppName(ctx: Context, pkg: String): String = runCatching {
    val pm = ctx.packageManager
    val appInfo = pm.getApplicationInfo(pkg, 0)
    pm.getApplicationLabel(appInfo).toString().trim()
}.getOrNull()?.takeIf { it.isNotBlank() && it != pkg } ?: pkg

/** 允许：把 uid 和包名写进授权名单 + 清掉对应请求文件。 */
private fun grant(ctx: Context, scope: CoroutineScope, req: SuRequest, packageName: String) {
    scope.launch {
        withContext(Dispatchers.IO) {
            runCatching {
                val granted = RootManager.setGranted(ctx, req.uid, packageName, true)
                AppAuditStore.record(ctx, req.uid, packageName, granted)
                if (granted) {
                    RootBridge.execSmart("rm -f '" + req.requestPath + "'", 8000)
                }
            }
        }
    }
}

/** 拒绝：只清掉对应请求文件，su 脚本会因超时返回 permission denied。 */
private fun deny(ctx: Context, scope: CoroutineScope, req: SuRequest) {
    scope.launch {
        withContext(Dispatchers.IO) {
            runCatching { RootBridge.execSmart("rm -f '" + req.requestPath + "'", 8000) }
        }
    }
}

/** Re-arm inotify after a missing directory appears or its inode is replaced. */
private class SuRequestWatcher(private val signal: () -> Unit) {
    private var observer: FileObserver? = null
    private var identity: Pair<Long, Long>? = null
    @Volatile private var invalidated = false
    private var closed = false

    @Synchronized
    fun refresh() {
        if (closed) return
        val stat = runCatching { Os.stat(REQ_DIR_PATH) }.getOrNull()
        val current = stat?.let { it.st_dev to it.st_ino }
        if (current != null && current == identity && !invalidated) return
        observer?.let { runCatching { it.stopWatching() } }
        observer = null
        identity = null
        invalidated = false
        if (current == null || !File(REQ_DIR_PATH).isDirectory) return
        val next = object : FileObserver(REQ_DIR_PATH, MOVED_TO or CLOSE_WRITE or DELETE_SELF or MOVE_SELF) {
            override fun onEvent(event: Int, path: String?) {
                if (event and (DELETE_SELF or MOVE_SELF) != 0) {
                    invalidated = true
                    signal()
                } else if (SuRequestFiles.isPublished(path)) {
                    signal()
                }
            }
        }
        val started = runCatching { next.startWatching() }.onFailure {
            Log.w("SuRequestWatcher", "Request watch unavailable; continuing polling", it)
        }.isSuccess
        if (!started) return
        identity = current
        observer = next
    }

    @Synchronized
    fun close() {
        closed = true
        observer?.let { runCatching { it.stopWatching() } }
        observer = null
        identity = null
    }
}
