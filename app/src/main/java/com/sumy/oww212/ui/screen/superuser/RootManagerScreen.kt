package com.sumy.oww212.ui.screen.superuser

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.sumy.oww212.root.RootManager
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator as MiuixProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun RootManagerPager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
    pageViewModel: RootManagerPageViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    val uiMode = LocalUiMode.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val rootSession = remember {
        RootStatusRepo.state.map { it.ready to it.rshPid }.distinctUntilChanged()
    }
    val rootState by rootSession.collectAsStateWithLifecycle(initialValue = false to "")
    val page by pageViewModel.state.collectAsStateWithLifecycle()
    val apps = page.apps
    val granted = page.granted
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(rootState, isCurrentPage) {
        if (isCurrentPage) pageViewModel.onVisible(rootState.first, rootState.second)
    }

    val visibleApps = remember(apps, query, granted) {
        apps.filter {
            query.isBlank() || it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }.sortedWith(
            compareByDescending<RootManager.ManagedApp> { it.uid in granted }
                .thenBy { it.label.lowercase() }
                .thenBy { it.packageName }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (uiMode == UiMode.Miuix) {
            MiuixText(
                text = "超级用户",
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp),
            )
        } else {
            Text(
                text = "超级用户",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp),
            )
        }
        if (uiMode == UiMode.Miuix) {
            MiuixTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = "搜索应用名 / 包名",
                useLabelAsPlaceholder = true,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp),
            )
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索应用名 / 包名") },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp),
            )
        }
        if (!rootState.first) {
            if (uiMode == UiMode.Miuix) {
                MiuixText(
                    text = "当前没有 Root 通道，请先在主页完成提权。",
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            } else {
                Text(
                    text = "当前没有 Root 通道，请先在主页完成提权。",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
        } else {
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = page.refreshing,
                onRefresh = { pageViewModel.refresh(rootState.second) },
                modifier = Modifier.fillMaxSize(),
                state = pullState,
                indicator = {
                    Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) {
                        if (uiMode == UiMode.Miuix) {
                            if (page.refreshing) {
                                MiuixProgressIndicator(modifier = Modifier.size(22.dp))
                            } else if (pullState.distanceFraction > 0f) {
                                MiuixProgressIndicator(
                                    progress = pullState.distanceFraction.coerceIn(0f, 1f),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        } else {
                            PullToRefreshDefaults.Indicator(state = pullState, isRefreshing = page.refreshing)
                        }
                    }
                },
            ) {
                when {
                    (!page.hydrated || (page.loading && !page.hasApplicationRows)) -> LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                if (uiMode == UiMode.Miuix) MiuixProgressIndicator(Modifier.size(28.dp))
                                else CircularProgressIndicator()
                            }
                        }
                    }
                    (!page.selfGranted && !page.checkingSetup && !page.hasApplicationRows) -> LazyColumn(Modifier.fillMaxSize()) {
                        item { CardFor(uiMode) {
                            Column(Modifier.padding(16.dp)) {
                                if (uiMode == UiMode.Miuix) {
                                    MiuixText("管理器尚未取得自身 Root 授权", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    MiuixText("授权同步失败，暂时无法加载应用列表。下拉刷新重试。", fontSize = MiuixTheme.textStyles.body2.fontSize)
                                    if (page.overlayError.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        MiuixText(page.overlayError, fontSize = MiuixTheme.textStyles.body2.fontSize, color = MiuixTheme.colorScheme.error)
                                    }
                                } else {
                                    Text("管理器尚未取得自身 Root 授权", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    Text("授权同步失败，暂时无法加载应用列表。下拉刷新重试。", fontSize = 12.sp)
                                    if (page.overlayError.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(page.overlayError, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        } }
                    }
                    (!page.listPermission && !page.checkingSetup && !page.hasApplicationRows) -> LazyColumn(Modifier.fillMaxSize()) {
                        item { CardFor(uiMode) {
                            Column(Modifier.padding(16.dp)) {
                                if (uiMode == UiMode.Miuix) {
                                    MiuixText("需要应用列表权限", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    MiuixText("有 Root 时会自动授予；如果失败，请在系统设置里手动打开。", fontSize = MiuixTheme.textStyles.body2.fontSize)
                                    Spacer(Modifier.height(8.dp))
                                    MiuixButton(onClick = { openAppSettings(ctx) }) { MiuixText("打开应用设置") }
                                } else {
                                    Text("需要应用列表权限", fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    Text("有 Root 时会自动授予；如果失败，请在系统设置里手动打开。", fontSize = 12.sp)
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(onClick = { openAppSettings(ctx) }) { Text("打开应用设置") }
                                }
                            }
                        } }
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 12.dp, top = 10.dp, end = 12.dp, bottom = bottomInnerPadding + 12.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "root-status", contentType = "status") {
                            StatusCard(
                                rootReady = rootState.first,
                                suReady = page.suReady,
                                overlayReady = page.overlayReady,
                                overlayError = page.overlayError,
                                checkingSetup = page.checkingSetup,
                                appCount = apps.size,
                                uiMode = uiMode,
                            )
                        }
                        if (visibleApps.isEmpty()) {
                            item { CardFor(uiMode) {
                                if (uiMode == UiMode.Miuix) {
                                    MiuixText(
                                        text = if (apps.isEmpty()) "没有需要管理的应用" else "没有匹配的应用",
                                        modifier = Modifier.padding(18.dp),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                } else {
                                    Text(
                                        text = if (apps.isEmpty()) "没有需要管理的应用" else "没有匹配的应用",
                                        modifier = Modifier.padding(18.dp),
                                        fontSize = 13.sp,
                                    )
                                }
                            } }
                        } else {
                            items(visibleApps, key = { it.packageName }, contentType = { "application" }) { app ->
                                AppCard(
                                    label = app.label,
                                    packageName = app.packageName,
                                    checked = app.uid in granted,
                                    uiMode = uiMode,
                                    onCheckedChange = { checked ->
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        pageViewModel.setGranted(app.uid, app.packageName, checked)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardFor(uiMode: UiMode, content: @Composable () -> Unit) {
    if (uiMode == UiMode.Miuix) {
        MiuixCard(modifier = Modifier.fillMaxWidth()) { content() }
    } else {
        MaterialCard(modifier = Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun StatusCard(rootReady: Boolean, suReady: Boolean, overlayReady: Boolean, overlayError: String, checkingSetup: Boolean, appCount: Int, uiMode: UiMode) {
    if (uiMode == UiMode.Miuix) {
        MiuixCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                MiuixText("Root 管理器", fontSize = MiuixTheme.textStyles.title4.fontSize, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                MiuixText(
                    text = "Root: " + (if (rootReady) "已连接" else "未连接") +
                        "     su: " + (if (checkingSetup) "检查中" else if (suReady) "已部署" else "缺失") +
                        "     overlay: " + (if (checkingSetup) "检查中" else if (overlayReady) "已挂载" else "未挂载") +
                        "     应用: " + appCount,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (overlayError.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    MiuixText(overlayError, fontSize = MiuixTheme.textStyles.body2.fontSize, color = MiuixTheme.colorScheme.error)
                }
            }
        }
        return
    }
    CardFor(uiMode) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Root 管理器", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Root: " + (if (rootReady) "已连接" else "未连接") +
                    "     su: " + (if (checkingSetup) "检查中" else if (suReady) "已部署" else "缺失") +
                    "     overlay: " + (if (checkingSetup) "检查中" else if (overlayReady) "已挂载" else "未挂载") +
                    "     应用: " + appCount,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (overlayError.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(overlayError, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun AppCard(
    label: String,
    packageName: String,
    checked: Boolean,
    uiMode: UiMode,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (uiMode == UiMode.Miuix) {
        // SwitchPreference 在手表 Miuix 版本上 title 不显示；改用显式 Row，
        // 应用名/包名和开关都由同一套状态渲染。
        MiuixCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    MiuixText(
                        text = label.ifBlank { packageName },
                        fontSize = MiuixTheme.textStyles.title4.fontSize,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    MiuixText(
                        text = packageName,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                MiuixSwitch(checked = checked, onCheckedChange = onCheckedChange)
            }
        }
        return
    }
    CardFor(uiMode) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = packageName,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

private fun openAppSettings(ctx: android.content.Context) {
    ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:" + ctx.packageName)
        }
    )
}
