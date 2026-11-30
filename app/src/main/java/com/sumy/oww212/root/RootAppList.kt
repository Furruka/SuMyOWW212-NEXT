package com.sumy.oww212.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import com.topjohnwu.superuser.Shell as LibsuShell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.util.concurrent.atomic.AtomicBoolean

/** Client side of the KernelSU-style root service. */
object RootAppList {
    private const val LOAD_TIMEOUT_MS = 8_000L

    suspend fun load(ctx: Context): List<PackageInfo>? = try {
      withTimeoutOrNull(LOAD_TIMEOUT_MS) {
        // libsu's bind/unbind APIs require the main thread. Only registering
        // the connection runs there; shell startup and Binder work stay on IO.
        withContext(Dispatchers.Main.immediate) {
          suspendCancellableCoroutine { cont ->
            val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val finished = AtomicBoolean(false)
            val bound = AtomicBoolean(false)
            lateinit var conn: ServiceConnection
            fun unbind(force: Boolean = false) {
                if (!bound.compareAndSet(true, false) && !force) return
                val release = Runnable { runCatching { RootService.unbind(conn) } }
                if (Looper.myLooper() == Looper.getMainLooper()) release.run()
                else Handler(Looper.getMainLooper()).post(release)
            }
            fun finish(value: List<PackageInfo>?) {
                if (!finished.compareAndSet(false, true)) return
                if (cont.isActive) cont.resume(value)
                worker.cancel()
                unbind()
            }
            conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    // Cancellation may precede a pending libsu bind callback.
                    // Release that late connection instead of leaking a root JVM.
                    if (finished.get() || !cont.isActive) { unbind(force = true); return }
                    if (binder == null) { finish(null); return }
                    worker.launch {
                      runCatching {
                        val iface = IAppListService.Stub.asInterface(binder)
                        iface.getPackages(0)
                      }.onSuccess { finish(it) }
                        .onFailure { finish(null) }
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finish(null)
                }
            }
            val intent = Intent(ctx, AppListRootService::class.java)
            cont.invokeOnCancellation { finished.set(true); worker.cancel(); unbind() }
            bound.set(true)
            runCatching { RootService.bindOrTask(intent, LibsuShell.EXECUTOR, conn) }
                .onFailure { finish(null) }
                .onSuccess { task ->
                    // null means the service is already connected or another
                    // bind is launching it. Its callback is still pending.
                    if (task != null && !finished.get()) {
                        worker.launch {
                            runCatching {
                                // A pre-authorization attempt may have left a
                                // cached non-root shell; replace only that one.
                                LibsuShell.getCachedShell()?.let { cached ->
                                    if (!cached.isRoot) cached.close()
                                }
                                val shell = LibsuShell.getShell()
                                if (shell.isRoot) shell.execTask(task) else finish(null)
                            }.onFailure { finish(null) }
                        }
                    }
                }
          }
        }
      }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    fun toManaged(ctx: Context, packages: List<PackageInfo>): List<RootManager.ManagedApp> {
        val pm = ctx.packageManager
        return packages.asSequence().mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            if (ai.uid < 10000 || p.packageName == ctx.packageName) return@mapNotNull null
            val label = ai.nonLocalizedLabel?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: runCatching { ai.loadLabel(pm).toString().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: p.packageName
            RootManager.ManagedApp(uid = ai.uid, packageName = p.packageName, label = label, icon = null)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }.toList()
    }
}
