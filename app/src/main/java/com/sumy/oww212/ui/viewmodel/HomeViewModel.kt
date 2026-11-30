package com.sumy.oww212.ui.viewmodel

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sumy.oww212.BuildConfig
import com.sumy.oww212.root.CveBootstrap
import com.sumy.oww212.root.Escalation
import com.sumy.oww212.root.RebootGuard
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.root.Shell
import com.sumy.oww212.sumyApp
import com.sumy.oww212.ui.component.EscalationUi
import com.sumy.oww212.ui.screen.home.HomeUiState
import com.sumy.oww212.ui.screen.home.SystemInfo
import com.sumy.oww212.ui.util.LatestVersionInfo
import com.sumy.oww212.ui.util.checkNewVersion
import com.sumy.oww212.ui.util.resolveDeviceName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeViewModel : ViewModel() {

    private val _rootOperationUi = MutableStateFlow(RootOperationUiState())
    val rootOperationUi: StateFlow<RootOperationUiState> = _rootOperationUi.asStateFlow()

    // First composition must not wait for PackageManager or OEM property reads.
    private val _uiState = MutableStateFlow(
        HomeUiState(
            checkUpdateEnabled = false,
            latestVersionInfo = LatestVersionInfo(),
            currentAppVersionCode = BuildConfig.VERSION_CODE.toLong(),
            systemInfo = SystemInfo(
                appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                deviceModel = Build.MODEL.orEmpty(),
                androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            ),
        ),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private var refreshJob: Job? = null
    private var updateJob: Job? = null
    private var resolvedDeviceName: String? = null
    private var lastUpdateAttemptMs: Long? = null
    private var updateRetryIntervalMs = UPDATE_SUCCESS_INTERVAL_MS

    fun showRootMessage(message: String, showDialog: Boolean) {
        _rootOperationUi.value = RootOperationUiState(
            errorMessage = message.takeUnless { showDialog },
            dialog = EscalationUi(visible = showDialog, text = message, done = true, ok = false),
        )
    }

    fun dismissRootDialog() {
        _rootOperationUi.update { it.copy(dialog = EscalationUi()) }
    }

    fun dismissRootMessage() {
        _rootOperationUi.update { it.copy(errorMessage = null) }
    }

    fun startRoot(context: Context, showProgressDialog: Boolean) {
        if (_rootOperationUi.value.busy) return
        _rootOperationUi.value = RootOperationUiState(
            busy = true,
            progress = "准备中…",
            dialog = EscalationUi(visible = showProgressDialog, text = "准备中…"),
        )
        val appContext = context.applicationContext
        viewModelScope.launch {
            val preflight = withContext(Dispatchers.IO) {
                when {
                    RebootGuard.isRebootRequired(appContext) ->
                        RootPreflight(message = "上次操作已提示需要重启；请先重启手表再提权。")
                    CveBootstrap.canWriteSecureSettings(appContext) -> null
                    !runCatching { Shell.available() }.getOrDefault(false) ->
                        RootPreflight(
                            message = "没有 Shizuku，也没有 CVE 权限。先执行一次：\nadb shell sh /data/local/tmp/start.sh\n然后回来点开始提权。",
                        )
                    !runCatching { Shell.hasPermission() }.getOrDefault(false) ->
                        RootPreflight(
                            message = "已向 Shizuku 申请授权；批准后请重新点击开始提权。",
                            requestShizukuPermission = true,
                        )
                    else -> null
                }
            }
            if (preflight != null) {
                if (preflight.requestShizukuPermission) Shell.requestPermission(4321)
                finishRootOperation(preflight.message, ok = false, showProgressDialog)
                return@launch
            }

            val result = withContext(Dispatchers.IO) {
                Escalation.run(appContext) { step ->
                    val text = "(${step.step}/${step.total}) ${step.text}"
                    _rootOperationUi.update {
                        it.copy(
                            progress = text,
                            dialog = if (showProgressDialog) it.dialog.copy(visible = true, text = text) else it.dialog,
                        )
                    }
                }
            }
            finishRootOperation(result.message, result.ok, showProgressDialog)
            RootStatusRepo.refresh()
        }
    }

    private fun finishRootOperation(message: String, ok: Boolean, showDialog: Boolean) {
        _rootOperationUi.value = RootOperationUiState(
            errorMessage = message.takeUnless { showDialog && ok },
            dialog = EscalationUi(
                visible = showDialog,
                text = message,
                done = true,
                ok = ok,
            ),
        )
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val (checkUpdateEnabled, deviceName) = withContext(Dispatchers.IO) {
                val enabled = sumyApp.getSharedPreferences("settings", Context.MODE_PRIVATE)
                    .getBoolean("check_update", true)
                val name = resolvedDeviceName ?: resolveDeviceName().also { resolvedDeviceName = it }
                enabled to name
            }
            _uiState.update {
                it.copy(
                    checkUpdateEnabled = checkUpdateEnabled,
                    systemInfo = it.systemInfo.copy(deviceModel = deviceName),
                )
            }
            if (checkUpdateEnabled) refreshUpdateIfNeeded()
        }
    }

    private fun refreshUpdateIfNeeded() {
        if (updateJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        val lastAttempt = lastUpdateAttemptMs
        if (lastAttempt != null && now - lastAttempt < updateRetryIntervalMs) return
        lastUpdateAttemptMs = now
        // Page resumes only refresh local state; do not restart an in-flight
        // blocking HTTP request and accumulate connection work on the watch.
        updateJob = viewModelScope.launch {
            val latestVersionInfo = withContext(Dispatchers.IO) { checkNewVersion() }
            updateRetryIntervalMs = if (latestVersionInfo.versionCode > 0) {
                UPDATE_SUCCESS_INTERVAL_MS
            } else {
                UPDATE_FAILURE_INTERVAL_MS
            }
            if (_uiState.value.checkUpdateEnabled && latestVersionInfo.versionCode > 0) {
                _uiState.update { it.copy(latestVersionInfo = latestVersionInfo) }
            }
        }
    }

    private companion object {
        const val UPDATE_SUCCESS_INTERVAL_MS = 15 * 60 * 1_000L
        const val UPDATE_FAILURE_INTERVAL_MS = 60 * 1_000L
    }
}

data class RootOperationUiState(
    val busy: Boolean = false,
    val progress: String? = null,
    val errorMessage: String? = null,
    val dialog: EscalationUi = EscalationUi(),
)

private data class RootPreflight(
    val message: String,
    val requestShizukuPermission: Boolean = false,
)
