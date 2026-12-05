package com.sumy.oww212.ui.component

import com.sumy.oww212.ui.theme.AppDialogDensity
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sumy.oww212.root.RootStatus
import com.sumy.oww212.ui.component.miuix.WarningCard
import com.sumy.oww212.root.RootStatusRepo
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import com.sumy.oww212.ui.component.dialog.AppWindowDialog as WindowDialog

/** 与参考项目 PermissionCardMiuix 完全同构，只把内容换成真实 root 状态。 */
@Composable
fun RootStatusCard(onClick: () -> Unit) {
    val status by RootStatusRepo.state.collectAsState()
    val ready = status.ready
    val iconColor = when {
        !status.online -> Color(0xFFF72727)
        ready && status.permissive -> Color(0xFF36D167)
        else -> Color(0xFFF5A623)
    }
    val containerColor = when {
        !status.online -> Color(0xFFF8E2E2)
        ready && status.permissive -> Color(0xFFDFFAE4)
        else -> Color(0xFFFFF0DB)
    }
    val textColor = Color(0xFF111111)

    val title = when {
        status.checking -> "正在检测"
        !status.online -> "未提权"
        ready && status.permissive -> "ROOT 已就绪"
        ready -> "ROOT 已就绪 · 强制模式"
        else -> "通道非 root"
    }
    val subtitle: String? = when {
        status.checking -> null
        !status.online -> "点击开始提权"
        else -> "SELinux ${status.selinux.ifEmpty { "?" }}"
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = containerColor),
            onClick = onClick,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Tilt,
        ) {
            Box {
                Box(
                    modifier = Modifier.fillMaxSize().offset(27.dp, 31.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Icon(
                        modifier = Modifier.size(110.dp),
                        imageVector = if (ready && status.permissive) {
                            Icons.Rounded.CheckCircleOutline
                        } else {
                            Icons.Rounded.Cancel
                        },
                        tint = iconColor,
                        contentDescription = null,
                    )
                }
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp, 14.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    Column {
                        Text(
                            text = title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = subtitle,
                                fontSize = 15.sp,
                                color = textColor.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 与参考项目 InfoCard 同构：24dp 图标 + 标题/值。 */
@Composable
fun RootInfoCard() {
    val status by RootStatusRepo.state.collectAsState()
    @Composable
    fun InfoText(icon: ImageVector, title: String, content: String, bottomPadding: Int = 24) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = bottomPadding.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp).size(24.dp),
                tint = colorScheme.onSurface,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = content.ifEmpty { "—" },
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }

    Card {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            InfoText(Icons.Filled.Smartphone, "设备型号", status.model)
            InfoText(Icons.Filled.Android, "Android 版本", status.android)
            InfoText(Icons.Filled.Memory, "内核", RootStatusRepo.shortKernel(status.kernel))
            InfoText(Icons.Filled.Timer, "已运行", RootStatusRepo.humanUptime(status.uptime), 0)
        }
    }
}

/**
 * 点状态卡弹出：这条 ROOT 通道如何工作，现在能不能自助修复，
 * 以及不接电脑时还差哪一步。
 */
/** ADB 权限探测结果：来源不限于 Shizuku，任一条能执行 shell 的通道都算已授予。 */
data class AdbProbe(
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val channelRoot: Boolean = false,
    val checking: Boolean = true,
) {
    val granted: Boolean get() = shizukuGranted || channelRoot

    val source: String get() = when {
        shizukuGranted && channelRoot -> "Shizuku · 本地通道"
        shizukuGranted -> "Shizuku"
        channelRoot -> "本地 root 通道"
        else -> "无"
    }
}

@Composable
fun CveRootDialog(
    show: Boolean,
    probe: AdbProbe,
    onDismiss: () -> Unit,
    onRecheck: () -> Unit,
    onRepair: () -> Unit,
    onEscalate: () -> Unit,
) {
    val status by RootStatusRepo.state.collectAsState()
    val canRepair = !status.online && status.rshAlive
    val uriHandler = LocalUriHandler.current
    val repoUrl = "https://github.com/lokkl-LZY/OPPOwatch3-pro-dfroot/tree/main"
    // Material 分支会先申请 Shizuku 权限；Miuix 这里也必须让按钮可点，
    // 否则 Shizuku 未授权时按钮直接置灰，永远不会触发 requestPermission。
    val primaryEnabled = canRepair || status.ready || probe.granted || !probe.checking

    if (show) {
        AppDialogDensity { WindowDialog(
            show = show,
            modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top)),
            title = "使用临时 ROOT 通道",
            onDismissRequest = onDismiss,
            content = {
                // 全部压在一屏内，不滚动
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(8.dp))
                    KvRow("ADB 权限",
                        when {
                            probe.checking -> "检测中…"
                            probe.granted -> "可用"
                            else -> "未授予"
                        },
                        if (probe.granted) Color(0xFF36D167) else Color(0xFFF72727))

                    Spacer(Modifier.height(6.dp))
                    KvRow("守护进程",
                        when {
                            !status.online -> "未启动（未提权）"
                            status.daemonRunning -> "运行中 · 已锁定页缓存"
                            else -> "未运行"
                        },
                        if (status.daemonRunning) Color(0xFF36D167) else if (!status.online) Color(0xFF888888) else Color(0xFFF72727))

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "仅接受 OWW212 / OWW211 对应 A.142 固件。OWW212 可用 CVE，OWW211 仅用 Shizuku；机型分流不代表载荷已完成真机验证。",
                        fontSize = 11.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "提权基于漏洞利用，触发过程存在一定概率导致设备自动重启，属正常现象，重启后重新提权即可。",
                        fontSize = 11.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "致谢酷安 @LOkkl 的开源方案：",
                        fontSize = 11.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        text = "github.com/lokkl-LZY/OPPOwatch3-pro-dfroot",
                        fontSize = 11.sp,
                        color = colorScheme.primary,
                        modifier = Modifier.clickable { uriHandler.openUri(repoUrl) },
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            text = "关闭",
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(20.dp))
                        TextButton(
                            text = when {
                                canRepair -> "修复通道"
                                status.ready -> "重新检测"
                                else -> "开始提权"
                            },
                            onClick = {
                                when {
                                    canRepair -> onRepair()
                                    status.ready -> onRecheck()
                                    else -> onEscalate()
                                }
                            },
                            enabled = primaryEnabled,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            },
        ) }
    }
}

