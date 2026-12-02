package com.sumy.oww212.ui.screen.home

import com.sumy.oww212.ui.component.dialog.AppAlertDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sumy.oww212.R
import com.sumy.oww212.permission.PermissionState
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.root.RebootGuard
import com.sumy.oww212.ui.viewmodel.RootOperationUiState
import kotlinx.coroutines.launch
import com.sumy.oww212.ui.component.WarningLevel
import com.sumy.oww212.ui.component.dialog.rememberConfirmDialog
import com.sumy.oww212.ui.component.material.TonalCard
import com.sumy.oww212.ui.component.material.SegmentedColumn
import com.sumy.oww212.ui.component.material.SegmentedListItem

@Composable
fun HomePagerMaterial(
    state: HomeUiState,
    permissionState: PermissionState,
    rootOperationUi: RootOperationUiState,
    onStartRoot: () -> Unit,
    onShowRootMessage: (String) -> Unit,
    onDismissRootMessage: () -> Unit,
    actions: HomeActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    rootOperationUi.errorMessage?.let { msg ->
        AppAlertDialog(
            onDismissRequest = onDismissRootMessage,
            confirmButton = { TextButton(onClick = onDismissRootMessage) { Text("知道了") } },
            title = { Text("ROOT") },
            paneTitle = "ROOT",
            text = { Text(msg) },
        )
    }

    Scaffold(
        topBar = { TopBar(scrollBehavior = scrollBehavior) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 6.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Keep the theme settings preview in sync whenever this home layout changes.
            if (state.checkUpdateEnabled) {
                UpdateCard(state, actions)
            }
            MaterialRootCard(
                busy = rootOperationUi.busy,
                progress = rootOperationUi.progress,
                onClick = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    if (RootStatusRepo.state.value.ready) scope.launch { RootStatusRepo.refresh() }
                    else if (RebootGuard.isRebootRequired(ctx)) onShowRootMessage("上次操作已提示需要重启；请先重启手表再提权。")
                    else onStartRoot()
                },
            )
            InfoCard(systemInfo = state.systemInfo)
            LearnMoreCard(onOpenUrl = actions.onOpenUrl)
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}

@Composable
private fun UpdateCard(state: HomeUiState, actions: HomeActions) {
    val newVersion = state.latestVersionInfo
    val title = stringResource(R.string.update_changelog)
    val updateText = stringResource(R.string.update)

    AnimatedVisibility(
        visible = state.hasUpdate,
        enter = fadeIn() + expandVertically(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val updateDialog = rememberConfirmDialog(onConfirm = { actions.onOpenUrl(newVersion.downloadUrl) })
        WarningCard(
            message = stringResource(R.string.new_version_available, newVersion.versionCode),
            level = WarningLevel.Notice,
            onClick = {
                if (newVersion.changelog.isEmpty()) {
                    actions.onOpenUrl(newVersion.downloadUrl)
                } else {
                    updateDialog.showConfirm(
                        title = title,
                        content = newVersion.changelog,
                        markdown = true,
                        confirm = updateText,
                    )
                }
            },
        )
    }
}

@Composable
private fun TopBar(
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    LargeFlexibleTopAppBar(
        title = { Text(stringResource(R.string.app_name)) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface
        ),
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        scrollBehavior = scrollBehavior
    )
}

@Composable
private fun PermissionCard(
    state: PermissionState,
    appVersion: String,
    onClick: () -> Unit,
) {
    val containerColor =
        if (state.requiredGranted) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.errorContainer
    val contentColor = MaterialTheme.colorScheme.contentColorFor(containerColor)
    val title = stringResource(
        if (state.requiredGranted) R.string.permission_status_ready_title
        else R.string.permission_status_missing_title
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.large,
    ) {
        ListItem(
            leadingContent = {
                Icon(
                    imageVector =
                        if (state.requiredGranted) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                    contentDescription = title,
                )
            },
            supportingContent = { Text(appVersion, style = MaterialTheme.typography.bodyMedium) },
            verticalAlignment = Alignment.CenterVertically,
            colors = ListItemDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = contentColor,
                leadingContentColor = contentColor,
                supportingContentColor = contentColor.copy(alpha = 0.7f),
            ),
            elevation = ListItemDefaults.elevation(),
            content = { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) },
        )
    }
}

@Composable
private fun WarningCard(
    message: String,
    color: Color = MaterialTheme.colorScheme.error,
    level: WarningLevel = WarningLevel.Error,
    onClick: (() -> Unit)? = null
) {
    val containerColor = if (level == WarningLevel.Notice) MaterialTheme.colorScheme.tertiaryContainer else color
    val content = @Composable {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (level == WarningLevel.Notice) 16.dp else 24.dp,
                    vertical = if (level == WarningLevel.Notice) 12.dp else 24.dp,
                )
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.contentColorFor(containerColor),
            )
        }
    }
    if (onClick != null) {
        TonalCard(containerColor = containerColor, onClick = onClick, content = content)
    } else {
        TonalCard(containerColor = containerColor, content = content)
    }
}

@Composable
private fun LearnMoreCard(onOpenUrl: (String) -> Unit) {
    val url = stringResource(R.string.home_learn_more_url)
    SegmentedColumn(content = listOf {
        SegmentedListItem(
            onClick = { onOpenUrl(url) },
            headlineContent = {
                Text(stringResource(R.string.home_learn_more_title, stringResource(R.string.app_name)))
            },
            supportingContent = { Text(stringResource(R.string.home_learn_more_summary)) },
            leadingContent = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        )
    })
}

@Composable
private fun InfoCard(systemInfo: SystemInfo) {
    @Composable
    fun InfoCardItem(icon: ImageVector, label: String, content: String) {
        SegmentedListItem(
            headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge) },
            leadingContent = { Icon(icon, contentDescription = null) },
            supportingContent = {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }
    val rootState by RootStatusRepo.state.collectAsState()
    SegmentedColumn(content = listOf(
        { InfoCardItem(Icons.Filled.Smartphone, stringResource(R.string.home_device_model), systemInfo.deviceModel) },
        { InfoCardItem(Icons.Filled.Android, stringResource(R.string.home_android_version), systemInfo.androidVersion) },
        { InfoCardItem(Icons.Filled.Memory, "内核", RootStatusRepo.shortKernel(rootState.kernel)) },
        { InfoCardItem(Icons.Filled.Timer, "已运行", RootStatusRepo.humanUptime(rootState.uptime)) },
    ))
}

@Composable
private fun MaterialRootCard(busy: Boolean, progress: String?, onClick: () -> Unit) {
    val status by RootStatusRepo.state.collectAsState()
    val title = when {
        status.checking -> "正在检测 ROOT"
        status.ready -> "ROOT 已就绪"
        else -> "未提权"
    }
    val subtitle = when {
        busy -> progress?.takeIf { it.isNotBlank() } ?: "准备中…"
        status.checking -> "请稍候"
        status.ready -> "SELinux " + status.selinux.ifEmpty { "?" }
        else -> "点击开始提权"
    }
    val containerColor = when {
        status.checking -> MaterialTheme.colorScheme.surfaceVariant
        status.ready -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = MaterialTheme.colorScheme.contentColorFor(containerColor)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.large,
    ) {
        ListItem(
            headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(subtitle) },
            leadingContent = { Icon(Icons.Filled.Android, contentDescription = null) },
            trailingContent = {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp))
            },
            colors = ListItemDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = contentColor,
                leadingContentColor = contentColor,
                supportingContentColor = contentColor.copy(alpha = 0.7f),
            ),
        )
    }
}

