package com.sumy.oww212.ui.screen.superuser

import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sumy.oww212.root.RootManager
import com.sumy.oww212.root.SuCallerPolicy
import com.sumy.oww212.sumyApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class RootManagerPageState(
    val apps: List<RootManager.ManagedApp> = emptyList(),
    val granted: Set<Int> = emptySet(),
    val hydrated: Boolean = false,
    val hasLoaded: Boolean = false,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val checkingSetup: Boolean = true,
    val listPermission: Boolean = false,
    val selfGranted: Boolean = false,
    val suReady: Boolean = false,
    val overlayReady: Boolean = false,
    val overlayError: String = "",
) {
    // A built-in Shell row must not hide first-load or permission diagnostics.
    val hasApplicationRows: Boolean get() = apps.any { it.uid != SuCallerPolicy.SHELL_UID }
}

/** Keep data and background work when the pager releases an off-screen page. */
class RootManagerPageViewModel : ViewModel() {
    private data class LoadRequest(val rootPid: String, val forceRefresh: Boolean)
    private data class LabelAttempt(val rootPid: String, val generation: Long)

    private val context = sumyApp
    private val _state = MutableStateFlow(RootManagerPageState())
    val state = _state.asStateFlow()
    // Jobs, request generations, and state publication are confined to Main.
    // Only backend calls and preference parsing run on IO.
    private var loadJob: Job? = null
    private var activeRequest: LoadRequest? = null
    private var pendingRequest: LoadRequest? = null
    private var labelJob: Job? = null
    private var setupSession: String? = null
    private var listGeneration = 0L
    private var labelAttempt: LabelAttempt? = null
    private val grantsMutex = Mutex()
    private var pendingGrants = emptyMap<Int, Boolean>()

    private val hydration = viewModelScope.launch {
        val (cached, grants, permission) = withContext(Dispatchers.IO) {
            Triple(
                RootManager.cachedApps(context),
                runCatching { RootManager.grantedUids(context) }.onFailure {
                    if (it is CancellationException) throw it
                },
                RootManager.hasPackageListPermission(context),
            )
        }
        _state.update {
            it.copy(
                apps = RootManager.appsForDisplay(cached.orEmpty()),
                granted = grants.getOrDefault(emptySet()),
                hydrated = true,
                hasLoaded = cached != null,
                loading = cached == null,
                listPermission = permission,
                selfGranted = Process.myUid() in grants.getOrDefault(emptySet()),
                suReady = RootManager.isSuReadyCached(),
                // 挂载/overlay 状态由 loadPage 的 probeOverlay 权威刷新；
                // 初始化时不能拿 suReady 冒充，否则 UI 会短暂显示“已就绪”。
                overlayReady = false,
                overlayError = grants.exceptionOrNull()?.message.orEmpty(),
            )
        }
    }

    fun onVisible(rootReady: Boolean, rootPid: String) {
        if (rootReady) load(LoadRequest(rootPid, forceRefresh = false))
    }

    fun refresh(rootPid: String) = load(LoadRequest(rootPid, forceRefresh = true))