@Composable
private fun KvRow(key: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = key,
            modifier = Modifier.weight(0.38f),
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = value,
            modifier = Modifier.weight(0.62f),
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = valueColor,
        )
    }
}

/** 顶部提示条：自己订阅状态，避免把整页拖进重组。 */
@Composable
fun RootWarningCard() {
    val status by RootStatusRepo.state.collectAsState()
    rootWarningText(status)?.let { WarningCard(it) }
}

/** 首页顶部提示条用的文字（复用参考项目的 WarningCard 观感）。 */
@Composable
fun rootWarningText(status: RootStatus): String? = when {
    status.checking -> null
    !status.online -> "未检测到 root 通道：先按项目文档完成一次 adb 激活，并保持 USB 连接。"
    !status.permissive -> "SELinux 仍是 Enforcing，部分 root 操作会被拦；重启后请按项目文档重新激活。"
    !status.rshAlive -> "TCP 通道没起来，但 r.sh 还活着 —— 点状态卡可以就地修复。"
    else -> null
}

/** 提权过程的进度 / 结果。 */
data class EscalationUi(
    val visible: Boolean = false,
    val text: String = "",
    val done: Boolean = false,
    val ok: Boolean = false,
)

@Composable
fun EscalationDialog(ui: EscalationUi, onDismiss: () -> Unit) {
    if (!ui.visible) return
    AppDialogDensity { WindowDialog(
        show = ui.visible,
        modifier = Modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top)),
        title = if (ui.done) (if (ui.ok) "提权成功" else "提权未完成") else "使用临时 ROOT 通道",
        onDismissRequest = { if (ui.done) onDismiss() },
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = ui.text,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = if (ui.done && !ui.ok) colorScheme.error else colorScheme.onSurface,
                )
                if (ui.done) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "知道了",
                            onClick = onDismiss,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            }
        },
    ) }
}
