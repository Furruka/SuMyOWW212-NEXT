package com.sumy.oww212.root

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 超级用户授权记录。
 * 绑定 UID 与包名，防止应用卸载后 UID 被新应用复用导致意外继承 Root 权限。
 */
data class GrantRecord(
    val uid: Int,
    val packageName: String,
    val grantedAt: Long = System.currentTimeMillis(),
)

/**
 * 授权审计日志记录。
 */
data class AuditRecord(
    val id: Long,
    val timestamp: Long,
    val uid: Int,
    val packageName: String,
    val allowed: Boolean,
)

/**
 * 超级用户授权表：记录哪些应用的 uid 和包名被允许通过 su 通道拿到 root。
 */
object AppGrantStore {

    private const val PREFS = "superuser"
    private const val KEY_UIDS = "granted_uids"
    private const val KEY_RECORDS_V2 = "grants_v2"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 读取所有授权记录，并自动从旧版本格式迁移 */
    @Synchronized
    fun grantRecords(ctx: Context): List<GrantRecord> {
        val p = prefs(ctx)
        val json = p.getString(KEY_RECORDS_V2, null)
        if (json != null) {
            val records = runCatching {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val uid = obj.optInt("uid", -1)
                        val pkg = obj.optString("packageName")
                        val time = obj.optLong("grantedAt", System.currentTimeMillis())
                        if (uid >= 0 && pkg.isNotBlank()) {
                            add(GrantRecord(uid, pkg, time))
                        }
                    }
                }
            }.getOrDefault(emptyList())
            return records
        }

        // 旧格式迁移
        val legacyUids = p.getStringSet(KEY_UIDS, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            ?: emptySet()

        if (legacyUids.isEmpty()) return emptyList()

        val pm = ctx.packageManager
        val migrated = legacyUids.mapNotNull { uid ->
            val pkg = if (uid == SuCallerPolicy.SHELL_UID) {
                SuCallerPolicy.SHELL_PACKAGE
            } else {
                runCatching { pm.getPackagesForUid(uid)?.firstOrNull() }.getOrNull()
            }
            if (pkg != null) GrantRecord(uid, pkg) else null
        }
        saveRecords(ctx, migrated)
        return migrated
    }

    @Synchronized
    private fun saveRecords(ctx: Context, records: List<GrantRecord>) {
        val array = JSONArray()
        records.forEach { r ->
            array.put(
                JSONObject()
                    .put("uid", r.uid)
                    .put("packageName", r.packageName)
                    .put("grantedAt", r.grantedAt)
            )
        }
        val uidsSet = records.map { it.uid.toString() }.toSet()
        prefs(ctx).edit()
            .putString(KEY_RECORDS_V2, array.toString())
            .putStringSet(KEY_UIDS, uidsSet)
            .apply()
    }

    /**
     * 校验并清理已失效的授权（例如应用已卸载或 UID 被不同应用复用）。
     * 返回当前有效的 UID 集合。
     */
    @Synchronized
    fun validateAndCleanGrants(ctx: Context): Set<Int> {
        val current = grantRecords(ctx)
        val pm = ctx.packageManager
        val valid = mutableListOf<GrantRecord>()
        var changed = false

        for (record in current) {
            if (record.uid == SuCallerPolicy.SHELL_UID) {
                valid.add(record)
                continue
            }
            val packages = runCatching { pm.getPackagesForUid(record.uid)?.toList().orEmpty() }
                .getOrDefault(emptyList())
            if (record.packageName in packages) {
                valid.add(record)
            } else {
                changed = true
            }
        }

        if (changed) {
            saveRecords(ctx, valid)
        }
        return valid.map { it.uid }.toSet()
    }

    /** 已授权的 uid 集合（包含包名有效性检查）。 */
    fun grantedUids(ctx: Context): Set<Int> = validateAndCleanGrants(ctx)

    fun isGranted(ctx: Context, uid: Int): Boolean = uid in grantedUids(ctx)

    fun setGranted(ctx: Context, uid: Int, granted: Boolean) {
        val pm = ctx.packageManager
        val pkg = if (uid == SuCallerPolicy.SHELL_UID) {
            SuCallerPolicy.SHELL_PACKAGE
        } else {
            runCatching { pm.getPackagesForUid(uid)?.firstOrNull() }.getOrNull() ?: "uid:$uid"
        }
        setGranted(ctx, uid, pkg, granted)
    }

    @Synchronized
    fun setGranted(ctx: Context, uid: Int, packageName: String, granted: Boolean) {
        val records = grantRecords(ctx).toMutableList()
        records.removeAll { it.uid == uid }
        if (granted) {
            records.add(GrantRecord(uid, packageName, System.currentTimeMillis()))
        }
        saveRecords(ctx, records)
    }

    @Synchronized
    fun replaceGrants(ctx: Context, uids: Set<Int>) {
        val pm = ctx.packageManager
        val records = uids.map { uid ->
            val pkg = if (uid == SuCallerPolicy.SHELL_UID) {
                SuCallerPolicy.SHELL_PACKAGE
            } else {
                runCatching { pm.getPackagesForUid(uid)?.firstOrNull() }.getOrNull() ?: "uid:$uid"
            }
            GrantRecord(uid, pkg)
        }
        saveRecords(ctx, records)
    }
}

/**
 * 授权审计日志存储。保留最近 50 条记录。
 */
object AppAuditStore {
    private const val PREFS = "superuser_audit"
    private const val KEY_LOGS = "audit_logs_v1"
    private const val MAX_LOGS = 50

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun record(ctx: Context, uid: Int, packageName: String, allowed: Boolean) {
        val list = recentRecords(ctx).toMutableList()
        val entry = AuditRecord(
            id = System.currentTimeMillis(),
            timestamp = System.currentTimeMillis(),
            uid = uid,
            packageName = packageName.ifBlank { "UID $uid" },
            allowed = allowed,
        )
        list.add(0, entry)
        val trimmed = if (list.size > MAX_LOGS) list.take(MAX_LOGS) else list
        val array = JSONArray()
        trimmed.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("timestamp", item.timestamp)
                    .put("uid", item.uid)
                    .put("packageName", item.packageName)
                    .put("allowed", item.allowed)
            )
        }
        prefs(ctx).edit().putString(KEY_LOGS, array.toString()).apply()
    }

    @Synchronized
    fun recentRecords(ctx: Context): List<AuditRecord> {
        val json = prefs(ctx).getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        AuditRecord(
                            id = obj.optLong("id", 0L),
                            timestamp = obj.optLong("timestamp", 0L),
                            uid = obj.optInt("uid", -1),
                            packageName = obj.optString("packageName"),
                            allowed = obj.optBoolean("allowed", false),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY_LOGS).apply()
    }
}
