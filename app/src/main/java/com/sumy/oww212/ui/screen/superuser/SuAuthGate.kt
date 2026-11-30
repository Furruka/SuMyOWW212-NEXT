package com.sumy.oww212.ui.screen.superuser

import android.content.Context
import android.system.Os
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import com.sumy.oww212.ui.component.dialog.AppAlertDialog
import com.sumy.oww212.ui.component.dialog.AppWindowDialog
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.sumy.oww212.root.RootBridge
import com.sumy.oww212.root.RootManager
import com.sumy.oww212.root.SuCallerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 一次 root 授权请求。 */
data class SuRequest(val uid: Int, val pkg: String, val requestPath: String)

/**
 * 监听 su 授权请求，并按当前 UI 主题显示应用密度下的授权弹窗。
 */
@Composable
fun SuAuthGate() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiMode = LocalUiMode.current
    var request by remember { mutableStateOf<SuRequest?>(null) }

    LaunchedEffect(Unit) {
        while (isActive) {
            val req = withContext(Dispatchers.IO) {
                File("/data/local/tmp/.dfr/requests").listFiles()
                    ?.asSequence()
                    ?.filter { it.isFile && it.name.startsWith("req.") }
                    ?.sortedBy { it.lastModified() }
                    ?.mapNotNull { file ->
                        val parts = runCatching { file.readText().trim().split("|") }.getOrNull()
                            ?: return@mapNotNull null
                        val uid = parts.getOrNull(0)?.trim()?.toIntOrNull()
                            ?: return@mapNotNull null
                        val owner = runCatching { Os.stat(file.absolutePath).st_uid }.getOrNull()
                        // Verify the kernel owner; do not trust the UID written in a public request file.
                        if (!SuCallerPolicy.acceptsRequest(uid, owner)) return@mapNotNull null
                        SuRequest(uid, parts.getOrNull(1)?.trim().orEmpty(), file.absolutePath)
                    }
                    ?.firstOrNull()
            }
            if (req != null && request == null) request = req
            delay(2000)
        }
    }

    val req = request
    if (req != null) {
        var decided by remember(req) { mutableStateOf(false) }
        fun decide(allow: Boolean) {
            if (decided) return
            decided = true
            if (allow) grant(ctx, scope, req) else deny(ctx, scope, req)
            if (uiMode != UiMode.Miuix) request = null
        }
        val (packageName, appName) = if (req.uid == SuCallerPolicy.SHELL_UID) {
            SuCallerPolicy.SHELL_PACKAGE to SuCallerPolicy.SHELL_LABEL
        } else {
            val packages = runCatching { ctx.packageManager.getPackagesForUid(req.uid)?.toList().orEmpty() }
                .getOrDefault(emptyList())
            val packageName = req.pkg.takeIf { it.isNotBlank() && it in packages }
                ?: packages.firstOrNull()
                ?: ("UID " + req.uid)
            packageName to resolveAppName(ctx, packageName)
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

/** 允许：把 uid 写进授权名单 + 清掉对应请求文件。 */
private fun grant(ctx: Context, scope: CoroutineScope, req: SuRequest) {
    scope.launch {
        withContext(Dispatchers.IO) {
            runCatching {
                if (RootManager.setGranted(ctx, req.uid, true)) {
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