    private fun load(request: LoadRequest) {
        if (!request.forceRefresh && activeRequest?.rootPid == request.rootPid) return
        val queued = pendingRequest
        pendingRequest = request.copy(
            forceRefresh = request.forceRefresh || (queued?.rootPid == request.rootPid && queued.forceRefresh),
        )
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            hydration.join()
            while (true) {
                val next = pendingRequest ?: break
                pendingRequest = null
                activeRequest = next
                try {
                    loadPage(next)
                } finally {
                    activeRequest = null
                }
            }
        }
    }

    private suspend fun loadPage(request: LoadRequest) {
        val start = SystemClock.elapsedRealtime()
        val (rootPid, forceRefresh) = request
        val fullSetup = setupSession != rootPid || forceRefresh
        if (fullSetup) {
            labelJob?.cancel()
            labelAttempt = null
        }
        if (forceRefresh || !_state.value.hasLoaded) listGeneration++
        _state.update {
            it.copy(
                loading = !it.hasLoaded,
                refreshing = forceRefresh,
                checkingSetup = fullSetup,
                overlayError = if (fullSetup) "" else it.overlayError,
            )
        }
        var setupSucceeded = !fullSetup
        try {
            if (fullSetup) {
                val permission = RootManager.ensurePackageListPermission(context)
                val deployed = RootManager.ensureSu(context, forceRecheck = true)
                setupSucceeded = deployed
                val su = deployed || RootManager.probeSu()
                val overlay = deployed || RootManager.probeOverlay()
                val error = if (deployed) "" else withContext(Dispatchers.IO) {
                    RootManager.overlayError().ifBlank { RootManager.readOverlayError() }
                        .ifBlank { "su 部署、授权同步或挂载验证失败。" }
                }
                _state.update {
                    it.copy(listPermission = permission, suReady = su, overlayReady = overlay, overlayError = error)
                }
            }
            // Verify self authorization on entry, without hiding cached rows or
            // repeating deployment and app enumeration on each page switch.
            val selfGranted = RootManager.ensureSelfGranted(context)
            refreshGrantState()
            _state.update {
                it.copy(
                    selfGranted = selfGranted,
                    checkingSetup = false,
                    overlayError = if (!selfGranted && it.overlayError.isBlank())
                        "管理器自身授权同步失败。" else it.overlayError,
                )
            }
            if (setupSucceeded && _state.value.run { suReady && overlayReady && selfGranted && listPermission }) {
                setupSession = rootPid
            }
            if ((!_state.value.hasLoaded || forceRefresh) &&
                _state.value.run { selfGranted && listPermission }) {
                val loaded = withContext(Dispatchers.IO) {
                    RootManager.loadAppsWithFallback(context, forceRefresh)
                }
                _state.update {
                    // A transient empty response must not erase a valid cache.
                    // An empty first result can be retried by pulling to refresh.
                    it.copy(apps = RootManager.appsForDisplay(loaded.ifEmpty { it.apps }), hasLoaded = true)
                }
            }
            if (_state.value.run { selfGranted && listPermission }) resolveLabelsIfNeeded(rootPid, forceRefresh)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("RootManagerPage", "Page refresh failed", error)
            _state.update { it.copy(overlayError = error.message ?: "加载 Root 应用列表失败。") }
        } finally {
            _state.update { it.copy(loading = false, refreshing = false, checkingSetup = false) }
            Log.d("RootManagerPage", "refresh force=$forceRefresh setup=$fullSetup ms=" +
                (SystemClock.elapsedRealtime() - start))
        }
    }

    private fun resolveLabelsIfNeeded(rootPid: String, forceRetry: Boolean) {
        val apps = _state.value.apps
        if (apps.none { it.label.isBlank() || it.label == it.packageName }) return
        val attempt = LabelAttempt(rootPid, listGeneration)
        if (labelAttempt == attempt || labelJob?.isActive == true) return
        labelAttempt = attempt
        labelJob = viewModelScope.launch {
            try {
                val resolved = withContext(Dispatchers.IO) { RootManager.resolveMissingLabels(context, apps, forceRetry = forceRetry) }
                _state.update { if (labelAttempt == attempt && listGeneration == attempt.generation)
                    it.copy(apps = RootManager.appsForDisplay(resolved)) else it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (labelAttempt == attempt) labelAttempt = null
                Log.w("RootManagerPage", "Label resolution failed", error)
            }
        }
    }

    private suspend fun refreshGrantState() = grantsMutex.withLock {
        val actual = withContext(Dispatchers.IO) { RootManager.grantedUids(context) }
        _state.update { it.copy(granted = withPendingGrants(actual)) }
    }

    fun setGranted(uid: Int, packageName: String, granted: Boolean) {
        if (uid in pendingGrants) return
        val previouslyGranted = uid in _state.value.granted
        pendingGrants = pendingGrants + (uid to granted)
        _state.update { it.copy(granted = withPendingGrants(it.granted)) }
        viewModelScope.launch {
            grantsMutex.withLock {
                try {
                    val (synced, actual) = withContext(Dispatchers.IO) {
                        RootManager.setGranted(context, uid, packageName, granted) to RootManager.grantedUids(context)
                    }
                    pendingGrants = pendingGrants - uid
                    _state.update {
                        it.copy(
                            granted = withPendingGrants(actual),
                            overlayError = if (synced) it.overlayError else RootManager.overlayError()
                                .ifBlank { "授权同步失败；设备端状态未确认。" },
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    pendingGrants = pendingGrants - uid
                    _state.update {
                        val restored = it.granted.toMutableSet()
                        if (previouslyGranted) restored.add(uid) else restored.remove(uid)
                        it.copy(
                            granted = withPendingGrants(restored),
                            overlayError = error.message ?: "授权同步失败；设备端状态未确认。",
                        )
                    }
                }
            }
        }
    }

    private fun withPendingGrants(granted: Set<Int>): Set<Int> = granted.toMutableSet().apply {
        pendingGrants.forEach { (uid, enabled) -> if (enabled) add(uid) else remove(uid) }
    }
}
