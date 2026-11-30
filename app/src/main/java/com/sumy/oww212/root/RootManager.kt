package com.sumy.oww212.root

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A failed resource lookup must never erase a previously resolved app name. */
internal object AppLabelPolicy {
    const val HELPER_PREFIX = "__SUMY_LABEL__\t"
    const val MISS_TTL_MILLIS = 24 * 60 * 60 * 1_000L
    data class Miss(val uid: Int, val locale: String, val failedAtMillis: Long)

    fun shouldRetry(uid: Int, locale: String, miss: Miss?, nowMillis: Long, forceRetry: Boolean = false): Boolean {
        if (forceRetry || miss == null || miss.uid != uid || miss.locale != locale) return true
        val age = nowMillis - miss.failedAtMillis
        // A clock correction must not suppress retries until wall time catches up.
        return age < 0 || age >= MISS_TTL_MILLIS
    }

    fun isResolved(packageName: String, label: String?): Boolean =
        !label.isNullOrBlank() && label.trim() != packageName

    fun preferred(packageName: String, incoming: String?, cached: String?): String = when {
        isResolved(packageName, incoming) -> incoming!!.trim()
        isResolved(packageName, cached) -> cached!!.trim()
        else -> packageName
    }

    fun parseHelperLabels(output: String, expectedUids: Map<String, Int>): Map<String, String> = buildMap {
        output.lineSequence().forEach { line ->
            // app_process on this firmware can prefix stdout with binary log
            // frames without a newline. Match our explicit frame after them.
            val fields = line.substringAfter(HELPER_PREFIX, "").split('\t', limit = 3)
            if (fields.size != 3) return@forEach
            val packageName = fields[0]
            val uid = expectedUids[packageName] ?: return@forEach
            if (fields[1].toIntOrNull() == uid && isResolved(packageName, fields[2])) {
                put(packageName, fields[2].trim())
            }
        }
    }
}

object RootManager {
    private const val BOOT_CLASSPATH = "/apex/com.android.art/javalib/core-oj.jar:/apex/com.android.art/javalib/core-libart.jar:/apex/com.android.art/javalib/core-icu4j.jar:/apex/com.android.art/javalib/okhttp.jar:/apex/com.android.art/javalib/bouncycastle.jar:/apex/com.android.art/javalib/apache-xml.jar:/system/framework/framework.jar:/system/framework/ext.jar:/system/framework/telephony-common.jar:/system/framework/voip-common.jar:/system/framework/ims-common.jar:/system/framework/framework-atb-backward-compatibility.jar:/system/framework/telephony-ext.jar:/system/framework/tcmiface.jar:/system/framework/wear-framework.jar:/system/framework/QPerformance.jar:/system/framework/UxPerformance.jar:/apex/com.android.conscrypt/javalib/conscrypt.jar:/apex/com.android.media/javalib/updatable-media.jar:/apex/com.android.mediaprovider/javalib/framework-mediaprovider.jar:/apex/com.android.os.statsd/javalib/framework-statsd.jar:/apex/com.android.permission/javalib/framework-permission.jar:/apex/com.android.sdkext/javalib/framework-sdkextensions.jar:/apex/com.android.wifi/javalib/framework-wifi.jar:/apex/com.android.tethering/javalib/framework-tethering.jar"
    const val SU = "/data/local/tmp/su"
    const val DIR = "/data/local/tmp/.sumy"
    const val GRANTS = DIR + "/grants"
    const val REQ = DIR + "/req"
    private const val XBIN = "/system/xbin"
    private const val XBIN_BACKUP = "/data/local/ovl/dhdutil"
    private val deployLock = Mutex()
    private val grantLock = Mutex()
    private val labelResolveLock = Mutex()
    @Volatile private var lastOverlayFailure = ""
    @Volatile private var suReadyInProcess = false
    @Volatile private var managedAppsCache: List<ManagedApp>? = null
    private const val APP_CACHE_PREFS = "root_manager_cache"
    private const val APP_CACHE_KEY = "managed_apps_v1"
    private const val LABEL_MISSES_KEY = "label_misses_v1"
    private var labelMissesCache: Map<String, AppLabelPolicy.Miss>? = null

    data class ManagedApp(
        val uid: Int,
        val packageName: String,
        val label: String,
        val icon: Drawable?,
    )

    /** Shell has a stable identity even when PackageManager omits system packages. */
    internal fun appsForDisplay(apps: List<ManagedApp>): List<ManagedApp> =
        (apps.filter {
            SuCallerPolicy.isEligible(it.uid) && it.uid != SuCallerPolicy.SHELL_UID &&
                it.packageName != SuCallerPolicy.SHELL_PACKAGE
        } + ManagedApp(
            SuCallerPolicy.SHELL_UID, SuCallerPolicy.SHELL_PACKAGE, SuCallerPolicy.SHELL_LABEL, null,
        )).sortedBy { it.label.lowercase() }

