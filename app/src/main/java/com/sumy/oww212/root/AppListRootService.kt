package com.sumy.oww212.root

import android.content.Intent
import android.content.Context
import android.content.pm.PackageInfo
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService

/** Root-side service, analogous to KernelSU's KsuService. */
class AppListRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = Stub()

    private inner class Stub : IAppListService.Stub() {
        override fun getPackages(flags: Int): List<PackageInfo> {
            val pm = packageManager
            return try {
                pm.getInstalledPackages(flags).asSequence()
                    .mapNotNull { pkg ->
                    val app = pkg.applicationInfo ?: return@mapNotNull null
                    // Filter before resolving labels and crossing Binder. System packages
                    // cannot receive app-level grants and add substantial startup work.
                    if (app.uid < 10000 || pkg.packageName == packageName) return@mapNotNull null
                    // PackageManager#getApplicationLabel can fall back to the package id when
                    // the root service cannot resolve another package's resource table. Try the
                    // app's resources directly before accepting any label, then carry the final
                    // string across Binder in nonLocalizedLabel.
                    resolveLabel(app)?.let { app.nonLocalizedLabel = it }
                    pkg
                }.toList()
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    private fun resolveLabel(app: android.content.pm.ApplicationInfo): String? {
        val packageName = app.packageName
        fun usable(value: CharSequence?): String? = value?.toString()?.trim()?.takeIf {
            it.isNotEmpty() && it != packageName
        }

        usable(app.nonLocalizedLabel)?.let { return it }
        usable(runCatching { app.loadLabel(packageManager) }.getOrNull())?.let { return it }

        if (app.labelRes != 0) {
            usable(runCatching {
                packageManager.getResourcesForApplication(app).getText(app.labelRes)
            }.getOrNull())?.let { return it }
            usable(runCatching {
                createPackageContext(packageName, Context.CONTEXT_IGNORE_SECURITY)
                    .resources.getText(app.labelRes)
            }.getOrNull())?.let { return it }
        }
        return null
    }
}
