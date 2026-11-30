package com.sumy.oww212.ui.screen.home

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sumy.oww212.permission.PermissionManager
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import com.sumy.oww212.ui.navigation3.Navigator
import com.sumy.oww212.ui.navigation3.Route
import com.sumy.oww212.ui.viewmodel.HomeViewModel

@Composable
fun HomePager(
    navigator: Navigator,
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val viewModel = viewModel<HomeViewModel>(viewModelStoreOwner = activity)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val rootOperationUi by viewModel.rootOperationUi.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val permissionManager = remember(context) { PermissionManager(context, includeOptionalPermissions = false) }
    val permissionState by permissionManager.state.collectAsStateWithLifecycle()

    val latestIsCurrentPage by rememberUpdatedState(isCurrentPage)
    val initialResumeHandled = remember(permissionManager) { mutableStateOf(false) }

    LaunchedEffect(isCurrentPage) {
        if (isCurrentPage) {
            viewModel.refresh()
        }
    }
    LifecycleResumeEffect(permissionManager) {
        // Construction already took the initial snapshot. Only recheck on
        // later resumes, including after the system permission screen returns.
        if (initialResumeHandled.value) {
            permissionManager.refresh()
            if (latestIsCurrentPage) viewModel.refresh()
        }
        initialResumeHandled.value = true
        onPauseOrDispose { }
    }

    val actions = HomeActions(
        onPermissionsClick = { navigator.push(Route.Permissions) },
        onOpenUrl = uriHandler::openUri,
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> HomePagerMiuix(
            state = uiState,
            permissionState = permissionState,
            rootOperationUi = rootOperationUi,
            onStartRoot = { viewModel.startRoot(context, showProgressDialog = true) },
            onShowRootMessage = { message -> viewModel.showRootMessage(message, showDialog = true) },
            onDismissRootDialog = viewModel::dismissRootDialog,
            actions = actions,
            bottomInnerPadding = bottomInnerPadding,
        )

        UiMode.Material -> HomePagerMaterial(
            state = uiState,
            permissionState = permissionState,
            rootOperationUi = rootOperationUi,
            onStartRoot = { viewModel.startRoot(context, showProgressDialog = false) },
            onShowRootMessage = { message -> viewModel.showRootMessage(message, showDialog = false) },
            onDismissRootMessage = viewModel::dismissRootMessage,
            actions = actions,
            bottomInnerPadding = bottomInnerPadding,
        )
    }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> error("HomeViewModel requires a ComponentActivity owner")
}