    /** Return the in-memory or persisted app list so process restarts do not cause a blank page. */
    @Synchronized
    fun cachedApps(ctx: Context): List<ManagedApp>? {
        managedAppsCache?.let { return it }
        val encoded = ctx.getSharedPreferences(APP_CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(APP_CACHE_KEY, null) ?: return null
        val apps = runCatching {
            val array = JSONArray(encoded)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val packageName = item.optString("packageName").takeIf(String::isNotBlank) ?: continue
                    val uid = item.optInt("uid", -1)
                    if (uid < 10000 || packageName == ctx.packageName) continue
                    val label = item.optString("label").ifBlank { packageName }
                    add(ManagedApp(uid, packageName, label, null))
                }
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        managedAppsCache = apps
        return apps
    }

    /** Persist the lightweight fields used by the list; icons are intentionally not cached. */
    @Synchronized
    fun cacheApps(ctx: Context, apps: List<ManagedApp>) {
        if (apps.isEmpty()) return
        val merged = preserveLabels(apps, cachedApps(ctx).orEmpty())
        val named = merged.filter { AppLabelPolicy.isResolved(it.packageName, it.label) }
        updateLabelMisses(ctx, named.associate { it.packageName to null })
        if (merged == managedAppsCache) return
        managedAppsCache = merged
        val array = JSONArray()
        merged.forEach { app ->
            array.put(JSONObject().put("uid", app.uid).put("packageName", app.packageName).put("label", app.label))
        }
        ctx.getSharedPreferences(APP_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(APP_CACHE_KEY, array.toString()).apply()
    }

    @Synchronized
    private fun cachedLabelMisses(ctx: Context): Map<String, AppLabelPolicy.Miss> {
        labelMissesCache?.let { return it }
        val encoded = ctx.getSharedPreferences(APP_CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(LABEL_MISSES_KEY, null)
        val misses = runCatching {
            val array = JSONArray(encoded ?: "[]")
            buildMap {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val packageName = item.optString("packageName").takeIf(String::isNotBlank) ?: continue
                    val uid = item.optInt("uid", -1)
                    val locale = item.optString("locale")
                    val failedAt = item.optLong("failedAt", -1)
                    if (uid >= 10000 && failedAt >= 0) {
                        put(packageName, AppLabelPolicy.Miss(uid, locale, failedAt))
                    }
                }
            }
        }.getOrDefault(emptyMap())
        labelMissesCache = misses
        return misses
    }

    @Synchronized
    private fun updateLabelMisses(ctx: Context, updates: Map<String, AppLabelPolicy.Miss?>) {
        if (updates.isEmpty()) return
        val previous = cachedLabelMisses(ctx)
        val misses = previous.toMutableMap()
        val currentApps = managedAppsCache?.associateBy { it.packageName }
        updates.forEach { (packageName, miss) ->
            val current = currentApps?.get(packageName)
            if (miss == null || (currentApps != null &&
                    (current == null || current.uid != miss.uid || AppLabelPolicy.isResolved(packageName, current.label)))) {
                misses.remove(packageName)
            } else {
                misses[packageName] = miss
            }
        }
        if (misses == previous) return
        labelMissesCache = misses
        val array = JSONArray()
        misses.forEach { (packageName, miss) ->
            array.put(JSONObject().put("packageName", packageName).put("uid", miss.uid)
                .put("locale", miss.locale).put("failedAt", miss.failedAtMillis))
        }
        ctx.getSharedPreferences(APP_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(LABEL_MISSES_KEY, array.toString()).apply()
    }

    /** A slow name lookup must not restore apps removed by a newer list refresh. */
    @Synchronized
    private fun cacheResolvedLabels(ctx: Context, resolved: List<ManagedApp>) {
        val current = cachedApps(ctx) ?: return
        // Keep the current membership, UIDs, icons and already resolved names.
        // Only fill the names that are still missing in the current cache.
        cacheApps(ctx, preserveLabels(current, resolved))
    }

    private fun preserveLabels(apps: List<ManagedApp>, previous: List<ManagedApp>): List<ManagedApp> {
        val knownLabels = previous.associate { it.packageName to it.label }
        return apps.map { app ->
            val label = AppLabelPolicy.preferred(app.packageName, app.label, knownLabels[app.packageName])
            if (label == app.label) app else app.copy(label = label)
        }
    }

    fun isSuReadyCached(): Boolean = suReadyInProcess

    fun hasPackageListPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.QUERY_ALL_PACKAGES) ==
            PackageManager.PERMISSION_GRANTED
    }

    suspend fun ensurePackageListPermission(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        if (hasPackageListPermission(ctx)) return@withContext true
        val pkg = ctx.packageName
        val grant = RootBridge.execRoot(
            "pm grant " + pkg + " android.permission.QUERY_ALL_PACKAGES 2>/dev/null && echo __GRANTED__",
            10_000,
        )
        grant.ok && grant.out.contains("__GRANTED__") && hasPackageListPermission(ctx)
    }

    suspend fun ensureSu(ctx: Context, forceRecheck: Boolean = false): Boolean = deployLock.withLock { withContext(Dispatchers.IO) {
        if (suReadyInProcess && !forceRecheck) return@withContext true
        suReadyInProcess = false
        lastOverlayFailure = ""
        // The packaged script is the version authority; a new shim must not be
        // mistaken for an already deployed copy of the previous protocol.
        val suBytes = runCatching { ctx.assets.open("su").use { it.readBytes() } }
            .getOrNull() ?: return@withContext false
        val suVersion = Regex("(?m)^# SUMY_SU_VERSION=([0-9]+)\r?$")
            .find(suBytes.toString(Charsets.UTF_8))?.groupValues?.get(1)
            ?: return@withContext false
        val probe = RootBridge.execRoot(
            "if [ -x " + SU + " ] && grep -q '^# SUMY_SU_VERSION=" + suVersion + "$' " + SU + "; then " +
                "echo __SU_CURRENT__; else echo __SU_NEEDS_UPDATE__; fi",
            8_000,
        )
        if (!probe.ok) return@withContext false
        if (probe.out.contains("__SU_CURRENT__")) {
            val ready = syncGrants(ctx) && ensureOverlay()
            if (ready) suReadyInProcess = true
            return@withContext ready
        }
        val b64 = Base64.encodeToString(suBytes, Base64.NO_WRAP)
        val uids = AppGrantStore.grantedUids(ctx).joinToString("\n")
        val cmd = buildString {
            append("mkdir -p " + DIR + " " + RootBridge.DIR + "/requests; ")
            append("chown 0:0 " + DIR + " && chmod 755 " + DIR + " && ")
            append("chmod 1777 " + RootBridge.DIR + "/requests && ")
            append("su_tmp=\$(mktemp /data/local/tmp/.sumy-su.XXXXXXXX) && ")
            append("echo '" + b64 + "' | base64 -d > \"\$su_tmp\" && chown 0:0 \"\$su_tmp\" && chmod 755 \"\$su_tmp\" && ")
            append("test -s \"\$su_tmp\" && mv -f \"\$su_tmp\" " + SU + " && test -x " + SU + " && ")
            append("printf '%s\\n' '" + uids + "' > " + GRANTS + ".tmp && chown 0:0 " + GRANTS + ".tmp && chmod 644 " + GRANTS + ".tmp && mv " + GRANTS + ".tmp " + GRANTS + " && echo __SU_WRITTEN__")
        }
        val r = RootBridge.execRoot(cmd, 20_000)
        if (!r.ok || !r.out.contains("__SU_WRITTEN__")) return@withContext false
        val ready = syncGrants(ctx) && ensureOverlay()
        if (ready) suReadyInProcess = true
        ready
    } }

    /** Verify the exact protected source of an existing official bind mount. */
    private fun knownBindDirectoryCondition(): String = buildString {
        append("src=" + DIR + "/xbin; ")
        append("[ ! -L " + DIR + " ] && [ \"\$(stat -c '%u:%a' " + DIR + " 2>/dev/null)\" = 0:755 ] && ")
        append("[ -d \"\$src\" ] && [ ! -L \"\$src\" ] && [ \"\$(stat -c '%u:%a' \"\$src\" 2>/dev/null)\" = 0:755 ] && ")
        append("src_id=\$(stat -c '%d:%i' \"\$src\" 2>/dev/null) && [ -n \"\$src_id\" ] && ")
        append("[ \"\$(stat -c '%d:%i' " + XBIN + " 2>/dev/null)\" = \"\$src_id\" ]")
    }

    /** Reuse a verified bind mount or our existing tmpfs/overlay; preserve unknown mounts. */
    private suspend fun ensureOverlay(): Boolean = withContext(Dispatchers.IO) {
        lastOverlayFailure = ""
        val cmd = buildString {
            append(": > " + DIR + "/ovl.err 2>/dev/null; ")
            append("if [ ! -d " + XBIN + " ]; then echo __NO_XBIN__; exit 0; fi; ")
            // Never unmount a pre-existing mount that we cannot identify.
            append("fstype=\$(grep ' " + XBIN + " ' /proc/mounts | cut -d' ' -f3 | head -n1); if [ -n \"\$fstype\" ]; then ")
            // Official deployments bind this exact protected directory rather
            // than tmpfs. Verify the directory identity before touching its su
            // copy; never infer ownership from the filesystem type alone.
            append("if { " + knownBindDirectoryCondition() + "; }; then ")
            append("if [ ! -f " + XBIN + "/dhdutil ] || [ ! -x " + XBIN + "/dhdutil ]; then echo __DHDUTIL_MISSING__; exit 0; fi; ")
            append("if ! cmp -s " + SU + " \"\$src/su\"; then ")
            append("tmp=\"\$src/.su.next.\$\$\"; ")
            append("if ! { cp " + SU + " \"\$tmp\" && chown 0:0 \"\$tmp\" && chmod 755 \"\$tmp\" && ")
            append("cmp -s " + SU + " \"\$tmp\" && mv -f \"\$tmp\" \"\$src/su\"; }; then ")
            append("rm -f \"\$tmp\"; echo __BIND_SU_UPDATE_FAIL__; exit 0; fi; fi; ")
            append("if [ -x " + XBIN + "/su ] && cmp -s " + SU + " " + XBIN + "/su; then echo __OVL_OK__; ")
            append("else echo __BIND_SU_VERIFY_FAIL__; fi; exit 0; fi; ")
            append("if [ \"\$fstype\" != overlay ] && [ \"\$fstype\" != tmpfs ]; then echo __UNKNOWN_XBIN_MOUNT__; exit 0; fi; ")
            append("if [ -L " + XBIN + "/su ] && [ \"\$(readlink " + XBIN + "/su)\" = " + SU + " ] && ")
            append("[ -x " + SU + " ] && [ -x " + XBIN + "/dhdutil ] && ")
            append("{ [ \"\$fstype\" != tmpfs ] || cmp -s " + XBIN_BACKUP + " " + XBIN + "/dhdutil; }; then echo __OVL_OK__; ")
            append("else echo __OVL_FAIL__; echo existing-mount-not-owned; fi; exit 0; fi; ")
            // The current firmware contains only dhdutil. Refuse to shadow any other
            // entry, and do not mount until the original binary has been backed up.
            append("for p in " + XBIN + "/* " + XBIN + "/.[!.]* " + XBIN + "/..?*; do [ -e \"\$p\" ] || continue; ")
            append("n=\$(basename \"\$p\"); [ \"\$n\" = dhdutil ] || { echo __XBIN_UNEXPECTED__: \"\$n\"; exit 0; }; done; ")
            append("[ -f " + XBIN + "/dhdutil ] && [ -x " + XBIN + "/dhdutil ] || { echo __DHDUTIL_MISSING__; exit 0; }; ")
            append("mkdir -p /data/local/ovl; rm -f " + XBIN_BACKUP + "; ")
            append("cp -p " + XBIN + "/dhdutil " + XBIN_BACKUP + " 2>/dev/null; ")
            append("[ -f " + XBIN_BACKUP + " ] && [ -x " + XBIN_BACKUP + " ] && cmp -s " + XBIN + "/dhdutil " + XBIN_BACKUP + " || { rm -f " + XBIN_BACKUP + "; echo __DHDUTIL_BACKUP_FAIL__; exit 0; }; ")
            append("mount -t tmpfs -o mode=755 tmpfs " + XBIN + " 2>>" + DIR + "/ovl.err || { echo __TMPFS_MOUNT_FAIL__; exit 0; }; ")
            append("if ! grep -q ' /system/xbin tmpfs ' /proc/mounts; then echo __TMPFS_VERIFY_FAIL__; exit 0; fi; ")
            append("cp -p " + XBIN_BACKUP + " " + XBIN + "/dhdutil 2>/dev/null; chmod 755 " + XBIN + "/dhdutil; ")
            append("if ! cmp -s " + XBIN_BACKUP + " " + XBIN + "/dhdutil || [ ! -x " + XBIN + "/dhdutil ]; then ")
            append("cp -p " + XBIN_BACKUP + " " + XBIN + "/dhdutil 2>/dev/null; chmod 755 " + XBIN + "/dhdutil; ")
            append("if cmp -s " + XBIN_BACKUP + " " + XBIN + "/dhdutil && [ -x " + XBIN + "/dhdutil ]; then echo __DHDUTIL_RESTORE_RETRIED__; ")
            append("else umount " + XBIN + " 2>/dev/null && echo __DHDUTIL_RESTORE_FAIL_UNMOUNTED__ || echo __DHDUTIL_RESTORE_FAIL_MOUNTED__; fi; exit 0; fi; ")
            append("ln -s " + SU + " " + XBIN + "/su; ")
            append("if [ -L " + XBIN + "/su ] && [ \"\$(readlink " + XBIN + "/su)\" = " + SU + " ] && [ -x " + SU + " ]; then echo __OVL_OK__; ")
            append("else umount " + XBIN + " 2>/dev/null || true; echo __SU_LINK_FAIL__; fi")
        }
        val r = RootBridge.execRoot(cmd, 20_000)
        if (r.ok && r.out.contains("__OVL_OK__")) {
            true
        } else {
            lastOverlayFailure = (r.out.lineSequence().lastOrNull { it.startsWith("__") }
                ?: r.err ?: "overlay setup failed").take(240)
            false
        }
    }

    suspend fun syncGrants(ctx: Context): Boolean = grantLock.withLock { withContext(Dispatchers.IO) {
        syncGrants(ctx, AppGrantStore.grantedUids(ctx))
    } }

    private suspend fun syncGrants(ctx: Context, granted: Set<Int>): Boolean = withContext(Dispatchers.IO) {
        val uids = granted.joinToString("\n")
        val r = RootBridge.execRoot(
            "mkdir -p " + DIR + " " + RootBridge.DIR + "/requests && chown 0:0 " + DIR + " && chmod 755 " + DIR + " && chmod 1777 " + RootBridge.DIR + "/requests && " +
                "printf '%s\\n' '" + uids + "' > " + GRANTS + ".tmp && chown 0:0 " + GRANTS + ".tmp && chmod 644 " + GRANTS + ".tmp && mv " + GRANTS + ".tmp " + GRANTS + " && echo __GRANTS_OK__",
            8_000,
        )
        r.ok && r.out.contains("__GRANTS_OK__")
    }

    suspend fun setGranted(ctx: Context, uid: Int, granted: Boolean): Boolean = grantLock.withLock { withContext(Dispatchers.IO) {
        val target = AppGrantStore.grantedUids(ctx).toMutableSet()
        if (granted) target.add(uid) else target.remove(uid)
        if (!syncGrants(ctx, target)) return@withContext false
        AppGrantStore.replaceGrants(ctx, target)
        true
    } }

    fun grantedUids(ctx: Context): Set<Int> = AppGrantStore.grantedUids(ctx)

    /**
     * The manager needs its own UID in the device-side grants file before it
     * opens the app list. Check that authoritative file on every entry instead
     * of trusting a possibly stale local preference.
     */
    suspend fun ensureSelfGranted(ctx: Context): Boolean {
        val uid = Process.myUid()
        if (uid < 10000) return true

        return grantLock.withLock { withContext(Dispatchers.IO) {
            val check = RootBridge.execRoot(
                "if [ ! -e " + GRANTS + " ]; then echo __GRANTS_MISSING__; " +
                    "elif [ ! -r " + GRANTS + " ]; then echo __GRANTS_UNREADABLE__; " +
                    "else grep -Fxq '" + uid + "' " + GRANTS + "; result=\$?; " +
                    "if [ \"\$result\" = 0 ]; then echo __SELF_GRANTED__; " +
                    "elif [ \"\$result\" = 1 ]; then echo __SELF_MISSING__; " +
                    "else echo __GRANTS_CHECK_FAILED__; fi; fi",
                8_000,
            )
            if (!check.ok) return@withContext false

            val local = AppGrantStore.grantedUids(ctx)
            when {
                check.out.contains("__SELF_GRANTED__") -> {
                    if (uid !in local) AppGrantStore.replaceGrants(ctx, local + uid)
                    true
                }
                check.out.contains("__SELF_MISSING__") ||
                    check.out.contains("__GRANTS_MISSING__") -> {
                    val target = local + uid
                    if (!syncGrants(ctx, target)) return@withContext false
                    AppGrantStore.replaceGrants(ctx, target)
                    true
                }
                else -> false
            }
        } }
    }

    suspend fun loadAppsWithFallback(ctx: Context, forceRefresh: Boolean = false): List<ManagedApp> {
        if (!forceRefresh) cachedApps(ctx)?.let { return it }
        val result = loadAppsWithFallbackUncached(ctx)
        cacheApps(ctx, result)
        return preserveLabels(result, managedAppsCache.orEmpty())
    }

    /** Resolve labels missing from the fast first-page result without blocking initial rendering. */
    suspend fun resolveMissingLabels(ctx: Context, apps: List<ManagedApp>, forceRetry: Boolean = false): List<ManagedApp> =
        labelResolveLock.withLock { withContext(Dispatchers.IO) {
            // A previous request may have completed while this one waited.
            // Reuse its names instead of starting another helper/runtime.
            val current = preserveLabels(apps, cachedApps(ctx).orEmpty())
            val locale = ctx.resources.configuration.locales.toLanguageTags()
            val now = System.currentTimeMillis()
            val misses = cachedLabelMisses(ctx)
            val attempted = current.filter { app ->
                !AppLabelPolicy.isResolved(app.packageName, app.label) &&
                    AppLabelPolicy.shouldRetry(app.uid, locale, misses[app.packageName], now, forceRetry)
            }
            val resolved = preserveLabels(current, resolveLabels(ctx, attempted))
            cacheResolvedLabels(ctx, resolved)
            val result = preserveLabels(resolved, managedAppsCache.orEmpty())
            val attemptedPackages = attempted.mapTo(HashSet()) { it.packageName }
            val finishedAt = System.currentTimeMillis()
            updateLabelMisses(ctx, result.filter { app ->
                app.packageName in attemptedPackages || AppLabelPolicy.isResolved(app.packageName, app.label)
            }.associate { app ->
                app.packageName to if (AppLabelPolicy.isResolved(app.packageName, app.label)) null
                    else AppLabelPolicy.Miss(app.uid, locale, finishedAt)
            })
            result
        } }

    private suspend fun loadAppsWithFallbackUncached(ctx: Context): List<ManagedApp> = withContext(Dispatchers.IO) {
        // RootService 先在 root 进程解析应用名并随 PackageInfo 返回；
        // 仍退化为包名的条目再交给备用解析器。
        val rootPackages = RootAppList.load(ctx)
        if (!rootPackages.isNullOrEmpty()) {
            val rootApps = RootAppList.toManaged(ctx, rootPackages)
            if (rootApps.isNotEmpty()) {
                // This is the normal path once root is available. Do not
                // re-query the restricted client-side PackageManager here:
                // it can turn valid root labels back into package names.
                return@withContext rootApps
            }
        }
        val direct = loadApps(ctx)
        if (direct.isNotEmpty()) {
            // 有些 ROM 会返回应用但 label 仍然是包名（可见性/资源被裁掉）。
            // 这时不能直接返回，否则永远显示包名。
            return@withContext direct
        }
        val pm = ctx.packageManager
        val outputs = mutableListOf<String>()
        for (cmd in listOf("pm list packages -3 -U", "pm list packages -3")) {
            val root = RootBridge.execRoot(cmd, 10_000)
            if (root.ok && root.out.isNotBlank()) outputs.add(root.out)
        }
        // Root shell may not have a usable servicemanager/binder context; Shizuku shell does.
        if (Shell.hasPermission()) {
            val sh = Shell.exec("pm list packages -3 -U", 10_000)
            if (sh.ok && sh.out.isNotBlank()) outputs.add(sh.out)
        }
        for (out in outputs) {
            val rows = out.lineSequence().mapNotNull { line ->
                val m = Regex("package:(\\S+)(?:\\s+uid:(\\d+))?").find(line) ?: return@mapNotNull null
                val pkg = m.groupValues[1]
                if (pkg == ctx.packageName) return@mapNotNull null
                val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
                val uid = m.groupValues.getOrNull(2)?.toIntOrNull() ?: info?.uid ?: 0
                ManagedApp(
                    uid = uid,
                    packageName = pkg,
                    label = info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg,
                    icon = info?.let { runCatching { pm.getApplicationIcon(it) }.getOrNull() },
                )
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }.toList()
            if (rows.isNotEmpty()) return@withContext rows
        }
        // Last resort: filesystem package list, independent of PackageManager/binder.
        val list = RootBridge.execRoot("cat /data/system/packages.list 2>/dev/null", 10_000)
        if (list.ok && list.out.isNotBlank()) {
            val rows = list.out.lineSequence().mapNotNull { line ->
                val t = line.trim().split(" ")
                if (t.size < 2) return@mapNotNull null
                val pkg = t[0]
                val uid = t[1].toIntOrNull() ?: return@mapNotNull null
                if (uid < 10000 || pkg == ctx.packageName) return@mapNotNull null
                ManagedApp(uid = uid, packageName = pkg, label = pkg, icon = null)
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }.toList()
            if (rows.isNotEmpty()) return@withContext rows
        }
        direct
    }

    private suspend fun resolveLabels(ctx: Context, apps: List<ManagedApp>): List<ManagedApp> {
        val unresolvedApps = apps.filterNot { AppLabelPolicy.isResolved(it.packageName, it.label) }
        if (unresolvedApps.isEmpty()) return apps
        val labels = HashMap<String, String>()

        // First resolve from the app process using fresh ApplicationInfo objects.
        // RootService parcel data can have valid package/resource IDs but a stale or
        // unresolved label. Some apps also put their user-facing name on the launcher
        // activity rather than on <application android:label>.
        val pm = ctx.packageManager
        for (app in unresolvedApps) {
            val info = runCatching { pm.getApplicationInfo(app.packageName, 0) }.getOrNull()
                ?: continue
            val appLabel = sequence {
                yield(runCatching { info.loadLabel(pm).toString() }.getOrNull())
                yield(runCatching { pm.getApplicationLabel(info).toString() }.getOrNull())
                yield(runCatching {
                    if (info.labelRes == 0) null else
                        ctx.createPackageContext(app.packageName, Context.CONTEXT_IGNORE_SECURITY)
                            .resources.getText(info.labelRes).toString()
                }.getOrNull())
            }.mapNotNull { it?.trim()?.takeIf { label -> label.isNotEmpty() && label != app.packageName } }
                .firstOrNull()
            if (appLabel != null) {
                labels[app.packageName] = appLabel
                continue
            }

            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(app.packageName)
            val activityLabel = runCatching {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                    .asSequence()
                    .mapNotNull { it.activityInfo?.loadLabel(pm)?.toString()?.trim() }
                    .firstOrNull { it.isNotEmpty() && it != app.packageName }
            }.getOrNull()
            if (activityLabel != null) labels[app.packageName] = activityLabel
        }

        // Old persisted lists can contain only package IDs. Repair them through
        // the normal root service once, then persist the strings so subsequent
        // launches do not fork helper runtimes just to paint the same names.
        val pendingNames = unresolvedApps.filter { it.packageName !in labels }
            .mapTo(HashSet()) { it.packageName }
        if (pendingNames.isNotEmpty()) {
            RootAppList.load(ctx)?.let { packages ->
                RootAppList.toManaged(ctx, packages).forEach { app ->
                    if (app.packageName in pendingNames && AppLabelPolicy.isResolved(app.packageName, app.label)) {
                        labels[app.packageName] = app.label
                    }
                }
            }
        }

        // toolbox 上下文直接读 /data/app 下的 APK 可能失败；先复制到 tmp 做 CLASSPATH。
        // 分批只解析未命中的条目，避免一次处理整份应用列表造成手表内存压力。
        val stillUnresolved = unresolvedApps.filter { it.packageName !in labels }
        val apk = ctx.applicationInfo?.sourceDir
        val helperApk = "/data/local/tmp/.sumy_helper.apk"
        val helperReady = if (stillUnresolved.isNotEmpty() && !apk.isNullOrBlank()) {
            val quotedApk = apk.replace("'", "'\\''")
            val fingerprint = (apk + ":" + File(apk).length() + ":" + File(apk).lastModified())
                .replace("'", "'\\''")
            val copy = RootBridge.execRoot(
                "if [ -s '" + helperApk + "' ] && [ \"\$(cat '" + helperApk + ".source' 2>/dev/null)\" = '" + fingerprint + "' ]; then echo __HELPER_APK_READY__; " +
                    "else cp '" + quotedApk + "' '" + helperApk + ".tmp' 2>/dev/null && chmod 644 '" + helperApk + ".tmp' && " +
                    "mv '" + helperApk + ".tmp' '" + helperApk + "' && printf '%s\\n' '" + fingerprint + "' > '" + helperApk + ".source' && echo __HELPER_APK_READY__; fi",
                10_000,
            )
            copy.ok && copy.out.contains("__HELPER_APK_READY__")
        } else false
        for (chunk in if (helperReady) stillUnresolved.chunked(50) else emptyList()) {
            val args = chunk.joinToString(" ") { it.packageName }
            // root 通道从 init 继承的环境里没有 zygote 的 BOOTCLASSPATH，
            // app_process 会缺 android/net/OppoTrafficStats 直接 abort。
            // 从 zygote environ 里带出 Android 运行环境再启动 helper。
            // 不要写 /sdcard：r.sh/rootshell 的 mount namespace 可能看不到 FUSE；
            // /data/user/0 是同一块 ext4，root 和 App 都能访问。
            val labelFile = File(ctx.filesDir, "labels_" + System.nanoTime() + ".tsv")
            runCatching { labelFile.parentFile?.mkdirs(); labelFile.writeText("") }
            val labelPath = labelFile.absolutePath.replace("'", "'\\''")
            // r.sh 环境没有 BootClassPath；静态带全量 bootclasspath 最稳。
            val baseCmd = "env -i PATH=/system/bin:/system/xbin:/sbin:/bin " +
                "ANDROID_ROOT=/system ANDROID_DATA=/data ANDROID_ART_ROOT=/apex/com.android.art " +
                "ANDROID_I18N_ROOT=/apex/com.android.i18n ANDROID_TZDATA_ROOT=/apex/com.android.tzdata " +
                "BOOTCLASSPATH='" + BOOT_CLASSPATH + "' CLASSPATH='" + helperApk + "' " +
                "/system/bin/runcon u:r:shell:s0 /system/bin/app_process -Xmx64m /system/bin com.sumy.oww212.PackageInfoHelper " + args
            val cmd = baseCmd + " > '" + labelPath + "' 2>&1; chmod 644 '" + labelPath + "' 2>/dev/null"
            val outputs = mutableListOf<String>()
            // rootshell 继承了 adbd 的 seccomp，app_process 在它下面会静默 abort；
            // .dfr/file 通道由 r.sh 执行，没有这层 seccomp。
            RootBridge.execFile(cmd, 15_000)
            val rootOut = runCatching { labelFile.readText() }.getOrDefault("")
            if (rootOut.isNotBlank()) outputs.add(rootOut)
            runCatching { labelFile.delete() }
            fun collectLabels(out: String) {
                labels.putAll(AppLabelPolicy.parseHelperLabels(out, chunk.associate { it.packageName to it.uid }))
            }
            outputs.forEach(::collectLabels)
            if (chunk.any { it.packageName !in labels } && Shell.hasPermission()) {
                // Shizuku 的 shell 上下文没有 r.sh 的 seccomp 限制，app_process 能正常跑；
                // 它不能写 App 私有文件，所以直接读 stdout。
                val sh = Shell.exec(baseCmd, 15_000)
                if (sh.ok && sh.out.isNotBlank()) collectLabels(sh.out)
            }
        }
        if (labels.isEmpty()) return apps
        return apps.map { app ->
            val resolved = labels[app.packageName].orEmpty().trim()
            app.copy(
                label = resolved.takeIf { it.isNotEmpty() && it != app.packageName } ?: app.label,
                icon = app.icon,
            )
        }
    }

    fun loadApps(ctx: Context, includeSystem: Boolean = false): List<ManagedApp> {
        val pm = ctx.packageManager
        val apps = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }
            .getOrDefault(emptyList())
        return apps.asSequence()
            .filter { it.packageName != ctx.packageName }
            .filter { includeSystem || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .mapNotNull { info ->
                runCatching {
                    ManagedApp(
                        uid = info.uid,
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = null,
                    )
                }.getOrNull()
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun overlayError(): String = runCatching {
        lastOverlayFailure.ifBlank { java.io.File("/data/local/tmp/.sumy/ovl.err").readText().trim().take(240) }
    }.getOrDefault("")

    suspend fun isOverlayReady(): Boolean = probeOverlay()

    /** Authoritative check through the root channel; app UID cannot read /data/local/tmp. */
    suspend fun probeOverlay(): Boolean = withContext(Dispatchers.IO) {
        val cmd = buildString {
            append("type=\$(grep ' " + XBIN + " ' /proc/mounts | cut -d' ' -f3 | head -n1); ")
            append("if [ -n \"\$type\" ] && { " + knownBindDirectoryCondition() + "; }; then ")
            append("[ -x " + XBIN + "/dhdutil ] && [ -x " + XBIN + "/su ] && cmp -s " + SU + " " + XBIN + "/su && echo __OVERLAY_OK__; exit 0; fi; ")
            append("[ \"\$type\" = overlay ] || [ \"\$type\" = tmpfs ] || exit 0; ")
            append("[ -L " + XBIN + "/su ] && [ \"\$(readlink " + XBIN + "/su)\" = " + SU + " ] || exit 0; ")
            append("[ -x " + SU + " ] || exit 0; ")
            append("[ \"\$type\" != tmpfs ] || { [ -x " + XBIN + "/dhdutil ] && cmp -s " + XBIN_BACKUP + " " + XBIN + "/dhdutil; } || exit 0; ")
            append("echo __OVERLAY_OK__")
        }
        val r = RootBridge.execRoot(cmd, 5_000)
        r.ok && r.out.contains("__OVERLAY_OK__")
    }

    suspend fun probeSu(): Boolean = withContext(Dispatchers.IO) {
        val r = RootBridge.execRoot("[ -s " + SU + " ] && [ -x " + SU + " ] && echo __SU_OK__", 5_000)
        r.ok && r.out.contains("__SU_OK__")
    }

    suspend fun readOverlayError(): String = withContext(Dispatchers.IO) {
        val r = RootBridge.execRoot("cat " + DIR + "/ovl.err 2>/dev/null", 5_000)
        if (r.ok) r.out.trim().take(240) else r.err.orEmpty().take(240)
    }

    suspend fun suDiagnostic(ctx: Context): String {
        val root = RootBridge.execRoot("id -u; [ -s " + SU + " ] && [ -x " + SU + " ] && echo __SU_OK__", 5_000)
        val uid = root.out.lineSequence().firstOrNull { it.trim() == "0" } != null
        return "su=" + (root.ok && root.out.contains("__SU_OK__")) +
            " overlay=" + isOverlayReady() +
            " rootChannel=" + (root.ok && uid) +
            " grants=" + AppGrantStore.grantedUids(ctx).size
    }
}
