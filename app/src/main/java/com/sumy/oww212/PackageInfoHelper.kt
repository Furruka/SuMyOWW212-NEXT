package com.sumy.oww212

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import com.sumy.oww212.root.AppLabelPolicy

/**
 * Runs under root/Shizuku through app_process:
 *   CLASSPATH=<app.apk> app_process -Xmx64m /system/bin com.sumy.oww212.PackageInfoHelper
 * It has shell/root package visibility, so it can resolve labels for the
 * filesystem package-list fallback.
 */
object PackageInfoHelper {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            Looper.prepareMainLooper()
            val at = Class.forName("android.app.ActivityThread")
                .getMethod("systemMain").invoke(null) ?: return
            val ctx = at.javaClass.getMethod("getSystemContext").invoke(at) as Context
            val pm = ctx.packageManager
            val targets = args.toSet()
            val apps = if (targets.isEmpty()) {
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            } else {
                targets.mapNotNull { pkg ->
                    runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA) }.getOrNull()
                }
            }
            for (info in apps) {
                val label = runCatching { pm.getApplicationLabel(info).toString() }
                    .getOrNull() ?: info.packageName
                val clean = label.replace('\t', ' ').replace('\n', ' ').replace('\u0000', ' ')
                // The permission list does not render app icons; keep this helper lightweight.
                println(AppLabelPolicy.HELPER_PREFIX + info.packageName + "\t" + info.uid + "\t" + clean)
            }
        } catch (t: Throwable) {
            var cause: Throwable = t
            while (cause.cause != null) cause = cause.cause!!
            System.err.println("PackageInfoHelper: " + cause)
            cause.printStackTrace()
        }
    }
}
